package com.helper.urlfeeder;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * Pure Canvas SF-Symbols-inspired vector icon factory.
 * Uniform rounded strokes, optical alignment, zero asset/XML dependencies.
 */
public final class SfIcons {
    public static final int HOME_GRID = 1;
    public static final int APPS = 2;
    public static final int DEVICE = 3;
    public static final int CONTROL = 4;
    public static final int SYSTEM = 5;
    public static final int GLOBE = 6;
    public static final int LINK = 7;
    public static final int PASTE = 8;
    public static final int WIFI_UNLOCK = 9;
    public static final int RADAR = 10;
    public static final int SPARKLES = 11;
    public static final int TERMINAL = 12;
    public static final int KEY = 13;
    public static final int CAMERA = 14;
    public static final int CHECK = 15;
    public static final int WARN = 16;
    public static final int INFO = 17;
    public static final int CHEVRON_LEFT = 18;
    public static final int CHEVRON_RIGHT = 19;
    public static final int REFRESH = 20;
    public static final int COPY = 21;
    public static final int SHARE = 22;
    public static final int EXPORT = 23;
    public static final int TRASH = 24;
    public static final int PLUS = 25;
    public static final int MINUS = 26;
    public static final int CLOSE = 27;
    public static final int SEARCH = 28;
    public static final int HOME = 29;
    public static final int RECENT = 30;
    public static final int VOL_UP = 31;
    public static final int VOL_DOWN = 32;
    public static final int VOL_MUTE = 33;
    public static final int SUN_MAX = 34;
    public static final int SUN_MIN = 35;
    public static final int LOCK = 36;
    public static final int UP = 37;
    public static final int DOWN = 38;
    public static final int DOC = 39;
    public static final int LAYERS = 40;
    public static final int WALLPAPER = 41;
    public static final int DOWNLOAD = 42;
    public static final int UPLOAD = 43;
    public static final int SHIELD = 44;
    public static final int DESKTOP = 45;
    public static final int TOOLS = 46;
    public static final int COMPASS = 47;
    public static final int ORB = 48;

    private SfIcons() {}

    public static Drawable drawable(Context c, int icon, int color, int sizeDp) {
        return new SymbolDrawable(icon, color, UiStyle.dp(c, sizeDp), UiStyle.dpf(c, Math.max(1.5f, sizeDp * 0.095f)));
    }

    public static ImageView view(Context c, int icon, int color, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iv.setImageDrawable(drawable(c, icon, color, sizeDp));
        return iv;
    }

    /** iOS Settings-style squircle colored icon badge. */
    public static FrameLayout badge(Context c, int icon, int bgColor, int iconColor, int boxDp) {
        FrameLayout box = new FrameLayout(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(UiStyle.dpf(c, boxDp * 0.28f));
        box.setBackground(bg);
        ImageView iv = view(c, icon, iconColor, Math.max(14, Math.round(boxDp * 0.56f)));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER;
        box.addView(iv, lp);
        return box;
    }

    public static final class SymbolDrawable extends Drawable {
        private final int icon;
        private int color;
        private final int sizePx;
        private final Paint p;
        private final Paint fill;

        public SymbolDrawable(int icon, int color, int sizePx, float strokeWidth) {
            this.icon = icon;
            this.color = color;
            this.sizePx = sizePx;
            this.p = new Paint(Paint.ANTI_ALIAS_FLAG);
            this.p.setStyle(Paint.Style.STROKE);
            this.p.setStrokeCap(Paint.Cap.ROUND);
            this.p.setStrokeJoin(Paint.Join.ROUND);
            this.p.setStrokeWidth(strokeWidth);
            this.p.setColor(color);
            this.fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            this.fill.setStyle(Paint.Style.FILL);
            this.fill.setColor(color);
        }

        public void setTintColor(int newColor) {
            this.color = newColor;
            p.setColor(newColor);
            fill.setColor(newColor);
            invalidateSelf();
        }

        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }
        @Override public void setAlpha(int alpha) { p.setAlpha(alpha); fill.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); fill.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        @Override public void draw(Canvas cv) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height());
            if (s <= 0) return;
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float u = s / 24f; // normalized 24x24 SF grid
            float ox = cx - 12f * u;
            float oy = cy - 12f * u;
            cv.save();
            cv.translate(ox, oy);

