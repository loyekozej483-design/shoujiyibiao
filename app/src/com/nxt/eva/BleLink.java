package com.nxt.eva;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 连接小牛仪表并实现 BLE 20 协议：扫描 → 连接 → 通知 → v2 密码握手 → 读字段 / 收推送。
 * 协议实现依据：niu-kqi（MIT）—— 20 字节帧 = header(2)+index(1)+AES-128-ECB(16)+checksum(1)。
 */
@SuppressLint("MissingPermission")
public class BleLink {

    public interface ScanListListener { void onScanDone(java.util.List<String[]> devices); }
    public interface InspectListener { void onReport(String text); }

    public interface Listener {
        void onLog(String line);
        void onState(String state);
        void onReady();
        void onField(LinkedHashMap<String, String> fields);
        void onFrame(String kind, String hex, String plain);
        void onError(String msg);
    }

    private static final UUID SVC_BLE20 = UUID.fromString("8ec94e30-f315-4f60-9fb8-838830daea51");
    private static final UUID SVC_BLE10 = UUID.fromString("8ec94e30-f315-4f60-9fb8-838830daea50");
    private static final UUID SVC_BLE21 = UUID.fromString("8ec94e30-f315-4f60-9fb8-838830daea52");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private enum St {IDLE, SCANNING, CONNECTING, DISCOVERING, HS1, HS2, READY}

    private final Context ctx;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic chNotify, chWrite;

    private St state = St.IDLE;
    private String targetMac = "", targetName = "", password = "", sessionKey = "", firstKey = "", rand4 = "";
    private int hsRetry = 0;
    /** firstKey 明文变体：0=MAC 1=补零 2=时间不加7天+MAC */
    private int hsVariant = 0;
    /** 官方 App 缓存的第一帧密钥（从官方成功会话的 HCI 抓包里解出来的，同一台车可复用） */
    private static final String OFFICIAL_FIRST_KEY = "";  // 分享版：不内置任何设备密钥

    // 实时数据快照（MainActivity 在 onField 时写入；EVA 实时投屏时用于画图）
    private static volatile int liveSpeed = 0;
    private static volatile int liveSoc = -1;
    private static volatile double liveVoltage = -1;
    private static volatile long liveMileage = -1;
    private static volatile int liveCurrent = -1;
    private static volatile boolean liveMode = false;
    private static volatile boolean mirrorMode = false;
    private static volatile boolean liveCompat = false;
    private static volatile boolean pendingCompat = false;
    private static volatile int compatGen = 0;
    private static volatile byte[] mirrorLastSent = null;
    public static volatile BleLink INSTANCE = null;
    private static volatile byte[] mirrorLatest = null;
    private static volatile byte[] customJpeg = null;
    private static volatile boolean customMode = false;
    private boolean newGen = false;          // BLE 21（新世代 daea52 / 5AA5 帧）
    private static final int NG_OBF = 51;    // 5AA5 payload 每字节 +51
    private static volatile int customRepeats = 0;
    private static volatile android.graphics.Bitmap bgBmp = null;
    private static volatile boolean bgMode = false;   // 实时数据 + 自定义背景
    private static volatile long mirrorLatestAt = 0L;

    public static void offerMirrorFrame(byte[] jpg) {
        mirrorLatest = jpg;
        mirrorLatestAt = System.currentTimeMillis();
    }
    private static volatile long lastLiveImgAt = 0L;
    private static volatile int rawQueueDepth = 0;

    public static void setLive(int speed, int soc, double voltage, long mileage, int current) {
        liveSpeed = speed; liveSoc = soc; liveVoltage = voltage; liveMileage = mileage; liveCurrent = current;
    }

    public void onLiveData() { onLiveDataUpdated(); }

    /** 由 setLive 的调用方（主线程）在数据更新后调用：立刻按最新数据出图 */
    private void onLiveDataUpdated() {
        if (!liveMode || state != St.READY || mirrorMode || liveCompat) return;
        long now = System.currentTimeMillis();
        if (now - lastLiveImgAt < 300) return;
        if (rawQueueDepth > 12) return;   // 队列积压时先不塞，避免越积越慢
        lastLiveImgAt = now;
        sendLiveEvaGroup();
    }
    /** 官方 App 的读请求代码（实测有效） */
    private static final String OFFICIAL_READ_CODES = "40004D40010941000810000010000610000710000C";

    /** 握手版本：2=v2（会话密钥） 1=v1（老握手，数据用 bleAes） */
    private int hsMode = 2;
    private String v1Rand = "";
    private String bleAes = "";

    // 读请求状态
    private String[] pendingNames;
    private String pendingCodes;
    private final StringBuilder readBuf = new StringBuilder();
    private int readRemaining = -1;
    private boolean readFirst = true;

    private final Handler poll = new Handler(Looper.getMainLooper());
    private final Runnable pollTask = new Runnable() {
        @Override public void run() {
            if (state == St.READY) {
                requestRead(new String[]{"db_speed", "db_bat_soc", "db_mileage", "bms_soc_rt", "bms_c_cur_rt"});
                poll.postDelayed(this, 5000);
            }
        }
    };

