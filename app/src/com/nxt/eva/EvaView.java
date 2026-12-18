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
 * 「点晴仪表」浅色玻璃风仪表盘：浅蓝渐变底 + 墨蓝强调色 + Barlow Condensed 大数字。
 * 左侧速度弧形表，右侧电量/电压/里程/电流。
 */
public class EvaView extends View {

    private static final int BG_TOP = Color.parseColor("#F5FAFF");
    private static final int BG_BOT = Color.parseColor("#DCE9F7");
    private static final int ACCENT = Color.parseColor("#2E4A6C");
    private static final int ACCENT2 = Color.parseColor("#50739B");
    private static final int GREEN = Color.parseColor("#1F7A5C");
    private static final int CYAN = Color.parseColor("#1F6E9E");
    private static final int AMBER = Color.parseColor("#A56A1A");
    private static final int RED = Color.parseColor("#C0392B");
    private static final int MUTED = Color.parseColor("#5D6C80");
    private static final int DIM = Color.parseColor("#8E9BAD");
    private static final int LINE = Color.parseColor("#D3E1EF");
    private static final int TRACK = Color.parseColor("#D9E5F2");
    private static final int INK = Color.parseColor("#1B2838");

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
        Typeface speedTf = Ui.speedType(getContext());

        // 背景：浅蓝渐变
        p.setShader(new LinearGradient(0, 0, 0, h, BG_TOP, BG_BOT, Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(0, 0, w, h), dp(22), dp(22), p);
        p.setShader(null);

        // 顶部：标签
        p.setTypeface(speedTf);
        p.setTextSize(dp(17));
        p.setColor(ACCENT);
        c.drawText("NXT SPEED", dp(24), dp(38), p);

        // 顶部：状态
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextSize(dp(11));
        String st = "● " + stateText;
        int stCol = linked ? GREEN : AMBER;
        p.setColor(stCol);
        c.drawText(st, w - dp(22) - p.measureText(st), dp(34), p);

        // 分隔线
        p.setColor(LINE);
        p.setStrokeWidth(dp(1));
        c.drawLine(dp(22), dp(48), w - dp(22), dp(48), p);

        // ---------------- 左侧：速度弧形表 ----------------
        float cx = w * 0.32f, cy = h * 0.60f;
        float radius = Math.min(w * 0.26f, h * 0.34f);
        RectF arcRect = new RectF(cx - radius, cy - radius, cx + radius, cy + radius);
        float startAngle = 135f;
        float maxSpeed = 60f;

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(9));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(TRACK);
        c.drawArc(arcRect, startAngle, 270f, false, p);

        float frac = Math.max(0f, Math.min(1f, speed / maxSpeed));
        if (frac > 0.005f) {
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeWidth(dp(9));
            glow.setStrokeCap(Paint.Cap.ROUND);
            glow.setShader(new LinearGradient(cx - radius, cy + radius, cx + radius, cy - radius,
                    ACCENT, ACCENT2, Shader.TileMode.CLAMP));
            glow.setShadowLayer(dp(6), 0, 0, Color.parseColor("#552E4A6C"));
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
            p.setColor(t <= speed ? ACCENT : DIM);
            c.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                    cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, p);
        }
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStyle(Paint.Style.FILL);

        // 速度大数字（NXT Speed 字体）
        String sp = String.valueOf(speed);
        p.setTypeface(speedTf);
        p.setTextSize(dp(80));
        p.setColor(INK);
        float spW = p.measureText(sp);
        c.drawText(sp, cx - spW / 2f, cy + dp(22), p);

        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(11));
        p.setColor(MUTED);
        String unit = "KM/H · " + speedSource;
        c.drawText(unit, cx - p.measureText(unit) / 2f, cy + dp(42), p);

        // ---------------- 右侧：电池 / 里程 / 电流 ----------------
        float rx = w * 0.62f;
        float rw = w - rx - dp(22);

        // 电量
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(10));
        p.setColor(DIM);
        c.drawText("BATTERY", rx, h * 0.36f - dp(44), p);

        p.setTypeface(speedTf);
        p.setTextSize(dp(52));
        int socCol = soc < 0 ? DIM : (soc <= 15 ? RED : (soc <= 35 ? AMBER : GREEN));
        String socStr = soc >= 0 ? String.valueOf(soc) : "--";
        p.setColor(socCol);
        c.drawText(socStr, rx, h * 0.36f, p);
        float socW = p.measureText(socStr);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextSize(dp(15));
        p.setColor(MUTED);
        c.drawText("%", rx + socW + dp(4), h * 0.36f, p);

        // 电量条
        float barY = h * 0.42f;
        RectF barBg = new RectF(rx, barY, rx + rw, barY + dp(7));
        p.setColor(TRACK);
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
        p.setTypeface(speedTf);
        p.setTextSize(dp(24));
        p.setColor(AMBER);
        c.drawText(voltageText, rx, h * 0.60f, p);

        // 里程
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(10));
        p.setColor(DIM);
        c.drawText("ODO · KM", rx, h * 0.76f - dp(23), p);
        p.setTypeface(speedTf);
        p.setTextSize(dp(24));
        p.setColor(ACCENT);
        String milVal = mileage >= 0 ? String.valueOf(mileage) : "--";
        c.drawText(milVal, rx, h * 0.76f, p);

        // 电流
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(10));
        p.setColor(DIM);
        c.drawText("CURRENT · A", rx, h * 0.92f - dp(23), p);
        p.setTypeface(speedTf);
        p.setTextSize(dp(24));
        p.setColor(CYAN);
        String curVal = current >= 0 ? String.valueOf(current) : "--";
        c.drawText(curVal, rx, h * 0.92f, p);

        // 底部
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp(9));
        p.setColor(DIM);
        c.drawText("BLE · SECURE LINK", dp(22), h - dp(18), p);
        String tag = "NXT · 手机仪表";
        c.drawText(tag, w - dp(22) - p.measureText(tag), h - dp(18), p);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
}
