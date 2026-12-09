package com.helper.urlfeeder;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * Apple HIG & Liquid Glass adaptive visual token system.
 * Supports Automatic (System / Wallpaper-aware), Light, and Dark modes,
 * plus Standard / Clear Liquid Glass clarity and 5-step optical density.
 */
public final class UiStyle {
    public static final String PREF_NAME = "pf";
    public static final String PREF_THEME_MODE = "theme_mode";   // 0=auto, 1=light, 2=dark
    public static final String PREF_GLASS_CLEAR = "glass_clear"; // 0=standard frosted, 1=clear liquid
    public static final String PREF_GLASS_ALPHA = "ga";          // 0..4
    public static final String PREF_BG_STYLE = "bg";             // 0=system ambient, 1=teal mist, 2=ocean, 3=wallpaper

    public static final int THEME_AUTO = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    // Semantic Accent Palette (Apple HIG System Colors tuned for both Light & Dark)
    public static final int ACCENT = 0xFF30D158;
    public static final int ACCENT_LIGHT = 0xFF1E9E49;
    public static final int ACCENT_TEAL = 0xFF38C9A8;
    public static final int BLUE = 0xFF0A84FF;
    public static final int BLUE_LIGHT = 0xFF007AFF;
    public static final int AMBER = 0xFFFF9F0A;
    public static final int AMBER_LIGHT = 0xFFD97706;
    public static final int DANGER = 0xFFFF453A;
    public static final int DANGER_LIGHT = 0xFFFF3B30;
    public static final int INDIGO = 0xFF5E5CE6;
    public static final int PURPLE = 0xFFBF5AF2;

    // Legacy static constants retained for minimal non-refactored references
    public static final int BG_TOP = 0xFF090D12;
    public static final int BG_BOTTOM = 0xFF101720;
    public static final int SURFACE = 0xF0182028;
    public static final int SURFACE_2 = 0xF2242E38;
    public static final int STROKE = 0x48FFFFFF;
    public static final int STROKE_SOFT = 0x22FFFFFF;
    public static final int TEXT = 0xFFF5F7FA;
    public static final int TEXT_2 = 0xFFC5CDD6;
    public static final int TEXT_3 = 0xFF8C97A4;

    // Concentric Radii (dp)
    public static final int R_SHEET = 30;
    public static final int R_CARD = 22;
    public static final int R_ROW = 16;
    public static final int R_CONTROL = 14;
    public static final int R_CAPSULE = 999;

    // Cached wallpaper luminance (0..1, -1 = unknown)
    private static volatile float wallpaperLuma = -1f;

    private UiStyle() {}

