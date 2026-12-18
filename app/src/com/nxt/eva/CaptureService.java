package com.nxt.eva;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;

import java.nio.ByteBuffer;

/**
 * 手机屏幕投屏到仪表：MediaProjection 采集 → 旋转(竖屏转横向) + 裁切铺满 345×255 → JPEG → 仪表图像协议。
 * 监听屏幕旋转：横屏时重建采集尺寸（横向），保证“横屏内容横着显示”。
 */
public class CaptureService extends Service {

    public static volatile boolean running = false;
    private static final String CH = "eva_capture";
    private static final int NOTIF_ID = 1001;
    private static final int SHORT_CAP = 600;      // 采集短边（更高，缩小时更锐利）
    private static final int MAX_JPEG = 3500;      // 单帧上限（≈7 块）
    private static final long MIN_FRAME_MS = 330;  // 限速 ~3fps，防止仪表端积压（延迟）

    private MediaProjection mp;
    private ImageReader reader;
    private VirtualDisplay vd;
    private HandlerThread ht;
    private Handler h;
    private int capW, capH;
    private boolean curLandscape;
    private DisplayManager dmgr;
    private DisplayManager.DisplayListener dispListener;

    private Bitmap out;
    private Canvas oc;
    private Paint op;
    private long lastSend = 0;
    private long lastLog = 0;
    private int frames = 0;
    private int curQ = 32;
    private long lastSig = 0L;
    private byte[] lastJpg = null;

