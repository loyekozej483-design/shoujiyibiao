package com.nxt.eva;

import android.content.Context;
import android.content.SharedPreferences;

/** 手机投屏画面调节参数（全局静态，CaptureService 每帧读取） */
public final class MirrorCfg {
    public static volatile float zoom = 1f;        // 0.2 ~ 3.0，1 = 默认铺满
    public static volatile float dx = 0f;          // -0.5 ~ 0.5（按画面宽/高比例偏移）
    public static volatile float dy = 0f;
    public static volatile int rot = 0;            // 附加旋转 0/90/180/270
    public static volatile boolean flipH = false;  // 水平镜像
    public static volatile int brightness = 0;     // -100 ~ 100
    public static volatile boolean fit = false;    // 测试版：默认铺满（裁切填满）

    private MirrorCfg() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("mirror_cfg", Context.MODE_PRIVATE);
    }

    public static void load(Context c) {
        SharedPreferences p = sp(c);
        // 测试版：旧配置统一重置，默认「铺满」
        if (p.getInt("cfgv", 0) < 3) {
            zoom = 1f; dx = 0f; dy = 0f; rot = 0; flipH = false; brightness = 0; fit = false;
            p.edit().putInt("cfgv", 3).apply();
            save(c);
            return;
        }
        zoom = p.getFloat("zoom", 1f);
        dx = p.getFloat("dx", 0f);
        dy = p.getFloat("dy", 0f);
        rot = p.getInt("rot", 0);
        flipH = p.getBoolean("flipH", false);
        brightness = p.getInt("brightness", 0);
        fit = p.getBoolean("fit", false);
    }

    public static void save(Context c) {
        sp(c).edit()
                .putFloat("zoom", zoom).putFloat("dx", dx).putFloat("dy", dy)
                .putInt("rot", rot).putBoolean("flipH", flipH)
                .putInt("brightness", brightness).putBoolean("fit", fit).apply();
    }

    public static void reset() {
        zoom = 1f; dx = 0f; dy = 0f; rot = 0; flipH = false; brightness = 0; fit = false;
    }
}
