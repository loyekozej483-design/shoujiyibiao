package com.nxt.eva;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.RectF;
import android.graphics.Typeface;
import java.util.Locale;

import java.io.ByteArrayOutputStream;

/**
 * 图像推屏协议（逆向自官方 App 抓包）：
 *
 *   块 value = 0x04 | 块号(u32 BE) | 数据长度(u16 BE) | 数据(≤501B) | 校验(1B)
 *   校验 = (type + idx + len 字节 + 数据) 全部字节之和 & 0xFF
 *   JPEG 尺寸 345x255，官方每块约 3-4KB、约每 2 秒一帧
 */
public final class ImageSender {

    public static final int W = 345;
    public static final int H = 255;
    /** 每块最大 JPEG 数据字节数 */
    public static final int CHUNK = 501;

    /** 明日香主题开关（由 MainActivity 按主题设置） */
    public static volatile boolean asukaMode = false;
    private static android.content.Context castCtx;
    private static Bitmap asukaCastBmp;

    public static void setCastContext(android.content.Context c) { castCtx = c; }

    private static Bitmap asukaCastBitmap() {
        if (asukaCastBmp == null && castCtx != null) {
            try {
                java.io.InputStream in = castCtx.getAssets().open("eva02.png");
                asukaCastBmp = android.graphics.BitmapFactory.decodeStream(in);
                in.close();
            } catch (Exception e) { asukaCastBmp = null; }
        }
        return asukaCastBmp;
    }

