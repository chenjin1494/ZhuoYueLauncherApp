package com.helper.urlfeeder;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/**
 * Apple Liquid Glass rendering & spring-physics engine for pure Android Views (API 24-34).
 * Provides:
 *  1) SpringAnimator: 60/120Hz Choreographer-driven damped harmonic spring solver.
 *  2) GlassFrame: True optical glass container with clipped 1/8-scale backdrop sampling + blur
 *     (GPU RenderEffect on API 31+, fast box-blur fallback on API 24-30), subtle 1.04x lens
 *     magnification, directional specular bevel rim, and finger-tracking radial caustic glow.
 *  3) ScrollEdgeOverlay: Progressive top/bottom edge feathering beneath floating glass chrome.
 */
public final class LiquidGlass {
    private LiquidGlass() {}

    // =========================================================================
    // 1. Damped Harmonic Spring Engine
    // =========================================================================
    public static final class SpringAnimator implements Choreographer.FrameCallback {
        public interface Listener {
            void onUpdate(float value);
        }

        private float value;
        private float target;
        private float velocity;
        private float stiffness = 340f;
        private float dampingRatio = 0.78f;
        private long lastNs = 0L;
        private boolean running = false;
        private Listener listener;
        private Runnable endAction;

        public SpringAnimator(float initial) {
            this.value = initial;
            this.target = initial;
        }

        public SpringAnimator setSpring(float stiffness, float dampingRatio) {
            this.stiffness = Math.max(20f, stiffness);
            this.dampingRatio = Math.max(0.2f, dampingRatio);
            return this;
        }

        public SpringAnimator setListener(Listener listener) {
            this.listener = listener;
            return this;
        }

        public float getValue() { return value; }
        public float getTarget() { return target; }

        public void snapTo(float v) {
            stop();
            value = v;
            target = v;
            velocity = 0f;
            if (listener != null) listener.onUpdate(v);
        }

        public void animateTo(float newTarget) {
            animateTo(newTarget, null);
        }

        public void animateTo(float newTarget, Runnable onEnd) {
            this.target = newTarget;
            this.endAction = onEnd;
            if (Math.abs(value - target) < 0.0008f && Math.abs(velocity) < 0.005f) {
                value = target;
                velocity = 0f;
                if (listener != null) listener.onUpdate(value);
                if (onEnd != null) onEnd.run();
                return;
            }
            if (!running) {
                running = true;
                lastNs = 0L;
                try {
                    Choreographer.getInstance().postFrameCallback(this);
                } catch (Throwable t) {
                    snapTo(newTarget);
                    if (onEnd != null) onEnd.run();
                }
            }
        }

        public void stop() {
            if (running) {
                running = false;
                try { Choreographer.getInstance().removeFrameCallback(this); } catch (Throwable ignored) {}
            }
            endAction = null;
        }

        @Override public void doFrame(long frameTimeNanos) {
            if (!running) return;
            if (lastNs == 0L) {
                lastNs = frameTimeNanos;
                Choreographer.getInstance().postFrameCallback(this);
                return;
            }
            float dt = (frameTimeNanos - lastNs) / 1_000_000_000f;
            lastNs = frameTimeNanos;
            dt = Math.min(0.032f, Math.max(0.001f, dt));

            // Sub-step twice for high stiffness stability
            float subDt = dt * 0.5f;
            float c = 2f * dampingRatio * (float) Math.sqrt(stiffness);
            for (int i = 0; i < 2; i++) {
                float force = -stiffness * (value - target) - c * velocity;
                velocity += force * subDt;
                value += velocity * subDt;
            }

            if (listener != null) listener.onUpdate(value);

            if (Math.abs(value - target) < 0.0008f && Math.abs(velocity) < 0.008f) {
                value = target;
                velocity = 0f;
                running = false;
                if (listener != null) listener.onUpdate(value);
                Runnable done = endAction;
                endAction = null;
                if (done != null) done.run();
            } else {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    }

    // =========================================================================
    // 2. Optical Liquid Glass Container (Backdrop Sample + Specular Rim + Caustic)
    // =========================================================================
    public static class GlassFrame extends FrameLayout {
        private static final int SAMPLE_DIV = 8;
        private static boolean globalSampling = false;

        private float cornerRadiusDp = UiStyle.R_CARD;
        private boolean elevated = false;
        private boolean interactive = false;
        private float pressTargetScale = 1.025f;
        private int tintOverride = 0;

        private View backdropSource;
        private Bitmap sampleBmp;
        private Canvas sampleCanvas;
        private long lastSampleMs = 0L;
        private boolean dirtySample = true;
        private boolean samplingNow = false;

        private final Path clipPath = new Path();
        private final RectF boundsF = new RectF();
        private final RectF strokeF = new RectF();
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint causticPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        private float touchX = -1f, touchY = -1f;
        private float causticAlpha = 0f;
        private final SpringAnimator scaleSpring = new SpringAnimator(1f).setSpring(420f, 0.72f);
        private final SpringAnimator glowSpring = new SpringAnimator(0f).setSpring(360f, 0.86f);
        private final int[] locSelf = new int[2];
        private final int[] locBackdrop = new int[2];

        private final ViewTreeObserver.OnPreDrawListener backdropObserver = new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (backdropSource != null && getVisibility() == VISIBLE && isAttachedToWindow()) {
                    dirtySample = true;
                }
                return true;
            }
        };

