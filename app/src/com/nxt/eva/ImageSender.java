package com.nxt.eva;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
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

    /** 编码实时 EVA 图（控制在 maxBytes 内：优先质量 55，逐级降低） */
    public static byte[] liveJpeg(int speed, int soc, double voltageEst, long mileage, int current, int maxBytes) {
        Bitmap bmp = renderEvaLive(speed, soc, voltageEst, mileage, current);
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
        int cnt = (jpeg.length + CHUNK - 1) / CHUNK;
        int sum16 = 0;
        for (byte b : jpeg) sum16 = (sum16 + (b & 0xFF)) & 0xFFFF;
        String h1 = "1201" + "0101" + String.format(Locale.US, "%04X", cnt) + String.format(Locale.US, "%04X", sum16) + "0000000000000000";
        String h2 = "1202" + "0101" + "0159" + "00FF" + String.format(Locale.US, "%08X", jpeg.length) + "00010000";
        return new String[]{h1, h2};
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