    public static void start(Context c, int code, Intent data) {
        Intent i = new Intent(c, CaptureService.class);
        i.putExtra("code", code);
        i.putExtra("data", data);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    public static void stop(Context c) {
        try { c.stopService(new Intent(c, CaptureService.class)); } catch (Exception ignored) {}
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        int code = intent.getIntExtra("code", 0);
        Intent data;
        if (Build.VERSION.SDK_INT >= 33) data = intent.getParcelableExtra("data", Intent.class);
        else data = intent.getParcelableExtra("data");
        if (data == null) { stopSelf(); return START_NOT_STICKY; }
        try {
            startForegroundCompat();
        addKeepOnOverlay();
            ht = new HandlerThread("eva-capture");
            ht.start();
            h = new Handler(ht.getLooper());

            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            mp = mpm.getMediaProjection(code, data);
            if (mp == null) { Log.e("EvaCapture", "getMediaProjection null"); stopSelf(); return START_NOT_STICKY; }

            if (Build.VERSION.SDK_INT >= 34) {
                mp.registerCallback(new MediaProjection.Callback() {
                    @Override public void onStop() { stopSelf(); }
                }, h);
            }

            curLandscape = isLandscapeNow();
            buildCapture();

            // 监听旋转：横屏/竖屏切换时重建采集尺寸
            dmgr = (DisplayManager) getSystemService(DISPLAY_SERVICE);
            dispListener = new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int displayId) {}
                @Override public void onDisplayRemoved(int displayId) {}
                @Override public void onDisplayChanged(int displayId) {
                    if (displayId != Display.DEFAULT_DISPLAY) return;
                    h.post(() -> {
                        boolean ls = isLandscapeNow();
                        if (ls != curLandscape) {
                            curLandscape = ls;
                            Log.i("EvaCapture", "orientation -> " + (ls ? "landscape" : "portrait"));
                            rebuildRotation();
                        }
                    });
                }
            };
            dmgr.registerDisplayListener(dispListener, h);
            running = true;
            Log.i("EvaCapture", "started " + capW + "x" + capH);
        } catch (Exception e) {
            Log.e("EvaCapture", "start failed", e);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private boolean isLandscapeNow() {
        try {
            Display d = dmgr != null ? dmgr.getDisplay(Display.DEFAULT_DISPLAY)
                    : ((DisplayManager) getSystemService(DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
            if (d == null) return false;
            int rot = d.getRotation();
            return rot == android.view.Surface.ROTATION_90 || rot == android.view.Surface.ROTATION_270;
        } catch (Exception e) {
            return false;
        }
    }

    private void logApp(String msg) {
        try {
            if (BleLink.INSTANCE != null) BleLink.INSTANCE.logFromService(msg);
        } catch (Exception ignored) {}
    }

    /** 屏幕旋转：先建新采集，成功后再切换（失败则保留旧的，绝不黑屏） */
    private void rebuildRotation() {
        try {
            DisplayManager dm = (DisplayManager) getSystemService(DISPLAY_SERVICE);
            Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
            Point real = new Point();
            d.getRealSize(real);
            int longSide = Math.max(real.x, real.y), shortSide = Math.min(real.x, real.y);
            float aspect = longSide / (float) shortSide;
            int nw, nh;
            if (curLandscape) { nh = SHORT_CAP; nw = Math.round(SHORT_CAP * aspect); }
            else { nw = SHORT_CAP; nh = Math.round(SHORT_CAP * aspect); }

            ImageReader nr = ImageReader.newInstance(nw, nh, PixelFormat.RGBA_8888, 2);
            nr.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override public void onImageAvailable(ImageReader r) {
                    Image img = null;
                    try {
                        img = r.acquireLatestImage();
                        if (img == null) return;
                        handleImage(img);
                    } catch (Exception e) {
                        Log.w("EvaCapture", "frame err: " + e);
                    } finally {
                        if (img != null) { try { img.close(); } catch (Exception ignored) {} }
                    }
                }
            }, h);
            final ImageReader oldReader = reader;
            final int oldW = capW, oldH = capH;
            capW = nw; capH = nh;
            boolean switched = false;
            if (vd != null) {
                try {
                    vd.setSurface(nr.getSurface());
                    vd.resize(nw, nh, getResources().getDisplayMetrics().densityDpi);
                    switched = true;
                } catch (Exception e) {
                    logApp("⚠ 旋转切换 surface 失败，重建虚拟屏：" + e);
                }
            }
            if (!switched) {
                try { if (vd != null) vd.release(); } catch (Exception ignored) {}
                vd = null;
                DisplayMetrics dm2 = getResources().getDisplayMetrics();
                vd = mp.createVirtualDisplay("eva-mirror", nw, nh, dm2.densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, nr.getSurface(), null, h);
            }
            reader = nr;
            if (oldReader != null) { try { oldReader.close(); } catch (Exception ignored) {} }
            logApp("🔄 屏幕方向切换 → " + (curLandscape ? "横屏" : "竖屏") + "（采集 " + nw + "×" + nh + "，原 " + oldW + "×" + oldH + "）");
        } catch (Exception e) {
            logApp("⚠ 旋转重建采集失败（保留旧采集）：" + e);
        }
    }

    /** 按当前屏幕方向建立 ImageReader + VirtualDisplay */
    private void buildCapture() {
        try {
            DisplayManager dm = (DisplayManager) getSystemService(DISPLAY_SERVICE);
            Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
            Point real = new Point();
            d.getRealSize(real);
            int longSide = Math.max(real.x, real.y), shortSide = Math.min(real.x, real.y);
            float aspect = longSide / (float) shortSide;
            if (curLandscape) { capH = SHORT_CAP; capW = Math.round(SHORT_CAP * aspect); }
            else { capW = SHORT_CAP; capH = Math.round(SHORT_CAP * aspect); }

            if (vd != null) { try { vd.release(); } catch (Exception ignored) {} vd = null; }
            if (reader != null) { try { reader.close(); } catch (Exception ignored) {} reader = null; }

            reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override public void onImageAvailable(ImageReader r) {
                    Image img = null;
                    try {
                        img = r.acquireLatestImage();
                        if (img == null) return;
                        handleImage(img);
                    } catch (Exception e) {
                        Log.w("EvaCapture", "frame err: " + e);
                    } finally {
                        if (img != null) { try { img.close(); } catch (Exception ignored) {} }
                    }
                }
            }, h);
            DisplayMetrics dm2 = getResources().getDisplayMetrics();
            vd = mp.createVirtualDisplay("eva-mirror", capW, capH, dm2.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, h);
        } catch (Exception e) {
            Log.w("EvaCapture", "buildCapture err: " + e);
            logApp("⚠ 建立采集失败：" + e);
        }
    }

    /** 画面变化签名：采样 ~256 个点（够判断静态帧） */
    private long frameSig(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        long s = 1469598103934665603L;
        int stepX = Math.max(1, w / 16), stepY = Math.max(1, h / 16);
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int c = b.getPixel(x, y);
                s = (s ^ (c & 0xFFFFFF)) * 1099511628211L;
            }
        }
        return s;
    }

    private android.view.View keepOnView = null;
    private android.view.WindowManager keepOnWm = null;

    /** 透明 1×1 悬浮窗 + KEEP_SCREEN_ON：切到其他 App（如 CarLife 车机端）时也保持亮屏，MediaProjection 才不断流 */
    private void addKeepOnOverlay() {
        try {
            if (keepOnView != null) return;
            if (!android.provider.Settings.canDrawOverlays(this)) return;
            keepOnWm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            android.view.View v = new android.view.View(this);
            v.setKeepScreenOn(true);
            android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(
                    1, 1,
                    android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    android.graphics.PixelFormat.TRANSLUCENT);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
            keepOnWm.addView(v, lp);
            keepOnView = v;
            logApp("💡 已开启“全局保持亮屏”（切到其他 App 也亮屏）");
        } catch (Exception e) {
            logApp("⚠ 保持亮屏悬浮窗失败：" + e);
        }
    }

    private void removeKeepOnOverlay() {
        try {
            if (keepOnWm != null && keepOnView != null) keepOnWm.removeView(keepOnView);
        } catch (Exception ignored) {}
        keepOnView = null; keepOnWm = null;
    }

    private void startForegroundCompat() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        String ch = CH;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(ch, "EVA 手机投屏", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(c);
        }
        Notification.Builder nb = (Build.VERSION.SDK_INT >= 26)
                ? new Notification.Builder(this, ch) : new Notification.Builder(this);
        nb.setContentTitle("EVA · 手机投屏中").setContentText("正在把手机画面投到仪表")
                .setSmallIcon(android.R.drawable.ic_menu_camera).setOngoing(true);
        Notification n = nb.build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void handleImage(Image img) {
        long now = System.currentTimeMillis();
        if (now - lastSend < MIN_FRAME_MS) return;
        lastSend = now;
        Image.Plane plane = img.getPlanes()[0];
        ByteBuffer buf = plane.getBuffer();
        int w = img.getWidth(), hh = img.getHeight();
        int ps = plane.getPixelStride();
        int rs = plane.getRowStride();
        if (ps <= 0 || rs <= 0) return;
        try {
            Bitmap raw = Bitmap.createBitmap(rs / ps, hh, Bitmap.Config.ARGB_8888);
            raw.copyPixelsFromBuffer(buf);
            Bitmap src = (raw.getWidth() == w) ? raw : Bitmap.createBitmap(raw, 0, 0, w, hh);

            Matrix mtx = new Matrix();
            if (hh > w) mtx.postRotate(-90);        // 采集到的是竖屏 → 转成横向
            Bitmap rot = Bitmap.createBitmap(src, 0, 0, w, hh, mtx, true);

            // 用户手动调节：附加旋转 / 水平镜像
            Matrix um = new Matrix();
            if (MirrorCfg.rot != 0) um.postRotate(MirrorCfg.rot);
            if (MirrorCfg.flipH) um.postScale(-1f, 1f);
            Bitmap base = um.isIdentity() ? rot
                    : Bitmap.createBitmap(rot, 0, 0, rot.getWidth(), rot.getHeight(), um, true);
            int bw = base.getWidth(), bh = base.getHeight();

            if (out == null) {
                out = Bitmap.createBitmap(ImageSender.W, ImageSender.H, Bitmap.Config.ARGB_8888);
                oc = new Canvas(out);
                op = new Paint(Paint.ANTI_ALIAS_FLAG);
                op.setFilterBitmap(true);
            }
            // 亮度
            if (MirrorCfg.brightness != 0) {
                float f = 1f + MirrorCfg.brightness / 100f;
                ColorMatrix cm = new ColorMatrix(new float[]{
                        f, 0, 0, 0, 0,
                        0, f, 0, 0, 0,
                        0, 0, f, 0, 0,
                        0, 0, 0, 1, 0});
                op.setColorFilter(new ColorMatrixColorFilter(cm));
            } else {
                op.setColorFilter(null);
            }
            oc.drawColor(Color.rgb(6, 3, 12));
            float zoom = Math.max(0.2f, Math.min(3f, MirrorCfg.zoom));
            float udx = MirrorCfg.dx, udy = MirrorCfg.dy;
            if (MirrorCfg.fit) {
                // 整屏模式：完整显示（留黑边），可缩放/平移
                float ss = Math.min(ImageSender.W / (float) bw, ImageSender.H / (float) bh) * zoom;
                float dw = bw * ss, dh = bh * ss;
                float left = (ImageSender.W - dw) / 2f + udx * ImageSender.W;
                float top = (ImageSender.H - dh) / 2f + udy * ImageSender.H;
                oc.drawBitmap(base, new Rect(0, 0, bw, bh), new RectF(left, top, left + dw, top + dh), op);
            } else {
                // 铺满模式：居中裁切，可缩放/平移
                float aspect = ImageSender.W / (float) ImageSender.H;
                float nw, nh;
                if (bw / (float) bh > aspect) { nh = bh; nw = bh * aspect; }
                else { nw = bw; nh = bw / aspect; }
                float cw = nw / zoom, ch = nh / zoom;
                if (cw > bw || ch > bh) {
                    float k = Math.min(bw / cw, bh / ch);
                    cw *= k; ch *= k;
                }
                float cx = bw / 2f + udx * bw;
                float cy = bh / 2f + udy * bh;
                cx = Math.max(cw / 2f, Math.min(bw - cw / 2f, cx));
                cy = Math.max(ch / 2f, Math.min(bh - ch / 2f, cy));
                oc.drawBitmap(base, new Rect(Math.round(cx - cw / 2f), Math.round(cy - ch / 2f),
                                Math.round(cx + cw / 2f), Math.round(cy + ch / 2f)),
                        new RectF(0, 0, ImageSender.W, ImageSender.H), op);
            }

            // 画面没变 → 直接复用上一帧（不编码、不重推）
            long sig = frameSig(out);
            if (sig == lastSig && lastJpg != null) {
                BleLink.offerMirrorFrame(lastJpg);
                return;
            }
            lastSig = sig;

            // 自适应质量：从 curQ 往下压（到 q=8 为止），取第一张 <= MAX_JPEG 的；都超就用最小的
            int q = Math.max(8, Math.min(45, curQ));
            byte[] jpg = null;
            while (true) {
                byte[] t = ImageSender.toJpeg(out, q);
                if (t == null) break;
                if (jpg == null || t.length < jpg.length) jpg = t;
                if (t.length <= MAX_JPEG) { jpg = t; break; }
                if (q <= 8) break;
                q = Math.max(8, q - 6);
            }
            curQ = Math.min(45, q + 6);
            if (jpg == null) return;
            lastJpg = jpg;
            BleLink.offerMirrorFrame(jpg);
            BleLink bl = BleLink.INSTANCE;
            if (bl != null) {
                frames++;
                if (now - lastLog > 1500) {
                    lastLog = now;
                    bl.logFromService("📱 手机画面：" + jpg.length + "B / " + ((jpg.length + 500) / 501)
                            + " 块 q=" + curQ + "（已推 " + frames + " 帧，"
                            + (curLandscape ? "横屏" : "竖屏→横向") + "）");
                }
            }
        } catch (Exception e) {
            Log.w("EvaCapture", "encode err: " + e);
        }
    }

    @Override public void onDestroy() {
        removeKeepOnOverlay();
        running = false;
        try { if (dmgr != null && dispListener != null) dmgr.unregisterDisplayListener(dispListener); } catch (Exception ignored) {}
        try { if (vd != null) vd.release(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        try { if (mp != null) mp.stop(); } catch (Exception ignored) {}
        try { if (ht != null) ht.quitSafely(); } catch (Exception ignored) {}
        if (out != null) { try { out.recycle(); } catch (Exception ignored) {} out = null; }
        super.onDestroy();
    }
}