            switch (icon) {
                case HOME_GRID:
                    drawRoundRect(cv, 3.5f * u, 3.5f * u, 10.5f * u, 10.5f * u, 2.2f * u);
                    drawRoundRect(cv, 13.5f * u, 3.5f * u, 20.5f * u, 10.5f * u, 2.2f * u);
                    drawRoundRect(cv, 3.5f * u, 13.5f * u, 10.5f * u, 20.5f * u, 2.2f * u);
                    drawRoundRect(cv, 13.5f * u, 13.5f * u, 20.5f * u, 20.5f * u, 2.2f * u);
                    break;
                case APPS:
                    drawRoundRect(cv, 4f * u, 4f * u, 11f * u, 11f * u, 2.5f * u);
                    drawRoundRect(cv, 13f * u, 4f * u, 20f * u, 11f * u, 2.5f * u);
                    drawRoundRect(cv, 4f * u, 13f * u, 11f * u, 20f * u, 2.5f * u);
                    cv.drawCircle(16.5f * u, 16.5f * u, 3.3f * u, p);
                    break;
                case DEVICE:
                    drawRoundRect(cv, 6f * u, 6f * u, 18f * u, 18f * u, 2.5f * u);
                    drawRoundRect(cv, 9.5f * u, 9.5f * u, 14.5f * u, 14.5f * u, 1f * u);
                    for (float t : new float[]{9f, 15f}) {
                        cv.drawLine(t * u, 3.2f * u, t * u, 6f * u, p);
                        cv.drawLine(t * u, 18f * u, t * u, 20.8f * u, p);
                        cv.drawLine(3.2f * u, t * u, 6f * u, t * u, p);
                        cv.drawLine(18f * u, t * u, 20.8f * u, t * u, p);
                    }
                    break;
                case CONTROL:
                    cv.drawCircle(12f * u, 12f * u, 8.8f * u, p);
                    cv.drawCircle(12f * u, 12f * u, 3.6f * u, p);
                    break;
                case ORB:
                    cv.drawCircle(12f * u, 12f * u, 8.5f * u, p);
                    cv.drawCircle(12f * u, 12f * u, 3.2f * u, fill);
                    break;
                case SYSTEM:
                    cv.drawCircle(12f * u, 12f * u, 3.4f * u, p);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.toRadians(i * 45.0);
                        float x1 = 12f * u + (float) Math.cos(a) * 6.5f * u;
                        float y1 = 12f * u + (float) Math.sin(a) * 6.5f * u;
                        float x2 = 12f * u + (float) Math.cos(a) * 9.3f * u;
                        float y2 = 12f * u + (float) Math.sin(a) * 9.3f * u;
                        cv.drawLine(x1, y1, x2, y2, p);
                    }
                    cv.drawCircle(12f * u, 12f * u, 6.7f * u, p);
                    break;
                case GLOBE:
                    cv.drawCircle(12f * u, 12f * u, 8.8f * u, p);
                    cv.drawOval(new RectF(7.8f * u, 3.2f * u, 16.2f * u, 20.8f * u), p);
                    cv.drawLine(3.6f * u, 12f * u, 20.4f * u, 12f * u, p);
                    break;
                case COMPASS:
                    cv.drawCircle(12f * u, 12f * u, 8.8f * u, p);
                    Path ptr = new Path();
                    ptr.moveTo(15.2f * u, 8.8f * u);
                    ptr.lineTo(13.2f * u, 13.2f * u);
                    ptr.lineTo(8.8f * u, 15.2f * u);
                    ptr.lineTo(10.8f * u, 10.8f * u);
                    ptr.close();
                    cv.drawPath(ptr, p);
                    break;
                case LINK:
                    drawArcPath(cv, u, "M10,13 a4.5,4.5 0 0,0 6.4,0 l2.5,-2.5 a4.5,4.5 0 0,0 -6.4,-6.4 l-1.3,1.3");
                    cv.drawLine(9.5f * u, 14.5f * u, 14.5f * u, 9.5f * u, p);
                    drawRoundRect(cv, 3.5f * u, 11.5f * u, 11.5f * u, 19.5f * u, 4f * u);
                    drawRoundRect(cv, 12.5f * u, 4.5f * u, 20.5f * u, 12.5f * u, 4f * u);
                    break;
                case PASTE:
                    drawRoundRect(cv, 5.5f * u, 5.5f * u, 18.5f * u, 20.5f * u, 2.5f * u);
                    drawRoundRect(cv, 8.8f * u, 3.2f * u, 15.2f * u, 6.6f * u, 1.5f * u);
                    cv.drawLine(8.5f * u, 11f * u, 15.5f * u, 11f * u, p);
                    cv.drawLine(8.5f * u, 15f * u, 13.5f * u, 15f * u, p);
                    break;
                case WIFI_UNLOCK:
                    cv.drawArc(new RectF(3f * u, 5f * u, 21f * u, 23f * u), -135f, 90f, false, p);
                    cv.drawArc(new RectF(6.5f * u, 8.8f * u, 17.5f * u, 19.8f * u), -135f, 90f, false, p);
                    cv.drawCircle(12f * u, 17.8f * u, 1.3f * u, fill);
                    break;
                case RADAR:
                    cv.drawCircle(12f * u, 12f * u, 8.8f * u, p);
                    cv.drawCircle(12f * u, 12f * u, 4.6f * u, p);
                    cv.drawCircle(12f * u, 12f * u, 1.2f * u, fill);
                    cv.drawLine(12f * u, 12f * u, 18.2f * u, 5.8f * u, p);
                    break;
                case SPARKLES:
                    drawStar4(cv, 11f * u, 12f * u, 7f * u);
                    drawStar4(cv, 18.5f * u, 6.2f * u, 2.5f * u);
                    break;
                case TERMINAL:
                    drawRoundRect(cv, 3.5f * u, 4.8f * u, 20.5f * u, 19.2f * u, 2.5f * u);
                    Path chev = new Path();
                    chev.moveTo(7.2f * u, 9.5f * u);
                    chev.lineTo(10.5f * u, 12f * u);
                    chev.lineTo(7.2f * u, 14.5f * u);
                    cv.drawPath(chev, p);
                    cv.drawLine(12.2f * u, 15f * u, 16.5f * u, 15f * u, p);
                    break;
                case KEY:
                    cv.drawCircle(8f * u, 12f * u, 3.8f * u, p);
                    cv.drawLine(11.8f * u, 12f * u, 20.5f * u, 12f * u, p);
                    cv.drawLine(17f * u, 12f * u, 17f * u, 15.5f * u, p);
                    cv.drawLine(20f * u, 12f * u, 20f * u, 15f * u, p);
                    break;
                case CAMERA:
                    drawRoundRect(cv, 3.5f * u, 6.5f * u, 20.5f * u, 19.5f * u, 2.8f * u);
                    cv.drawCircle(12f * u, 13f * u, 3.3f * u, p);
                    cv.drawLine(8.5f * u, 6.5f * u, 9.8f * u, 4.2f * u, p);
                    cv.drawLine(9.8f * u, 4.2f * u, 14.2f * u, 4.2f * u, p);
                    cv.drawLine(14.2f * u, 4.2f * u, 15.5f * u, 6.5f * u, p);
                    break;
                case CHECK:
                    cv.drawCircle(12f * u, 12f * u, 8.8f * u, p);
                    Path chk = new Path();
                    chk.moveTo(8f * u, 12.2f * u);
                    chk.lineTo(10.8f * u, 15f * u);
                    chk.lineTo(16.2f * u, 9f * u);
                    cv.drawPath(chk, p);
                    break;
                case WARN:
                    Path tri = new Path();
                    tri.moveTo(12f * u, 4.2f * u);
                    tri.lineTo(20.5f * u, 19f * u);
                    tri.lineTo(3.5f * u, 19f * u);
                    tri.close();
                    cv.drawPath(tri, p);
                    cv.drawLine(12f * u, 9.8f * u, 12f * u, 14f * u, p);
                    cv.drawCircle(12f * u, 16.6f * u, 0.9f * u, fill);
                    break;
                case INFO:
                    cv.drawCircle(12f * u, 12f * u, 8.8f * u, p);
                    cv.drawLine(12f * u, 11f * u, 12f * u, 16.5f * u, p);
                    cv.drawCircle(12f * u, 8f * u, 0.9f * u, fill);
                    break;
                case CHEVRON_LEFT:
                    Path cl = new Path();
                    cl.moveTo(15f * u, 5.5f * u);
                    cl.lineTo(8.5f * u, 12f * u);
                    cl.lineTo(15f * u, 18.5f * u);
                    cv.drawPath(cl, p);
                    break;
                case CHEVRON_RIGHT:
                    Path cr = new Path();
                    cr.moveTo(9.5f * u, 6f * u);
                    cr.lineTo(15.5f * u, 12f * u);
                    cr.lineTo(9.5f * u, 18f * u);
                    cv.drawPath(cr, p);
                    break;
                case REFRESH:
                    cv.drawArc(new RectF(4.2f * u, 4.2f * u, 19.8f * u, 19.8f * u), -60f, 295f, false, p);
                    Path arr = new Path();
                    arr.moveTo(17.5f * u, 4.5f * u);
                    arr.lineTo(18.5f * u, 8.5f * u);
                    arr.lineTo(14.5f * u, 8.2f * u);
                    cv.drawPath(arr, p);
                    break;
                case COPY:
                    drawRoundRect(cv, 8.5f * u, 8.5f * u, 19.5f * u, 19.5f * u, 2.2f * u);
                    Path bk = new Path();
                    bk.moveTo(15.5f * u, 8.5f * u);
                    bk.lineTo(15.5f * u, 6.2f * u);
                    bk.quadTo(15.5f * u, 4.5f * u, 13.8f * u, 4.5f * u);
                    bk.lineTo(6.2f * u, 4.5f * u);
                    bk.quadTo(4.5f * u, 4.5f * u, 4.5f * u, 6.2f * u);
                    bk.lineTo(4.5f * u, 13.8f * u);
                    bk.quadTo(4.5f * u, 15.5f * u, 6.2f * u, 15.5f * u);
                    bk.lineTo(8.5f * u, 15.5f * u);
                    cv.drawPath(bk, p);
                    break;
                case SHARE:
                case EXPORT:
                    drawRoundRect(cv, 5f * u, 10.5f * u, 19f * u, 20f * u, 2.2f * u);
                    cv.drawLine(12f * u, 14f * u, 12f * u, 4.2f * u, p);
                    Path sh = new Path();
                    sh.moveTo(8.5f * u, 7.6f * u);
                    sh.lineTo(12f * u, 4f * u);
                    sh.lineTo(15.5f * u, 7.6f * u);
                    cv.drawPath(sh, p);
                    break;
                case TRASH:
                    cv.drawLine(4.5f * u, 7f * u, 19.5f * u, 7f * u, p);
                    cv.drawLine(9.5f * u, 4.5f * u, 14.5f * u, 4.5f * u, p);
                    drawRoundRect(cv, 6.5f * u, 7f * u, 17.5f * u, 20f * u, 2f * u);
                    cv.drawLine(10f * u, 10.5f * u, 10f * u, 16.5f * u, p);
                    cv.drawLine(14f * u, 10.5f * u, 14f * u, 16.5f * u, p);
                    break;
                case PLUS:
                    cv.drawLine(12f * u, 5f * u, 12f * u, 19f * u, p);
                    cv.drawLine(5f * u, 12f * u, 19f * u, 12f * u, p);
                    break;
                case MINUS:
                    cv.drawLine(5.5f * u, 12f * u, 18.5f * u, 12f * u, p);
                    break;
                case CLOSE:
                    cv.drawLine(6.5f * u, 6.5f * u, 17.5f * u, 17.5f * u, p);
                    cv.drawLine(17.5f * u, 6.5f * u, 6.5f * u, 17.5f * u, p);
                    break;
                case SEARCH:
                    cv.drawCircle(10.5f * u, 10.5f * u, 6.2f * u, p);
                    cv.drawLine(15.2f * u, 15.2f * u, 19.8f * u, 19.8f * u, p);
                    break;
                case HOME:
                    Path hm = new Path();
                    hm.moveTo(4f * u, 10.8f * u);
                    hm.lineTo(12f * u, 4.2f * u);
                    hm.lineTo(20f * u, 10.8f * u);
                    cv.drawPath(hm, p);
                    drawRoundRect(cv, 6f * u, 10f * u, 18f * u, 19.8f * u, 1.8f * u);
                    break;
                case RECENT:
                    drawRoundRect(cv, 4.5f * u, 5.5f * u, 15.5f * u, 17.5f * u, 2.2f * u);
                    Path r2 = new Path();
                    r2.moveTo(15.5f * u, 8.5f * u);
                    r2.lineTo(19.5f * u, 8.5f * u);
                    r2.lineTo(19.5f * u, 19f * u);
                    r2.lineTo(9.5f * u, 19f * u);
                    cv.drawPath(r2, p);
                    break;
                case VOL_UP:
                    drawSpeaker(cv, u);
                    cv.drawArc(new RectF(13f * u, 8.5f * u, 17.5f * u, 15.5f * u), -55f, 110f, false, p);
                    cv.drawArc(new RectF(15f * u, 6f * u, 21f * u, 18f * u), -55f, 110f, false, p);
                    break;
                case VOL_DOWN:
                    drawSpeaker(cv, u);
                    cv.drawArc(new RectF(13.5f * u, 8.5f * u, 18f * u, 15.5f * u), -50f, 100f, false, p);
                    break;
                case VOL_MUTE:
                    drawSpeaker(cv, u);
                    cv.drawLine(15.5f * u, 9.5f * u, 20f * u, 14.5f * u, p);
                    cv.drawLine(20f * u, 9.5f * u, 15.5f * u, 14.5f * u, p);
                    break;
                case SUN_MAX:
                    cv.drawCircle(12f * u, 12f * u, 4.2f * u, p);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.toRadians(i * 45.0);
                        cv.drawLine(
                                12f * u + (float) Math.cos(a) * 6.8f * u,
                                12f * u + (float) Math.sin(a) * 6.8f * u,
                                12f * u + (float) Math.cos(a) * 9.5f * u,
                                12f * u + (float) Math.sin(a) * 9.5f * u, p);
                    }
                    break;
                case SUN_MIN:
                    cv.drawCircle(12f * u, 12f * u, 3.8f * u, p);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.toRadians(i * 45.0);
                        cv.drawPoint(
                                12f * u + (float) Math.cos(a) * 7.5f * u,
                                12f * u + (float) Math.sin(a) * 7.5f * u, p);
                    }
                    break;
                case LOCK:
                    drawRoundRect(cv, 5.5f * u, 10.5f * u, 18.5f * u, 20f * u, 2.5f * u);
                    cv.drawArc(new RectF(8f * u, 4.2f * u, 16f * u, 13f * u), 180f, 180f, false, p);
                    break;
                case UP:
                    Path up = new Path();
                    up.moveTo(6.5f * u, 14.5f * u);
                    up.lineTo(12f * u, 9f * u);
                    up.lineTo(17.5f * u, 14.5f * u);
                    cv.drawPath(up, p);
                    break;
                case DOWN:
                    Path dn = new Path();
                    dn.moveTo(6.5f * u, 9.5f * u);
                    dn.lineTo(12f * u, 15f * u);
                    dn.lineTo(17.5f * u, 9.5f * u);
                    cv.drawPath(dn, p);
                    break;
                case DOC:
                    drawRoundRect(cv, 5.5f * u, 3.5f * u, 18.5f * u, 20.5f * u, 2.2f * u);
                    cv.drawLine(8.5f * u, 8.5f * u, 15.5f * u, 8.5f * u, p);
                    cv.drawLine(8.5f * u, 12f * u, 15.5f * u, 12f * u, p);
                    cv.drawLine(8.5f * u, 15.5f * u, 13f * u, 15.5f * u, p);
                    break;
                case LAYERS:
                    Path l1 = new Path();
                    l1.moveTo(12f * u, 4.5f * u); l1.lineTo(20f * u, 9f * u); l1.lineTo(12f * u, 13.5f * u); l1.lineTo(4f * u, 9f * u); l1.close();
                    cv.drawPath(l1, p);
                    Path l2 = new Path();
                    l2.moveTo(4f * u, 13.5f * u); l2.lineTo(12f * u, 18f * u); l2.lineTo(20f * u, 13.5f * u);
                    cv.drawPath(l2, p);
                    break;
                case WALLPAPER:
                    drawRoundRect(cv, 4f * u, 4.5f * u, 20f * u, 19.5f * u, 2.6f * u);
                    cv.drawCircle(9f * u, 9.5f * u, 1.4f * u, fill);
                    Path mtn = new Path();
                    mtn.moveTo(5.5f * u, 17f * u);
                    mtn.lineTo(10.2f * u, 12.2f * u);
                    mtn.lineTo(13.5f * u, 15f * u);
                    mtn.lineTo(16.2f * u, 11.8f * u);
                    mtn.lineTo(18.8f * u, 17f * u);
                    cv.drawPath(mtn, p);
                    break;
                case DOWNLOAD:
                    cv.drawLine(12f * u, 4.5f * u, 12f * u, 15f * u, p);
                    Path dl = new Path();
                    dl.moveTo(8f * u, 11.5f * u); dl.lineTo(12f * u, 15.5f * u); dl.lineTo(16f * u, 11.5f * u);
                    cv.drawPath(dl, p);
                    cv.drawLine(5f * u, 19f * u, 19f * u, 19f * u, p);
                    break;
                case UPLOAD:
                    cv.drawLine(12f * u, 15.5f * u, 12f * u, 5f * u, p);
                    Path ul = new Path();
                    ul.moveTo(8f * u, 8.5f * u); ul.lineTo(12f * u, 4.5f * u); ul.lineTo(16f * u, 8.5f * u);
                    cv.drawPath(ul, p);
                    cv.drawLine(5f * u, 19f * u, 19f * u, 19f * u, p);
                    break;
                case SHIELD:
                    Path sd = new Path();
                    sd.moveTo(12f * u, 3.8f * u);
                    sd.lineTo(19f * u, 6.8f * u);
                    sd.quadTo(19f * u, 15.2f * u, 12f * u, 20.2f * u);
                    sd.quadTo(5f * u, 15.2f * u, 5f * u, 6.8f * u);
                    sd.close();
                    cv.drawPath(sd, p);
                    break;
                case DESKTOP:
                    drawRoundRect(cv, 3.8f * u, 5f * u, 20.2f * u, 16.5f * u, 2.2f * u);
                    cv.drawLine(12f * u, 16.5f * u, 12f * u, 19.5f * u, p);
                    cv.drawLine(8f * u, 19.5f * u, 16f * u, 19.5f * u, p);
                    break;
                case TOOLS:
                    cv.drawLine(6.5f * u, 17.5f * u, 16.5f * u, 7.5f * u, p);
                    cv.drawCircle(16.8f * u, 7.2f * u, 3.1f * u, p);
                    break;
                default:
                    cv.drawCircle(12f * u, 12f * u, 6f * u, p);
                    break;
            }
            cv.restore();
        }

        private void drawRoundRect(Canvas cv, float l, float t, float r, float b, float rad) {
            cv.drawRoundRect(new RectF(l, t, r, b), rad, rad, p);
        }

        private void drawStar4(Canvas cv, float cx, float cy, float r) {
            Path star = new Path();
            star.moveTo(cx, cy - r);
            star.quadTo(cx, cy, cx + r, cy);
            star.quadTo(cx, cy, cx, cy + r);
            star.quadTo(cx, cy, cx - r, cy);
            star.quadTo(cx, cy, cx, cy - r);
            star.close();
            cv.drawPath(star, p);
        }

        private void drawSpeaker(Canvas cv, float u) {
            Path sp = new Path();
            sp.moveTo(4.5f * u, 10f * u);
            sp.lineTo(7.8f * u, 10f * u);
            sp.lineTo(12f * u, 6.2f * u);
            sp.lineTo(12f * u, 17.8f * u);
            sp.lineTo(7.8f * u, 14f * u);
            sp.lineTo(4.5f * u, 14f * u);
            sp.close();
            cv.drawPath(sp, p);
        }

        private void drawArcPath(Canvas cv, float u, String unused) {
            // Helper placeholder for link; link uses dual rounded capsules above
        }
    }
}
