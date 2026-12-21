package com.nxt.eva;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/**
 * EVA 初号机风格的仪表盘：深紫黑底 + 霓虹紫/绿，左侧速度弧形表，右侧电量/里程/电流。
 */
public class EvaView extends View {

    private static final int BG_TOP = Color.parseColor("#140A2A");
    private static final int BG_BOT = Color.parseColor("#05010C");
    private static final int PURPLE = Color.parseColor("#B026FF");
    private static final int GREEN = Color.parseColor("#39FF14");
    private static final int CYAN = Color.parseColor("#00E5FF");
    private static final int AMBER = Color.parseColor("#FFC400");
    private static final int RED = Color.parseColor("#FF2D55");
    private static final int GRID = Color.parseColor("#22103A");
    private static final int MUTED = Color.parseColor("#A390C2");
    private static final int DIM = Color.parseColor("#5E4A7A");

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int speed = 0;
    private int soc = -1;
    private long mileage = -1;
    private int current = -1;
    private String stateText = "未连接";
    private boolean linked = false;
    private String voltageText = "--";
    private String voltageLabel = "VOLTAGE · V";
    private boolean voltageEst = true;
    private String speedSource = "BLE";
    private boolean asukaTheme = false;
    private android.graphics.Bitmap asukaBmp;

    public void setAsukaTheme(boolean b) { if (asukaTheme != b) { asukaTheme = b; invalidate(); } }

    public EvaView(Context c) { super(c); }
    public EvaView(Context c, AttributeSet a) { super(c, a); }

    public void setSpeed(int v) { speed = v; invalidate(); }
    public void setSoc(int v) { soc = v; invalidate(); }
    public void setMileage(long v) { mileage = v; invalidate(); }
    public void setCurrent(int v) { current = v; invalidate(); }
    public void setState(String s, boolean ok) { stateText = s; linked = ok; invalidate(); }

    /** 估算电压：NXT 玩家版 72V 铅酸，按电量线性估：满 ≈82V、空 ≈63V（标注“≈”） */
    public void setVoltageEstimate(int socPct) {
        if (socPct < 0) { voltageText = "--"; voltageLabel = "VOLTAGE · V"; }
        else {
            double v = 63.0 + 19.0 * Math.min(100, Math.max(0, socPct)) / 100.0;
            voltageText = String.format(java.util.Locale.US, "≈%.1f", v);
            voltageLabel = "VOLTAGE · V (估)";
        }
        voltageEst = true;
        invalidate();
    }

    /** 实测电压（以后从 BMS 读到真值时用） */
    /** 速度来源标注：BLE（车机表显）/ GPS（实测） */
    public void setSpeedSource(String src) {
        if (src == null) src = "BLE";
        if (!src.equals(speedSource)) { speedSource = src; invalidate(); }
    }

    public void setVoltage(double v) {
        if (v <= 0) { voltageText = "--"; voltageLabel = "VOLTAGE · V"; }
        else {
            voltageText = String.format(java.util.Locale.US, "%.1f", v);
            voltageLabel = "VOLTAGE · V";
        }
        voltageEst = false;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        if (asukaTheme) { drawAsuka(c, w, h); return; }

        // 背景渐变
        p.setShader(new LinearGradient(0, 0, w, h, BG_TOP, BG_BOT, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // 网格
        p.setColor(GRID);
        p.setStrokeWidth(1f);
        for (int x = 0; x < w; x += dp(26)) c.drawLine(x, 0, x, h, p);
        for (int y = 0; y < h; y += dp(26)) c.drawLine(0, y, w, y, p);

        // 外框
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.2f));
        p.setColor(PURPLE);
        c.drawRoundRect(new RectF(dp(8), dp(8), w - dp(8), h - dp(8)), dp(16), dp(16), p);
        p.setStyle(Paint.Style.FILL);

        // 顶部：标签
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(dp(11));
        p.setColor(PURPLE);
        c.drawText("EVA-01 // UNIT-01", dp(22), dp(34), p);

        // 顶部：状态
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextSize(dp(11));
        String st = "● " + stateText;
        int stCol = linked ? GREEN : AMBER;
        p.setColor(stCol);
        c.drawText(st, w - dp(22) - p.measureText(st), dp(34), p);

        // 分隔线
        p.setColor(Color.parseColor("#3A2360"));
        p.setStrokeWidth(dp(1));
        c.drawLine(dp(22), dp(46), w - dp(22), dp(46), p);

        // ---------------- 左侧：速度弧形表 ----------------
        float cx = w * 0.32f, cy = h * 0.60f;
        float radius = Math.min(w * 0.26f, h * 0.34f);
        RectF arcRect = new RectF(cx - radius, cy - radius, cx + radius, cy + radius);
        float startAngle = 135f;
        float maxSpeed = 60f;

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(9));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(Color.parseColor("#241340"));
        c.drawArc(arcRect, startAngle, 270f, false, p);