    public BleLink(Context c, Listener l) {
        INSTANCE = this;
        this.ctx = c;
        this.listener = l;
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) adapter = bm.getAdapter();
    }

    private String lastLoggedLine = null;
    /** 投屏导航是否在循环重放 */
    private boolean navLoop = false;
    private int navWriteFails = 0;
    public void logFromService(String s) { log(s); }

    private void log(String s) {
        if (s != null && s.equals(lastLoggedLine)) return;   // 去重：连续相同内容不再刷屏
        lastLoggedLine = s;
        ui.post(() -> listener.onLog(s));
    }
    private void state(St st, String label) {
        state = st;
        ui.post(() -> listener.onState(label));
    }
    private void error(String s) {
        log("❌ " + s);
        ui.post(() -> listener.onError(s));
    }

    public boolean bluetoothOn() { return adapter != null && adapter.isEnabled(); }

    // ------------------------------------------------------------------ 扫描 + 连接

    public void start(String mac, String name, String pwd) { start(mac, name, pwd, ""); }

    public void start(String mac, String name, String pwd, String aes) {
        if (adapter == null) { error("这台手机没有蓝牙适配器"); return; }
        if (!adapter.isEnabled()) { error("蓝牙没开，请先打开蓝牙"); return; }
        if (state != St.IDLE) { log("已经在连接流程里了"); return; }
        targetMac = normMac(mac);
        targetName = name == null ? "" : name;
        password = pwd == null ? "" : pwd;
        bleAes = aes == null ? "" : aes;
        if (password.length() != 16) log("⚠️ 密码长度是 " + password.length() + "（协议要求 16）");
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { error("拿不到 BLE 扫描器"); return; }
        state(St.SCANNING, "扫描中…");
        log("开始扫描（目标 MAC=" + targetMac + " 名字=" + targetName + "）");
        ScanSettings ss = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        scanner.startScan(null, ss, scanCb);
        ui.postDelayed(scanTimeout, 15000);
    }

    private final Runnable scanTimeout = new Runnable() {
        @Override public void run() {
            if (state == St.SCANNING) {
                stopScan();
                error("15 秒没扫到 " + (targetName.isEmpty() ? targetMac : targetName) + "：车可能没通电/不在附近，或蓝牙被别的 App 占用");
                state(St.IDLE, "未连接");
            }
        }
    };

    private void stopScan() {
        try { if (scanner != null) scanner.stopScan(scanCb); } catch (Exception ignored) {}
    }

    private final ScanCallback scanCb = new ScanCallback() {
        @Override public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice d = result.getDevice();
            if (d == null) return;
            String addr = normMac(d.getAddress());
            String nm = d.getName();
            boolean macHit = !targetMac.isEmpty() && addr.equalsIgnoreCase(targetMac);
            boolean nameHit = nm != null && nm.toUpperCase(Locale.US).contains("NIU") ;
            if (macHit || (targetMac.isEmpty() && nameHit) || (nameHit && !macHit && targetMac.isEmpty())) {
                log("发现设备：" + nm + " [" + addr + "] rssi=" + result.getRssi());
                stopScan();
                connect(d);
            } else if (nm != null && nm.toUpperCase(Locale.US).contains("NIU")) {
                log("看到同类设备（非目标）：" + nm + " [" + addr + "]");
            }
        }
        @Override public void onScanFailed(int code) {
            error("扫描失败 code=" + code + "（可能是权限没给或蓝牙被占用）");
            state(St.IDLE, "未连接");
        }
    };

    private void connect(BluetoothDevice d) {
        state(St.CONNECTING, "正在连接…");
        // 用扫描到的真实地址作为握手用的 MAC（云端 bleMac 可能没存下来）
        targetMac = normMac(d.getAddress());
        log("连接 " + d.getAddress() + "（握手 MAC=" + targetMac + "）");
        gatt = d.connectGatt(ctx, false, gattCb, BluetoothDevice.TRANSPORT_LE);
    }

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                try { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH); } catch (Exception ignored) {}
                log("已连接（status=" + status + "），发现服务…");
                state(St.DISCOVERING, "已连接，发现服务…");
                  // 先协商 MTU（图像块需要 512），再发现服务
                  servicesRequested = false;
                  boolean ok = g.requestMtu(512);
                  log("请求 MTU 512：" + (ok ? "已发出" : "失败"));
                  // 无论 MTU 回调是否回来，700ms 后都继续发现服务
                  ui.postDelayed(() -> requestServicesOnce(), 700);
            } else {
                log("断开（status=" + status + "）");
                if (status == 19 || status == 22 || status == 133) {
                    log("👉 仪表要求配对模式：连续按车上的电源键/仪表键 3 下，再点连接");
                }
                state(St.IDLE, "未连接");
                closeGatt();
            }
        }

        @Override public void onMtuChanged(BluetoothGatt g, int m, int status) {
            mtu = m;
            log("MTU 协商结果：" + m + "（status=" + status + "）");
            requestServicesOnce();
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            List<BluetoothGattService> list = g.getServices();
            BluetoothGattService target = null;
            for (BluetoothGattService s : list) {
                if (s.getUuid().equals(SVC_BLE20) || s.getUuid().equals(SVC_BLE10) || s.getUuid().equals(SVC_BLE21)) {
                    target = s;
                }
            }
            if (target == null) {
                for (BluetoothGattService s : list) log("  服务: " + s.getUuid());
                error("没找到小牛 BLE 服务（8ec94e30-…）；可能这辆车的协议版本不同");
                return;
            }
            String su = target.getUuid().toString();
            String ver = su.endsWith("2") ? "21" : su.endsWith("1") ? "20" : "10";
            log("找到小牛服务（BLE " + ver + "）：" + su);
            if (!"20".equals(ver) && !"21".equals(ver)) {
                error("这辆车的协议是 BLE " + ver + "，当前版本支持 BLE 20 / 21");
                return;
            }
            newGen = "21".equals(ver);
            String vv = newGen ? "2" : "1";
            chNotify = target.getCharacteristic(UUID.fromString("8ec94e31-f315-4f60-9fb8-838830daea5" + vv));
            chWrite = target.getCharacteristic(UUID.fromString("8ec94e32-f315-4f60-9fb8-838830daea5" + vv));
            if (chNotify == null || chWrite == null) {
                for (BluetoothGattCharacteristic c : target.getCharacteristics()) log("  特征: " + c.getUuid());
                error("服务里没有通知/写入特征值");
                return;
            }
            g.setCharacteristicNotification(chNotify, true);
            BluetoothGattDescriptor d = chNotify.getDescriptor(CCCD);
            if (d != null) {
                d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                g.writeDescriptor(d);
                log("已订阅通知（含 CCCD）");
            } else {
                log("已订阅通知（没有 CCCD）");
            }
            // v0.15：恢复握手流程
            ui.postDelayed(() -> startHandshake(), 700);
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic ch, int status) {
              rawBusy = false;
              pumpRaw();
            if (status == 0) {
                navWriteFails = 0;
                return;
            }
            log("写入失败 status=" + status);
            if (navLoop) {
                navWriteFails++;
                if (navWriteFails >= 3) {
                    navLoop = false;
                    log("⚠ 连续写失败，已自动停止导航重放（可能仪表只接受特定节奏）");
                }
            }
        }

        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
            byte[] v = ch.getValue();
            if (v == null) return;
            onFrameRaw(Proto.hex(v));
        }
    };

    // ------------------------------------------------------------------ 握手（BLE 20 / v2）

    /** 免握手：用明文（不加密）发一次读请求，看看设备认不认。 */
    private void probePlainRead() {
        try {
            String codes = "100002" + "100006" + "100003" + "31001C" + "31001A";  // 5 个字段 code
            while (codes.length() < 32) codes += "00";                             // 补满 16 字节
            String frame = Proto.buildFrameHex("012100", codes);                   // 明文 + 校验
            log("【探测】发明文读：" + frame);
            write(frame);
            ui.postDelayed(() -> {
                String f2 = Proto.buildFrameHex("012500", "10000210000610000331001C31001A00");
                log("【探测】再发一个 0125 头：" + f2);
                write(f2);
            }, 1500);
        } catch (Exception e) {
            error("探测失败：" + e);
        }
    }

    private void startHandshake() {
        if (password.length() != 16) {
            error("BLE 密码不是 16 位，无法握手（拿到的长度 " + password.length() + "）");
            return;
        }
        hsRetry = 0;
        hsVariant = 0;
        hsMode = 2;
        sendHs1();
    }

    private final Runnable hsTimeout = new Runnable() {
        @Override public void run() {
            if (state == St.HS1) {
                if (hsRetry < 2) {
                    log("握手 1 没回应，重试一次");
                    sendHs1();
                } else if (hsVariant < 5) {
                    hsVariant++;
                    hsRetry = 0;
                    log("握手 1 无应答，换变体 v" + hsVariant + " 再试");
                    sendHs1();
                } else if (hsMode == 1) {
                    error("v1 握手没回应。👉 请连按 3 下绿色 READY 键激活仪表，再点连接重试");
                } else {
                    error("握手超时：仪表没回 01b4（可能密码不对，或这辆车不是 BLE 20）");
                }
            } else if (state == St.HS2) {
                error("握手超时：仪表没回第二步应答");
            }
        }
    };

    private void sendHs1() {
        // 0) 优先用本机缓存的上次成功 firstKey（登录后握手成功时写入）
        String cachedFirst = ctx.getSharedPreferences("niu", Context.MODE_PRIVATE).getString("firstKey", "");
        if (hsVariant <= 0 && OFFICIAL_FIRST_KEY.length() == 32) cachedFirst = OFFICIAL_FIRST_KEY;
        if (hsVariant <= 0 && cachedFirst.length() == 32) {
            hsRetry++;
            state(St.HS1, "密码握手中（1/2）· 缓存密钥…");
            ui.removeCallbacks(hsTimeout);
            ui.postDelayed(hsTimeout, 5000);
            firstKey = cachedFirst;
            String f0 = Proto.buildFrameHex("013401", firstKey);
            log("→ 握手 1（缓存密钥）：" + f0);
            write(f0);
            return;
        }
        state(St.HS1, "密码握手中（1/2）…");
        hsRetry++;
        ui.removeCallbacks(hsTimeout);
        ui.postDelayed(hsTimeout, 5000);
        try {
            byte[] r = new byte[4];
            new java.security.SecureRandom().nextBytes(r);
            rand4 = Proto.hex(r);
            long baseTs = System.currentTimeMillis() / 1000L;
            // 官方抓包解出的 firstKey 明文 = rand4 + ts(+约30天) + 6 个 0 + crc16
            // 变体表：v0 补零+30天(首选) v1 补零+7天 v2 补零+0 v3 MAC+30天 v4 MAC+7天 v5 MAC+0
            long add = (hsVariant == 0 || hsVariant == 3) ? 2592000L
                     : (hsVariant == 1 || hsVariant == 4) ? 604800L : 0L;
            String tsHex = String.format(Locale.US, "%08x", (baseTs + add) & 0xFFFFFFFFL);
            String macHex = targetMac.replace(":", "").toLowerCase(Locale.US);
            if (macHex.length() != 12) macHex = "000000000000";
            String tail = (hsVariant <= 2) ? "000000000000" : macHex;
            String body = rand4 + tsHex + tail;
            String withCrc = body + Proto.crc16Hex(Proto.unhex(body));
            firstKey = Proto.aesEnc(withCrc, password);
            String frame = Proto.buildFrameHex("013401", firstKey);
            log("→ 握手 1（变体 v" + hsVariant + "，明文=" + withCrc + "）：" + frame);
            write(frame);
        } catch (Exception e) {
            error("握手 1 出错：" + e);
        }
    }

    private void startV1() {
        state(St.HS1, "尝试 v1 老握手中…");
        hsRetry = 0;
        ui.removeCallbacks(hsTimeout);
        ui.postDelayed(hsTimeout, 6000);
        try {
            byte[] r = new byte[16];
            new java.security.SecureRandom().nextBytes(r);
            v1Rand = Proto.hex(r);
            String frame = Proto.buildFrameHex("012301", Proto.aesEnc(v1Rand, password));
            log("→ v1 握手 1：" + frame);
            write(frame);
        } catch (Exception e) {
            error("v1 握手出错：" + e);
        }
    }

    /** v1 第二步：md5(rand || reply || pwd) 再 AES 加密 */
    private void sendV1Step2(String reply32) {
        state(St.HS2, "v1 握手（2/2）…");
        try {
            byte[] randB = Proto.unhex(v1Rand);
            byte[] replyB = Proto.unhex(reply32);
            byte[] pwdB = password.getBytes("UTF-8");
            byte[] cat = new byte[randB.length + replyB.length + pwdB.length];
            System.arraycopy(randB, 0, cat, 0, randB.length);
            System.arraycopy(replyB, 0, cat, randB.length, replyB.length);
            System.arraycopy(pwdB, 0, cat, randB.length + replyB.length, pwdB.length);
            String digest;
            try {
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
                digest = Proto.hex(md.digest(cat));
            } catch (Exception e) {
                error("md5 失败：" + e);
                return;
            }
            String frame = Proto.buildFrameHex("010300", Proto.aesEnc(digest, password));
            log("→ v1 握手 2：" + frame);
            write(frame);
        } catch (Exception e) {
            error("v1 握手 2 出错：" + e);
        }
    }

    private void sendHs2() {
        state(St.HS2, "密码握手中（2/2）…");
        try {
            if (rand4 == null || rand4.length() != 8) {
                rand4 = sessionKey.substring(0, 8);
                log("（rand4 为空，用会话密钥前 4 字节补上：" + rand4 + "）");
            }
            String body = sessionKey.substring(8, 16) + rand4 + "000000000000";
            String withCrc = body + Proto.crc16Hex(Proto.unhex(body));
            String enc = Proto.aesEnc(withCrc, sessionKey);
            String frame = Proto.buildFrameHex("011400", enc);
            log("→ 握手 2：" + frame);
            write(frame);
        } catch (Exception e) {
            error("握手 2 出错：" + e);
        }
    }

    // ------------------------------------------------------------------ 收到帧

    // ------------------------------------------------------------------ BLE 21 新世代（5AA5 帧）

    private static String ngChecksum(String hexUpper) {
        int s = 0;
        for (byte b : Proto.unhex(hexUpper)) s = (s + (b & 0xFF)) & 0xFF;
        return String.format(Locale.US, "%02X", s);
    }

    /** 5AA5 帧：5A A5 | len(2) | cmd | payload(+51) | cksum | 96 */
    private static String ngFrame(String cmd, String payloadHex) {
        byte[] pl = Proto.unhex(payloadHex);
        StringBuilder ob = new StringBuilder();
        for (byte b : pl) ob.append(String.format(Locale.US, "%02X", (b + NG_OBF) & 0xFF));
        String body = "5AA5" + String.format(Locale.US, "%04X", pl.length + 3) + cmd.toUpperCase(Locale.US) + ob;
        return body + ngChecksum(body) + "96";
    }

    /** 5AA5 帧（payload 不做 +51 混淆，图像帧用） */
    private static String ngFrameRaw(String cmd, String payloadHex) {
        String body = "5AA5" + String.format(Locale.US, "%04X", payloadHex.length() / 2 + 3) + cmd.toUpperCase(Locale.US) + payloadHex.toUpperCase(Locale.US);
        return body + ngChecksum(body) + "96";
    }

    private static String[] ngParse(String f) {
        if (f == null || !f.startsWith("5AA5") || f.length() < 16) return null;
        try {
            int len = Integer.parseInt(f.substring(4, 8), 16);
            if (f.length() != (len + 4) * 2) return null;
            String body = f.substring(0, f.length() - 2);
            if (!ngChecksum(body).equals(f.substring(f.length() - 2))) return null;
            String cmd = f.substring(8, 10);
            byte[] ob = Proto.unhex(f.substring(10, 10 + (len - 3) * 2));
            StringBuilder sb = new StringBuilder();
            for (byte b : ob) sb.append(String.format(Locale.US, "%02X", (b - NG_OBF) & 0xFF));
            return new String[]{cmd, sb.toString()};
        } catch (Exception e) { return null; }
    }

    private void handleNewGenFrame(String f) {
        String[] pr = ngParse(f);
        if (pr == null) { log("← 5AA5 帧解析失败：" + f); return; }
        String cmd = pr[0], data = pr[1];
        log("← 5AA5 cmd=" + cmd + " data=" + data);
        if (cmd.equals("81")) {
            String codes = pendingCodes;
            pendingCodes = null;
            LinkedHashMap<String, String> out = new LinkedHashMap<String, String>();
            if (codes != null) {
                int pos = 0;
                while (pos + 6 <= codes.length()) {
                    String code = codes.substring(pos, pos + 6).toUpperCase(Locale.US);
                    Fields.Spec spec = Fields.byCode(code);
                    if (spec == null) { pos += 6; continue; }
                    int end = pos + spec.len * 2;
                    if (end > data.length()) break;
                    out.put(Fields.nameOf(spec) + "(" + code + ")", Fields.decode(spec, data.substring(pos, end)));
                    pos = end;
                }
            }
            log("← 读应答：" + out);
            if (!out.isEmpty()) ui.post(() -> listener.onField(out));
            ui.post(() -> listener.onFrame("rx", f, data));
            return;
        }
        if (cmd.equals("82") || cmd.equals("C2")) {
            log("← 写应答：" + data);
            ui.post(() -> listener.onFrame("rx", f, data));
            return;
        }
        LinkedHashMap<String, String> fields = Fields.parseCoded(data);
        ui.post(() -> listener.onFrame("push", f, data));
        if (!fields.isEmpty()) {
            log("← 推送：" + fields);
            ui.post(() -> listener.onField(fields));
        }
    }

    private void onFrameRaw(String frameHex) {
        final String f = frameHex.toUpperCase(Locale.US);
        if (newGen && f.startsWith("5AA5")) { handleNewGenFrame(f); return; }
        if (f.length() != 40) { log("← 非 20 字节帧（" + f.length() / 2 + "B）：" + f); return; }
        if (!Proto.csOk(f)) { log("← 校验不通过的帧：" + f); return; }
        String hdr = f.substring(0, 4);

        ui.post(() -> listener.onFrame("rx", f, null));

        try {
            switch (state) {
                case HS1:
                    if (hsMode == 1) {
                        if (hdr.equals("01A3")) {
                            String reply32 = Proto.decryptBody(f, password);
                            log("← v1 握手 1 应答（解密）：" + reply32);
                            sendV1Step2(reply32);
                            return;
                        }
                        if (hdr.equals("01C3")) {
                            error("v1 握手第一步也被拒（密码可能不对）");
                            return;
                        }
                    }
                    if (hdr.equals("01B4")) {
                        String plain = Proto.decryptBody(f, firstKey);
                        log("← 握手 1 应答（解密）：" + plain);
                        // 设备把随机数回显在回复的前 4 字节，握手2 要用它
                        if (plain.length() == 32) rand4 = plain.substring(0, 8);
                        if (plain.equalsIgnoreCase("00000000000000000000000000000000")) {
                            error("密码被拒（握手应答全 0）——云端给的密码可能不是这辆车的");
                            return;
                        }
                        sessionKey = plain;
                        log("🔑 会话密钥 = " + sessionKey);
                        sendHs2();
                        return;
                    }
                    if (hdr.equals("01D4") || hdr.equals("01F4")) {
                        String plain = Proto.decryptBody(f, firstKey);
                        if (hsVariant < 5) {
                            hsVariant++;
                            hsRetry = 0;
                            log("← 握手 1 被拒（" + plain + "），换变体 v" + hsVariant + " 重试");
                            ui.postDelayed(() -> sendHs1(), 300);
                            return;
                        }
                        log("v2 六种写法都被拒 —— 极可能是仪表未激活：连按 3 下绿色 READY 键再接");
                        log("v2 六种写法都被拒，改试 v1 老握手（用云端 bleAes）");
                        hsMode = 1;
                        startV1();
                        return;
                    }
                    break;
                case HS2:
                    if (hsMode == 1) {
                        if (hdr.equals("0183")) {
                            String plain = Proto.decryptBody(f, password);
                            log("← v1 握手 2 应答（解密）：" + plain);
                            if (!plain.startsWith("00")) { error("v1 密码校验失败：" + plain); return; }
                            if (bleAes == null || bleAes.isEmpty()) {
                                error("v1 握手成功，但云端没给 bleAes，无法解密数据");
                                return;
                            }
                            sessionKey = bleAes;
                            ui.removeCallbacks(hsTimeout);
                            state(St.READY, "已连接 · v1 握手成功");
                            log("✅ v1 握手完成（数据密钥 = bleAes）");
                            ui.post(() -> listener.onReady());
                            poll.removeCallbacks(pollTask);
                            poll.post(pollTask);
                            return;
                        }
                        if (hdr.equals("01C3")) { error("v1 握手第二步被拒"); return; }
                    }
                    if (hdr.equals("0194")) {
                        String plain = Proto.decryptBody(f, sessionKey);
                        log("← 握手 2 应答（解密）：" + plain + "  （v2 协议里这就是成功标志）");
                        ui.removeCallbacks(hsTimeout);
                        try {
                            ctx.getSharedPreferences("niu", Context.MODE_PRIVATE).edit()
                                    .putString("firstKey", firstKey).apply();
                            log("（已缓存本次 firstKey，下次连接直接复用）");
                        } catch (Exception ignored) {}
                        state(St.READY, "已连接 · 握手成功");
                        ui.post(() -> listener.onReady());
                        log("✅ 握手完成，开始读数据");
                        poll.removeCallbacks(pollTask);
                        ui.postDelayed(() -> requestReadCodes(OFFICIAL_READ_CODES), 300);
                        poll.postDelayed(pollTask, 3000);
                        return;
                    }
                    if (hdr.equals("01D4")) {
                        error("握手 2 被拒：" + Proto.decryptBody(f, sessionKey));
                        return;
                    }
                    break;
                case READY:
                    handleDataFrame(hdr, f);
                    return;
                default:
                    break;
            }
        } catch (Exception e) {
            log("处理帧出错：" + e);
            return;
        }
        log("← 未处理帧 " + hdr + "：" + f);
    }

    private void handleDataFrame(String hdr, String f) {
        // 读应答
        if (hdr.equals("01A1") || hdr.equals("0181")) {
            if (pendingCodes != null) {
                int idx2 = Integer.parseInt(f.substring(4, 6), 16);
                readBuf.append(Proto.decryptBody(f, sessionKey));
                if (idx2 == 0) {
                    String codes = pendingCodes;
                    pendingCodes = null;
                    String data = readBuf.toString();
                    readBuf.setLength(0);
                    LinkedHashMap<String, String> out = new LinkedHashMap<String, String>();
                    int pos = 0;
                    while (pos + 6 <= codes.length()) {
                        String code = codes.substring(pos, pos + 6).toUpperCase(Locale.US);
                        Fields.Spec spec = Fields.byCode(code);
                        if (spec == null) { pos += 6; continue; }
                        int end = pos + spec.len * 2;
                        if (end > data.length()) break;
                        out.put(Fields.nameOf(spec) + "(" + code + ")", Fields.decode(spec, data.substring(pos, end)));
                        pos = end;
                    }
                    log("← 读应答解密：" + data + "  → " + out);
                    if (probeActive && probeCurrent != null) {
                        log("   🔎 " + probeCurrent + " = " + data);
                        ui.removeCallbacks(probeTimeout);
                        ui.postDelayed(() -> nextProbe(), 120);
                    }
                    ui.post(() -> listener.onField(out));
                }
                return;
            }
            if (pendingNames == null) { log("← 读应答但没在等（忽略）"); return; }
            int idx = Integer.parseInt(f.substring(4, 6), 16);
            String plain = Proto.decryptBody(f, sessionKey);
            readBuf.append(plain);
            if (idx == 0) {
                String[] names = pendingNames;
                pendingNames = null;
                String data = readBuf.toString();
                readBuf.setLength(0);
                LinkedHashMap<String, String> out = new LinkedHashMap<String, String>();
                int pos = 0;
                for (String n : names) {
                    Fields.Spec s = Fields.get(n);
                    if (s == null) continue;
                    int end = pos + s.len * 2;
                    if (end > data.length()) break;
                    out.put(n, Fields.decode(s, data.substring(pos, end)));
                    pos = end;
                }
                log("← 读应答：" + out);
                ui.post(() -> listener.onField(out));
            }
            return;
        }
        // 设备索要地图块（投屏导航）
        if (hdr.equals("018D")) {
            String req = Proto.decryptBody(f, sessionKey);
            onMapRequest(req);
            return;
        }
        // 写应答 / 错误
        if (hdr.equals("01A2") || hdr.equals("0182")) {
            log("← 写应答：" + Proto.decryptBody(f, sessionKey));
            return;
        }
        if (hdr.equals("01C2") || hdr.equals("01E2")) {
            log("← 写失败：" + Proto.decryptBody(f, sessionKey));
            return;
        }
        // 推送：0122/0102/0125/0127 等，解密后是 code+value 对
        String plain = Proto.decryptBody(f, sessionKey);
        LinkedHashMap<String, String> fields = Fields.parseCoded(plain);
        ui.post(() -> listener.onFrame("push", f, plain));
        if (!fields.isEmpty()) {
            log("← 推送：" + fields);
            ui.post(() -> listener.onField(fields));
        } else {
            log("← 推送（无解析字段）：" + plain);
        }
    }

    // ------------------------------------------------------------------ 读字段

    /** 直接按官方代码串发读请求（每 6 个字符一个 code），回复按顺序解析 */
    // ------------------------------------------------------------------ 投屏导航

    /** 投屏是否激活 */
    private boolean navActive = false;

    /** 按官方抓包的真实时间轴重放整个投屏会话（含地图块交替、确认节奏） */
    /** 只发起一次服务发现 */
    private void requestServicesOnce() {
        if (servicesRequested) return;
        servicesRequested = true;
        if (gatt != null) {
            gatt.discoverServices();
            log("开始发现服务…");
        }
    }

    public void toggleNavReplay() {
        if (state != St.READY) { log("还没握手完成，不能发导航指令"); return; }
        if (navActive) {
            navActive = false;
            poll.postDelayed(pollTask, 1000);
            log("■ 已退出投屏导航");
            return;
        }
        navActive = true;
        poll.removeCallbacks(pollTask);
        log("▶ 投屏导航开启：按官方真实时间轴重放 " + NavData.SEQ.length + " 帧（约 90 秒一轮）");
        ui.postDelayed(this::navLoopOnce, 300);
    }

    private void navLoopOnce() {
        if (!navActive || state != St.READY) { navActive = false; return; }
        int acc = 0;
        probe1201 = 0;
        probe1202 = 0;
        for (int i = 0; i < NavData.SEQ.length; i++) {
            acc += NavData.DELAY_MS[i];
            final String hdrIdx = NavData.SEQ[i][0];
            String pl0 = NavData.SEQ[i][1];
            // 黑盒探测：010D 路线点用合成数据替换（观察仪表画什么）
            if (pl0.startsWith("1201")) {
                pl0 = ProbeData.chunk1201(probe1201 % ProbeData.N);
                probe1201++;
            } else if (pl0.startsWith("1202")) {
                pl0 = ProbeData.chunk1202(probe1202 % ProbeData.N);
                probe1202++;
            }
            final String plain = pl0;
            ui.postDelayed(() -> {
                if (!navActive) return;
                try {
                    String body = hdrIdx + Proto.aesEnc(plain, sessionKey);
                    write(body + Proto.checksum(body));
                } catch (Exception e) {
                    log("投屏帧构造失败：" + e);
                }
            }, acc);
        }
        ui.postDelayed(this::navLoopOnce, acc + 1000);
    }

    /** 设备对地图块的确认帧（018D），仅记录 */
    private void onMapRequest(String plain) {
        if (navChunkAcks++ < 5) {
            log("← 设备确认 018D：" + plain.substring(0, Math.min(8, plain.length())));
        }
    }

    private int navChunkAcks = 0;
    private int mtu = 23;
    /** 是否已发起服务发现（防重复） */
    private boolean servicesRequested = false;
    private int connectRetries = 0;
    private boolean retrying = false;
    private String lastMac = "", lastName = "", lastPwd = "", lastAes = "";
    private boolean fullReplayActive = false;
    private int imgSent = 0, imgFail = 0;
    /** 原始写队列（BLE 一次只能挂一个写，必须串行） */
    private final java.util.ArrayDeque<byte[]> rawQueue = new java.util.ArrayDeque<>();
    private boolean rawBusy = false;
    private int probe1201 = 0, probe1202 = 0;

    /** 把原始写任务排队（BLE 一次只能挂一个写） */
    private void enqueueRaw(byte[] value) {
        rawQueue.add(value);
        rawQueueDepth = rawQueue.size();
        pumpRaw();
    }

    private long rawBusyAt = 0L;

    /** 回调超时看门狗：写回调丢了就强制恢复，避免整条队列卡死 */
    private final Runnable rawWatchdog = new Runnable() {
        @Override public void run() {
            if (rawBusy && System.currentTimeMillis() - rawBusyAt > 900) {
                log("⚠ BLE 写回调超时，恢复发送队列（剩余 " + rawQueueDepth + "）");
                rawBusy = false;
            }
            if (rawQueueDepth > 0 || rawBusy) pumpRaw();
        }
    };

    /** 出一个写任务（失败自动重试；绝不丢队列） */
    private void pumpRaw() {
        if (rawBusy) return;
        byte[] v = rawQueue.peek();
        if (v == null) return;
        rawBusy = true;
        rawBusyAt = System.currentTimeMillis();
        ui.removeCallbacks(rawWatchdog);
        ui.postDelayed(rawWatchdog, 1000);
        boolean ok = writeRaw(v, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        if (ok) {
            rawQueue.poll();
            rawQueueDepth = rawQueue.size();
        } else {
            rawBusy = false;
            ui.postDelayed(() -> pumpRaw(), 30);
        }
    }

    /** 发送原始字节到写特征值（图像块用）；返回是否受理成功 */
    private boolean writeRaw(byte[] value, int writeType) {
        if (gatt == null || chWrite == null) return false;
        try {
            boolean ok;
            if (Build.VERSION.SDK_INT >= 33) {
                int ret = gatt.writeCharacteristic(chWrite, value, writeType);
                ok = (ret == 0);   // 0 = BluetoothStatusCodes.SUCCESS
            } else {
                chWrite.setWriteType(writeType);
                chWrite.setValue(value);
                ok = gatt.writeCharacteristic(chWrite);
            }
            if (ok) imgSent++; else imgFail++;
            return ok;
        } catch (Exception e) {
            imgFail++;
            error("写图异常：" + e);
            return false;
        }
    }

    /** 推图：先发 cmd12 进入投屏模式，0.4 秒后立刻开始按官方节奏推图 */
    public void sendImageTest() {
        if (state != St.READY) { log("先连接并完成握手"); return; }
        try {
            byte[] jpeg = ImageSender.jpegUnder(5000);
            final byte[][] frames = ImageSender.buildFrames(jpeg);
            final int rounds = 12;
            imgSent = 0;
            imgFail = 0;

            // 1) 先发 ecu_bt_cmd=12（进入投屏显示模式）
            String body = "012200" + Proto.aesEnc("4400040000000C000000000000000000", sessionKey);
            final String enter = body + Proto.checksum(body);
            log("→ 进入投屏模式：" + enter);
            enqueueRaw(Proto.unhex(enter));

            // 2) 0.4 秒后开始推图（官方在 cmd12 后约 1.5 秒发第一帧）
            log("▶ 推图：" + jpeg.length + "B / " + frames.length + " 块 / 每 2 秒一帧 × " + rounds);
            for (int round = 0; round < rounds; round++) {
                final int base = 400 + round * 2000;
                for (int i = 0; i < frames.length; i++) {
                    final byte[] v = frames[i];
                    ui.postDelayed(() -> enqueueRaw(v), base + i * 60L);
                }
            }
            ui.postDelayed(() -> log("✅ 推图结束：成功 " + imgSent + "，失败 " + imgFail), 400 + rounds * 2000 + 800);
        } catch (Exception e) {
            error("推图失败：" + e);
        }
    }


    private int expIndex = 0;

    /** 黑盒实验：按一次跑一个，共 5 个（A重编码 / B轮换 / C首帧自定义 / D截断 / E重分块） */
    public void startBlackBoxTest() {
        final String[] names = {"A官方内容重编码", "B官方图轮换", "C只换首帧", "D官方图截断", "E官方字节重分块"};
        final String[] files = {"exp_a_reenc_official.txt", "exp_b_rotate.txt",
                "exp_c_first_custom.txt", "exp_d_truncate.txt", "exp_e_rechunk300.txt"};
        if (fullReplayActive) {
            // 正在跑：先停止（不计入实验序号）
            log("■ 停止当前实验");
            startReplayAsset("replay.txt", "停止", null);
            return;
        }
        int i = expIndex % names.length;
        expIndex++;
        log("🧪 黑盒实验 " + (i + 1) + "/5：" + names[i]);
        startReplayAsset(files[i], "黑盒" + names[i], null);
    }

    /** 完整重放官方投屏会话（内置官方数据） */
    public void startFullReplay() { stopMirrorIfAny(); startReplayAsset("replay.txt", "官方投屏", null); }

    /** 实验1：官方序列 + 内置 3180B/7块 官方字节编码图 */
    public void startCustomImageTest() { startReplayAsset("replay_cust7.txt", "自定义图(实验1)", null); }

    /** 实验2：官方序列 + 手机 Skia q70 编码的小图（测试体积/编码因素） */
    public void startSkiaImageTest() { startReplayAsset("replay.txt", "Skia图(实验2)", "test_skia.png"); }

    /** 实验3：官方序列 + 故意改坏的官方图（测试仪表是否容忍坏数据） */
    public void startCorruptImageTest() { startReplayAsset("replay_corrupt.txt", "坏图(实验3)", null); }

    /** 实验6：官方序列 + 自定义图 + 同步更新的 0x0D 图像元数据头（块数/校验/宽高/长度） */
    public void startFixHeaderTest() { startReplayAsset("replay_fixhdr.txt", "修正图像头(实验6)", null); }
    public void startEvaTest() { customMode = false; bgMode = false; stopMirrorIfAny(); startReplayAsset("replay_eva.txt", "EVA 投屏", null); }
    public void startEvaLiveTest() { customMode = false; bgMode = false; stopMirrorIfAny(); startReplayAsset("replay_eva.txt", "EVA 实时投屏", null, true); }
    /** 兼容模式：严格仿官方节奏（图像组时间、头→块间隔、2.1s 一帧），给老固件（NXT 玩家版）用 */
    public void startEvaCompatTest() { customMode = false; bgMode = false; pendingCompat = true; stopMirrorIfAny(); startReplayAsset("replay_eva.txt", "EVA 实时(兼容)", null, true); }

    /** 退出投屏模式：发 440004=0D，仪表回到原厂界面（图片/导航卡片都消失） */
    public void exitProjection() {
        boolean wasCasting = fullReplayActive || mirrorMode || customMode || liveMode || navActive;
        fullReplayActive = false;
        liveMode = false;
        liveCompat = false;
        customMode = false;
        customRepeats = 0;
        bgMode = false;
        compatGen++;
        mirrorLastSent = null;
        if (mirrorMode) {
            mirrorMode = false;
            try { CaptureService.stop(ctx); } catch (Exception ignored) {}
            try { log("📱 已停止手机投屏"); } catch (Exception ignored) {}
        }
        navActive = false;
        if (state != St.READY || sessionKey == null || sessionKey.isEmpty()) {
            log("当前未连接/未握手，无法发送退出投屏指令");
            return;
        }
        try {
            poll.removeCallbacks(pollTask);
            if (newGen) {
                enqueueRaw(Proto.unhex(ngFrame("02", "4400040000000D1000120000000E")));
                poll.postDelayed(pollTask, 1500);
                log("⏏ 已退出投屏（5AA5），仪表回到原厂界面" + (wasCasting ? "" : "（当前本来没在投屏）"));
                return;
            }
            String body = "012200" + Proto.aesEnc("4400040000000D000000000000000000", sessionKey);
            final String exit = body + Proto.checksum(body);
            enqueueRaw(Proto.unhex(exit));
            poll.postDelayed(pollTask, 1500);
            log("⏏ 已退出投屏，仪表回到原厂界面" + (wasCasting ? "" : "（当前本来没在投屏）"));
        } catch (Exception e) {
            log("退出投屏失败：" + e);
        }
    }

    /** 实时数据投屏（自定义背景）：背景图 345×255 + 实时数据叠加，走兼容节奏持续刷新 */
    public void startBgLive(android.graphics.Bitmap bg) {
        if (state != St.READY) { log("先连接并完成握手"); return; }
        if (bg == null) { log("背景图片无效"); return; }
        try { CaptureService.stop(ctx); } catch (Exception ignored) {}
        if (fullReplayActive) {
            fullReplayActive = false; liveMode = false; liveCompat = false; mirrorMode = false;
            customMode = false; customRepeats = 0; bgMode = false;
            poll.postDelayed(pollTask, 800);
        }
        bgBmp = bg;
        bgMode = true;
        pendingCompat = true;
        log("🎨 实时数据投屏（自定义背景）启动…");
        startReplayAsset("replay_eva.txt", "实时数据(自定义背景)", null, true);
    }

    /** 自定义图片投屏：把选好的 JPEG 按兼容节奏推给仪表（推 3 次确保显示，之后保持静默） */
    public void startCustomImageJpeg(byte[] jpg) {
        if (state != St.READY) { log("先连接并完成握手，再投自定义图片"); return; }
        if (jpg == null || jpg.length == 0) { log("图片无效"); return; }
        try { CaptureService.stop(ctx); } catch (Exception ignored) {}
        if (fullReplayActive) {
            fullReplayActive = false; liveMode = false; liveCompat = false; mirrorMode = false;
            poll.postDelayed(pollTask, 800);
        }
        customJpeg = jpg;
        customMode = true;
        bgMode = false;
        customRepeats = 3;
        pendingCompat = true;
        log("🖼 自定义图片：" + jpg.length + "B / " + ((jpg.length + 500) / 501) + " 块，准备投屏…");
        startReplayAsset("replay_eva.txt", "自定义图片", null, true);
    }

    /** 停掉手机投屏（供切换到 EVA 投屏时调用） */
    private void stopMirrorIfAny() {
        if (mirrorMode || CaptureService.running) {
            mirrorMode = false;
            try { CaptureService.stop(ctx); } catch (Exception ignored) {}
            log("📱 已停止手机投屏（切换到 EVA 投屏）");
        }
    }

    /** 开始手机投屏会话：先强制停掉旧的 replay，再跑 replay 建立投屏状态（跳过自带图），画面由 CaptureService 推送 */
    public void startMirrorSession() {
        if (fullReplayActive) {
            fullReplayActive = false;
            liveMode = false;
            poll.postDelayed(pollTask, 800);
        }
        mirrorMode = true;
        bgMode = false;
        pendingCompat = true;
        startReplayAsset("replay_eva.txt", "手机投屏", null, true);
    }

    /** 手机画面帧（由 CaptureService 调用，线程安全地塞进写队列） */
    public void sendMirrorFrame(byte[] jpg) {
        if (!mirrorMode || liveCompat) return;   // 兼容节奏下由 replay 定时器统一发
        if (state != St.READY || sessionKey == null || sessionKey.isEmpty() || jpg == null) return;
        if (rawQueueDepth > 6) return;   // 队列只留 ~1 帧，避免越积越卡
        try {
            String[] hp = ImageSender.headerPlains(jpg);
            for (int hi = 0; hi < 2; hi++) {
                String body = "010D00" + Proto.aesEnc(hp[hi], sessionKey);
                enqueueRaw(Proto.unhex(body + Proto.checksum(body)));
            }
            byte[][] cf = ImageSender.buildFrames(jpg);
            for (byte[] c : cf) enqueueRaw(c);
        } catch (Exception e) {
            log("手机画面发送失败：" + e);
        }
    }

    public boolean isReady() { return state == St.READY; }

    private void startReplayAsset(final String assetName, final String modeName, final String skiaPngAsset) {
        startReplayAsset(assetName, modeName, skiaPngAsset, false);
    }

    /** BLE 21 新世代：5AA5 帧投屏会话（进入投屏 → 导航清零 → 图像节拍器） */
    private void startNewGenSession(final String modeName, final int myGen) {
        fullReplayActive = true;
        liveMode = true;
        liveCompat = true;
        lastLiveImgAt = 0L;
        mirrorLastSent = null;
        log("▶ " + modeName + "（BLE 21 新世代协议 / 5AA5 帧）");
        try {
            enqueueRaw(Proto.unhex(ngFrame("02", "4400040000000C")));   // 进入投屏 0C
        } catch (Exception e) { log("进入投屏失败：" + e); }
        scheduleNavClear(myGen);
        ui.postDelayed(() -> compatTickOnce(myGen), 1000);
    }

    private void startReplayAsset(final String assetName, final String modeName, final String skiaPngAsset, final boolean liveEva) {
        if (state != St.READY) { log("先连接并完成握手"); return; }
        final boolean compat = pendingCompat;
        pendingCompat = false;
        final int myGen = ++compatGen;   // 旧节拍器作废
        if (fullReplayActive) {
            fullReplayActive = false; liveMode = false; liveCompat = false; customMode = false; customRepeats = 0; bgMode = false;
            if (mirrorMode) { mirrorMode = false; try { CaptureService.stop(ctx); } catch (Exception ignored) {} log("📱 已停止手机投屏"); }
            log("■ 已停止重放"); poll.postDelayed(pollTask, 1000); return;
        }
        if (newGen) { startNewGenSession(modeName, myGen); return; }
        try {
            // 只用内置的官方投屏数据（避免手机上的旧实验文件导致仪表异常）
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(ctx.getAssets().open(assetName), "UTF-8"));
            java.util.List<int[]> delays = new java.util.ArrayList<int[]>();
            java.util.List<String> payloads = new java.util.ArrayList<String>();
            java.util.List<Integer> kinds = new java.util.ArrayList<Integer>();
            // 可选择用运行时编码图替换官方图像帧
            String[] evaChunks = null;
            final java.util.ArrayList<Integer> liveGroupTimes = new java.util.ArrayList<Integer>();
            if (skiaPngAsset != null) {
                try {
                    java.io.InputStream is = ctx.getAssets().open(skiaPngAsset);
                    android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(is);
                    is.close();
                    byte[] jb = ImageSender.encodeBitmapQ(bmp, 70);
                    if (jb != null) {
                        byte[][] cf = ImageSender.buildFrames(jb);
                        evaChunks = new String[cf.length];
                        for (int k = 0; k < cf.length; k++) evaChunks[k] = Proto.hex(cf[k]);
                        log("（Skia q70 编码图：" + jb.length + "B / " + cf.length + " 块）");
                    }
                } catch (Exception e) {
                    log("编码测试图失败：" + e);
                }
            }
            boolean inImageGroup = false;
            int navSkip = 0;
            String line;
            int total = 0;
            while ((line = br.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                String[] p = line.split("\\|");
                if (p.length < 3) continue;
                int d = Integer.parseInt(p[0].trim());
                total += d;
                if (navSkip > 0) { navSkip--; continue; }   // 旧导航续帧，跳过（统一由 navClear 清零）
                if (p[1].equals("F") && p.length >= 4 && p[2].startsWith("012203") && p[3].startsWith("100026")) {
                    navSkip = 3; continue;                  // 旧导航组首帧，跳过
                }
                if (p[1].equals("I") && evaChunks != null) {
                    // 用 EVA 图替换官方图像帧（每组只发一次）
                    if (!inImageGroup) {
                        inImageGroup = true;
                        for (int k = 0; k < evaChunks.length; k++) {
                            payloads.add(evaChunks[k]);
                            kinds.add(1);
                            delays.add(new int[]{total + (k == 0 ? 0 : 20 * k)});
                        }
                    }
                    continue;
                }
                if (p[1].equals("F")) {
                    inImageGroup = false;
                    if (p.length < 4) continue;
                    String hdr = p[2];
                    if (hdr.startsWith("0134") || hdr.startsWith("0114")) continue;  // 跳过握手
                    if (liveEva && hdr.startsWith("010D")) continue;  // 实时模式：头由当前数据重建
                    String plain = p[3];
                    String body = hdr + Proto.aesEnc(plain, sessionKey);
                    payloads.add(body + Proto.checksum(body));
                    kinds.add(0);
                    delays.add(new int[]{total});
                } else if (p[1].equals("I")) {
                    if (p.length < 3) continue;
                    if (liveEva) {
                        if (!inImageGroup) {
                            inImageGroup = true;
                            liveGroupTimes.add(total + 10);   // 播放到这里时再渲染当前数据
                        }
                        continue;
                    }
                    payloads.add(p[2]);
                    kinds.add(1);
                    delays.add(new int[]{total});
                }
            }
            br.close();
            final int n = payloads.size();
            log("▶ " + modeName + " 重放：" + n + " 个包，总时长 " + total + "ms");
            fullReplayActive = true;
            poll.removeCallbacks(pollTask);
            for (int i = 0; i < n; i++) {
                final String hex = payloads.get(i);
                final int at = delays.get(i)[0];
                ui.postDelayed(() -> {
                    if (!fullReplayActive) return;
                    enqueueRaw(Proto.unhex(hex));
                }, at);
            }
            scheduleNavClear(myGen);
            if (liveEva) {
                liveMode = true;
                liveCompat = compat;
                lastLiveImgAt = 0L;
                if (compat) {
                    // 兼容模式：自适应节拍器（0.9~1.2s/组，按帧大小/队列压力调整），跑满整个会话
                    mirrorLastSent = null;
                    ui.postDelayed(() -> compatTickOnce(myGen), 1300);
                    int nRead = 0;
                    for (int t = 400; t < total - 800; t += 500) {
                        ui.postDelayed(() -> {
                            if (fullReplayActive && !mirrorMode && !customMode && !bgMode) requestReadCodesQueued("10000210000610000331001C31001A");
                        }, t);
                        nRead++;
                    }
                    log("🖼 兼容节奏：自适应 0.9~1.2s/组（镜像优先，否则 EVA 实时）+ 读数据 " + nRead + " 次(0.5s)");
                } else {
                // 读数据：每 0.4s 一次；出图：数据一到立刻发（事件驱动），另有 1.1s 兜底
                int nRead = 0;
                for (int t = 400; t < total - 800; t += 400) {
                    ui.postDelayed(() -> {
                        if (fullReplayActive && !mirrorMode) requestReadCodesQueued("10000210000610000331001C31001A");
                    }, t);
                    nRead++;
                }
                for (int t = 1200; t < total - 800; t += 1100) {
                    ui.postDelayed(() -> {
                        if (!fullReplayActive || mirrorMode || liveCompat) return;
                        if (System.currentTimeMillis() - lastLiveImgAt > 1000) {
                            lastLiveImgAt = System.currentTimeMillis();
                            sendLiveEvaGroup();
                        }
                    }, t);
                }
                log("🖼 EVA 实时模式：读数据 " + nRead + " 次(0.4s)，出图=数据到达即画（≥300ms 节流）+1.1s 兜底");
                }
            }
            ui.postDelayed(() -> {
                if (!fullReplayActive) return;
                log("✅ 完整重放结束（共 " + n + " 包）");
                fullReplayActive = false;
                liveMode = false;
                liveCompat = false;
                mirrorMode = false;
                customMode = false;
                customRepeats = 0;
                poll.postDelayed(pollTask, 1000);
            }, total + 1000);
        } catch (Exception e) {
            fullReplayActive = false;
            error("完整重放失败：" + e);
        }
    }

    /** 按当前实时数据渲染一张 EVA 图并按协议推送（头 + 块） */
    private void sendLiveEvaGroup() {
        if (state != St.READY || sessionKey == null || sessionKey.isEmpty()) return;
        try {
            byte[] jpg = ImageSender.liveJpeg(liveSpeed, liveSoc, liveVoltage, liveMileage, liveCurrent, 2000);
            String[] hp = ImageSender.headerPlains(jpg);
            for (int hi = 0; hi < 2; hi++) {
                String body = "010D00" + Proto.aesEnc(hp[hi], sessionKey);
                enqueueRaw(Proto.unhex(body + Proto.checksum(body)));
            }
            byte[][] cf = ImageSender.buildFrames(jpg);
            for (byte[] c : cf) enqueueRaw(c);
            log("🖼 EVA 实时图：" + jpg.length + "B / " + cf.length + " 块（" + liveSpeed + " km/h, " + liveSoc + "% , "
                    + String.format(java.util.Locale.US, "%.1f", liveVoltage) + "V, ODO " + liveMileage + ", " + liveCurrent + "A）");
        } catch (Exception e) {
            log("实时图生成失败：" + e);
        }
    }

    public boolean isCustomMode() { return customMode; }

    /** 给 AI 助手用的当前车况摘要 */
    public static String liveSummary() {
        if (liveSpeed <= 0 && liveSoc < 0 && liveMileage < 0) return "（还没读到车辆数据）";
        return "车速 " + liveSpeed + " km/h，电量 " + liveSoc + "%，电压约 "
                + (liveVoltage > 0 ? String.format(java.util.Locale.US, "%.1f", liveVoltage) + "V" : "--")
                + "，里程 " + (liveMileage >= 0 ? liveMileage : "--") + " km，电流 " + liveCurrent + "A";
    }

    /** 每 5 秒清一次导航栏：距离/时间归零、路名统一 EVA-01（去掉旧路线/旧地名），到达时间=当前时间 */
    private void scheduleNavClear(final int gen) {
        Runnable r = new Runnable() {
            @Override public void run() {
                if (gen != compatGen || !fullReplayActive || state != St.READY) return;
                try {
                    if (newGen) {
                        enqueueRaw(Proto.unhex(ngFrame("02", buildNavClearPayloadHex())));
                    } else {
                        for (String f : buildNavClearFrames()) enqueueRaw(Proto.unhex(f));
                    }
                } catch (Exception e) {
                    log("导航清零失败：" + e);
                }
                ui.postDelayed(this, 5000);
            }
        };
        ui.postDelayed(r, 900);
    }

    /** 导航清零 TLV payload（64 字节 hex；老协议拆 4 帧、新世代直接进 5AA5 写帧） */
    private String buildNavClearPayloadHex() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        int hh = c.get(java.util.Calendar.HOUR_OF_DAY);
        int mm = c.get(java.util.Calendar.MINUTE);
        byte[] d = new byte[64];
        int p = 0;
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x26; d[p++] = 0x00; d[p++] = 0x01;                 // 转向 = 直行
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x29; d[p++] = 0x00; d[p++] = 0x00;                 // 距离 0
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x25; d[p++] = 0x00;                              // 比率 0
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x27; d[p++] = 0x00; d[p++] = 0x00;                 // 剩余 0
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x28; d[p++] = (byte) hh; d[p++] = (byte) mm;      // 到达=现在
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x2a;                                              // 路名留空
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format(Locale.US, "%02X", b & 0xFF));
        return sb.toString();
    }

    /** 构造导航清零组（012203+010202+010201+010200，共 64 字节）
     *  测试版：转向 0xFFFF（试“无箭头”）、路名留空、到达时间=当前时刻（十进制字节）、距离/时间=0 */
    private String[] buildNavClearFrames() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        int hh = c.get(java.util.Calendar.HOUR_OF_DAY);
        int mm = c.get(java.util.Calendar.MINUTE);
        byte[] d = new byte[64];
        int p = 0;
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x26; d[p++] = 0x00; d[p++] = 0x01;                 // 转向类型 = 0001（试：直行箭头）
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x29; d[p++] = 0x00; d[p++] = 0x00;                 // 下一动作距离 0
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x25; d[p++] = 0x00;                              // 比率 0
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x27; d[p++] = 0x00; d[p++] = 0x00;                 // 剩余里程 0
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x28; d[p++] = (byte) hh; d[p++] = (byte) mm;      // 到达=当前 时:分（十进制字节）
        d[p++] = 0x10; d[p++] = 0x00; d[p++] = 0x2a;                                              // 路名留空
        String[] hdrs = {"012203", "010202", "010201", "010200"};
        String[] out = new String[4];
        for (int i = 0; i < 4; i++) {
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < 16; k++) sb.append(String.format("%02X", d[i * 16 + k]));
            String body = hdrs[i] + Proto.aesEnc(sb.toString(), sessionKey);
            out[i] = body + Proto.checksum(body);
        }
        return out;
    }

    /** 兼容模式发图：仿官方节奏 = 头1 →(150ms) 头2 →(85ms) 块0 →(16ms) 块1 … */
    private int compatLastChunks = 0;

    /** 兼容节奏节拍器：发一帧 → 按帧块数/队列情况决定下一帧间隔；myGen 变了就自动退出 */
    private void compatTickOnce(int myGen) {
        if (myGen != compatGen) return;                 // 已被新的会话取代
        if (!fullReplayActive || state != St.READY) return;
        long next;
        if (bgMode) {
            compatLastChunks = sendLiveBgGroupCompat();
            next = compatLastChunks > 8 ? 650 : (compatLastChunks > 6 ? 550 : 450);
        } else if (customMode) {
            if (customRepeats > 0) {
                compatLastChunks = sendCompatJpeg(customJpeg);
                customRepeats--;
                next = 2200;
                if (customRepeats == 0) log("✅ 自定义图片已推送完成（保持显示）");
            } else {
                next = 5000;   // 静默保持
            }
        } else if (mirrorMode) {
            byte[] f = mirrorLatest;
            if (f != null && System.currentTimeMillis() - mirrorLatestAt < 2500) {
                if (f == mirrorLastSent) {
                    next = 280;                          // 手机画面没变，不重复发（省 BLE）
                } else {
                    mirrorLastSent = f;
                    compatLastChunks = sendCompatJpeg(f);
                    next = compatLastChunks > 8 ? 650 : (compatLastChunks > 6 ? 550 : 450);
                }
            } else {
                // 手机没有新画面（锁屏/息屏/切后台）→ 回退显示 EVA 实时画面，至少不会定住不动
                compatLastChunks = sendLiveEvaGroupCompat();
                next = compatLastChunks > 8 ? 650 : (compatLastChunks > 6 ? 550 : 450);
            }
        } else {
            compatLastChunks = sendLiveEvaGroupCompat();
            next = compatLastChunks > 8 ? 650 : (compatLastChunks > 6 ? 550 : 450);
        }
        if (newGen) next = 2000;
        if (rawQueueDepth > 8) next += 250;
        ui.postDelayed(() -> compatTickOnce(myGen), next);
    }

    /** BLE 21 新世代图像：5AA5 type 0x0D（1201 头1 / 1202 头2 / 1203 块，块 ≤494B，payload 不 +51） */
    private int sendNewGenJpeg(byte[] jpg) {
        if (jpg == null || state != St.READY) return 0;
        try {
            final int CH = 494;
            int cnt = (jpg.length + CH - 1) / CH;
            int sum16 = 0;
            for (byte b : jpg) sum16 = (sum16 + (b & 0xFF)) & 0xFFFF;
            String h1 = "12010101" + String.format(Locale.US, "%04X", cnt) + "0000" + String.format(Locale.US, "%04X", sum16);
            String h2 = "12020101" + "0159" + "00FF" + String.format(Locale.US, "%08X", jpg.length) + "00010000";
            enqueueRaw(Proto.unhex(ngFrameRaw("0D", h1)));
            ui.postDelayed(() -> enqueueRaw(Proto.unhex(ngFrameRaw("0D", h2))), 160);
            for (int k = 0; k < cnt; k++) {
                int off = k * CH;
                int len = Math.min(CH, jpg.length - off);
                StringBuilder sb = new StringBuilder();
                sb.append(String.format(Locale.US, "1203%08X%04X", k, len));
                for (int i = 0; i < len; i++) sb.append(String.format(Locale.US, "%02X", jpg[off + i] & 0xFF));
                final byte[] fr = Proto.unhex(ngFrameRaw("0D", sb.toString()));
                ui.postDelayed(() -> enqueueRaw(fr), 260 + 18L * k);
            }
            log("🖼 新世代图：" + jpg.length + "B / " + cnt + " 块" + (mirrorMode ? "（手机画面）" : customMode ? "（自定义图片）" : "（EVA " + liveSpeed + " km/h）"));
            return cnt;
        } catch (Exception e) {
            log("新世代图发送失败：" + e);
            return 0;
        }
    }

    private int sendCompatJpeg(byte[] jpg) {
        if (newGen) return sendNewGenJpeg(jpg);
        if (jpg == null || state != St.READY || sessionKey == null || sessionKey.isEmpty()) return 0;
        try {
            String[] hp = ImageSender.headerPlains(jpg);
            for (int hi = 0; hi < 2; hi++) {
                String body = "010D00" + Proto.aesEnc(hp[hi], sessionKey);
                final String frame = body + Proto.checksum(body);
                ui.postDelayed(() -> enqueueRaw(Proto.unhex(frame)), hi == 0 ? 0 : 150);
            }
            byte[][] cf = ImageSender.buildFrames(jpg);
            for (int k = 0; k < cf.length; k++) {
                final byte[] c = cf[k];
                ui.postDelayed(() -> enqueueRaw(c), 240 + 16L * k);
            }
            log("🖼 兼容图：" + jpg.length + "B / " + cf.length + " 块" + (mirrorMode ? "（手机画面）" : "（EVA " + liveSpeed + " km/h, " + liveSoc + "%）"));
            return cf.length;
        } catch (Exception e) {
            log("兼容图发送失败：" + e);
            return 0;
        }
    }

    private int sendLiveBgGroupCompat() {
        if (state != St.READY || sessionKey == null || sessionKey.isEmpty()) return 0;
        try {
            byte[] jpg = ImageSender.liveBgJpeg(bgBmp, liveSpeed, liveSoc, liveVoltage, liveMileage, liveCurrent, 3600);
            return sendCompatJpeg(jpg);
        } catch (Exception e) {
            log("自定义背景实时图生成失败：" + e);
            return 0;
        }
    }

    private int sendLiveEvaGroupCompat() {
        if (state != St.READY || sessionKey == null || sessionKey.isEmpty()) return 0;
        try {
            byte[] jpg = ImageSender.liveJpeg(liveSpeed, liveSoc, liveVoltage, liveMileage, liveCurrent, 2600);
            return sendCompatJpeg(jpg);
        } catch (Exception e) {
            log("兼容实时图生成失败：" + e);
            return 0;
        }
    }

    /** 发送指定图片文件（用手机编码器重编码后按协议推流） */
    public void sendImageFile() {
        if (state != St.READY) { log("先连接并完成握手"); return; }
        try {
            java.io.File f = new java.io.File(ctx.getExternalFilesDir(null), "eva.png");
            if (!f.exists()) { log("找不到 eva.png"); return; }
            byte[] jpeg = ImageSender.encodeFromFile(f.getAbsolutePath(), 3200);
            if (jpeg == null) { log("图片解码失败"); return; }
            final byte[][] frames = ImageSender.buildFrames(jpeg);
            int total = 0;
            for (byte[] b : frames) total += b.length;
            log("▶ 发图文件：JPEG " + jpeg.length + "B / " + frames.length + " 块 / 总 " + total + "B（MTU=" + mtu + "）");

            // 先进入投屏模式
            String body = "012200" + Proto.aesEnc("4400040000000C000000000000000000", sessionKey);
            final String enter = body + Proto.checksum(body);
            enqueueRaw(Proto.unhex(enter));

            final int rounds = 12;
            for (int r = 0; r < rounds; r++) {
                final int base = 400 + r * 2000;
                for (int i = 0; i < frames.length; i++) {
                    final byte[] v = frames[i];
                    ui.postDelayed(() -> enqueueRaw(v), base + i * 60L);
                }
            }
            ui.postDelayed(() -> log("✅ 发图结束"), 400 + rounds * 2000 + 800);
        } catch (Exception e) {
            error("发图失败：" + e);
        }
    }

    // ------------------------------------------------------------------ BMS 探测 / 保护板扫描

    private final java.util.ArrayList<String> probeQueue = new java.util.ArrayList<String>();
    private int probeIdx = 0;
    private boolean probeActive = false;
    private String probeCurrent = null;
    private final Runnable probeTimeout = new Runnable() {
        @Override public void run() {
            if (!probeActive) return;
            log("  （" + probeCurrent + " 无应答）");
            ui.removeCallbacks(probeTimeout);
            ui.postDelayed(() -> nextProbe(), 80);
        }
    };

    /** 扫描附近所有 BLE 设备（12 秒），按 rssi 排序回调；同时日志输出 */
    public void scanAllBle(final ScanListListener l) {
        if (adapter == null || !adapter.isEnabled()) { log("蓝牙没开"); if (l != null) l.onScanDone(new ArrayList<String[]>()); return; }
        final BluetoothLeScanner sc = adapter.getBluetoothLeScanner();
        if (sc == null) { log("拿不到 BLE 扫描器"); if (l != null) l.onScanDone(new ArrayList<String[]>()); return; }
        final LinkedHashMap<String, String[]> map = new LinkedHashMap<String, String[]>();
        final ScanCallback cb = new ScanCallback() {
            @Override public void onScanResult(int callbackType, ScanResult result) {
                BluetoothDevice d = result.getDevice();
                if (d == null) return;
                String addr = d.getAddress();
                String nm = d.getName();
                if (nm == null) nm = "";
                String[] old = map.get(addr);
                if (old == null || result.getRssi() > Integer.parseInt(old[2])) {
                    map.put(addr, new String[]{nm, addr, String.valueOf(result.getRssi())});
                }
            }
            @Override public void onScanFailed(int code) { log("扫描失败 code=" + code); }
        };
        try {
            sc.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb);
            log("🔎 正在扫描附近 BLE 设备（12 秒）…");
            ui.postDelayed(() -> {
                try { sc.stopScan(cb); } catch (Exception ignored) {}
                ArrayList<String[]> list = new ArrayList<String[]>(map.values());
                try {
                    java.util.Collections.sort(list, (a, b) -> Integer.parseInt(b[2]) - Integer.parseInt(a[2]));
                } catch (Exception ignored) {}
                log("🔎 扫描结束，共发现 " + list.size() + " 个 BLE 设备");
                for (String[] e : list) log("   " + (e[0].isEmpty() ? "(无名)" : e[0]) + "  " + e[1] + "  rssi=" + e[2]);
                if (l != null) l.onScanDone(list);
            }, 12000);
        } catch (Exception e) {
            log("扫描异常：" + e);
            if (l != null) l.onScanDone(new ArrayList<String[]>());
        }
    }

    /** 连接指定 BLE 设备，读取 GATT 服务/特征并回调文本报告（最多 10 秒） */
    public void inspectDevice(final String addr, final InspectListener l) {
        final java.util.concurrent.atomic.AtomicBoolean reported = new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.function.Consumer<String> rep = new java.util.function.Consumer<String>() {
            @Override public void accept(String s) {
                if (reported.getAndSet(true)) return;
                if (l != null) l.onReport(s);
                for (String line : s.split("\n")) log("🔍 " + line);
            }
        };
        try {
            BluetoothDevice d = adapter.getRemoteDevice(addr);
            BluetoothGattCallback cb = new BluetoothGattCallback() {
                @Override public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        try { gatt.discoverServices(); } catch (Exception e) { rep.accept("discoverServices 异常: " + e); }
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        rep.accept("设备 " + addr + " 连接失败/断开 (status=" + status + ")\n可能是：设备只广播不连接、距离远、或需要配对");
                        try { gatt.close(); } catch (Exception ignored) {}
                    }
                }
                @Override public void onServicesDiscovered(BluetoothGatt gatt, int status) {
                    StringBuilder sb = new StringBuilder();
                    sb.append("设备 ").append(addr).append("\n");
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        sb.append("  服务发现失败 status=").append(status);
                    } else {
                        List<BluetoothGattService> svcs = gatt.getServices();
                        sb.append("  服务数: ").append(svcs.size()).append("\n");
                        for (BluetoothGattService svc : svcs) {
                            sb.append("■ ").append(svc.getUuid()).append("\n");
                            for (BluetoothGattCharacteristic ch : svc.getCharacteristics()) {
                                sb.append("   • ").append(ch.getUuid()).append("  props=0x")
                                        .append(Integer.toHexString(ch.getProperties())).append("\n");
                            }
                        }
                    }
                    rep.accept(sb.toString());
                    try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {}
                }
            };
            BluetoothGatt g = d.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
            if (g == null) rep.accept("无法创建连接：" + addr);
            ui.postDelayed(() -> rep.accept("设备 " + addr + " 连接/读服务超时（10 秒）\n可能是设备不可连接或距离远"), 10000);
        } catch (Exception e) {
            rep.accept("异常：" + e);
        }
    }

    // ------------------------------------------------------------------ 蓝宝计量模块（FFE0 串口）

    private BluetoothGatt meterGatt;

    /** 连接蓝宝计量模块，订阅 FFE1 通知，把收到的原始数据打到日志 */
    public void listenMeter(final String addr) {
        try {
            stopMeter();
            BluetoothDevice d = adapter.getRemoteDevice(addr);
            meterGatt = d.connectGatt(ctx, false, new BluetoothGattCallback() {
                @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        log("🔌 计量器已连接，发现服务…");
                        try { g.discoverServices(); } catch (Exception e) { log("计量器 discoverServices 异常：" + e); }
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        log("🔌 计量器断开 (status=" + status + ")");
                        try { g.close(); } catch (Exception ignored) {}
                    }
                }
                @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
                    if (status != BluetoothGatt.GATT_SUCCESS) { log("计量器服务发现失败 status=" + status); return; }
                    BluetoothGattService svc = g.getService(UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"));
                    if (svc == null) { log("⚠ 该设备没有 FFE0 服务（可能不是计量器）"); return; }
                    BluetoothGattCharacteristic notify = svc.getCharacteristic(UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb"));
                    BluetoothGattCharacteristic write = svc.getCharacteristic(UUID.fromString("0000ffe2-0000-1000-8000-00805f9b34fb"));
                    if (notify == null) { log("⚠ 没有 FFE1 通知特征"); return; }
                    g.setCharacteristicNotification(notify, true);
                    BluetoothGattDescriptor dsc = notify.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"));
                    if (dsc != null) {
                        if (Build.VERSION.SDK_INT >= 33) {
                            g.writeDescriptor(dsc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                        } else {
                            dsc.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            g.writeDescriptor(dsc);
                        }
                    }
                    log("✅ 已订阅 FFE1，开始监听计量器数据（FFE2 " + (write != null ? "可写" : "缺失") + "）…");
                }
                @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
                    log("计量器 CCCD 写入 status=" + status);
                }
                @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
                    byte[] v = ch.getValue();
                    if (v != null) log("📡 计量器 ← " + Proto.hex(v));
                }
                @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value) {
                    if (value != null) log("📡 计量器 ← " + Proto.hex(value));
                }
            }, BluetoothDevice.TRANSPORT_LE);
            if (meterGatt == null) { log("计量器连接失败"); return; }
            log("🔌 正在连接计量器 " + addr + " …");
        } catch (Exception e) {
            log("计量器连接异常：" + e);
        }
    }

    public void stopMeter() {
        if (meterGatt != null) {
            try { meterGatt.disconnect(); meterGatt.close(); } catch (Exception ignored) {}
            meterGatt = null;
            log("🔌 已停止计量器监听");
        }
    }

    /** 向计量器 FFE2 写原始字节（等协议确认后使用） */
    public void writeMeter(String hex) {
        try {
            if (meterGatt == null) { log("计量器未连接"); return; }
            BluetoothGattService svc = meterGatt.getService(UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"));
            if (svc == null) { log("没有 FFE0"); return; }
            BluetoothGattCharacteristic ch = svc.getCharacteristic(UUID.fromString("0000ffe2-0000-1000-8000-00805f9b34fb"));
            if (ch == null) { log("没有 FFE2"); return; }
            byte[] data = Proto.unhex(hex);
            if (Build.VERSION.SDK_INT >= 33) {
                meterGatt.writeCharacteristic(ch, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            } else {
                ch.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                ch.setValue(data);
                meterGatt.writeCharacteristic(ch);
            }
            log("→ 计量器写：" + hex);
        } catch (Exception e) {
            log("计量器写异常：" + e);
        }
    }

    /** 探测车机 BLE 里的 BMS 寄存器（310010~31002F + 330000~330007），逐个读并把原始解密数据打到日志 */
    public void startBmsProbe() {
        if (state != St.READY) { log("先连接并完成握手再探测"); return; }
        probeQueue.clear();
        for (int c = 0x310010; c <= 0x31002F; c++) probeQueue.add(String.format(Locale.US, "%06X", c));
        for (int c = 0x330000; c <= 0x330007; c++) probeQueue.add(String.format(Locale.US, "%06X", c));
        probeIdx = 0;
        probeActive = true;
        ui.removeCallbacks(probeTimeout);
        log("🔎 BMS 探测开始：共 " + probeQueue.size() + " 个寄存器（逐个读，约 1~2 分钟）");
        nextProbe();
    }

    private void nextProbe() {
        if (!probeActive) return;
        if (probeIdx >= probeQueue.size()) {
            probeActive = false;
            probeCurrent = null;
            ui.removeCallbacks(probeTimeout);
            log("✅ BMS 探测结束（共 " + probeQueue.size() + " 个寄存器），请把日志发我");
            return;
        }
        probeCurrent = probeQueue.get(probeIdx);
        probeIdx++;
        log("🔎 探测 " + probeCurrent + " (" + probeIdx + "/" + probeQueue.size() + ")");
        requestReadCodes(probeCurrent);
        ui.removeCallbacks(probeTimeout);
        ui.postDelayed(probeTimeout, 1200);
    }

    public void stopBmsProbe() {
        probeActive = false;
        probeCurrent = null;
        ui.removeCallbacks(probeTimeout);
        log("■ 已停止 BMS 探测");
    }

    /** 扫描附近可能是电池保护板（BMS）的 BLE 设备（按名称关键字匹配） */
    public void scanBmsDevices() {
        if (adapter == null || !adapter.isEnabled()) { log("蓝牙没开"); return; }
        final BluetoothLeScanner sc = adapter.getBluetoothLeScanner();
        if (sc == null) { log("拿不到 BLE 扫描器"); return; }
        final java.util.LinkedHashMap<String, String> found = new java.util.LinkedHashMap<String, String>();
        final ScanCallback cb = new ScanCallback() {
            @Override public void onScanResult(int callbackType, ScanResult result) {
                BluetoothDevice d = result.getDevice();
                if (d == null) return;
                String nm = d.getName();
                if (nm == null) nm = "";
                String up = nm.toUpperCase(Locale.US);
                boolean hit = up.contains("BMS") || up.contains("ANT") || up.contains("JBD") || up.contains("JK")
                        || up.contains("SMART") || up.contains("BAT") || up.contains("锂") || up.contains("保护")
                        || up.contains("NIU") || up.contains("RIDEMAP");
                String addr = d.getAddress();
                if (hit && !found.containsKey(addr)) {
                    found.put(addr, nm);
                    log("🔎 发现 BLE 设备：" + nm + " [" + addr + "] rssi=" + result.getRssi());
                }
            }
            @Override public void onScanFailed(int code) { log("扫描失败 code=" + code); }
        };
        try {
            sc.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb);
            log("🔎 正在扫描附近 BLE 设备（12 秒）…");
            ui.postDelayed(() -> {
                try { sc.stopScan(cb); } catch (Exception ignored) {}
                log("🔎 扫描结束，共发现 " + found.size() + " 个匹配设备");
                for (java.util.Map.Entry<String, String> e : found.entrySet()) {
                    log("   " + e.getValue() + "  " + e.getKey());
                }
            }, 12000);
        } catch (Exception e) {
            log("扫描异常：" + e);
        }
    }

    public void requestReadCodes(String codesHex) {
        if (state != St.READY) { log("还没握手完成，不能读"); return; }
        if (pendingCodes != null) return;
        pendingCodes = codesHex;
        readBuf.setLength(0);
        try {
            String data = codesHex.toLowerCase(Locale.US);
            int blocks = Math.max(1, (data.length() + 31) / 32);
            for (int i = 0; i < blocks; i++) {
                int from = i * 32;
                int to = Math.min(data.length(), from + 32);
                StringBuilder chunk = new StringBuilder(data.substring(from, to));
                while (chunk.length() < 32) chunk.append('0');
                String header = i == 0 ? "0121" : "0101";
                final String frame = Proto.buildFrame(header, blocks - i - 1, chunk.toString(), sessionKey);
                log("→ 读：" + frame);
                ui.postDelayed(() -> write(frame), i * 120L);
            }
        } catch (Exception e) {
            pendingCodes = null;
            error("构读请求失败：" + e);
        }
    }

    private long lastQueuedReadAt = 0L;

    /** 同 requestReadCodes，但走 rawQueue（和图像块共用队列，避免 GATT 写冲突） */
    public void requestReadCodesQueued(String codesHex) {
        if (state != St.READY) return;
        long now = System.currentTimeMillis();
        if (pendingCodes != null && now - lastQueuedReadAt < 450) return;
        pendingCodes = codesHex;
        lastQueuedReadAt = now;
        readBuf.setLength(0);
        if (newGen) {
            try { enqueueRaw(Proto.unhex(ngFrame("01", codesHex.toLowerCase(Locale.US)))); } catch (Exception ignored) {}
            return;
        }
        try {
            String data = codesHex.toLowerCase(Locale.US);
            int blocks = Math.max(1, (data.length() + 31) / 32);
            for (int i = 0; i < blocks; i++) {
                int from = i * 32;
                int to = Math.min(data.length(), from + 32);
                StringBuilder chunk = new StringBuilder(data.substring(from, to));
                while (chunk.length() < 32) chunk.append('0');
                String header = i == 0 ? "0121" : "0101";
                String frame = Proto.buildFrame(header, blocks - i - 1, chunk.toString(), sessionKey);
                enqueueRaw(Proto.unhex(frame));
            }
        } catch (Exception e) {
            pendingCodes = null;
        }
    }

    public void requestRead(String[] names) {
        if (state != St.READY) { log("还没握手完成，不能读"); return; }
        if (pendingNames != null) { log("上一个读还没回来，跳过这次"); return; }
        pendingNames = names;
        readBuf.setLength(0);
        try {
            StringBuilder codes = new StringBuilder();
            for (String n : names) {
                Fields.Spec s = Fields.get(n);
                if (s == null) { log("字段表里没有 " + n); continue; }
                codes.append(s.code.toLowerCase(Locale.US));
            }
            String data = codes.toString();
            int blocks = Math.max(1, (data.length() + 31) / 32);
            for (int i = 0; i < blocks; i++) {
                int from = i * 32;
                int to = Math.min(data.length(), from + 32);
                StringBuilder chunk = new StringBuilder(data.substring(from, to));
                while (chunk.length() < 32) chunk.append('0');
                String header = i == 0 ? "0121" : "0101";
                String frame = Proto.buildFrame(header, blocks - i - 1, chunk.toString(), sessionKey);
                log("→ 读：" + frame);
                final String fr = frame;
                ui.postDelayed(() -> write(fr), i * 150L);
            }
        } catch (Exception e) {
            pendingNames = null;
            error("构读请求失败：" + e);
        }
    }

    // ------------------------------------------------------------------ 写入

    @SuppressWarnings("deprecation")
    /** 写字段（0122 帧，明文 = 字段码 + 值；等控制指令确认后使用） */
    public void writeField(String codeHex, String valueHex) {
        if (state != St.READY) { log("先连接并完成握手"); return; }
        if (newGen) {
            String f = ngFrame("02", codeHex.toLowerCase(Locale.US) + valueHex.toUpperCase(Locale.US));
            log("→ 写字段(5AA5) " + codeHex + " = " + valueHex);
            enqueueRaw(Proto.unhex(f));
            return;
        }
        String plain = codeHex + valueHex;
        if (plain.length() % 2 == 1) plain += "0";
        while (plain.length() < 32) plain += "0";
        String body = "012200" + Proto.aesEnc(plain.substring(0, 32), sessionKey);
        String frame = body + Proto.checksum(body);
        log("→ 写字段 " + codeHex + " = " + valueHex + "：" + frame);
        write(frame);
    }

    private void write(String frameHex) {
        if (rawBusy || rawQueueDepth > 0) {   // 队列在发图时，普通写也排队，避免 GATT 写冲突
            enqueueRaw(Proto.unhex(frameHex));
            return;
        }
        if (gatt == null || chWrite == null) { log("没连上，写不出去"); return; }
        try {
            byte[] data = Proto.unhex(frameHex);
            if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeCharacteristic(chWrite, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            } else {
                chWrite.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                chWrite.setValue(data);
                gatt.writeCharacteristic(chWrite);
            }
        } catch (Exception e) {
            error("写入异常：" + e);
        }
    }

    public void stop() {
        navActive = false;
        bgMode = false;
        poll.removeCallbacks(pollTask);
        stopScan();
        try { if (gatt != null) gatt.disconnect(); } catch (Exception ignored) {}
        closeGatt();
        state(St.IDLE, "未连接");
    }

    private void closeGatt() {
        try { if (gatt != null) gatt.close(); } catch (Exception ignored) {}
        gatt = null;
        chNotify = null;
        chWrite = null;
        sessionKey = "";
        pendingNames = null;
        readBuf.setLength(0);
    }

    private static String normMac(String m) {
        if (m == null) return "";
        m = m.trim().toUpperCase(Locale.US);
        if (m.length() == 12 && !m.contains(":")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i += 2) {
                if (sb.length() > 0) sb.append(':');
                sb.append(m, i, i + 2);
            }
            return sb.toString();
        }
        return m;
    }

    public List<String> fieldNamesForDisplay() {
        List<String> l = new ArrayList<String>();
        l.add("db_speed");
        l.add("db_bat_soc");
        l.add("db_mileage");
        l.add("bms_soc_rt");
        l.add("bms_c_cur_rt");
        return l;
    }
}