    public static int dp(Context c, int value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    public static float dpf(Context c, float value) {
        return value * c.getResources().getDisplayMetrics().density;
    }

    public static int themeMode(Context c) {
        try {
            return c.getSharedPreferences(PREF_NAME, 0).getInt(PREF_THEME_MODE, THEME_AUTO);
        } catch (Throwable t) {
            return THEME_AUTO;
        }
    }

    public static boolean isClearGlass(Context c) {
        try {
            return c.getSharedPreferences(PREF_NAME, 0).getInt(PREF_GLASS_CLEAR, 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int glassLevel(Context c) {
        try {
            int l = c.getSharedPreferences(PREF_NAME, 0).getInt(PREF_GLASS_ALPHA, 2);
            return Math.max(0, Math.min(4, l));
        } catch (Throwable t) {
            return 2;
        }
    }

    public static float glassScale(Context c) {
        int l = glassLevel(c);
        switch (l) {
            case 0: return 0.56f;
            case 1: return 0.78f;
            case 2: return 1.00f;
            case 3: return 1.24f;
            default: return 1.46f;
        }
    }

    public static void updateWallpaperLuminance(Bitmap bmp) {
        if (bmp == null || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) {
            wallpaperLuma = -1f;
            return;
        }
        try {
            int stepX = Math.max(1, bmp.getWidth() / 16);
            int stepY = Math.max(1, bmp.getHeight() / 16);
            double sum = 0;
            int count = 0;
            for (int y = stepY / 2; y < bmp.getHeight(); y += stepY) {
                for (int x = stepX / 2; x < bmp.getWidth(); x += stepX) {
                    int px = bmp.getPixel(x, y);
                    double r = Color.red(px) / 255.0;
                    double g = Color.green(px) / 255.0;
                    double b = Color.blue(px) / 255.0;
                    sum += 0.2126 * r + 0.7152 * g + 0.0722 * b;
                    count++;
                }
            }
            wallpaperLuma = count > 0 ? (float) (sum / count) : -1f;
        } catch (Throwable ignored) {
            wallpaperLuma = -1f;
        }
    }

    public static void clearWallpaperLuminance() {
        wallpaperLuma = -1f;
    }

    public static boolean isDark(Context c) {
        int mode = themeMode(c);
        if (mode == THEME_LIGHT) return false;
        if (mode == THEME_DARK) return true;
        // Auto mode: if wallpaper backdrop active & luminance known, adapt to it; otherwise follow system night mode
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF_NAME, 0);
            if (sp.getInt(PREF_BG_STYLE, 0) == 3 && wallpaperLuma >= 0f) {
                return wallpaperLuma < 0.54f;
            }
            int uiMode = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            if (uiMode == Configuration.UI_MODE_NIGHT_NO) return false;
            if (uiMode == Configuration.UI_MODE_NIGHT_YES) return true;
        } catch (Throwable ignored) {}
        return true;
    }

    // ---- Semantic Substrate & Content Colors (Apple Inset Grouped) ----

    public static int canvasBg(Context c) {
        return isDark(c) ? 0xFF0A0E14 : 0xFFF2F4F8;
    }

    public static int groupSurface(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREF_NAME, 0);
        boolean wallpaper = sp.getInt(PREF_BG_STYLE, 0) == 3;
        if (wallpaper) {
            return isDark(c) ? 0xD4181D26 : 0xDBFFFFFF;
        }
        return isDark(c) ? 0xEB171D26 : 0xF5FFFFFF;
    }

    public static int groupSurfaceElevated(Context c) {
        return isDark(c) ? 0xF2212936 : 0xFFFFFFFF;
    }

    public static int controlFill(Context c) {
        return isDark(c) ? 0xFF232B38 : 0xFFE8ECF2;
    }

    public static int fieldFill(Context c) {
        return isDark(c) ? 0xCC10151D : 0xE6ECEFF5;
    }

    public static int separator(Context c) {
        return isDark(c) ? 0x24FFFFFF : 0x1A000000;
    }

    public static int subtleStroke(Context c) {
        return isDark(c) ? 0x1EFFFFFF : 0x16000000;
    }

    public static int textPrimary(Context c) {
        return isDark(c) ? 0xFFF5F7FA : 0xFF111418;
    }

    public static int textSecondary(Context c) {
        return isDark(c) ? 0xFFB5BFCC : 0xFF4B5563;
    }

    public static int textTertiary(Context c) {
        return isDark(c) ? 0xFF7D8897 : 0xFF7C8594;
    }

    public static int accent(Context c) {
        return isDark(c) ? ACCENT_TEAL : ACCENT_LIGHT;
    }

    public static int accentGreen(Context c) {
        return isDark(c) ? ACCENT : ACCENT_LIGHT;
    }

    public static int accentBlue(Context c) {
        return isDark(c) ? BLUE : BLUE_LIGHT;
    }

    public static int accentAmber(Context c) {
        return isDark(c) ? AMBER : AMBER_LIGHT;
    }

    public static int accentDanger(Context c) {
        return isDark(c) ? DANGER : DANGER_LIGHT;
    }

    public static int pressHighlight(Context c) {
        return isDark(c) ? 0x1AFFFFFF : 0x12000000;
    }

    // ---- Liquid Glass Optical Tokens ----

    public static int glassFill(Context c, boolean elevated) {
        boolean dark = isDark(c);
        boolean clear = isClearGlass(c);
        float scale = glassScale(c);
        int baseAlpha;
        if (clear) {
            baseAlpha = elevated ? (dark ? 115 : 138) : (dark ? 82 : 108);
        } else {
            baseAlpha = elevated ? (dark ? 186 : 210) : (dark ? 156 : 184);
        }
        int alpha = Math.max(48, Math.min(242, Math.round(baseAlpha * scale)));
        int rgb = dark ? 0x1B222D : 0xF7FAFF;
        return (alpha << 24) | rgb;
    }

    public static int glassActivePillFill(Context c) {
        boolean dark = isDark(c);
        boolean clear = isClearGlass(c);
        if (clear) {
            return dark ? 0x42FFFFFF : 0x99FFFFFF;
        }
        return dark ? 0x38FFFFFF : 0xE6FFFFFF;
    }

    public static int glassRimTopLeft(Context c) {
        return isDark(c) ? 0x8CFFFFFF : 0xE6FFFFFF;
    }

    public static int glassRimMid(Context c) {
        return isDark(c) ? 0x1CFFFFFF : 0x48FFFFFF;
    }

    public static int glassRimBottomRight(Context c) {
        return isDark(c) ? 0x44FFFFFF : 0x99CBD5E1;
    }

    public static int glassShadowColor(Context c) {
        return isDark(c) ? 0x66000000 : 0x260F172A;
    }

    // ---- Background Drawables ----

    public static Drawable appBackground(Context c) {
        int bg = 0;
        try { bg = c.getSharedPreferences(PREF_NAME, 0).getInt(PREF_BG_STYLE, 0); } catch (Throwable ignored) {}
        boolean dark = isDark(c);
        int[] colors;
        if (bg == 1) { // 青岚
            colors = dark
                    ? new int[]{0xFF071616, 0xFF0F2623, 0xFF0A141A}
                    : new int[]{0xFFE6F4F1, 0xFFF0F8F7, 0xFFE2EFF2};
        } else if (bg == 2) { // 深海 / 晴空
            colors = dark
                    ? new int[]{0xFF070E18, 0xFF102033, 0xFF09121B}
                    : new int[]{0xFFE6EEF9, 0xFFF2F6FC, 0xFFE0EAFA};
        } else { // 极简系统环境
            colors = dark
                    ? new int[]{0xFF080B10, 0xFF0E141D, 0xFF0A0E14}
                    : new int[]{0xFFF0F3F8, 0xFFF7F8FB, 0xFFEBEFF6};
        }
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
    }

    public static Drawable appBackground() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{BG_TOP, 0xFF0D141C, BG_BOTTOM});
    }

    public static GradientDrawable cardDrawable(Context c, int radiusDp) {
        GradientDrawable out = new GradientDrawable();
        out.setColor(groupSurface(c));
        out.setCornerRadius(dp(c, radiusDp));
        out.setStroke(1, subtleStroke(c));
        return out;
    }

    public static GradientDrawable panel(Context c, int fill) {
        GradientDrawable out = new GradientDrawable();
        out.setColor(fill);
        out.setCornerRadius(dp(c, R_CARD));
        out.setStroke(1, subtleStroke(c));
        return out;
    }

    public static GradientDrawable panel(Context c) {
        return panel(c, groupSurface(c));
    }

    public static GradientDrawable field(Context c) {
        GradientDrawable out = new GradientDrawable();
        out.setColor(fieldFill(c));
        out.setCornerRadius(dp(c, R_CONTROL));
        out.setStroke(1, subtleStroke(c));
        return out;
    }

    public static GradientDrawable capsule(Context c, int fill, int strokeColor) {
        GradientDrawable out = new GradientDrawable();
        out.setColor(fill);
        out.setCornerRadius(dp(c, R_CAPSULE));
        if (strokeColor != 0) out.setStroke(Math.max(1, dp(c, 1)), strokeColor);
        return out;
    }

    public static GradientDrawable button(Context c, int fill) {
        GradientDrawable out = new GradientDrawable();
        out.setColor(fill);
        out.setCornerRadius(dp(c, R_CONTROL));
        out.setStroke(1, brighten(fill, 0.16f));
        return out;
    }

    public static void applyText(TextView view, int color) {
        if (view == null) return;
        view.setTextColor(color);
        view.setLetterSpacing(0f);
        Fonts.applyUi(view);
    }

    public static void systemBars(Activity activity) {
        if (activity == null) return;
        Window w = activity.getWindow();
        if (w == null) return;
        boolean dark = isDark(activity);
        if (Build.VERSION.SDK_INT >= 21) {
            w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                    | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            w.setNavigationBarContrastEnforced(false);
            w.setStatusBarContrastEnforced(false);
        }
        View decor = w.getDecorView();
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (Build.VERSION.SDK_INT >= 23 && !dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        if (Build.VERSION.SDK_INT >= 26 && !dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }

    public static void hapticTick(View v) {
        if (v == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 27) {
                v.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE);
            } else {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
        } catch (Throwable ignored) {}
    }

    public static void hapticClick(View v) {
        if (v == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            } else {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
        } catch (Throwable ignored) {}
    }

    public static void hapticLong(View v) {
        if (v == null) return;
        try {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } catch (Throwable ignored) {}
    }

    public static int withAlpha(int color, int alpha0to255) {
        return (Math.max(0, Math.min(255, alpha0to255)) << 24) | (color & 0x00FFFFFF);
    }

    public static int brighten(int color, float amount) {
        int a = Color.alpha(color);
        int r = Math.min(255, (int) (Color.red(color) + (255 - Color.red(color)) * amount));
        int g = Math.min(255, (int) (Color.green(color) + (255 - Color.green(color)) * amount));
        int b = Math.min(255, (int) (Color.blue(color) + (255 - Color.blue(color)) * amount));
        return Color.argb(a, r, g, b);
    }
}