    /** 明日香 · 贰号机 主题的实时投屏图（345×255） */
    public static Bitmap renderAsukaCast(int speed, int soc, double voltageEst, long mileage, int current) {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.rgb(20, 4, 7));
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.argb(30, 255, 90, 31));
        c.drawRect(0, 0, W * 0.56f, H, p);

        Bitmap ab = asukaCastBitmap();
        if (ab != null) {
            Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            float ah = H * 0.94f;
            float aw = ah * ab.getWidth() / (float) ab.getHeight();
            float ax = W - aw - 1, ay = H - ah;
            c.drawBitmap(ab, null, new RectF(ax, ay, ax + aw, ay + ah), bp);
        }

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f);
        p.setColor(Color.rgb(255, 90, 31));
        c.drawRoundRect(new RectF(2, 2, W - 2, H - 2), 10, 10, p);
        p.setStyle(Paint.Style.FILL);

        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextSize(15f);
        p.setColor(Color.rgb(255, 106, 42));
        c.drawText("明日香 · 贰号机", 14, 26, p);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(8f);
        p.setColor(Color.rgb(185, 138, 110));
        c.drawText("ASUKA // UNIT-02", 14, 38, p);
        String clock = new java.text.SimpleDateFormat("HH:mm", Locale.US).format(new java.util.Date());
        p.setTextSize(10f);
        p.setColor(Color.rgb(255, 180, 60));
        c.drawText(clock, W - 14 - p.measureText(clock), 26, p);

        p.setTextSize(62f);
        p.setColor(Color.rgb(255, 241, 226));
        String sp = String.valueOf(speed);
        c.drawText(sp, 12, 120, p);
        float spW = p.measureText(sp);
        p.setTextSize(13f);
        p.setColor(Color.rgb(255, 180, 60));
        c.drawText("KM/H", 18 + spW + 5, 112, p);

        p.setTextSize(30f);
        int socCol = soc <= 15 ? Color.rgb(255, 90, 31) : Color.rgb(255, 180, 60);
        p.setColor(socCol);
        c.drawText(soc >= 0 ? soc + "%" : "--%", 190, 78, p);

        p.setTextSize(14f);
        p.setColor(Color.rgb(255, 214, 170));
        c.drawText(voltageEst > 0 ? String.format(Locale.US, "%.1fV", voltageEst) : "--V", 190, 102, p);
        p.setColor(Color.rgb(255, 180, 60));
        c.drawText("ODO " + (mileage >= 0 ? String.valueOf(mileage) : "--"), 190, 126, p);
        c.drawText("CUR " + (current >= 0 ? String.valueOf(current) : "--") + "A", 190, 150, p);

        p.setTextSize(8f);
        p.setColor(Color.rgb(185, 138, 110));
        c.drawText("BLE · SECURE LINK", 14, H - 8, p);
        String tag = "NERV // 02";
        c.drawText(tag, W - 14 - p.measureText(tag), H - 8, p);
        return bmp;
    }


    // ---------------- 实时 EVA 画面（345×255，数据来自 BLE） ----------------

    public static Bitmap renderEvaLive(int speed, int soc, double voltageEst, long mileage, int current) {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.rgb(8, 4, 16));
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        // 顶部：EVA-01 + 时钟（用来核对延迟）
        p.setTextSize(11f);
        p.setColor(Color.rgb(57, 255, 20));
        c.drawText("EVA-01", 14, 24, p);
        String clock = new java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(new java.util.Date());
        p.setColor(Color.rgb(176, 38, 255));
        float cw = p.measureText(clock);
        c.drawText(clock, W - 14 - cw, 24, p);

        // 大速度
        p.setTextSize(58f);
        p.setColor(Color.rgb(57, 255, 20));
        String sp = String.valueOf(speed);
        c.drawText(sp, 16, 116, p);
        float spW = p.measureText(sp);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextSize(12f);
        p.setColor(Color.rgb(163, 144, 194));
        c.drawText("KM/H", 20 + spW + 8, 112, p);

        // 电量（右列）
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(30f);
        int socCol = soc < 0 ? Color.rgb(94, 74, 122) : (soc <= 15 ? Color.rgb(255, 45, 85) : (soc <= 35 ? Color.rgb(255, 196, 0) : Color.rgb(57, 255, 20)));
        p.setColor(socCol);
        c.drawText(soc >= 0 ? (soc + "%") : "--%", 196, 74, p);
        p.setColor(Color.rgb(36, 19, 64));
        c.drawRect(196, 84, 331, 90, p);
        if (soc >= 0) {
            p.setColor(socCol);
            c.drawRect(196, 84, 196 + 135f * Math.max(0f, Math.min(100, soc)) / 100f, 90, p);
        }

        // 电压 / 里程 / 电流
        p.setTextSize(17f);
        p.setColor(Color.rgb(255, 213, 79));
        c.drawText(voltageEst > 0 ? String.format(Locale.US, "%.1fV", voltageEst) : "--", 196, 126, p);
        p.setColor(Color.rgb(205, 182, 255));
        c.drawText("ODO " + (mileage >= 0 ? String.valueOf(mileage) : "--"), 196, 162, p);
        p.setColor(Color.rgb(0, 229, 255));
        c.drawText("CUR " + (current >= 0 ? String.valueOf(current) : "--") + "A", 196, 198, p);

        return bmp;
    }

    /** 把任意图铺满裁切成 345×255（背景用） */
    public static Bitmap coverToFrame(Bitmap src) {
        if (src == null) return null;
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setFilterBitmap(true);
        int bw = src.getWidth(), bh = src.getHeight();
        float aspect = W / (float) H;
        float nw, nh;
        if (bw / (float) bh > aspect) { nh = bh; nw = bh * aspect; }
        else { nw = bw; nh = bw / aspect; }
        float left = (bw - nw) / 2f, top = (bh - nh) / 2f;
        c.drawBitmap(src, new Rect(Math.round(left), Math.round(top), Math.round(left + nw), Math.round(top + nh)),
                new RectF(0, 0, W, H), p);
        return out;
    }

    /** 实时数据 + 自定义背景：背景图（345×255）上叠数据，带黑描边保证可读 */
    public static Bitmap renderLiveOnBg(Bitmap bg, int speed, int soc, double voltageEst, long mileage, int current) {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setFilterBitmap(true);
        if (bg != null) c.drawBitmap(bg, 0, 0, p);
        else c.drawColor(Color.rgb(8, 4, 16));
        // 压暗 + 上下暗带，保证文字可读
        p.setFilterBitmap(false);
        p.setColor(Color.argb(70, 0, 0, 0));
        c.drawRect(0, 0, W, H, p);
        p.setColor(Color.argb(130, 0, 0, 0));
        c.drawRect(0, 0, W, 32, p);
        c.drawRect(0, H - 34, W, H, p);

        p.setShadowLayer(4f, 0f, 0f, Color.BLACK);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(11f);
        p.setColor(Color.WHITE);
        c.drawText("XING08", 14, 21, p);
        String clock = new java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(new java.util.Date());
        p.setColor(Color.rgb(255, 214, 102));
        float cw = p.measureText(clock);
        c.drawText(clock, W - 14 - cw, 21, p);

        p.setTextSize(56f);
        p.setColor(Color.WHITE);
        String sp = String.valueOf(speed);
        c.drawText(sp, 16, 118, p);
        float spW = p.measureText(sp);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextSize(12f);
        p.setColor(Color.rgb(225, 225, 225));
        c.drawText("KM/H", 20 + spW + 8, 114, p);

        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(30f);
        int socCol = soc < 0 ? Color.rgb(190, 190, 190) : (soc <= 15 ? Color.rgb(255, 70, 90) : (soc <= 35 ? Color.rgb(255, 200, 0) : Color.rgb(90, 255, 130)));
        p.setColor(socCol);
        c.drawText(soc >= 0 ? (soc + "%") : "--%", 196, 74, p);
        p.setColor(Color.argb(150, 0, 0, 0));
        c.drawRect(196, 84, 331, 92, p);
        if (soc >= 0) {
            p.setColor(socCol);
            c.drawRect(196, 84, 196 + 135f * Math.max(0f, Math.min(100, soc)) / 100f, 92, p);
        }
        p.setTextSize(17f);
        p.setColor(Color.rgb(255, 220, 100));
        c.drawText(voltageEst > 0 ? String.format(Locale.US, "%.1fV", voltageEst) : "--", 196, 128, p);
        p.setColor(Color.rgb(240, 240, 240));
        c.drawText("ODO " + (mileage >= 0 ? String.valueOf(mileage) : "--"), 196, 164, p);
        p.setColor(Color.rgb(0, 235, 255));
        c.drawText("CUR " + (current >= 0 ? String.valueOf(current) : "--") + "A", 196, 200, p);
        return bmp;
    }

    /** 编码「实时数据 + 自定义背景」图 */
    public static byte[] liveBgJpeg(Bitmap bg, int speed, int soc, double voltageEst, long mileage, int current, int maxBytes) {
        Bitmap bmp = renderLiveOnBg(bg, speed, soc, voltageEst, mileage, current);
        byte[] out = null;
        for (int q = 45; q >= 15; q -= 5) {
            out = toJpeg(bmp, q);
            if (out.length <= maxBytes) break;
        }
        bmp.recycle();
        return out;
    }

    /** 编码实时 EVA 图（控制在 maxBytes 内：优先质量 55，逐级降低） */
    public static byte[] liveJpeg(int speed, int soc, double voltageEst, long mileage, int current, int maxBytes) {
        Bitmap bmp = asukaMode ? renderAsukaCast(speed, soc, voltageEst, mileage, current) : renderEvaLive(speed, soc, voltageEst, mileage, current);
        byte[] out = null;
        for (int q = 40; q >= 15; q -= 5) {
            out = toJpeg(bmp, q);
            if (out.length <= maxBytes) break;
        }
        bmp.recycle();
        return out;
    }

    /** 图像元数据头明文（1201 块数/字节和，1202 宽高/长度） */
    public static String[] headerPlains(byte[] jpeg) {
        return headerPlains(jpeg, W, H);
    }

    /** 可指定宽高的头（实验：看仪表是否按头里的宽高放大图像区） */
    public static String[] headerPlains(byte[] jpeg, int w, int h) {
        int cnt = (jpeg.length + CHUNK - 1) / CHUNK;
        int sum16 = 0;
        for (byte b : jpeg) sum16 = (sum16 + (b & 0xFF)) & 0xFFFF;
        String h1 = "1201" + "0101" + String.format(Locale.US, "%04X", cnt) + String.format(Locale.US, "%04X", sum16) + "0000000000000000";
        String h2 = "1202" + "0101" + String.format(Locale.US, "%04X", w) + String.format(Locale.US, "%04X", h)
                + String.format(Locale.US, "%08X", jpeg.length) + "00010000";
        return new String[]{h1, h2};
    }


    // ---------------- 自定义图片投屏 ----------------

    /** 把任意图片按「画面调节」参数（整屏/铺满、缩放、位移、旋转、镜像、亮度）画成 345×255 */
    public static Bitmap fitToFrame(Bitmap src) {
        if (src == null) return null;
        int w = src.getWidth(), h = src.getHeight();
        Matrix m = new Matrix();
        if (MirrorCfg.rot != 0) m.postRotate(MirrorCfg.rot);
        if (MirrorCfg.flipH) m.postScale(-1f, 1f);
        Bitmap base = m.isIdentity() ? src : Bitmap.createBitmap(src, 0, 0, w, h, m, true);
        int bw = base.getWidth(), bh = base.getHeight();
        // 两步缩放：大图先缩到目标 2 倍左右再绘制，减少锯齿/发糊
        float needPx = 2f * Math.max(W, H);
        float srcMax = Math.max(bw, bh);
        if (srcMax > needPx) {
            float k = needPx / srcMax;
            base = Bitmap.createScaledBitmap(base, Math.max(1, Math.round(bw * k)), Math.max(1, Math.round(bh * k)), true);
            bw = base.getWidth(); bh = base.getHeight();
        }
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setFilterBitmap(true);
        if (MirrorCfg.brightness != 0) {
            float f = 1f + MirrorCfg.brightness / 100f;
            ColorMatrix cm = new ColorMatrix(new float[]{
                    f, 0, 0, 0, 0,
                    0, f, 0, 0, 0,
                    0, 0, f, 0, 0,
                    0, 0, 0, 1, 0});
            p.setColorFilter(new ColorMatrixColorFilter(cm));
        }
        c.drawColor(Color.rgb(6, 3, 12));
        float zoom = Math.max(0.2f, Math.min(3f, MirrorCfg.zoom));
        float udx = MirrorCfg.dx, udy = MirrorCfg.dy;
        if (MirrorCfg.fit) {
            float ss = Math.min(W / (float) bw, H / (float) bh) * zoom;
            float dw = bw * ss, dh = bh * ss;
            float left = (W - dw) / 2f + udx * W;
            float top = (H - dh) / 2f + udy * H;
            c.drawBitmap(base, new Rect(0, 0, bw, bh), new RectF(left, top, left + dw, top + dh), p);
        } else {
            float aspect = W / (float) H;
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
            c.drawBitmap(base, new Rect(Math.round(cx - cw / 2f), Math.round(cy - ch / 2f),
                            Math.round(cx + cw / 2f), Math.round(cy + ch / 2f)),
                    new RectF(0, 0, W, H), p);
        }
        return out;
    }

    /** 编码自定义图片（静态图，质量优先：q 95→20，尽量贴着 maxBytes 上限） */
    public static byte[] encodeCastImage(Bitmap frame, int maxBytes) {
        if (frame == null) return null;
        byte[] best = null;
        for (int q = 95; q >= 20; q -= 5) {
            byte[] t = toJpeg(frame, q);
            if (t == null) continue;
            if (best == null || t.length < best.length) best = t;
            if (t.length <= maxBytes) { best = t; break; }
        }
        return best;
    }

    /** 生成一张 EVA 风格测试图 */
    public static Bitmap renderTest() {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.rgb(8, 4, 16));

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3f);
        p.setColor(Color.rgb(150, 60, 255));
        c.drawRect(2, 2, W - 2, H - 2, p);

        p.setStrokeWidth(1f);
        p.setColor(Color.rgb(45, 22, 70));
        for (int x = 40; x < W; x += 40) c.drawLine(x, 3, x, H - 3, p);
        for (int y = 40; y < H; y += 40) c.drawLine(3, y, W - 3, y, p);

        p.setStyle(Paint.Style.FILL);
        p.setTextSize(40f);
        p.setColor(Color.rgb(57, 255, 20));
        c.drawText("EVA-01", 16, 60, p);

        p.setTextSize(16f);
        p.setColor(Color.rgb(200, 170, 255));
        c.drawText("NIU NXT // IMAGE TEST", 18, 88, p);

        p.setTextSize(72f);
        p.setColor(Color.WHITE);
        c.drawText("0", 20, 195, p);
        p.setTextSize(20f);
        p.setColor(Color.rgb(57, 255, 20));
        c.drawText("km/h", 80, 180, p);

        p.setTextSize(13f);
        p.setColor(Color.rgb(160, 130, 190));
        c.drawText("BLE 512 · 501B/chunk", 18, H - 16, p);
        return bmp;
    }

    public static byte[] toJpeg(Bitmap bmp, int quality) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos);
        return bos.toByteArray();
    }

    /** 压缩到不超过 maxBytes 的最大质量 */
    public static byte[] jpegUnder(int maxBytes) {
        Bitmap bmp = renderTest();
        byte[] jpeg = null;
        for (int q = 85; q >= 15; q -= 10) {
            jpeg = toJpeg(bmp, q);
            if (jpeg.length <= maxBytes) break;
        }
        bmp.recycle();
        return jpeg;
    }

    /** 生成全部图像块（value 数组），header+数据+校验 */
    public static byte[][] buildFrames(byte[] jpeg) {
        int total = (jpeg.length + CHUNK - 1) / CHUNK;
        byte[][] frames = new byte[total][];
        for (int i = 0; i < total; i++) {
            int from = i * CHUNK;
            int to = Math.min(jpeg.length, from + CHUNK);
            int n = to - from;
            byte[] v = new byte[1 + 4 + 2 + n + 1];
            v[0] = 0x04;
            v[1] = (byte) ((i >>> 24) & 0xFF);
            v[2] = (byte) ((i >>> 16) & 0xFF);
            v[3] = (byte) ((i >>> 8) & 0xFF);
            v[4] = (byte) (i & 0xFF);
            v[5] = (byte) ((n >>> 8) & 0xFF);
            v[6] = (byte) (n & 0xFF);
            System.arraycopy(jpeg, from, v, 7, n);
            int sum = 0;
            for (int k = 0; k < v.length - 1; k++) sum += v[k] & 0xFF;
            v[v.length - 1] = (byte) (sum & 0xFF);
            frames[i] = v;
        }
        return frames;
    }


    /** 读入图片文件，用手机系统编码器（Skia）重编码成 JPEG，控制体积 */
    public static byte[] encodeFromFile(String path, int maxBytes) {
        Bitmap src = android.graphics.BitmapFactory.decodeFile(path);
        if (src == null) return null;
        Bitmap bmp = src;
        if (src.getWidth() != W || src.getHeight() != H) {
            bmp = Bitmap.createScaledBitmap(src, W, H, true);
        }
        byte[] out = null;
        for (int q = 70; q >= 10; q -= 5) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, q, bos);
            out = bos.toByteArray();
            if (out.length <= maxBytes) break;
        }
        if (bmp != src) bmp.recycle();
        src.recycle();
        return out;
    }


    /** 调试：把 Skia 编码结果按不同质量存盘，便于和官方 JPEG 对比 */
    public static String dumpEncodings(String dirPath) {
        StringBuilder sb = new StringBuilder();
        Bitmap src = android.graphics.BitmapFactory.decodeFile(
                new java.io.File(dirPath, "eva.png").getAbsolutePath());
        if (src == null) return "eva.png 解码失败";
        Bitmap bmp = src;
        if (src.getWidth() != W || src.getHeight() != H) {
            bmp = Bitmap.createScaledBitmap(src, W, H, true);
        }
        try {
            for (int q = 60; q <= 82; q += 1) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, q, bos);
                byte[] data = bos.toByteArray();
                java.io.FileOutputStream fos =
                        new java.io.FileOutputStream(new java.io.File(dirPath, "enc_q" + q + ".jpg"));
                fos.write(data);
                fos.close();
                sb.append("q").append(q).append("=").append(data.length).append(" ");
            }
        } catch (Exception e) {
            sb.append("ERR:").append(e);
        }
        if (bmp != src) bmp.recycle();
        src.recycle();
        return sb.toString();
    }


    /** 按固定质量编码（官方 App 用质量 70，量化表与仪表期望完全一致） */
    public static byte[] encodeFromFileQ(String path, int quality) {
        Bitmap src = android.graphics.BitmapFactory.decodeFile(path);
        if (src == null) return null;
        Bitmap bmp = src;
        if (src.getWidth() != W || src.getHeight() != H) {
            bmp = Bitmap.createScaledBitmap(src, W, H, true);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos);
        if (bmp != src) bmp.recycle();
        src.recycle();
        return bos.toByteArray();
    }


    /** 把 Bitmap 按指定质量编码成 JPEG（与官方 App 相同的 Skia 编码器） */
    public static byte[] encodeBitmapQ(Bitmap bmp, int quality) {
        if (bmp == null) return null;
        Bitmap b = bmp;
        if (bmp.getWidth() != W || bmp.getHeight() != H) {
            b = Bitmap.createScaledBitmap(bmp, W, H, true);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, quality, bos);
        if (b != bmp) b.recycle();
        return bos.toByteArray();
    }

    public static String lastInfo = "";
}
