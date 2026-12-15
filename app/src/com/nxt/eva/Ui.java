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

/** 统一的 EVA 霓虹风格 UI 工具（无 XML，全部代码生成） */
public final class Ui {

    public static final int BG0 = Color.parseColor("#06020D");
    public static final int BG1 = Color.parseColor("#140828");
    public static final int CARD = Color.parseColor("#130A24");
    public static final int CARD2 = Color.parseColor("#1B1032");
    public static final int STROKE = Color.parseColor("#2E1B4D");
    public static final int PURPLE = Color.parseColor("#B026FF");
    public static final int PINK = Color.parseColor("#FF3D9A");
    public static final int GREEN = Color.parseColor("#39FF14");
    public static final int CYAN = Color.parseColor("#00E5FF");
    public static final int AMBER = Color.parseColor("#FFC400");
    public static final int RED = Color.parseColor("#FF2D55");
    public static final int TEXT = Color.parseColor("#F0EAFA");
    public static final int MUTED = Color.parseColor("#A390C2");
    public static final int DIM = Color.parseColor("#5E4A7A");

    private Ui() {}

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

    public static Drawable pressable(Drawable bg, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), bg, null);
    }

    /** 统一按钮：primary=渐变实心，其它=描边幽灵按钮 */
    public static Button button(Context c, String label, int accent, boolean primary) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 46));
        b.setMinimumHeight(dp(c, 46));
        b.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        b.setStateListAnimator(null);
        if (primary) {
            b.setBackground(pressable(grad(c, accent, PINK, 14), Color.parseColor("#55FFFFFF")));
            b.setTextColor(Color.parseColor("#0A0416"));
        } else {
            b.setBackground(pressable(round(c, Color.parseColor("#1B1030"), accent, 14, 1.1f), Color.parseColor("#33FFFFFF")));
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

    public static TextView mono(Context c, String s, float sp, int color, boolean bold) {
        TextView t = text(c, s, sp, color, bold);
        t.setTypeface(Typeface.create(Typeface.MONOSPACE, bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    /** 卡片容器（圆角、描边、内边距） */
    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        l.setBackground(round(c, CARD, STROKE, 18, 1.0f));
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
        e.setBackground(round(c, CARD2, STROKE, 13, 1.0f));
        if (password) {
            e.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        return e;
    }

    /** 圆形图标按钮（EVA 风格，用于车辆控制栏） */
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
            g.setColors(new int[]{accent, blend(accent)});
            b.setTextColor(Color.parseColor("#0A0416"));
        } else {
            g.setColor(Color.parseColor("#150B2B"));
            g.setStroke(dp(c, 1.6f), accent);
            b.setTextColor(accent);
        }
        b.setBackground(pressable(g, Color.parseColor("#44FFFFFF")));
        return b;
    }

    private static int blend(int c) {
        int r = Math.min(255, (int) (Color.red(c) * 0.55 + 255 * 0.35));
        int g = Math.min(255, (int) (Color.green(c) * 0.55 + 255 * 0.35));
        int bl = Math.min(255, (int) (Color.blue(c) * 0.55 + 255 * 0.35));
        return Color.rgb(r, g, bl);
    }

    /** 徽标/胶囊标签 */
    public static TextView chip(Context c, String s, int color, int textColor) {
        TextView t = text(c, s, 11, textColor, true);
        t.setPadding(dp(c, 12), dp(c, 5), dp(c, 12), dp(c, 5));
        t.setBackground(round(c, Color.parseColor("#1B1030"), color, 20, 1.2f));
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