        float frac = Math.max(0f, Math.min(1f, speed / maxSpeed));
        if (frac > 0.005f) {
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeWidth(dp(9));
            glow.setStrokeCap(Paint.Cap.ROUND);
            glow.setShader(new LinearGradient(cx - radius, cy + radius, cx + radius, cy - radius,
                    GREEN, CYAN, Shader.TileMode.CLAMP));
            glow.setShadowLayer(dp(12), 0, 0, GREEN);
            c.drawArc(arcRect, startAngle, 270f * frac, false, glow);
            glow.clearShadowLayer();
            glow.setShader(null);
        }

        // 刻度
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.2f));
        p.setStrokeCap(Paint.Cap.BUTT);
        for (int t = 0; t <= 60; t += 10) {
            double a = Math.toRadians(startAngle + 270.0 * t / 60.0);
            float r1 = radius - dp(18), r2 = radius - dp(13);
            p.setColor(t <= speed ? Color.parseColor("#7CFFB2") : DIM);
            c.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                    cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, p);
        }
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStyle(Paint.Style.FILL);

        // 速度大数字（带辉光）
        String sp = String.valueOf(speed);
        glow.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        glow.setTextSize(dp(74));
        glow.setColor(GREEN);
        glow.setShadowLayer(dp(16), 0, 0, GREEN);
        float spW = glow.measureText(sp);
        c.drawText(sp, cx - spW / 2f, cy + dp(20), glow);
        glow.clearShadowLayer();

        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(11));
        p.setColor(MUTED);
        String unit = "KM/H · " + speedSource;
        c.drawText(unit, cx - p.measureText(unit) / 2f, cy + dp(42), p);

        // ---------------- 右侧：电池 / 里程 / 电流 ----------------
        float rx = w * 0.62f;
        float rw = w - rx - dp(22);

        // 电量
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(dp(46));
        int socCol = soc < 0 ? DIM : (soc <= 15 ? RED : (soc <= 35 ? AMBER : GREEN));
        String socStr = soc >= 0 ? String.valueOf(soc) : "--";
        p.setColor(socCol);
        c.drawText(socStr, rx, h * 0.36f, p);
        float socW = p.measureText(socStr);
        p.setTextSize(dp(15));
        p.setColor(MUTED);
        c.drawText("%", rx + socW + dp(4), h * 0.36f, p);

        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(10));
        p.setColor(DIM);
        c.drawText("BATTERY", rx, h * 0.36f - dp(42), p);

        // 电量条
        float barY = h * 0.42f;
        RectF barBg = new RectF(rx, barY, rx + rw, barY + dp(7));
        p.setColor(Color.parseColor("#241340"));
        c.drawRoundRect(barBg, dp(4), dp(4), p);
        if (soc >= 0) {
            RectF barFg = new RectF(rx, barY, rx + rw * Math.max(0f, Math.min(1f, soc / 100f)), barY + dp(7));
            p.setColor(socCol);
            c.drawRoundRect(barFg, dp(4), dp(4), p);
        }

        // 电压
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(10));
        p.setColor(DIM);
        c.drawText(voltageLabel, rx, h * 0.60f - dp(23), p);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(dp(19));
        p.setColor(Color.parseColor("#FFD54F"));
        c.drawText(voltageText, rx, h * 0.60f, p);

        // 里程
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(dp(19));
        p.setColor(Color.parseColor("#CDB6FF"));
        String milVal = mileage >= 0 ? String.valueOf(mileage) : "--";
        c.drawText(milVal, rx, h * 0.76f, p);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(10));
        p.setColor(DIM);
        c.drawText("ODO · KM", rx, h * 0.76f - dp(23), p);

        // 电流
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(dp(19));
        p.setColor(CYAN);
        String curVal = current >= 0 ? String.valueOf(current) : "--";
        c.drawText(curVal, rx, h * 0.92f, p);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(10));
        p.setColor(DIM);
        c.drawText("CURRENT · A", rx, h * 0.92f - dp(23), p);

        // 底部
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL));
        p.setTextSize(dp(9));
        p.setColor(DIM);
        c.drawText("BLE 20 · AES-128-ECB · SECURE LINK", dp(22), h - dp(18), p);
        String tag = "NERV // 01";
        c.drawText(tag, w - dp(22) - p.measureText(tag), h - dp(18), p);
    }

    private android.graphics.Bitmap asukaBitmap() {
        if (asukaBmp == null) {
            java.io.InputStream in = null;
            try {
                in = getContext().getAssets().open("eva02.png");
                asukaBmp = android.graphics.BitmapFactory.decodeStream(in);
            } catch (Exception e) { asukaBmp = null; }
            finally { try { if (in != null) in.close(); } catch (Exception ignored) {} }
        }
        return asukaBmp;
    }

    /** 明日香 · 贰号机 主题（橙红配色 + 角色图） */
    private void drawAsuka(Canvas c, int w, int h) {
        p.setShader(new LinearGradient(0, 0, w, h, Color.parseColor("#2A090C"), Color.parseColor("#0A0203"), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        p.setColor(Color.parseColor("#22FF5A1F"));
        c.drawRect(0, 0, w * 0.55f, h, p);

        android.graphics.Bitmap bm = asukaBitmap();
        if (bm != null) {
            float ah = h * 0.74f;
            float aw = ah * bm.getWidth() / (float) bm.getHeight();
            float ax = w - aw - dp(4), ay = h - ah - dp(2);
            android.graphics.Paint bp = new android.graphics.Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(bm, null, new RectF(ax, ay, ax + aw, ay + ah), bp);
        }

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.3f));
        p.setColor(Color.parseColor("#FF5A1F"));
        c.drawRoundRect(new RectF(dp(8), dp(8), w - dp(8), h - dp(8)), dp(16), dp(16), p);
        p.setStyle(Paint.Style.FILL);

        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextSize(dp(14));
        p.setColor(Color.parseColor("#FF6A2A"));
        c.drawText("明日香 · 贰号机", dp(22), dp(33), p);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(dp(8));
        p.setColor(Color.parseColor("#B98A6E"));
        c.drawText("ASUKA // UNIT-02", dp(22), dp(45), p);

        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextSize(dp(10));
        String st = "● " + stateText;
        p.setColor(linked ? Color.parseColor("#FFB43C") : Color.parseColor("#FF5A1F"));
        c.drawText(st, w - dp(22) - p.measureText(st), dp(33), p);

        p.setColor(Color.parseColor("#55FF5A1F"));
        p.setStrokeWidth(dp(1));
        c.drawLine(dp(22), dp(54), w - dp(22), dp(54), p);

        String sp = String.valueOf(speed);
        glow.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        glow.setTextSize(dp(78));
        glow.setColor(Color.parseColor("#FFF1E2"));
        glow.setShadowLayer(dp(14), 0, 0, Color.parseColor("#CCFF5A1F"));
        c.drawText(sp, dp(22), h * 0.53f, glow);
        glow.clearShadowLayer();
        float spW = glow.measureText(sp);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(dp(13));
        p.setColor(Color.parseColor("#FFB43C"));
        c.drawText("KM/H", dp(22) + spW + dp(8), h * 0.53f, p);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL));
        p.setTextSize(dp(8));
        p.setColor(Color.parseColor("#B98A6E"));
        c.drawText("SPEED · " + speedSource, dp(24), h * 0.53f + dp(14), p);

        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextSize(dp(9));
        p.setColor(Color.parseColor("#B98A6E"));
        c.drawText("BATTERY", dp(24), h * 0.72f, p);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(dp(34));
        p.setColor(Color.parseColor("#FFB43C"));
        String socStr = soc >= 0 ? String.valueOf(soc) : "--";
        c.drawText(socStr, dp(22), h * 0.85f, p);
        float socW = p.measureText(socStr);
        p.setTextSize(dp(14));
        p.setColor(Color.parseColor("#FF6A2A"));
        c.drawText("%", dp(24) + socW, h * 0.85f, p);

        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL));
        p.setTextSize(dp(8));
        p.setColor(Color.parseColor("#B98A6E"));
        String sub = voltageText + "V  ·  ODO " + (mileage >= 0 ? String.valueOf(mileage) : "--")
                + "  ·  " + (current >= 0 ? current + "A" : "--A");
        c.drawText(sub, dp(24), h - dp(16), p);
        String tag = "NERV // 02";
        c.drawText(tag, w - dp(22) - p.measureText(tag), h - dp(16), p);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
}
