package com.nxt.eva;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 统一「点晴仪表 · 浅色玻璃」风格 UI 工具（无 XML，全部代码生成） */
public final class Ui {

    public static final int BG0 = Color.parseColor("#C3D6EB");
    public static final int BG1 = Color.parseColor("#F9FBFD");
    public static final int CARD = Color.parseColor("#B8FFFFFF");
    public static final int CARD2 = Color.parseColor("#D9FFFFFF");
    public static final int STROKE = Color.parseColor("#F2FFFFFF");
    public static final int ACCENT = Color.parseColor("#2E4A6C");
    public static final int PURPLE = Color.parseColor("#5A4B9C");
    public static final int PINK = Color.parseColor("#9B4F86");
    public static final int GREEN = Color.parseColor("#1F7A5C");
    public static final int CYAN = Color.parseColor("#1F6E9E");
    public static final int AMBER = Color.parseColor("#A56A1A");
    public static final int RED = Color.parseColor("#C0392B");
    public static final int TEXT = Color.parseColor("#1B2838");
    public static final int MUTED = Color.parseColor("#5D6C80");
    public static final int DIM = Color.parseColor("#8E9BAD");
    public static final int GLASS = Color.parseColor("#CCFFFFFF");

    private static Typeface speedTf;

    private Ui() {}

    /** NXT Speed 字体（Barlow Condensed ExtraBold Italic）—— 大数字/标题用 */
    public static Typeface speedType(Context c) {
        if (speedTf == null) {
            try { speedTf = Typeface.createFromAsset(c.getAssets(), "BarlowCondensed-ExtraBoldItalic.ttf"); }
            catch (Exception e) { speedTf = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC); }
        }
        return speedTf;
    }

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static GradientDrawable round(Context c, int fill, int stroke, float radiusDp, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, radiusDp));
        g.setColor(fill);
        if (strokeDp > 0) g.setStroke(dp(c, strokeDp), stroke);
        return g;
    }

    public static GradientDrawable grad(Context c, int c1, int c2, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable gradV(Context c, int c1, int c2) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{c1, c2});
        return g;
    }

    /** 页面背景：晴空浅色渐变（#c3d6eb → #d9e6f4 → #ecf3fa → #f9fbfd） */
    public static GradientDrawable pageBg(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#C3D6EB"), Color.parseColor("#D9E6F4"),
                        Color.parseColor("#ECF3FA"), Color.parseColor("#F9FBFD")});
        return g;
    }

    public static Drawable pressable(Drawable bg, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), bg, null);
    }

    /** 统一按钮：primary=墨蓝渐变胶囊，其它=白色玻璃胶囊 + 主题色字 */
    public static Button button(Context c, String label, int accent, boolean primary) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 48));
        b.setMinimumHeight(dp(c, 48));
        b.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        b.setStateListAnimator(null);
        if (primary) {
            b.setBackground(pressable(grad(c, ACCENT, Color.parseColor("#50739B"), 24), Color.parseColor("#33FFFFFF")));
            b.setTextColor(Color.WHITE);
        } else {
            b.setBackground(pressable(round(c, GLASS, STROKE, 24, 1.2f), Color.parseColor("#332E4A6C")));
            b.setTextColor(accent);
        }
        return b;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setLineSpacing(dp(c, 2), 1f);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    /** NXT Speed 字体文本（数字/大标题） */
    public static TextView speedText(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, color, true);
        t.setTypeface(speedType(c));
        t.setLetterSpacing(0.02f);
        return t;
    }

    public static TextView mono(Context c, String s, float sp, int color, boolean bold) {
        TextView t = text(c, s, sp, color, bold);
        t.setTypeface(Typeface.create(Typeface.MONOSPACE, bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    /** 玻璃卡片容器（圆角 22dp、白玻璃、白描边、柔和阴影） */
    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        l.setBackground(round(c, CARD, STROKE, 22, 1.4f));
        l.setElevation(dp(c, 3));
        return l;
    }

    /** 小标题（section） */
    public static TextView section(Context c, String s) {
        TextView t = mono(c, s.toUpperCase(), 11, MUTED, true);
        t.setLetterSpacing(0.12f);
        return t;
    }

    public static EditText edit(Context c, String hint, boolean password) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(DIM);
        e.setTextColor(TEXT);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        e.setSingleLine(true);
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setBackground(round(c, CARD2, Color.parseColor("#9FB8D0"), 16, 1.0f));
        if (password) {
            e.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        return e;
    }

    /** 圆形图标按钮（浅色玻璃风） */
    public static Button circleButton(Context c, String icon, int accent, boolean filled) {
        Button b = new Button(c);
        b.setText(icon);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        b.setPadding(0, 0, 0, 0);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        if (filled) {
            g.setColors(new int[]{ACCENT, blend(accent)});
            b.setTextColor(Color.WHITE);
        } else {
            g.setColor(GLASS);
            g.setStroke(dp(c, 1.4f), Color.parseColor("#C7D9EA"));
            b.setTextColor(accent);
        }
        b.setBackground(pressable(g, Color.parseColor("#332E4A6C")));
        return b;
    }

    private static int blend(int c) {
        int r = Math.min(255, (int) (Color.red(c) * 0.55 + 255 * 0.35));
        int g = Math.min(255, (int) (Color.green(c) * 0.55 + 255 * 0.35));
        int bl = Math.min(255, (int) (Color.blue(c) * 0.55 + 255 * 0.35));
        return Color.rgb(r, g, bl);
    }

    /** 徽标/胶囊标签（白玻璃 + 彩色字） */
    public static TextView chip(Context c, String s, int color, int textColor) {
        TextView t = text(c, s, 11, textColor, true);
        t.setPadding(dp(c, 12), dp(c, 5), dp(c, 12), dp(c, 5));
        t.setBackground(round(c, GLASS, STROKE, 20, 1.2f));
        return t;
    }

    public static android.view.View space(Context c, float dpVal) {
        android.view.View v = new android.view.View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, dpVal)));
        return v;
    }

    /** LayoutParams：match_parent 宽 + 上下左右 margin */
    public static LinearLayout.LayoutParams ml(Context c, int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    /** 等宽一行按钮的 LayoutParams（weight=1） */
    public static LinearLayout.LayoutParams row1(Context c, int leftMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(leftMargin, 0, 0, 0);
        return lp;
    }
}
