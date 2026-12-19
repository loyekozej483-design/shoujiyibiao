package com.nxt.eva;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.ScrollingMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public class MainActivity extends Activity implements BleLink.Listener {

    private static final int REQ_PERM = 1001;

    // 分享版：不内置任何车辆/账号/密钥信息。登录后从云端获取当前用户自己的车辆与 BLE 密钥，
    // 并只保存在本机（SharedPreferences）。

    private SharedPreferences prefs;
    private final Cloud cloud = new Cloud();
    private BleLink ble;

    private LinearLayout root;
    private EvaView eva;
    private TextView statusView;
    private TextView logView;
    private final StringBuilder logBuf = new StringBuilder();
    private android.location.LocationManager locMgr;
    private android.location.LocationListener locL;
    private boolean gpsMode = false;
    private float gpsKmh = -1f;
    private long gpsAt = 0L;
    private int bleSpeed = -1;
    private int liveSpeedV = 0, liveSocV = -1, liveCurV = -1;
    private long liveMilV = -1;
    private double liveVoltV = -1;
    private Button speedBtn;
    private static final int REQ_LOC = 1002;
    private int accountTypedLen = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("niu", MODE_PRIVATE);
        wifiOnlyVehicle = prefs.getBoolean("wifiOnly", false);
        MirrorCfg.load(this);
        ble = new BleLink(this, this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.pageBg(this));
        setContentView(root);
        int ver = 0;
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception ignored) {}
        if (prefs.getInt("lastVersion", 0) != ver) {
            prefs.edit().remove("blockUntil").putInt("lastVersion", ver).apply();
        }
        appendLog("=== 手机仪表 v18.2 启动 === " + new java.util.Date());
        // 调试用：adb 广播控制（am broadcast -a com.nxt.eva.REPLAY）
        android.content.BroadcastReceiver dbg = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent it) {
                String a = it.getAction();
                if (a == null) return;
                if (a.equals("com.nxt.eva.CONNECT")) ble.start(prefs.getString("mac", ""), prefs.getString("name", ""), prefs.getString("pwd", ""), prefs.getString("bleAes", ""));
                else if (a.equals("com.nxt.eva.REPLAY")) ble.startFullReplay();
                else if (a.equals("com.nxt.eva.NAV")) ble.toggleNavReplay();
                else if (a.equals("com.nxt.eva.DISCONNECT")) ble.stop();
                else if (a.equals("com.nxt.eva.DUMPENC")) {
                    new Thread(() -> {
                        String info = ImageSender.dumpEncodings(getExternalFilesDir(null).getAbsolutePath());
                        runOnUiThread(() -> appendLog("编码测试: " + info));
                    }).start();
                }
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction("com.nxt.eva.CONNECT");
        f.addAction("com.nxt.eva.REPLAY");
        f.addAction("com.nxt.eva.NAV");
        f.addAction("com.nxt.eva.DISCONNECT");
        f.addAction("com.nxt.eva.DUMPENC");
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(dbg, f, android.content.Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(dbg, f);
        }
        if (prefs.getBoolean("bound", false)) showDash();
        else showLogin();
        showFirstRunDisclaimer();
    }

    // ------------------------------------------------------------------ 界面

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        else t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    private Button button(String label, int color) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(color);
        btn.setBackground(Ui.round(this, Color.parseColor("#E6FFFFFF"), Ui.STROKE, 16, 1.0f));
        return btn;
    }

    private void showLogin() {
        root.removeAllViews();
        root.setBackground(Ui.pageBg(this));
        ScrollView outer = new ScrollView(this);
        outer.setFillViewport(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(44), dp(22), dp(28));

        TextView tag = Ui.mono(this, "EVA-01 // NIU LINK // AUTH", 10, Ui.PURPLE, true);
        tag.setLetterSpacing(0.16f);
        box.addView(tag);
        TextView title = Ui.text(this, "NIU · EVA 仪表", 31, Ui.TEXT, true);
        title.setPadding(0, dp(8), 0, 0);
        box.addView(title);
        TextView sub = Ui.text(this, "登录小牛账号，获取本车 BLE 密钥（仅保存在本机）", 12, Ui.MUTED, false);
        sub.setPadding(0, dp(6), 0, dp(22));
        box.addView(sub);

        LinearLayout card = Ui.card(this);
        card.addView(Ui.section(this, "小牛账号"));
        EditText acc = Ui.edit(this, "手机号 / 邮箱", false);
        acc.setText(prefs.getString("account", ""));
        card.addView(acc, Ui.ml(this, 0, dp(12), 0, 0));
        EditText pwd = Ui.edit(this, "密码", true);
        card.addView(pwd, Ui.ml(this, 0, dp(10), 0, 0));

        android.widget.CheckBox showPwd = new android.widget.CheckBox(this);
        showPwd.setText("显示密码（核对用）");
        showPwd.setTextColor(Ui.MUTED);
        showPwd.setTextSize(12);
        showPwd.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.PURPLE));
        showPwd.setOnCheckedChangeListener((bv, checked) -> {
            if (checked) pwd.setTransformationMethod(null);
            else pwd.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
            pwd.setSelection(pwd.getText().length());
        });
        card.addView(showPwd, Ui.ml(this, 0, dp(6), 0, 0));

        final TextView pwdLen = Ui.text(this, "密码：0 位", 11, Ui.DIM, false);
        pwd.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                pwdLen.setText("密码：" + s.length() + " 位（与你在小牛 App 里输入的一致即可）");
            }
        });
        card.addView(pwdLen, Ui.ml(this, 0, dp(2), 0, 0));

        final TextView status = Ui.text(this, "", 12, Ui.AMBER, false);
        card.addView(status, Ui.ml(this, 0, dp(8), 0, 0));

        Button login = Ui.button(this, "登录并绑定车辆", Ui.GREEN, true);
        login.setOnClickListener(v -> {
            String a = normalizeAccount(acc.getText().toString());
            String p = pwd.getText().toString();  // 原样发送，不 trim（密码里可能有空格）
            if (!a.equals(acc.getText().toString().trim())) {
                appendLog("账号已自动规范化：" + a);
                acc.setText(a);
            }
            if (a.isEmpty() || p.isEmpty()) { toast("账号和密码都要填"); return; }
            long until = prefs.getLong("blockUntil", 0);
            if (until > System.currentTimeMillis()) {
                long sec = (until - System.currentTimeMillis()) / 1000 + 1;
                toast("小牛风控冷却中，还需 " + sec + " 秒，别急");
                return;
            }
            hideKeyboard();
            accountTypedLen = p.length();
            appendLog("准备登录：账号=" + maskAccount(a) + "  密码长度=" + p.length());
            status.setText("登录中…");
            login.setEnabled(false);
            new Thread(() -> doLogin(a, p, status, login)).start();
        });
        card.addView(login, Ui.ml(this, 0, dp(16), 0, 0));
        box.addView(card);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button manual = Ui.button(this, "手动 BLE 密码", Ui.MUTED, false);
        manual.setOnClickListener(v -> showManualBleDialog());
        row.addView(manual, Ui.row1(this, 0));
        Button resetLogin = Ui.button(this, "复位登录状态", Ui.AMBER, false);
        resetLogin.setOnClickListener(v -> {
            prefs.edit().remove("blockUntil").remove("lastVersion").remove("bound").apply();
            toast("已复位登录状态，可重新登录");
            appendLog("已复位登录状态（blockUntil/bound 已清除）");
            login.setEnabled(true);
            status.setText("已复位，可以重新登录");
        });
        row.addView(resetLogin, Ui.row1(this, dp(10)));
        box.addView(row, Ui.ml(this, 0, dp(12), 0, 0));

        if (prefs.getLong("blockUntil", 0) > System.currentTimeMillis()) {
            startCooldownCountdown(login, status);
            Button clearCd = Ui.button(this, "解除本地冷却计时", Ui.AMBER, false);
            clearCd.setOnClickListener(v -> {
                prefs.edit().remove("blockUntil").apply();
                login.setEnabled(true);
                status.setText("冷却已清除，可以登录了");
            });
            box.addView(clearCd, Ui.ml(this, 0, dp(10), 0, 0));
        }

        LinearLayout tipCard = Ui.card(this);
        tipCard.addView(Ui.section(this, "提示"));
        TextView tip = Ui.text(this,
                "· 账号填手机号（11 位）\n"
                + "· 密码与你在小牛 App 里输入的一致（注意大小写/空格）\n"
                + "· 报「登录频繁」→ 等 10 分钟再试，期间别连续点\n"
                + "· 账号密码只用于换取本车 BLE 密钥，不会上传别处", 11, Ui.DIM, false);
        tip.setPadding(0, dp(8), 0, 0);
        tipCard.addView(tip);
        box.addView(tipCard, Ui.ml(this, 0, dp(14), 0, 0));

        TextView disc = Ui.text(this,
                "⚠ 本软件非官方，仅供学习交流；投屏/读写车机可能导致仪表重启、黑屏等，"
                        + "出现请立即关闭蓝牙并退出软件。使用风险自负（后果自负）。", 10, Ui.AMBER, false);
        disc.setPadding(0, dp(14), 0, 0);
        box.addView(disc);

        outer.addView(box);
        root.addView(outer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void doLogin(String account, String password, TextView status, Button login) {
        try {
            cloud.login(account, password);
            runOnUiThread(() -> status.setText("登录成功，取车辆列表…"));
            List<Cloud.Vehicle> vs = cloud.listVehicles();
            if (vs.isEmpty()) throw new Cloud.NiuException("这个账号下没有车辆（请确认这辆车绑定的是这个账号）");
            Cloud.Vehicle v = null;
            String savedSn = prefs.getString("sn", "");
            if (vs.size() == 1) {
                v = vs.get(0);
            } else {
                // 多台车：让用户选择（标记上次选的）
                final Object lock = new Object();
                final Cloud.Vehicle[] chosen = new Cloud.Vehicle[1];
                runOnUiThread(() -> {
                    String[] labels = new String[vs.size()];
                    for (int i = 0; i < vs.size(); i++) {
                        Cloud.Vehicle x = vs.get(i);
                        labels[i] = (i + 1) + ". " + (x.name.isEmpty() ? "(未命名)" : x.name)
                                + "  " + x.model + "  " + x.sn
                                + (x.sn.equalsIgnoreCase(savedSn) ? "  （上次选的）" : "");
                    }
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("选择要连接的车辆")
                            .setItems(labels, (d, w) -> {
                                synchronized (lock) {
                                    chosen[0] = vs.get(w);
                                    lock.notifyAll();
                                }
                            })
                            .setCancelable(false)
                            .show();
                });
                synchronized (lock) {
                    long deadline = System.currentTimeMillis() + 60000;
                    while (chosen[0] == null && System.currentTimeMillis() < deadline) {
                        lock.wait(1000);
                    }
                }
                if (chosen[0] == null) throw new Cloud.NiuException("没选车辆（60 秒超时），请重新登录");
                v = chosen[0];
            }
            final Cloud.Vehicle fv = v;
            runOnUiThread(() -> status.setText("选中 " + fv + "，取蓝牙凭据…"));
            Cloud.BleCred c = cloud.bleInfo(v.sn);
            try {
                java.util.Map<String, Boolean> pf = cloud.projectionFlags(v.sn);
                boolean wifiNav = Boolean.TRUE.equals(pf.get("wifi_navigation"));
                boolean blePic = Boolean.TRUE.equals(pf.get("bluetooth_pic_navigation"));
                wifiOnlyVehicle = wifiNav && !blePic;
                prefs.edit().putBoolean("wifiOnly", wifiOnlyVehicle).putString("projFlags", pf.toString()).apply();
                appendLog("投影能力: " + pf + " → " + (wifiOnlyVehicle ? "仅 Wi-Fi 导航（蓝牙校验未通过，投屏已禁用）" : "蓝牙校验通过"));
            } catch (Exception pe) { appendLog("投影能力读取失败（跳过校验）: " + pe.getMessage()); }
            if (c.password == null || c.password.length() != 16) {
                throw new Cloud.NiuException("没取到有效 BLE 密码（长度 " + (c.password == null ? 0 : c.password.length()) + "）");
            }
            prefs.edit()
                    .putBoolean("bound", true)
                    .putString("account", account)
                    .putString("sn", v.sn)
                    .putString("bleName", c.name)
                    .putString("bleMac", c.mac)
                    .putString("blePwd", c.password)
                    .putString("bleAes", c.aes)
                    .apply();
            runOnUiThread(() -> {
                toast("绑定成功：" + c.name);
                showDash();
                appendLog("绑定成功：" + fv + " / " + c.name + " / " + c.mac + " / 密码已保存(16位)");
            });
        } catch (Exception e) {
            final int st = (e instanceof Cloud.NiuException) ? ((Cloud.NiuException) e).status : 0;
            final String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            if (st == 20021) {
                prefs.edit().putLong("blockUntil", System.currentTimeMillis() + 10 * 60 * 1000L).apply();
            }
            runOnUiThread(() -> {
                status.setText("失败：" + msg);
                appendLog("登录失败：" + msg);
                appendLog("服务器原始返回：" + cloud.lastRaw);
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("登录失败（截图发我）")
                        .setMessage("错误：" + msg + "\n\n服务器返回：\n" + cloud.lastRaw
                                + "\n\n版本：18.2\n请核对：账号/密码长度（输入 " + (accountTypedLen) + " 位）"
                                + "\n请核对账号/密码/验证码（若提示密码错，可先在官方 App 重设密码）")
                        .setPositiveButton("好", null)
                        .show();
                if (st == 20021) {
                    toast("触发小牛风控：先别重试（等 10 分钟后再试）");
                    appendLog("⛔ 服务器风控（20021/频繁），请等 10 分钟后再试");
                    startCooldownCountdown(login, status);
                } else {
                    login.setEnabled(true);
                }
            });
        }
    }

    /** 车辆控制按钮：控制指令(开机/警报/寻车/座桶)还在确认协议，先给出明确提示 */
    private void onControlTap(String key) {
        String name;
        switch (key) {
            case "power": name = "电源（开机/关机）"; break;
            case "alarm": name = "警报"; break;
            case "find": name = "寻车"; break;
            default: name = "座桶"; break;
        }
        appendLog("⚠ 控制[" + name + "]：控制指令待确认（需要官方 App 抓包解出命令帧）");
        toast("「" + name + "」控制指令还在确认中，暂时不能发");
    }


    private static final int REQ_CAPTURE = 2001;
    private static final int REQ_PICK = 2002;
    private static final int REQ_BG = 2004;
    private android.net.Uri lastCustomUri = null;

    /** 把相册图片处理后投到仪表（自定义图片；静态图，预算 18KB 画质优先） */
    private void castCustomFromUri(android.net.Uri uri) {
        lastCustomUri = uri;
        toast("正在处理图片…");
        appendLog("🖼 处理图片：" + uri);
        new Thread(() -> {
            try {
                android.graphics.Bitmap src;
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                    src = android.graphics.BitmapFactory.decodeStream(in);
                }
                if (src == null) throw new Exception("无法解码图片");
                android.graphics.Bitmap frame = ImageSender.fitToFrame(src);
                byte[] jpg = ImageSender.encodeCastImage(frame, 18000);
                if (jpg == null || jpg.length == 0) throw new Exception("图片编码失败");
                runOnUiThread(() -> {
                    appendLog("🖼 图片已处理：" + jpg.length + "B / " + ((jpg.length + 500) / 501) + " 块（" + frame.getWidth() + "×" + frame.getHeight() + "）");
                    ble.startCustomImageJpeg(jpg);
                    toast("自定义图片投屏已开始");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    toast("图片处理失败：" + e.getMessage());
                    appendLog("❌ 图片处理失败：" + e);
                });
            }
        }).start();
    }

    /** 画面调节关闭后：如果当前是自定义图片模式，按新参数重新裁切/推一次 */
    private void retuneCastIfNeeded() {
        if (lastCustomUri != null && ble != null && ble.isReady() && ble.isCustomMode()) {
            castCustomFromUri(lastCustomUri);
        }
    }

    /** 从相册选一张图 → 适配 345×255 → 投到仪表 */
    /** 实时数据投屏：直接用内置的默认背景图（那张头像照片） */
    private void startBgLiveDefault() {
        if (!bleProtocolOk()) return;
        if (ble == null || !ble.isReady()) {
            toast("先连接车并完成握手，再开实时数据投屏");
            appendLog("⚠ 实时数据投屏需要先连接并握手");
            return;
        }
        try {
            java.io.InputStream in = getAssets().open("bg_default.jpg");
            android.graphics.Bitmap src = android.graphics.BitmapFactory.decodeStream(in);
            in.close();
            if (src == null) throw new Exception("默认背景解码失败");
            android.graphics.Bitmap bg = ImageSender.coverToFrame(src);
            appendLog("🎨 实时数据投屏（默认背景）连接中…");
            ble.startBgLive(bg);
            toast("实时数据投屏（默认背景）已开始");
        } catch (Exception e) {
            toast("背景读取失败：" + e.getMessage());
            appendLog("❌ 默认背景失败：" + e);
        }
    }

    /** 实时数据投屏（自定义背景）：从相册选一张背景图 */
    private void pickBgImage() {
        if (!bleProtocolOk()) return;
        if (ble == null || !ble.isReady()) {
            toast("先连接车并完成握手，再开实时数据投屏");
            appendLog("⚠ 实时数据投屏需要先连接并握手");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, REQ_BG);
        } catch (Exception e) {
            toast("无法打开相册：" + e.getMessage());
        }
    }

    private void pickCustomImage() {
        if (!bleProtocolOk()) return;
        pickCustomImageInternal();
    }

    private void pickCustomImageInternal() {
        if (ble == null || !ble.isReady()) {
            toast("先连接车并完成握手，再投自定义图片");
            appendLog("⚠ 自定义图片需要先连接并握手");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, REQ_PICK);
        } catch (Exception e) {
            toast("无法打开相册：" + e.getMessage());
        }
    }

    private void toggleScreenMirror() {
        if (!bleProtocolOk()) return;
        if (CaptureService.running) {
            CaptureService.stop(this);
            try { getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); } catch (Exception ignored) {}
            toast("已停止手机投屏");
            appendLog("📱 已停止手机投屏");
            return;
        }
        if (ble == null || !ble.isReady()) {
            toast("先连接车并完成握手，再开手机投屏");
            appendLog("⚠ 手机投屏需要先连接并握手");
            return;
        }
        try {
            android.media.projection.MediaProjectionManager mpm =
                    (android.media.projection.MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
        } catch (Exception e) {
            toast("无法发起录屏：" + e.getMessage());
            appendLog("❌ 发起录屏失败：" + e);
        }
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_BG) {
            if (result != RESULT_OK || data == null || data.getData() == null) return;
            final android.net.Uri uri = data.getData();
            toast("正在处理背景图…");
            appendLog("🎨 选择背景图：" + uri);
            new Thread(() -> {
                try {
                    android.graphics.Bitmap src;
                    try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                        src = android.graphics.BitmapFactory.decodeStream(in);
                    }
                    if (src == null) throw new Exception("无法解码图片");
                    android.graphics.Bitmap bg = ImageSender.coverToFrame(src);
                    runOnUiThread(() -> {
                        appendLog("🎨 背景图已就绪：" + bg.getWidth() + "×" + bg.getHeight());
                        ble.startBgLive(bg);
                        toast("实时数据投屏（自定义背景）已开始");
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        toast("背景图处理失败：" + e.getMessage());
                        appendLog("❌ 背景图失败：" + e);
                    });
                }
            }).start();
            return;
        }
        if (req == REQ_PICK) {
            if (result != RESULT_OK || data == null || data.getData() == null) return;
            castCustomFromUri(data.getData());
            return;
        }
        if (req != REQ_CAPTURE) return;
        if (result != RESULT_OK || data == null) {
            toast("未授权录屏，手机投屏已取消");
            return;
        }
        try {
            appendLog("📱 启动手机投屏（MediaProjection）…");
            try { getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); } catch (Exception ignored) {}
            try {
                if (!android.provider.Settings.canDrawOverlays(this)) {
                    new AlertDialog.Builder(this)
                            .setTitle("允许「显示在其他应用上层」？")
                            .setMessage("切到其他 App（如 CarLife 车机端 / Jovi InCar）时，需要一个小悬浮窗让屏幕保持常亮，否则系统会息屏导致投屏断流。\n\n点「去授权」→ 打开开关 → 返回重新点投屏。")
                            .setPositiveButton("去授权", (d, w) -> {
                                try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
                            })
                            .setNegativeButton("先不管", null)
                            .show();
                }
            } catch (Exception ignored) {}
            ble.startMirrorSession();
            CaptureService.start(this, result, data);
            toast("手机投屏已启动：手机画面会推到仪表");
        } catch (Exception e) {
            toast("启动投屏失败：" + e.getMessage());
            appendLog("❌ 启动手机投屏失败：" + e);
        }
    }

    /** 画面调节对话框（实时生效） */
    private void showMirrorAdjustDialog() {
        if (!bleProtocolOk()) return;
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(4));

        // 模式
        final android.widget.CheckBox fitCb = new android.widget.CheckBox(this);
        fitCb.setText("整屏显示（不裁切，留黑边）");
        fitCb.setTextColor(Ui.TEXT);
        fitCb.setTextSize(12);
        fitCb.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.CYAN));
        fitCb.setChecked(MirrorCfg.fit);
        fitCb.setOnCheckedChangeListener((bv, c) -> { MirrorCfg.fit = c; MirrorCfg.save(this); });
        box.addView(fitCb);

        // 缩放 0.2~3.0
        final TextView zoomTv = Ui.text(this, "", 12, Ui.TEXT, false);
        box.addView(zoomTv);
        final android.widget.SeekBar zoomSb = new android.widget.SeekBar(this);
        zoomSb.setMax(280);
        zoomSb.setProgress(Math.round((Math.max(0.2f, Math.min(3f, MirrorCfg.zoom)) - 0.2f) * 100f));
        zoomTv.setText("缩放：" + String.format(java.util.Locale.US, "%.2f", MirrorCfg.zoom) + "×（往右放大）");
        zoomSb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int prog, boolean fromUser) {
                MirrorCfg.zoom = 0.2f + prog / 100f;
                zoomTv.setText("缩放：" + String.format(java.util.Locale.US, "%.2f", MirrorCfg.zoom) + "×（往右放大）");
                MirrorCfg.save(MainActivity.this);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) {}
        });
        box.addView(zoomSb);

        // 水平偏移 -0.5~0.5
        final TextView dxTv = Ui.text(this, "", 12, Ui.TEXT, false);
        box.addView(dxTv);
        final android.widget.SeekBar dxSb = new android.widget.SeekBar(this);
        dxSb.setMax(200);
        dxSb.setProgress(Math.round(MirrorCfg.dx * 200f) + 100);
        dxTv.setText("水平位置：" + String.format(java.util.Locale.US, "%+.2f", MirrorCfg.dx));
        dxSb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int prog, boolean fromUser) {
                MirrorCfg.dx = (prog - 100) / 200f;
                dxTv.setText("水平位置：" + String.format(java.util.Locale.US, "%+.2f", MirrorCfg.dx));
                MirrorCfg.save(MainActivity.this);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) {}
        });
        box.addView(dxSb);

        // 垂直偏移
        final TextView dyTv = Ui.text(this, "", 12, Ui.TEXT, false);
        box.addView(dyTv);
        final android.widget.SeekBar dySb = new android.widget.SeekBar(this);
        dySb.setMax(200);
        dySb.setProgress(Math.round(MirrorCfg.dy * 200f) + 100);
        dyTv.setText("垂直位置：" + String.format(java.util.Locale.US, "%+.2f", MirrorCfg.dy));
        dySb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int prog, boolean fromUser) {
                MirrorCfg.dy = (prog - 100) / 200f;
                dyTv.setText("垂直位置：" + String.format(java.util.Locale.US, "%+.2f", MirrorCfg.dy));
                MirrorCfg.save(MainActivity.this);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) {}
        });
        box.addView(dySb);

        // 亮度 -100~100
        final TextView brTv = Ui.text(this, "", 12, Ui.TEXT, false);
        box.addView(brTv);
        final android.widget.SeekBar brSb = new android.widget.SeekBar(this);
        brSb.setMax(200);
        brSb.setProgress(MirrorCfg.brightness + 100);
        brTv.setText("亮度：" + MirrorCfg.brightness);
        brSb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int prog, boolean fromUser) {
                MirrorCfg.brightness = prog - 100;
                brTv.setText("亮度：" + MirrorCfg.brightness);
                MirrorCfg.save(MainActivity.this);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) {}
        });
        box.addView(brSb);

        // 旋转 & 镜像
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final Button rotBtn = Ui.button(this, "旋转：" + MirrorCfg.rot + "°", Ui.PURPLE, false);
        rotBtn.setOnClickListener(v -> {
            MirrorCfg.rot = (MirrorCfg.rot + 90) % 360;
            MirrorCfg.save(this);
            rotBtn.setText("旋转：" + MirrorCfg.rot + "°");
        });
        row.addView(rotBtn, Ui.row1(this, 0));
        final android.widget.CheckBox flipCb = new android.widget.CheckBox(this);
        flipCb.setText("水平镜像");
        flipCb.setTextColor(Ui.TEXT);
        flipCb.setTextSize(12);
        flipCb.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.PURPLE));
        flipCb.setChecked(MirrorCfg.flipH);
        flipCb.setOnCheckedChangeListener((bv, c) -> { MirrorCfg.flipH = c; MirrorCfg.save(this); });
        row.addView(flipCb, Ui.row1(this, dp(10)));
        box.addView(row, Ui.ml(this, 0, dp(8), 0, 0));

        TextView tip = Ui.text(this, "提示：投屏中调整会立即在仪表上生效；「铺满」会裁切边缘，「整屏」保留完整画面。", 10, Ui.DIM, false);
        tip.setPadding(0, dp(8), 0, 0);
        box.addView(tip);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        new AlertDialog.Builder(this)
                .setTitle("🎛 画面调节（实时生效）")
                .setView(sv)
                .setPositiveButton("完成", (d, w) -> { MirrorCfg.save(this); retuneCastIfNeeded(); })
                .setNeutralButton("重置", (d, w) -> {
                    MirrorCfg.reset();
                    MirrorCfg.save(this);
                    retuneCastIfNeeded();
                    showMirrorAdjustDialog();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 🤖 AI 助手：输入问题 → 调 ChatGPT 兼容 API → 显示回答 */
    private void showAiDialog() {
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setHint("问点什么，比如：现在这个电量还能跑多远？");
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.DIM);

        final TextView reply = Ui.text(this, "填好 API Key 后点「发送」。", 12, Ui.MUTED, false);
        reply.setPadding(0, dp(6), 0, dp(4));
        reply.setTextIsSelectable(true);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));
        box.addView(input);
        box.addView(reply);

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("🤖 AI 助手（ChatGPT）")
                .setView(box)
                .setPositiveButton("发送", null)
                .setNeutralButton("设置", null)
                .setNegativeButton("关闭", null)
                .create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String q = input.getText().toString().trim();
            if (q.isEmpty()) { toast("先输入问题"); return; }
            String key = prefs.getString("ai_key", "").trim();
            if (key.isEmpty()) { toast("先点「设置」填 API Key"); showAiSettings(); return; }
            String base = prefs.getString("ai_base", "https://api.openai.com/v1");
            String model = prefs.getString("ai_model", "gpt-6.3");
            String prompt = "当前车况：" + BleLink.liveSummary() + "\n用户问题：" + q;
            reply.setText("思考中…");
            Ai.ask(base, key, model, prompt, new Ai.Cb() {
                @Override public void onOk(String text) { reply.setText(text); }
                @Override public void onErr(String msg) { reply.setText("❌ " + msg); }
            });
        });
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> showAiSettings());
    }

    /** AI 设置：API Key（只存本机）/ Base URL / 模型名 */
    private void showAiSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));

        box.addView(Ui.text(this, "API Key（sk-...，只存本机，不进 APK）", 11, Ui.MUTED, false));
        final android.widget.EditText keyEt = new android.widget.EditText(this);
        keyEt.setHint("sk-...");
        keyEt.setText(prefs.getString("ai_key", ""));
        box.addView(keyEt);

        box.addView(Ui.text(this, "Base URL（默认 OpenAI 官方；国内可填中转地址）", 11, Ui.MUTED, false));
        final android.widget.EditText baseEt = new android.widget.EditText(this);
        baseEt.setHint("https://api.openai.com/v1");
        baseEt.setText(prefs.getString("ai_base", "https://api.openai.com/v1"));
        box.addView(baseEt);

        box.addView(Ui.text(this, "模型名（以平台 Models 列表为准）", 11, Ui.MUTED, false));
        final android.widget.EditText modelEt = new android.widget.EditText(this);
        modelEt.setHint("gpt-6.3");
        modelEt.setText(prefs.getString("ai_model", "gpt-6.3"));
        box.addView(modelEt);

        Button presetBtn = Ui.button(this, "⚡ 免费通道（Pollinations，免 API Key）", Ui.GREEN, false);
        presetBtn.setOnClickListener(v -> {
            keyEt.setText("pollinations");
            baseEt.setText("https://text.pollinations.ai/openai");
            modelEt.setText("openai-fast");
            toast("已填入免费通道，点保存");
        });
        box.addView(presetBtn, Ui.ml(this, 0, dp(8), 0, 0));

        new AlertDialog.Builder(this)
                .setTitle("AI 设置")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    prefs.edit()
                            .putString("ai_key", keyEt.getText().toString().trim())
                            .putString("ai_base", baseEt.getText().toString().trim())
                            .putString("ai_model", modelEt.getText().toString().trim())
                            .apply();
                    toast("已保存");
                    appendLog("🤖 AI 设置已保存（key 长度 " + prefs.getString("ai_key", "").length() + "，model=" + prefs.getString("ai_model", "") + "）");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 首次启动免责声明（仅一次） */
    private void showFirstRunDisclaimer() {
        if (prefs.getBoolean("discAck", false)) return;
        new AlertDialog.Builder(this)
                .setTitle("使用前必读（免责声明）")
                .setMessage("本软件非小牛官方，仅供学习交流。\n\n"
                        + "⚠ 投屏或读写车机时，仪表可能出现重启、黑屏、卡死等异常——\n"
                        + "若出现，请立即关闭手机蓝牙并退出本软件；必要时断开车辆电源数秒再上电。\n\n"
                        + "请勿在骑行中操作，建议在停车状态下调试。\n\n"
                        + "继续使用即表示你理解并自行承担全部风险（后果自负）。")
                .setCancelable(false)
                .setPositiveButton("我已知晓，继续", (d, w) -> prefs.edit().putBoolean("discAck", true).apply())
                .show();
    }

    private void showBleDeviceList(java.util.List<String[]> devs) {
        if (devs == null || devs.isEmpty()) { toast("没发现 BLE 设备"); return; }
        int n = Math.min(devs.size(), 40);
        final String[] labels = new String[n];
        for (int i = 0; i < n; i++) {
            String[] e = devs.get(i);
            labels[i] = (e[0].isEmpty() ? "(无名)" : e[0]) + "  [" + e[1] + "]  rssi=" + e[2];
        }
        new AlertDialog.Builder(this)
                .setTitle("附近 BLE 设备（点一项展开详情）")
                .setItems(labels, (d, w) -> inspectBleDevice(devs.get(w)))
                .setNegativeButton("关闭", null)
                .show();
    }

    private void inspectBleDevice(String[] dev) {
        final TextView tv = new TextView(this);
        tv.setText("正在连接 " + dev[0] + " [" + dev[1] + "] …\n（读取 GATT 服务/特征，最多 10 秒）");
        tv.setPadding(dp(16), dp(16), dp(16), dp(16));
        tv.setTextColor(Ui.TEXT);
        tv.setTextSize(12);
        new AlertDialog.Builder(this)
                .setTitle("BLE 设备详情")
                .setView(tv)
                .setPositiveButton("关闭", null)
                .setNegativeButton("复制", (dd, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) { cm.setPrimaryClip(android.content.ClipData.newPlainText("ble", tv.getText())); toast("已复制"); }
                })
                .setNeutralButton("监听FFE1", (dd, w) -> {
                    ble.listenMeter(dev[1]);
                    toast("已开始连接计量器，看日志 📡");
                })
                .show();
        ble.inspectDevice(dev[1], report -> runOnUiThread(() -> tv.setText(report)));
    }

        private int curTab = 0;
    private android.webkit.WebView webView;
    private String lastState = "";
    private boolean wifiOnlyVehicle;

    // ---------------- 新版「点晴仪表」式首页：底部 5 tab（车辆/电池/骑行/云端/我的） ----------------

    private void showDash() {
        root.removeAllViews();
        root.setBackground(Ui.pageBg(this));
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);

        ScrollView page = new ScrollView(this);
        page.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(12));

        if (curTab == 0) buildHomeTab(content);
        else if (curTab == 1) buildBatteryTab(content);
        else if (curTab == 2) buildRideTab(content);
        else if (curTab == 3) buildCloudTab(content);
        else buildMeTab(content);

        page.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        outer.addView(page, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(buildTabBar());
        root.addView(outer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private LinearLayout dashHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(14), dp(20), dp(4));
        LinearLayout hLeft = new LinearLayout(this);
        hLeft.setOrientation(LinearLayout.VERTICAL);
        TextView hTag = Ui.mono(this, "NXT SPEED · LIGHT UI", 10, Ui.ACCENT, true);
        hTag.setLetterSpacing(0.12f);
        hLeft.addView(hTag);
        TextView hTitle = Ui.text(this, "手机仪表 · 驾驶舱", 18, Ui.TEXT, true);
        hLeft.addView(hTitle);
        header.addView(hLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statusView = Ui.chip(this, "未连接", Ui.AMBER, Ui.AMBER);
        header.addView(statusView);
        return header;
    }

    private View buildTabBar() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(14), dp(4), dp(14), dp(10));
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(Ui.round(this, Color.parseColor("#CCFFFFFF"), Ui.STROKE, 22, 1.2f));
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        String[] names = {"车辆", "电池", "骑行", "云端", "我的"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tv.setGravity(android.view.Gravity.CENTER);
            tv.setPadding(0, dp(10), 0, dp(10));
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            if (idx == curTab) {
                tv.setTextColor(Color.WHITE);
                tv.setBackground(Ui.round(this, Ui.ACCENT, 0, 18, 0f));
            } else {
                tv.setTextColor(Ui.MUTED);
            }
            tv.setOnClickListener(v -> { curTab = idx; showDash(); });
            bar.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        wrap.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private Button castCard(String title, String sub, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(title + "\n" + sub);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setTextColor(Ui.TEXT);
        b.setGravity(android.view.Gravity.CENTER);
        b.setLineSpacing(dp(3), 1f);
        b.setMinHeight(dp(78));
        b.setMinimumHeight(dp(78));
        b.setPadding(dp(4), dp(10), dp(4), dp(10));
        b.setStateListAnimator(null);
        b.setBackground(Ui.pressable(Ui.round(this, Color.parseColor("#D9FFFFFF"), Ui.STROKE, 20, 1.4f), Color.parseColor("#332E4A6C")));
        b.setOnClickListener(l);
        return b;
    }

    private void kv(LinearLayout box, String k, String v) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));
        row.addView(Ui.text(this, k, 13, Ui.MUTED, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(v.startsWith("--") ? Ui.text(this, v, 18, Ui.DIM, true) : Ui.speedText(this, v, 21, Ui.TEXT));
        box.addView(row);
    }

    /** 蓝牙校验：仅 Wi-Fi 导航车型（非蓝牙图片协议）禁止投屏，防黑屏 */
    private boolean bleProtocolOk() {
        if (!wifiOnlyVehicle) return true;
        appendLog("⛔ 蓝牙校验未通过：此车仅支持 Wi-Fi 导航（非蓝牙图片协议），已阻止投屏");
        new AlertDialog.Builder(this).setTitle("⛔ 蓝牙校验未通过")
                .setMessage("此车仪表仅支持 Wi-Fi 导航投屏，不是蓝牙图片协议。\n为防仪表黑屏，已禁止投屏操作。")
                .setPositiveButton("知道了", null).show();
        return false;
    }

    private void startEvaLiveGated() { if (bleProtocolOk()) ble.startEvaCompatTest(); }
    private void startEvaStaticGated() { if (bleProtocolOk()) ble.startEvaTest(); }

    private void buildHomeTab(LinearLayout content) {
        content.addView(dashHeader());

        int soc = liveSocV;
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(android.view.Gravity.BOTTOM);
        hero.setPadding(dp(22), dp(4), dp(22), 0);
        hero.addView(soc >= 0 ? Ui.speedText(this, String.valueOf(soc), 68, Ui.TEXT)
                : Ui.text(this, "—", 46, Ui.DIM, true));
        TextView pct = Ui.text(this, "%", 22, Ui.MUTED, true);
        pct.setPadding(dp(2), 0, dp(14), dp(8));
        hero.addView(pct);
        TextView odo = Ui.text(this, liveMilV >= 0 ? "ODO " + liveMilV + " km" : "ODO -- km", 14, Ui.MUTED, false);
        odo.setPadding(0, 0, 0, dp(10));
        hero.addView(odo);
        content.addView(hero, Ui.ml(this, 0, dp(2), 0, 0));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(Ui.round(this, Color.parseColor("#33FFFFFF"), 0, 8, 0f));
        float sf = soc < 0 ? 0.02f : Math.max(0.02f, Math.min(1f, soc / 100f));
        View fg = new View(this);
        fg.setBackground(Ui.round(this, Ui.ACCENT, 0, 8, 0f));
        bar.addView(fg, new LinearLayout.LayoutParams(0, dp(8), sf));
        View rest = new View(this);
        bar.addView(rest, new LinearLayout.LayoutParams(0, dp(8), 1.02f - sf));
        content.addView(bar, Ui.ml(this, dp(22), dp(6), dp(22), dp(8)));

        TextView st = Ui.text(this, "● 蓝牙连接状态见右上   ·   速度源：" + (gpsMode ? "GPS" : "车机表显")
                + "   ·   电压 " + (liveVoltV > 0 ? String.format(java.util.Locale.US, "%.1f", liveVoltV) + "V" : "--"), 12, Ui.MUTED, false);
        content.addView(st, Ui.ml(this, dp(22), 0, dp(22), dp(8)));
        if (wifiOnlyVehicle) {
            TextView warn = Ui.text(this, "⛔ 蓝牙校验未通过：此车型仅支持 Wi-Fi 导航，非蓝牙图片协议 —— 已禁用投屏（防黑屏）", 12, Ui.RED, true);
            content.addView(warn, Ui.ml(this, dp(18), 0, dp(18), dp(6)));
        }

        // 三张投屏卡
        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setPadding(dp(16), dp(4), dp(16), 0);
        cards.addView(castCard("仪表投屏", "EVA 实时", v -> startEvaLiveGated()), Ui.row1(this, 0));
        cards.addView(castCard("镜像投屏", "手机画面", v -> toggleScreenMirror()), Ui.row1(this, dp(8)));
        cards.addView(castCard("自定义图", "相册选图", v -> pickCustomImage()), Ui.row1(this, dp(8)));
        content.addView(cards);

        // 快捷操作
        LinearLayout rowA = new LinearLayout(this);
        rowA.setOrientation(LinearLayout.HORIZONTAL);
        Button cbtn = Ui.button(this, "⚡ 连接", Ui.GREEN, true);
        cbtn.setOnClickListener(v -> ensurePermsThenConnect());
        rowA.addView(cbtn, Ui.row1(this, 0));
        Button dbtn = Ui.button(this, "断开", Ui.RED, false);
        dbtn.setOnClickListener(v -> { ble.stop(); evaState("未连接"); });
        rowA.addView(dbtn, Ui.row1(this, dp(8)));
        Button rbtn = Ui.button(this, "读一次", Ui.MUTED, false);
        rbtn.setOnClickListener(v -> ble.requestReadCodes("40004D40010941000810000010000610000710000C"));
        rowA.addView(rbtn, Ui.row1(this, dp(8)));
        content.addView(rowA, Ui.ml(this, dp(16), dp(10), dp(16), 0));

        LinearLayout rowB = new LinearLayout(this);
        rowB.setOrientation(LinearLayout.HORIZONTAL);
        Button bgLiveBtn = Ui.button(this, "🎨 实时数据投屏", Ui.AMBER, true);
        bgLiveBtn.setOnClickListener(v -> startBgLiveDefault());
        rowB.addView(bgLiveBtn, Ui.row1(this, 0));
        Button bgPickBtn = Ui.button(this, "🖼 更换背景图", Ui.CYAN, false);
        bgPickBtn.setOnClickListener(v -> pickBgImage());
        rowB.addView(bgPickBtn, Ui.row1(this, dp(8)));
        content.addView(rowB, Ui.ml(this, dp(16), dp(8), dp(16), 0));

        LinearLayout rowC = new LinearLayout(this);
        rowC.setOrientation(LinearLayout.HORIZONTAL);
        Button evaStatic = Ui.button(this, "EVA 投屏(静态)", Ui.GREEN, false);
        evaStatic.setOnClickListener(v -> startEvaStaticGated());
        rowC.addView(evaStatic, Ui.row1(this, 0));
        Button adjustBtn = Ui.button(this, "🎛 画面调节", Ui.CYAN, false);
        adjustBtn.setOnClickListener(v -> showMirrorAdjustDialog());
        rowC.addView(adjustBtn, Ui.row1(this, dp(8)));
        content.addView(rowC, Ui.ml(this, dp(16), dp(8), dp(16), 0));

        Button exitCastBtn = Ui.button(this, "⏏ 退出投屏（恢复原厂仪表界面）", Ui.AMBER, false);
        exitCastBtn.setOnClickListener(v -> ble.exitProjection());
        content.addView(exitCastBtn, Ui.ml(this, dp(16), dp(8), dp(16), 0));

        TextView mirrorTip = Ui.text(this, "💡 手机投屏可配合其他 App：点投屏后切到任意 App（如 CarLife 车机端 / Jovi InCar / 导航），画面会继续投到仪表；触控在手机屏幕上操作。", 10, Ui.DIM, false);
        content.addView(mirrorTip, Ui.ml(this, dp(18), dp(8), dp(18), 0));
        TextView safeTip = Ui.text(this, "⚠ 投屏时若仪表出现重启、黑屏或卡死：请立即关闭蓝牙并退出本软件，稍等片刻再重试。使用风险自负（后果自负）。", 10, Ui.AMBER, false);
        content.addView(safeTip, Ui.ml(this, dp(18), dp(4), dp(18), 0));
    }

    private void evaState(String s) {
        if (statusView != null) statusView.setText(s);
    }

    private void buildBatteryTab(LinearLayout content) {
        content.addView(dashHeader());
        LinearLayout card = Ui.card(this);
        card.addView(Ui.section(this, "BATTERY · 实时数据"));
        kv(card, "SOC 电量", liveSocV >= 0 ? liveSocV + "%" : "--");
        kv(card, "电压（估）", liveVoltV > 0 ? String.format(java.util.Locale.US, "%.1f V", liveVoltV) : "--");
        kv(card, "电流", liveCurV >= 0 ? liveCurV + " A" : "--");
        kv(card, "里程 ODO", liveMilV >= 0 ? liveMilV + " km" : "--");
        kv(card, "车速", liveSpeedV + " km/h");
        kv(card, "速度源", gpsMode ? "GPS" : "车机表显");
        content.addView(card, Ui.ml(this, dp(16), dp(6), dp(16), 0));
        Button rbtn = Ui.button(this, "读一次车况数据", Ui.CYAN, false);
        rbtn.setOnClickListener(v -> ble.requestReadCodes("40004D40010941000810000010000610000710000C"));
        content.addView(rbtn, Ui.ml(this, dp(16), dp(10), dp(16), 0));
    }

    private void buildRideTab(LinearLayout content) {
        content.addView(dashHeader());
        LinearLayout dashCard = Ui.card(this);
        dashCard.setPadding(dp(4), dp(4), dp(4), dp(4));
        eva = new EvaView(this);
        dashCard.addView(eva, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(296)));
        content.addView(dashCard, Ui.ml(this, dp(16), dp(6), dp(16), 0));

        speedBtn = Ui.button(this, "速度源：车机表显（点切 GPS）", Ui.GREEN, false);
        speedBtn.setOnClickListener(v -> toggleSpeedSource());
        content.addView(speedBtn, Ui.ml(this, dp(16), dp(10), dp(16), 0));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button evaLive = Ui.button(this, "★ EVA 实时投屏", Ui.GREEN, true);
        evaLive.setOnClickListener(v -> startEvaLiveGated());
        row.addView(evaLive, Ui.row1(this, 0));
        Button evaBtn = Ui.button(this, "EVA 投屏(静态)", Ui.GREEN, false);
        evaBtn.setOnClickListener(v -> startEvaStaticGated());
        row.addView(evaBtn, Ui.row1(this, dp(8)));
        content.addView(row, Ui.ml(this, dp(16), dp(8), dp(16), 0));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        Button mirrorBtn = Ui.button(this, "📱 手机投屏到仪表", Ui.PINK, true);
        mirrorBtn.setOnClickListener(v -> toggleScreenMirror());
        row2.addView(mirrorBtn, Ui.row1(this, 0));
        Button adjustBtn = Ui.button(this, "🎛 画面调节", Ui.CYAN, false);
        adjustBtn.setOnClickListener(v -> showMirrorAdjustDialog());
        row2.addView(adjustBtn, Ui.row1(this, dp(8)));
        content.addView(row2, Ui.ml(this, dp(16), dp(8), dp(16), 0));
    }

    private void buildCloudTab(LinearLayout content) {
        content.addView(dashHeader());
        LinearLayout card = Ui.card(this);
        card.addView(Ui.section(this, "CLOUD · 账号 / 车辆"));
        kv(card, "车辆", prefs.getString("bleName", "?"));
        kv(card, "BLE MAC", prefs.getString("bleMac", "?"));
        kv(card, "登录", "已登录（本机缓存）");
        content.addView(card, Ui.ml(this, dp(16), dp(6), dp(16), 0));

        Button unbind = Ui.button(this, "退出登录（清除本机车辆与登录信息）", Ui.RED, false);
        unbind.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("要清除本机保存的车辆与登录信息吗？（下次需要重新登录）")
                .setPositiveButton("清除", (d, w) -> { prefs.edit().clear().apply(); ble.stop(); showLogin(); })
                .setNegativeButton("取消", null).show());
        content.addView(unbind, Ui.ml(this, dp(16), dp(10), dp(16), 0));

        Button manual = Ui.button(this, "手动 BLE 密码", Ui.MUTED, false);
        manual.setOnClickListener(v -> showManualBleDialog());
        content.addView(manual, Ui.ml(this, dp(16), dp(8), dp(16), 0));
    }

    /** 加载原版「点晴仪表」主题演示包（WebView，视觉 1:1 还原） */
    private void showWebUi() {
        root.removeAllViews();
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackground(Ui.pageBg(this));
        LinearLayout topbar = new LinearLayout(this);
        topbar.setOrientation(LinearLayout.HORIZONTAL);
        topbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        topbar.setPadding(dp(14), dp(10), dp(14), dp(6));
        Button back = Ui.button(this, "← 返回", Ui.ACCENT, false);
        back.setOnClickListener(v -> { curTab = 4; showDash(); });
        topbar.addView(back, new LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView tv = Ui.text(this, "点晴界面 · 原版主题演示包（按钮为演示）", 12, Ui.MUTED, false);
        tv.setPadding(dp(10), 0, 0, 0);
        topbar.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        outer.addView(topbar);
        android.webkit.WebView wv = new android.webkit.WebView(this);
        webView = wv;
        wv.addJavascriptInterface(new NxtWebBridge(), "NXT");
        wv.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public void onPageFinished(android.webkit.WebView view, String url) {
                try {
                    java.io.InputStream in = getAssets().open("theme/bridge.js");
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096]; int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    in.close();
                    view.evaluateJavascript(bo.toString("UTF-8"), null);
                    updateWebView();
                } catch (Exception ignored) {}
            }
        });
        android.webkit.WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        wv.setBackgroundColor(Color.parseColor("#DCE8F5"));
        outer.addView(wv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(outer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        wv.loadUrl("file:///android_asset/theme/index.html");
    }

    private class NxtWebBridge {
        @android.webkit.JavascriptInterface public void eva() { runOnUiThread(() -> ble.startEvaCompatTest()); }
        @android.webkit.JavascriptInterface public void mirror() { runOnUiThread(() -> toggleScreenMirror()); }
        @android.webkit.JavascriptInterface public void exitCast() { runOnUiThread(() -> ble.exitProjection()); }
        @android.webkit.JavascriptInterface public void tip(String m) { runOnUiThread(() -> toast(m)); }
    }

    private void updateWebView() {
        if (webView == null) return;
        try {
            boolean conn = lastState.contains("已连接") || lastState.contains("握手成功");
            String js = "window.__dshSet && window.__dshSet({soc:" + liveSocV + ",odo:" + liveMilV
                    + ",speed:" + liveSpeedV + ",connected:" + conn + "})";
            webView.evaluateJavascript(js, null);
        } catch (Exception ignored) {}
    }

    private void buildMeTab(LinearLayout content) {
        content.addView(dashHeader());
        Button webBtn = Ui.button(this, "🎨 点晴界面（原版主题演示）", Ui.PURPLE, false);
        webBtn.setOnClickListener(v -> showWebUi());
        content.addView(webBtn, Ui.ml(this, dp(16), dp(8), dp(16), 0));

        Button aiBtn = Ui.button(this, "🤖 AI 助手（ChatGPT）", Ui.GREEN, false);
        aiBtn.setOnClickListener(v -> showAiDialog());
        content.addView(aiBtn, Ui.ml(this, dp(16), dp(8), dp(16), 0));

        LinearLayout card = Ui.card(this);
        card.addView(Ui.section(this, "ABOUT"));
        kv(card, "应用", "手机仪表 v18.2");
        kv(card, "协议", "BLE 20 / BLE 21（新世代）");
        kv(card, "主题", "点晴亮色 · 浅色玻璃风");
        content.addView(card, Ui.ml(this, dp(16), dp(10), dp(16), 0));

        LinearLayout logCard = Ui.card(this);
        logCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout logHead = new LinearLayout(this);
        logHead.setOrientation(LinearLayout.HORIZONTAL);
        logHead.setGravity(android.view.Gravity.CENTER_VERTICAL);
        logHead.addView(Ui.section(this, "运行日志"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final ScrollView logSv = new ScrollView(this);
        logView = Ui.mono(this, "", 9, Ui.MUTED, false);
        logView.setMovementMethod(new ScrollingMovementMethod());
        logView.setTextIsSelectable(true);
        logSv.addView(logView);
        logSv.setVisibility(View.GONE);

        Button logToggle = Ui.button(this, "展开", Ui.CYAN, false);
        logToggle.setOnClickListener(v -> {
            boolean show = logSv.getVisibility() == View.GONE;
            logSv.setVisibility(show ? View.VISIBLE : View.GONE);
            logToggle.setText(show ? "收起" : "展开");
        });
        logHead.addView(logToggle);
        Button copy = Ui.button(this, "复制", Ui.AMBER, false);
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("niu-log", logBuf.toString()));
            toast("日志已复制");
        });
        logHead.addView(copy);
        Button clear = Ui.button(this, "清空", Ui.MUTED, false);
        clear.setOnClickListener(v -> { logBuf.setLength(0); logView.setText(""); });
        logHead.addView(clear);
        logCard.addView(logHead, Ui.ml(this, 0, 0, 0, dp(4)));
        logCard.addView(logSv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(140)));
        content.addView(logCard, Ui.ml(this, dp(16), dp(10), dp(16), dp(6)));
    }

