package com.helper.urlfeeder;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import android.os.Build;
import android.util.Log;
import android.widget.TextView;

/**
 * Apple HIG 分级字体方案（随 APK 内置）：
 *   · UI 正文 / 标题 / 按钮 → Source Han Sans CN（比例无衬线，清晰利落）
 *   · 技术参数 / 网址 / 包名 / IP / ADB / 日志 → Fira Code + Source Han Sans CN（等宽）
 */
public class Fonts {
    private static Typeface UI_SANS = null;
    private static Typeface UI_SANS_BOLD = null;
    private static Typeface MONO_NF = null;
    private static boolean uiTried = false;
    private static boolean monoTried = false;

    public static Typeface ui(Context c) {
        if (!uiTried) {
            uiTried = true;
            try {
                UI_SANS = Typeface.createFromAsset(c.getAssets(), "fonts/SourceHanSansCN-Regular.otf");
                UI_SANS_BOLD = Typeface.create(UI_SANS, Typeface.BOLD);
            } catch (Throwable e) {
                UI_SANS = Typeface.SANS_SERIF;
                UI_SANS_BOLD = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
                Log.w("Fonts", "load SourceHanSansCN fail, fallback SANS_SERIF", e);
            }
        }
        return UI_SANS == null ? Typeface.SANS_SERIF : UI_SANS;
    }

    public static Typeface uiBold(Context c) {
        ui(c);
        return UI_SANS_BOLD == null ? Typeface.DEFAULT_BOLD : UI_SANS_BOLD;
    }

    public static Typeface mono(Context c) {
        if (!monoTried) {
            monoTried = true;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    Font fira = new Font.Builder(c.getAssets(), "fonts/FiraCodeNerdFontMono-Regular.ttf").build();
                    Font han = new Font.Builder(c.getAssets(), "fonts/SourceHanSansCN-Regular.otf").build();
                    Typeface.CustomFallbackBuilder b = new Typeface.CustomFallbackBuilder(
                            new FontFamily.Builder(fira).build());
                    b.addCustomFallback(new FontFamily.Builder(han).build());
                    MONO_NF = b.build();
                } else {
                    MONO_NF = Typeface.createFromAsset(c.getAssets(), "fonts/FiraCodeNerdFontMono-Regular.ttf");
                }
            } catch (Throwable e) {
                MONO_NF = Typeface.MONOSPACE;
                Log.w("Fonts", "load mono font fail, fallback MONOSPACE", e);
            }
        }
        return MONO_NF == null ? Typeface.MONOSPACE : MONO_NF;
    }

    /** Legacy alias kept for compatibility with technical views. */
    public static Typeface nerd(Context c) {
        return mono(c);
    }

    public static void applyUi(TextView tv) {
        if (tv == null) return;
        try { tv.setTypeface(ui(tv.getContext())); } catch (Throwable ignored) {}
    }

    public static void applyUiBold(TextView tv) {
        if (tv == null) return;
        try { tv.setTypeface(uiBold(tv.getContext())); } catch (Throwable ignored) {}
    }

    public static void applyMono(TextView tv) {
        if (tv == null) return;
        try { tv.setTypeface(mono(tv.getContext())); } catch (Throwable ignored) {}
    }

    public static void applyTabular(TextView tv) {
        if (tv == null) return;
        applyUi(tv);
        if (Build.VERSION.SDK_INT >= 21) {
            try { tv.setFontFeatureSettings("tnum"); } catch (Throwable ignored) {}
        }
    }

    public static void apply(TextView tv) {
        applyUi(tv);
    }
}