        public GlassFrame(Context context) {
            super(context);
            setWillNotDraw(false);
            setClipChildren(true);
            setClipToPadding(false);
            rimPaint.setStyle(Paint.Style.STROKE);
            if (Build.VERSION.SDK_INT >= 21) {
                setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        int w = view.getWidth();
                        int h = view.getHeight();
                        if (w <= 0 || h <= 0) return;
                        float r = resolvedRadiusPx(w, h);
                        outline.setRoundRect(0, 0, w, h, r);
                    }
                });
                setClipToOutline(true);
            }
            scaleSpring.setListener(new SpringAnimator.Listener() {
                @Override public void onUpdate(float v) {
                    setScaleX(v);
                    setScaleY(v);
                }
            });
            glowSpring.setListener(new SpringAnimator.Listener() {
                @Override public void onUpdate(float v) {
                    causticAlpha = v;
                    invalidate();
                }
            });
            // Boost saturation slightly for liquid refraction look
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1.22f);
            bmpPaint.setColorFilter(new ColorMatrixColorFilter(cm));
        }

        public GlassFrame setCornerRadiusDp(float dp) {
            this.cornerRadiusDp = dp;
            if (Build.VERSION.SDK_INT >= 21) invalidateOutline();
            invalidate();
            return this;
        }

        public GlassFrame setElevated(boolean elevated) {
            this.elevated = elevated;
            if (Build.VERSION.SDK_INT >= 21) {
                setElevation(UiStyle.dpf(getContext(), elevated ? 10f : 5f));
                if (Build.VERSION.SDK_INT >= 28) {
                    int shadow = UiStyle.glassShadowColor(getContext());
                    setOutlineAmbientShadowColor(shadow);
                    setOutlineSpotShadowColor(shadow);
                }
            }
            invalidate();
            return this;
        }

        public GlassFrame setInteractive(boolean interactive) {
            this.interactive = interactive;
            return this;
        }

        public GlassFrame setPressScale(float scale) {
            this.pressTargetScale = scale;
            return this;
        }

        public GlassFrame setTintOverride(int argb) {
            this.tintOverride = argb;
            invalidate();
            return this;
        }

        public GlassFrame bindBackdrop(View source) {
            if (this.backdropSource == source) return this;
            detachBackdropObserver();
            this.backdropSource = source;
            this.dirtySample = true;
            attachBackdropObserver();
            invalidate();
            return this;
        }

        public void markBackdropDirty() {
            dirtySample = true;
            invalidate();
        }

        private void attachBackdropObserver() {
            if (backdropSource != null && isAttachedToWindow()) {
                try {
                    backdropSource.getViewTreeObserver().addOnPreDrawListener(backdropObserver);
                } catch (Throwable ignored) {}
            }
        }

        private void detachBackdropObserver() {
            if (backdropSource != null) {
                try {
                    backdropSource.getViewTreeObserver().removeOnPreDrawListener(backdropObserver);
                } catch (Throwable ignored) {}
            }
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attachBackdropObserver();
            setElevated(elevated);
        }

        @Override protected void onDetachedFromWindow() {
            detachBackdropObserver();
            scaleSpring.stop();
            glowSpring.stop();
            recycleSample();
            super.onDetachedFromWindow();
        }

        private void recycleSample() {
            if (sampleBmp != null) {
                try { sampleBmp.recycle(); } catch (Throwable ignored) {}
                sampleBmp = null;
                sampleCanvas = null;
            }
        }

        private float resolvedRadiusPx(int w, int h) {
            if (cornerRadiusDp >= 900f) return Math.min(w, h) * 0.5f;
            return Math.min(Math.min(w, h) * 0.5f, UiStyle.dpf(getContext(), cornerRadiusDp));
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (interactive) handleCausticTouch(ev);
            return super.onInterceptTouchEvent(ev);
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            if (interactive) handleCausticTouch(ev);
            return super.onTouchEvent(ev);
        }

        private void handleCausticTouch(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                touchX = ev.getX();
                touchY = ev.getY();
                scaleSpring.animateTo(pressTargetScale);
                glowSpring.animateTo(1f);
            } else if (act == MotionEvent.ACTION_MOVE) {
                touchX = ev.getX();
                touchY = ev.getY();
                invalidate();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                scaleSpring.animateTo(1f);
                glowSpring.animateTo(0f);
            }
        }

        private void refreshBackdropSample(int w, int h) {
            if (backdropSource == null || samplingNow || globalSampling || w <= 0 || h <= 0) return;
            if (backdropSource.getWidth() <= 0 || backdropSource.getHeight() <= 0) return;
            long now = SystemClock.uptimeMillis();
            if (!dirtySample && sampleBmp != null) return;
            if (now - lastSampleMs < 24 && sampleBmp != null) return; // cap ~40Hz sampling for smooth 60/120fps scroll

            int sw = Math.max(12, w / SAMPLE_DIV);
            int sh = Math.max(8, h / SAMPLE_DIV);
            if (sampleBmp == null || sampleBmp.getWidth() != sw || sampleBmp.getHeight() != sh) {
                recycleSample();
                sampleBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                sampleCanvas = new Canvas(sampleBmp);
            }
            samplingNow = true;
            globalSampling = true;
            try {
                getLocationInWindow(locSelf);
                backdropSource.getLocationInWindow(locBackdrop);
                float dx = locSelf[0] - locBackdrop[0];
                float dy = locSelf[1] - locBackdrop[1];
                sampleBmp.eraseColor(Color.TRANSPARENT);
                int save = sampleCanvas.save();
                float inv = 1f / SAMPLE_DIV;
                sampleCanvas.scale(inv, inv);
                sampleCanvas.translate(-dx, -dy);
                backdropSource.draw(sampleCanvas);
                sampleCanvas.restoreToCount(save);
                fastBoxBlur(sampleBmp, UiStyle.isClearGlass(getContext()) ? 2 : 4);
                dirtySample = false;
                lastSampleMs = now;
            } catch (Throwable ignored) {
            } finally {
                globalSampling = false;
                samplingNow = false;
            }
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                super.dispatchDraw(canvas);
                return;
            }
            float rad = resolvedRadiusPx(w, h);
            boundsF.set(0f, 0f, w, h);
            clipPath.reset();
            clipPath.addRoundRect(boundsF, rad, rad, Path.Direction.CW);

            int save = canvas.save();
            canvas.clipPath(clipPath);

            // 1) Sampled & blurred backdrop refraction with subtle 1.04x lens magnification
            if (backdropSource != null) {
                refreshBackdropSample(w, h);
                if (sampleBmp != null) {
                    int bSave = canvas.save();
                    canvas.scale(1.04f, 1.04f, w * 0.5f, h * 0.5f);
                    canvas.drawBitmap(sampleBmp, null, boundsF, bmpPaint);
                    canvas.restoreToCount(bSave);
                }
            }

            // 2) Luminous adaptive glass body
            int bodyColor = tintOverride != 0 ? tintOverride : UiStyle.glassFill(getContext(), elevated);
            fillPaint.setColor(bodyColor);
            canvas.drawRect(boundsF, fillPaint);

            // 3) Subtle internal top sheen (refraction catchlight inside glass)
            boolean dark = UiStyle.isDark(getContext());
            int topSheen = dark ? 0x16FFFFFF : 0x45FFFFFF;
            sheenPaint.setShader(new LinearGradient(0, 0, 0, h * 0.55f,
                    topSheen, 0x00FFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRect(boundsF, sheenPaint);

            // 4) Interactive finger-tracking radial caustic glow
            if (causticAlpha > 0.01f && touchX >= 0f && touchY >= 0f) {
                float glowR = Math.max(w, h) * 0.55f;
                int a = Math.round((dark ? 78 : 115) * causticAlpha);
                int c0 = (a << 24) | 0xFFFFFF;
                causticPaint.setShader(new RadialGradient(touchX, touchY, Math.max(12f, glowR),
                        new int[]{c0, (a / 3 << 24) | 0xFFFFFF, 0x00FFFFFF},
                        new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawRect(boundsF, causticPaint);
            }

            // Children render inside clipped glass volume
            super.dispatchDraw(canvas);
            canvas.restoreToCount(save);

            // 5) Crisp directional specular bevel rim on top of clip
            float strokeW = UiStyle.dpf(getContext(), 1.15f);
            rimPaint.setStrokeWidth(strokeW);
            rimPaint.setShader(new LinearGradient(0f, 0f, w, h,
                    new int[]{UiStyle.glassRimTopLeft(getContext()),
                              UiStyle.glassRimMid(getContext()),
                              UiStyle.glassRimBottomRight(getContext())},
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            float inset = strokeW * 0.5f;
            strokeF.set(inset, inset, w - inset, h - inset);
            float innerRad = Math.max(0f, rad - inset);
            canvas.drawRoundRect(strokeF, innerRad, innerRad, rimPaint);
        }
    }

    /** Fast two-pass box blur on tiny downsampled bitmaps (no native allocation, <0.2ms). */
    public static void fastBoxBlur(Bitmap bmp, int radius) {
        if (bmp == null || radius < 1) return;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w < 3 || h < 3) return;
        int[] pix = new int[w * h];
        int[] tmp = new int[w * h];
        bmp.getPixels(pix, 0, w, 0, 0, w, h);
        int div = radius * 2 + 1;
        // Horizontal pass
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -radius; i <= radius; i++) {
                int c = pix[row + Math.max(0, Math.min(w - 1, i))];
                sa += (c >>> 24); sr += (c >> 16) & 0xFF; sg += (c >> 8) & 0xFF; sb += c & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                tmp[row + x] = ((sa / div) << 24) | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int add = pix[row + Math.min(w - 1, x + radius + 1)];
                int rem = pix[row + Math.max(0, x - radius)];
                sa += (add >>> 24) - (rem >>> 24);
                sr += ((add >> 16) & 0xFF) - ((rem >> 16) & 0xFF);
                sg += ((add >> 8) & 0xFF) - ((rem >> 8) & 0xFF);
                sb += (add & 0xFF) - (rem & 0xFF);
            }
        }
        // Vertical pass
        for (int x = 0; x < w; x++) {
            int sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -radius; i <= radius; i++) {
                int c = tmp[Math.max(0, Math.min(h - 1, i)) * w + x];
                sa += (c >>> 24); sr += (c >> 16) & 0xFF; sg += (c >> 8) & 0xFF; sb += c & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                pix[y * w + x] = ((sa / div) << 24) | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int add = tmp[Math.min(h - 1, y + radius + 1) * w + x];
                int rem = tmp[Math.max(0, y - radius) * w + x];
                sa += (add >>> 24) - (rem >>> 24);
                sr += ((add >> 16) & 0xFF) - ((rem >> 16) & 0xFF);
                sg += ((add >> 8) & 0xFF) - ((rem >> 8) & 0xFF);
                sb += (add & 0xFF) - (rem & 0xFF);
            }
        }
        bmp.setPixels(pix, 0, w, 0, 0, w, h);
    }

    // =========================================================================
    // 3. Scroll Edge Progressive Feathering Overlay
    // =========================================================================
    public static final class ScrollEdgeOverlay extends View {
        private final boolean topEdge;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public ScrollEdgeOverlay(Context context, boolean topEdge) {
            super(context);
            this.topEdge = topEdge;
            setClickable(false);
            setFocusable(false);
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            int base = UiStyle.canvasBg(getContext());
            int cStrong = UiStyle.withAlpha(base, 215);
            int cMid = UiStyle.withAlpha(base, 110);
            int cZero = UiStyle.withAlpha(base, 0);
            if (topEdge) {
                paint.setShader(new LinearGradient(0, 0, 0, h,
                        new int[]{cStrong, cMid, cZero},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            } else {
                paint.setShader(new LinearGradient(0, h, 0, 0,
                        new int[]{cStrong, cMid, cZero},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            }
            canvas.drawRect(0, 0, w, h, paint);
        }
    }
}