private void ensurePermsThenConnect() {
        List<String> need = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 31) {
            addIfMissing(need, Manifest.permission.BLUETOOTH_SCAN);
            addIfMissing(need, Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            addIfMissing(need, Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (need.isEmpty()) { startBle(); return; }
        requestPermissions(need.toArray(new String[0]), REQ_PERM);
    }

    private void addIfMissing(List<String> need, String perm) {
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) need.add(perm);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_LOC) {
            for (int i = 0; i < perms.length; i++) {
                if (res[i] == PackageManager.PERMISSION_GRANTED) { startGps(); return; }
            }
            toast("没有定位权限，GPS 速度不可用（仍可用车机速度）");
            return;
        }
        if (req != REQ_PERM) return;
        for (int i = 0; i < perms.length; i++) {
            if (res[i] != PackageManager.PERMISSION_GRANTED) {
                appendLog("❌ 权限被拒绝：" + perms[i]);
                toast("需要蓝牙权限才能连车");
                return;
            }
        }
        startBle();
    }

    /** 切换速度源：车机(BLE) ↔ GPS */
    private void toggleSpeedSource() {
        if (gpsMode) {
            gpsMode = false;
            stopGps();
            if (eva != null) { if (bleSpeed >= 0) eva.setSpeed(bleSpeed); eva.setSpeedSource("BLE"); }
            if (speedBtn != null) speedBtn.setText("速度源：车机表显（点切 GPS）");
            toast("速度源：车机表显");
            appendLog("速度源切换 → 车机表显(BLE)");
            return;
        }
        gpsMode = true;
        if (speedBtn != null) speedBtn.setText("速度源：GPS 实测（点切车机）");
        appendLog("速度源切换 → GPS 实测");
        toast("速度源：GPS（正在获取定位…）");
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
        } else {
            startGps();
        }
    }

    private void startGps() {
        if (locMgr == null) locMgr = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
        if (locMgr == null) { toast("定位服务不可用"); return; }
        if (!locMgr.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)) {
            toast("请打开手机定位(GPS)开关");
            appendLog("⚠️ 系统定位(GPS)未开启");
            return;
        }
        try {
            if (locL != null) locMgr.removeUpdates(locL);
            locL = new android.location.LocationListener() {
                @Override public void onLocationChanged(android.location.Location location) {
                    if (location == null) return;
                    float kmh;
                    if (location.hasSpeed()) {
                        kmh = location.getSpeed() * 3.6f;
                    } else {
                        kmh = 0f;
                    }
                    long now = System.currentTimeMillis();
                    gpsKmh = kmh;
                    gpsAt = now;
                    if (gpsMode) {
                        if (eva != null) { eva.setSpeed(Math.round(kmh)); eva.setSpeedSource("GPS"); }
                    }
                }
                @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) {}
                @Override public void onProviderEnabled(String provider) {}
                @Override public void onProviderDisabled(String provider) {}
            };
            locMgr.requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, 500L, 0f, locL);
            appendLog("GPS 速度已开启（每 0.5 秒更新）");
        } catch (Exception e) {
            appendLog("GPS 启动失败：" + e);
            toast("GPS 启动失败：" + e.getMessage());
        }
    }

    private void stopGps() {
        try {
            if (locMgr != null && locL != null) locMgr.removeUpdates(locL);
        } catch (Exception ignored) {}
    }

    private void startBle() {
        if (!ble.bluetoothOn()) { toast("请先打开手机蓝牙"); return; }
        String mac = prefs.getString("bleMac", "");
        String name = prefs.getString("bleName", "");
        String pwd = prefs.getString("blePwd", "");
        if (pwd.length() != 16) { toast("本机没有有效 BLE 密码，请退出登录重新绑定"); return; }
        appendLog("开始连接：" + name + " / " + mac);
        ble.start(mac, name, pwd, prefs.getString("bleAes", ""));
    }

    // ------------------------------------------------------------------ BleLink.Listener

    @Override public void onLog(String line) { appendLog(line); }

    @Override public void onState(String state) {
        lastState = state;
        updateWebView();
        if (statusView != null) {
            statusView.setText(state);
            boolean ok = state.contains("已连接") || state.contains("握手成功") || state.contains("就绪");
            boolean bad = state.contains("失败") || state.contains("断开") || state.contains("拒绝") || state.contains("超时");
            int col = ok ? Ui.GREEN : (bad ? Ui.RED : Ui.AMBER);
            statusView.setTextColor(col);
            statusView.setBackground(Ui.round(this, Color.parseColor("#CCFFFFFF"), col, 20, 1.4f));
        }
        if (eva != null) eva.setState(state, state.contains("握手成功") || state.contains("已连接"));
    }

    @Override public void onReady() {
        appendLog("✅ 数据通道就绪");
        toast("握手成功，开始读数据");
    }

    @Override public void onField(LinkedHashMap<String, String> fields) {
        if (statusView != null) statusView.setText("已连接 · 实时数据更新中");
        for (String k : fields.keySet()) {
            String v = fields.get(k);
            try {
                if (k.equals("db_speed")) {
                    bleSpeed = (int) Double.parseDouble(v);
                    liveSpeedV = bleSpeed;
                    if (!gpsMode || gpsKmh < 0 || System.currentTimeMillis() - gpsAt > 4000) {
                        if (eva != null) { eva.setSpeed(bleSpeed); eva.setSpeedSource("BLE"); }
                    }
                }
                else if (k.equals("db_bat_soc") || k.equals("bms_soc_rt")) {
                    int socV = (int) Double.parseDouble(v);
                    if (eva != null) { eva.setSoc(socV); eva.setVoltageEstimate(socV); }
                    liveSocV = socV;
                    liveVoltV = 63.0 + 19.0 * Math.min(100, Math.max(0, socV)) / 100.0;
                }
                else if (k.equals("db_mileage")) {
                    long mv = (long) Double.parseDouble(v);
                    if (eva != null) eva.setMileage(mv);
                    liveMilV = mv;
                }
                else if (k.equals("bms_c_cur_rt")) {
                    int cv = (int) Double.parseDouble(v);
                    if (eva != null) eva.setCurrent(cv);
                    liveCurV = cv;
                }
            } catch (Exception ignored) {}
        }
        BleLink.setLive(liveSpeedV, liveSocV, liveVoltV, liveMilV, liveCurV);
        ble.onLiveData();
        updateWebView();
    }

    @Override public void onFrame(String kind, String hex, String plain) {
        if (kind.equals("rx")) return; // 太吵，只记关键帧
        appendLog("[帧] " + hex + (plain != null ? "  → " + plain : ""));
    }

    @Override public void onError(String msg) {
        appendLog("❌ " + msg);
    }

    // ------------------------------------------------------------------ 工具

    private String lastLogLine = null;
    private boolean uiRefreshPending = false;
    private java.io.File logFile = null;
    /** 把日志同时写进文件，方便用 adb 拉取（无线调试也能拉） */
    private void writeLogToFile(String line) {
        try {
            if (logFile == null) {
                java.io.File dir = getExternalFilesDir(null);
                if (dir == null) return;
                logFile = new java.io.File(dir, "eva_log.txt");
            }
            if (logFile.length() > 2_000_000) {
                //noinspection ResultOfMethodCallIgnored
                logFile.delete();
            }
            String ts = new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
                    .format(new java.util.Date());
            java.io.FileWriter fw = new java.io.FileWriter(logFile, true);
            fw.write(ts + "  " + line + "\n");
            fw.flush();
            fw.close();
        } catch (Exception ignored) {
        }
    }

    private void appendLog(String line) {
        if (line != null && line.equals(lastLogLine)) return;   // 连续相同不再重复
        lastLogLine = line;
        writeLogToFile(line);
        logBuf.append(line).append('\n');
        if (logBuf.length() > 30000) logBuf.delete(0, 15000);
        if (logView != null) {
            if (!uiRefreshPending) {
                uiRefreshPending = true;
                logView.postDelayed(() -> {
                    uiRefreshPending = false;
                    logView.setText(logBuf.toString());
                }, 120);
            }
        }
    }

    /** 高级兜底：台式机那边取到 16 位 BLE 密码后，直接填进来，跳过登录。 */
    private void showManualBleDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);
        EditText pwdIn = new EditText(this);
        pwdIn.setHint("16 位 BLE 密码");
        pwdIn.setTextColor(Color.WHITE);
        pwdIn.setHintTextColor(Ui.DIM);
        box.addView(pwdIn);
        EditText nameIn = new EditText(this);
        nameIn.setHint("设备名（可留空，会扫描 NIU 开头的设备）");
        nameIn.setTextColor(Color.WHITE);
        nameIn.setHintTextColor(Ui.DIM);
        box.addView(nameIn);
        new AlertDialog.Builder(this)
                .setTitle("手动输入 BLE 密码")
                .setMessage("在小牛 App 的『我的 → 设置』里看不到这个密码，它由云端下发；\n"
                        + "如果手机端登录不上，可以在电脑上跑「登录写法探测」取到它，再填到这里。")
                .setView(box)
                .setPositiveButton("保存并进入", (d, w) -> {
                    String p = pwdIn.getText().toString().trim();
                    if (p.length() != 16) { toast("BLE 密码必须是 16 位，现在是 " + p.length() + " 位"); return; }
                    prefs.edit()
                            .putBoolean("bound", true)
                            .putString("account", prefs.getString("account", ""))
                            .putString("blePwd", p)
                            .putString("bleName", nameIn.getText().toString().trim())
                            .putString("bleMac", "")
                            .remove("blockUntil")
                            .apply();
                    showDash();
                    appendLog("已手动保存 BLE 密码（16 位），可以连车了");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 冷却期间禁用登录按钮并显示倒计时。 */
    private void startCooldownCountdown(Button login, TextView status) {
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable tick = new Runnable() {
            @Override public void run() {
                long left = prefs.getLong("blockUntil", 0) - System.currentTimeMillis();
                if (left <= 0) {
                    login.setEnabled(true);
                    status.setText("可以重新登录了（建议先在官方 App 里确认密码）");
                    return;
                }
                login.setEnabled(false);
                long s = left / 1000;
                status.setText("风控冷却中：" + (s / 60) + " 分 " + (s % 60) + " 秒后才能再登录");
                h.postDelayed(this, 1000);
            }
        };
        h.post(tick);
    }

    private static String maskAccount(String a) {
        if (a == null || a.length() <= 4) return "****";
        return a.substring(0, Math.min(3, a.length())) + "****" + a.substring(a.length() - 2);
    }

    /** 去掉空格/横线/+86/86 前缀，避免"看着一样但查不到"。 */
    private static String normalizeAccount(String raw) {
        if (raw == null) return "";
        String s = Cloud.toHalfWidth(raw).trim().replace(" ", "").replace("-", "").replace("－", "");
        if (s.startsWith("+86")) s = s.substring(3);
        else if (s.startsWith("+")) s = s.substring(1);
        else if (s.length() == 13 && s.startsWith("86") && s.substring(2).matches("\\d{11}")) s = s.substring(2);
        return s;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && getCurrentFocus() != null) imm.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ble != null) ble.stop();
    }
}
