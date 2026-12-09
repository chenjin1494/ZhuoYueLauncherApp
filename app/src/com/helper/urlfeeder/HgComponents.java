package com.helper.urlfeeder;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Apple HIG & Liquid Glass UI component kit for pure Android SDK (API 24-34).
 */
public final class HgComponents {
    private HgComponents() {}

    // =========================================================================
    // 1. iOS Liquid Switch (Spring thumb + touch elongation)
    // =========================================================================
    public static final class LiquidSwitch extends View {
        public interface OnCheckedChangeListener {
            void onCheckedChanged(LiquidSwitch view, boolean checked);
        }

        private boolean checked;
        private float progress; // 0..1
        private float stretch;  // 0..1 when pressed
        private OnCheckedChangeListener listener;
        private final LiquidGlass.SpringAnimator posSpring = new LiquidGlass.SpringAnimator(0f).setSpring(440f, 0.72f);
        private final LiquidGlass.SpringAnimator stretchSpring = new LiquidGlass.SpringAnimator(0f).setSpring(500f, 0.80f);
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final RectF thumbRect = new RectF();

        public LiquidSwitch(Context context) {
            super(context);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(UiStyle.dpf(context, 1f));
            thumbPaint.setColor(0xFFFFFFFF);
            if (Build.VERSION.SDK_INT >= 28) {
                thumbPaint.setShadowLayer(UiStyle.dpf(context, 3f), 0, UiStyle.dpf(context, 1.5f), 0x38000000);
            }
            posSpring.setListener(new LiquidGlass.SpringAnimator.Listener() {
                @Override public void onUpdate(float v) { progress = v; invalidate(); }
            });
            stretchSpring.setListener(new LiquidGlass.SpringAnimator.Listener() {
                @Override public void onUpdate(float v) { stretch = v; invalidate(); }
            });
            setClickable(true);
        }

        public void setChecked(boolean checked, boolean animate) {
            this.checked = checked;
            if (animate) posSpring.animateTo(checked ? 1f : 0f);
            else posSpring.snapTo(checked ? 1f : 0f);
        }

        public boolean isChecked() { return checked; }

        public void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
            this.listener = listener;
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = UiStyle.dp(getContext(), 52);
            int h = UiStyle.dp(getContext(), 30);
            setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                stretchSpring.animateTo(1f);
                return true;
            } else if (act == MotionEvent.ACTION_UP) {
                stretchSpring.animateTo(0f);
                if (ev.getX() >= -UiStyle.dp(getContext(), 12) && ev.getX() <= getWidth() + UiStyle.dp(getContext(), 12)) {
                    toggle();
                }
                return true;
            } else if (act == MotionEvent.ACTION_CANCEL) {
                stretchSpring.animateTo(0f);
                return true;
            }
            return super.onTouchEvent(ev);
        }

        public void toggle() {
            setChecked(!checked, true);
            UiStyle.hapticTick(this);
            if (listener != null) listener.onCheckedChanged(this, checked);
        }

        @Override protected void onDetachedFromWindow() {
            posSpring.stop();
            stretchSpring.stop();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float rad = h * 0.5f;
            rect.set(0, 0, w, h);

            int offColor = UiStyle.isDark(getContext()) ? 0xFF2B3442 : 0xFFD5DBE5;
            int onColor = UiStyle.accentGreen(getContext());
            trackPaint.setColor(lerpColor(offColor, onColor, Math.max(0f, Math.min(1f, progress))));
            canvas.drawRoundRect(rect, rad, rad, trackPaint);

            strokePaint.setColor(UiStyle.subtleStroke(getContext()));
            canvas.drawRoundRect(rect, rad, rad, strokePaint);

            float pad = UiStyle.dpf(getContext(), 2.5f);
            float baseD = h - pad * 2f;
            float extraW = baseD * 0.24f * Math.max(0f, stretch);
            float thumbW = baseD + extraW;
            float travel = Math.max(0f, w - pad * 2f - thumbW);
            float left = pad + travel * Math.max(0f, Math.min(1f, progress));
            thumbRect.set(left, pad, left + thumbW, pad + baseD);
            canvas.drawRoundRect(thumbRect, baseD * 0.5f, baseD * 0.5f, thumbPaint);
        }
    }

    // =========================================================================
    // 2. Liquid Segmented Control (Spring-sliding inner pill)
    // =========================================================================
    public static final class LiquidSegmentedControl extends FrameLayout {
        public interface OnSelectListener {
            void onSelect(int index);
        }

        private final String[] labels;
        private int selectedIndex = 0;
        private float indicatorPos = 0f;
        private OnSelectListener listener;
        private final TextView[] items;
        private final LinearLayout row;
        private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF pillRect = new RectF();
        private final LiquidGlass.SpringAnimator slideSpring = new LiquidGlass.SpringAnimator(0f).setSpring(380f, 0.78f);

        public LiquidSegmentedControl(Context context, String[] labels, int initialIndex, OnSelectListener onSelect) {
            super(context);
            this.labels = labels == null ? new String[0] : labels;
            this.selectedIndex = Math.max(0, Math.min(this.labels.length - 1, initialIndex));
            this.indicatorPos = this.selectedIndex;
            this.listener = onSelect;
            this.items = new TextView[this.labels.length];

            setWillNotDraw(false);
            GradientDrawable track = new GradientDrawable();
            track.setColor(UiStyle.controlFill(context));
            track.setCornerRadius(UiStyle.dp(context, UiStyle.R_CAPSULE));
            track.setStroke(1, UiStyle.subtleStroke(context));
            setBackground(track);
            int pad = UiStyle.dp(context, 3);
            setPadding(pad, pad, pad, pad);

            pillRim.setStyle(Paint.Style.STROKE);
            pillRim.setStrokeWidth(UiStyle.dpf(context, 1f));

            row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < this.labels.length; i++) {
                final int idx = i;
                TextView tv = new TextView(context);
                tv.setText(this.labels[i]);
                tv.setGravity(Gravity.CENTER);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setTextSize(12.5f);
                tv.setPadding(UiStyle.dp(context, 6), UiStyle.dp(context, 8), UiStyle.dp(context, 6), UiStyle.dp(context, 8));
                tv.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) {
                        select(idx, true);
                    }
                });
                items[i] = tv;
                row.addView(tv, new LinearLayout.LayoutParams(0, UiStyle.dp(context, 36), 1f));
            }
            addView(row, new LayoutParams(-1, -2));

            slideSpring.snapTo(this.selectedIndex);
            slideSpring.setListener(new LiquidGlass.SpringAnimator.Listener() {
                @Override public void onUpdate(float v) {
                    indicatorPos = v;
                    invalidate();
                }
            });
            updateLabelStyles();
        }

        public void select(int index, boolean notify) {
            if (labels.length == 0) return;
            index = Math.max(0, Math.min(labels.length - 1, index));
            boolean changed = index != selectedIndex;
            selectedIndex = index;
            slideSpring.animateTo(index);
            updateLabelStyles();
            if (changed) UiStyle.hapticTick(this);
            if (notify && listener != null) listener.onSelect(index);
        }

        public int getSelectedIndex() { return selectedIndex; }

        private void updateLabelStyles() {
            for (int i = 0; i < items.length; i++) {
                boolean active = (i == selectedIndex);
                items[i].setTextColor(active ? UiStyle.textPrimary(getContext()) : UiStyle.textSecondary(getContext()));
                if (active) Fonts.applyUiBold(items[i]); else Fonts.applyUi(items[i]);
            }
        }

        @Override protected void onDetachedFromWindow() {
            slideSpring.stop();
            super.onDetachedFromWindow();
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            int n = labels.length;
            if (n > 0 && getWidth() > 0 && getHeight() > 0) {
                int pad = getPaddingLeft();
                float innerW = Math.max(1f, getWidth() - pad * 2f);
                float segW = innerW / n;
                float left = pad + indicatorPos * segW;
                float top = getPaddingTop();
                float bottom = getHeight() - getPaddingBottom();
                float r = (bottom - top) * 0.5f;
                pillRect.set(left, top, left + segW, bottom);

                pillPaint.setColor(UiStyle.isDark(getContext()) ? 0xFF343F4F : 0xFFFFFFFF);
                if (Build.VERSION.SDK_INT >= 28) {
                    pillPaint.setShadowLayer(UiStyle.dpf(getContext(), 2.5f), 0, UiStyle.dpf(getContext(), 1f),
                            UiStyle.isDark(getContext()) ? 0x44000000 : 0x1E0F172A);
                }
                canvas.drawRoundRect(pillRect, r, r, pillPaint);

                pillRim.setColor(UiStyle.isDark(getContext()) ? 0x36FFFFFF : 0x24000000);
                canvas.drawRoundRect(pillRect, r, r, pillRim);
            }
            super.dispatchDraw(canvas);
        }
    }

    // =========================================================================
    // 3. Floating Liquid Glass Bottom TabBar (Compact <700dp, scrubbing + minimize)
    // =========================================================================
    public static final class LiquidTabBar extends LiquidGlass.GlassFrame {
        public interface OnTabSelectedListener {
            void onTabSelected(int index);
        }

        private final String[] labels;
        private final int[] icons;
        private int currentTab = 0;
        private float pillPos = 0f;
        private float minProgress = 0f; // 0 = expanded, 1 = minimized
        private OnTabSelectedListener listener;

        private final LinearLayout row;
        private final TextView[] labelViews;
        private final ImageView[] iconViews;
        private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF pillRect = new RectF();
        private final LiquidGlass.SpringAnimator pillSpring = new LiquidGlass.SpringAnimator(0f).setSpring(360f, 0.76f);
        private final LiquidGlass.SpringAnimator minSpring = new LiquidGlass.SpringAnimator(0f).setSpring(300f, 0.85f);

        private float downX = 0f;
        private boolean scrubbing = false;
        private int lastScrubIndex = -1;
        private final int touchSlop;

        public LiquidTabBar(Context context, String[] labels, int[] icons) {
            super(context);
            this.labels = labels;
            this.icons = icons;
            this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            setCornerRadiusDp(UiStyle.R_CAPSULE);
            setElevated(true);
            setInteractive(true);
            setPressScale(1.015f);

            pillRim.setStyle(Paint.Style.STROKE);
            pillRim.setStrokeWidth(UiStyle.dpf(context, 1f));

            int padH = UiStyle.dp(context, 6);
            int padV = UiStyle.dp(context, 5);
            setPadding(padH, padV, padH, padV);

            row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int n = labels.length;
            labelViews = new TextView[n];
            iconViews = new ImageView[n];
            for (int i = 0; i < n; i++) {
                final int idx = i;
                LinearLayout item = new LinearLayout(context);
                item.setOrientation(LinearLayout.VERTICAL);
                item.setGravity(Gravity.CENTER);
                ImageView iv = SfIcons.view(context, icons[i], UiStyle.textSecondary(context), 20);
                TextView tv = new TextView(context);
                tv.setText(labels[i]);
                tv.setTextSize(10.5f);
                tv.setSingleLine(true);
                tv.setGravity(Gravity.CENTER);
                Fonts.applyUi(tv);
                item.addView(iv, new LinearLayout.LayoutParams(UiStyle.dp(context, 22), UiStyle.dp(context, 22)));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
                tlp.topMargin = UiStyle.dp(context, 2);
                item.addView(tv, tlp);
                item.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) {
                        selectTab(idx, true);
                    }
                });
                iconViews[i] = iv;
                labelViews[i] = tv;
                row.addView(item, new LinearLayout.LayoutParams(0, UiStyle.dp(context, 50), 1f));
            }
            addView(row, new LayoutParams(-1, -2));

            pillSpring.setListener(new LiquidGlass.SpringAnimator.Listener() {
                @Override public void onUpdate(float v) {
                    pillPos = v;
                    invalidate();
                }
            });
            minSpring.setListener(new LiquidGlass.SpringAnimator.Listener() {
                @Override public void onUpdate(float v) {
                    minProgress = v;
                    applyMinimizeVisuals();
                }
            });
            updateColors();
        }

        public void setOnTabSelectedListener(OnTabSelectedListener listener) {
            this.listener = listener;
        }

        public void selectTab(int index, boolean notify) {
            if (labels.length == 0) return;
            index = Math.max(0, Math.min(labels.length - 1, index));
            boolean changed = index != currentTab;
            currentTab = index;
            pillSpring.animateTo(index);
            updateColors();
            if (changed) UiStyle.hapticTick(this);
            if (notify && listener != null) listener.onTabSelected(index);
        }

        public void setMinimized(boolean minimized) {
            minSpring.animateTo(minimized ? 1f : 0f);
        }

        private void applyMinimizeVisuals() {
            float p = Math.max(0f, Math.min(1f, minProgress));
            float s = 1f - 0.14f * p;
            row.setScaleY(1f - 0.12f * p);
            for (int i = 0; i < labelViews.length; i++) {
                labelViews[i].setAlpha(1f - p);
                iconViews[i].setTranslationY(UiStyle.dpf(getContext(), 6f) * p);
            }
            setTranslationY(UiStyle.dpf(getContext(), 6f) * p);
            setScaleX(s + 0.08f * (1f - s));
        }

        private void updateColors() {
            int activeColor = UiStyle.accent(getContext());
            int idleColor = UiStyle.textSecondary(getContext());
            for (int i = 0; i < labels.length; i++) {
                boolean active = i == currentTab;
                int c = active ? activeColor : idleColor;
                if (iconViews[i].getDrawable() instanceof SfIcons.SymbolDrawable) {
                    ((SfIcons.SymbolDrawable) iconViews[i].getDrawable()).setTintColor(c);
                }
                labelViews[i].setTextColor(c);
                if (active) Fonts.applyUiBold(labelViews[i]); else Fonts.applyUi(labelViews[i]);
            }
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                downX = ev.getX();
                scrubbing = false;
                lastScrubIndex = currentTab;
            } else if (act == MotionEvent.ACTION_MOVE) {
                if (Math.abs(ev.getX() - downX) > touchSlop) {
                    scrubbing = true;
                    return true;
                }
            }
            return super.onInterceptTouchEvent(ev);
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            int n = labels.length;
            if (n > 0 && (scrubbing || act == MotionEvent.ACTION_MOVE)) {
                float pad = getPaddingLeft();
                float innerW = Math.max(1f, getWidth() - pad * 2f);
                float segW = innerW / n;
                float rawPos = (ev.getX() - pad - segW * 0.5f) / segW;
                float clamped = Math.max(0f, Math.min(n - 1, rawPos));
                if (act == MotionEvent.ACTION_MOVE) {
                    pillSpring.snapTo(clamped);
                    int nearest = Math.round(clamped);
                    if (nearest != lastScrubIndex) {
                        lastScrubIndex = nearest;
                        currentTab = nearest;
                        updateColors();
                        UiStyle.hapticTick(this);
                        if (listener != null) listener.onTabSelected(nearest);
                    }
                    return true;
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    scrubbing = false;
                    int target = Math.max(0, Math.min(n - 1, Math.round(clamped)));
                    selectTab(target, true);
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }

        @Override protected void onDetachedFromWindow() {
            pillSpring.stop();
            minSpring.stop();
            super.onDetachedFromWindow();
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            int n = labels.length;
            if (n > 0 && getWidth() > 0 && getHeight() > 0) {
                int padH = getPaddingLeft();
                int padV = getPaddingTop();
                float innerW = Math.max(1f, getWidth() - padH * 2f);
                float segW = innerW / n;
                float left = padH + pillPos * segW;
                float top = padV;
                float bottom = getHeight() - getPaddingBottom();
                float r = (bottom - top) * 0.5f;
                pillRect.set(left, top, left + segW, bottom);

                pillPaint.setColor(UiStyle.glassActivePillFill(getContext()));
                canvas.drawRoundRect(pillRect, r, r, pillPaint);

                pillRim.setShader(new LinearGradient(left, top, left + segW, bottom,
                        new int[]{UiStyle.glassRimTopLeft(getContext()), 0x14FFFFFF, UiStyle.glassRimBottomRight(getContext())},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(pillRect, r, r, pillRim);
            }
            super.dispatchDraw(canvas);
        }
    }

    // =========================================================================
    // 4. Floating Liquid Glass Sidebar (Wide >=700dp iPadOS 26 style)
    // =========================================================================
    public static final class LiquidSidebar extends LiquidGlass.GlassFrame {
        public interface OnTabSelectedListener {
            void onTabSelected(int index);
        }

        private final String[] labels;
        private final int[] icons;
        private int currentTab = 0;
        private float pillY = 0f;
        private boolean collapsed = false;
        private OnTabSelectedListener listener;

        private final LinearLayout itemsHolder;
        private final LinearLayout brandWords;
        private final TextView versionBadge;
        private final TextView[] labelViews;
        private final ImageView[] iconViews;
        private final View[] rowViews;
        private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF pillRect = new RectF();
        private final LiquidGlass.SpringAnimator pillSpring = new LiquidGlass.SpringAnimator(0f).setSpring(360f, 0.78f);

        public LiquidSidebar(Context context, String[] labels, int[] icons, String versionLabel) {
            super(context);
            this.labels = labels;
            this.icons = icons;
            setCornerRadiusDp(26);
            setElevated(true);
            pillRim.setStyle(Paint.Style.STROKE);
            pillRim.setStrokeWidth(UiStyle.dpf(context, 1f));

            LinearLayout container = new LinearLayout(context);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setPadding(UiStyle.dp(context, 12), UiStyle.dp(context, 16), UiStyle.dp(context, 12), UiStyle.dp(context, 14));

            // Brand header + collapse toggle
            LinearLayout head = new LinearLayout(context);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(UiStyle.dp(context, 6), UiStyle.dp(context, 2), UiStyle.dp(context, 4), UiStyle.dp(context, 14));

            FrameLayout appOrb = new FrameLayout(context);
            GradientDrawable orbBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{UiStyle.accent(context), UiStyle.accentBlue(context)});
            orbBg.setCornerRadius(UiStyle.dp(context, 12));
            appOrb.setBackground(orbBg);
            ImageView orbIc = SfIcons.view(context, SfIcons.ORB, Color.WHITE, 18);
            FrameLayout.LayoutParams oilp = new FrameLayout.LayoutParams(-2, -2); oilp.gravity = Gravity.CENTER;
            appOrb.addView(orbIc, oilp);
            appOrb.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    toggleCollapsed();
                }
            });
            head.addView(appOrb, new LinearLayout.LayoutParams(UiStyle.dp(context, 36), UiStyle.dp(context, 36)));

            brandWords = new LinearLayout(context);
            brandWords.setOrientation(LinearLayout.VERTICAL);
            brandWords.setPadding(UiStyle.dp(context, 10), 0, 0, 0);
            TextView title = new TextView(context);
            title.setText("万能转发器");
            title.setTextSize(15f);
            title.setTextColor(UiStyle.textPrimary(context));
            title.setSingleLine(true);
            Fonts.applyUiBold(title);
            TextView sub = new TextView(context);
            sub.setText("设备工作台");
            sub.setTextSize(11f);
            sub.setTextColor(UiStyle.textTertiary(context));
            sub.setSingleLine(true);
            Fonts.applyUi(sub);
            brandWords.addView(title);
            brandWords.addView(sub);
            head.addView(brandWords, new LinearLayout.LayoutParams(0, -2, 1f));
            container.addView(head);

            itemsHolder = new LinearLayout(context);
            itemsHolder.setOrientation(LinearLayout.VERTICAL);
            int n = labels.length;
            labelViews = new TextView[n];
            iconViews = new ImageView[n];
            rowViews = new View[n];
            for (int i = 0; i < n; i++) {
                final int idx = i;
                LinearLayout row = new LinearLayout(context);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(UiStyle.dp(context, 12), 0, UiStyle.dp(context, 12), 0);
                ImageView iv = SfIcons.view(context, icons[i], UiStyle.textSecondary(context), 19);
                TextView tv = new TextView(context);
                tv.setText(labels[i]);
                tv.setTextSize(14f);
                tv.setSingleLine(true);
                tv.setPadding(UiStyle.dp(context, 12), 0, 0, 0);
                Fonts.applyUi(tv);
                row.addView(iv, new LinearLayout.LayoutParams(UiStyle.dp(context, 22), UiStyle.dp(context, 22)));
                row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
                row.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) {
                        selectTab(idx, true);
                    }
                });
                iconViews[i] = iv;
                labelViews[i] = tv;
                rowViews[i] = row;
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, UiStyle.dp(context, 46));
                if (i > 0) rlp.topMargin = UiStyle.dp(context, 4);
                itemsHolder.addView(row, rlp);
            }
            container.addView(itemsHolder, new LinearLayout.LayoutParams(-1, 0, 1f));

            versionBadge = new TextView(context);
            versionBadge.setText(versionLabel);
            versionBadge.setTextSize(11f);
            versionBadge.setGravity(Gravity.CENTER);
            versionBadge.setTextColor(UiStyle.textTertiary(context));
            versionBadge.setPadding(UiStyle.dp(context, 10), UiStyle.dp(context, 6), UiStyle.dp(context, 10), UiStyle.dp(context, 6));
            versionBadge.setBackground(UiStyle.capsule(context, UiStyle.controlFill(context), UiStyle.subtleStroke(context)));
            Fonts.applyTabular(versionBadge);
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
            vlp.topMargin = UiStyle.dp(context, 10);
            container.addView(versionBadge, vlp);

            addView(container, new LayoutParams(-1, -1));

            pillSpring.setListener(new LiquidGlass.SpringAnimator.Listener() {
                @Override public void onUpdate(float v) {
                    pillY = v;
                    invalidate();
                }
            });
            updateColors();
        }

        public void setOnTabSelectedListener(OnTabSelectedListener listener) {
            this.listener = listener;
        }

        public void selectTab(int index, boolean notify) {
            if (labels.length == 0) return;
            index = Math.max(0, Math.min(labels.length - 1, index));
            boolean changed = index != currentTab;
            currentTab = index;
            pillSpring.animateTo(index);
            updateColors();
            if (changed) UiStyle.hapticTick(this);
            if (notify && listener != null) listener.onTabSelected(index);
        }

        public void toggleCollapsed() {
            collapsed = !collapsed;
            UiStyle.hapticTick(this);
            ViewGroup.LayoutParams lp = getLayoutParams();
            if (lp != null) {
                lp.width = UiStyle.dp(getContext(), collapsed ? 72 : 204);
                setLayoutParams(lp);
            }
            brandWords.setVisibility(collapsed ? GONE : VISIBLE);
            versionBadge.setVisibility(collapsed ? GONE : VISIBLE);
            for (TextView tv : labelViews) tv.setVisibility(collapsed ? GONE : VISIBLE);
        }

        private void updateColors() {
            int activeColor = UiStyle.accent(getContext());
            int idleColor = UiStyle.textSecondary(getContext());
            for (int i = 0; i < labels.length; i++) {
                boolean active = i == currentTab;
                int c = active ? activeColor : idleColor;
                if (iconViews[i].getDrawable() instanceof SfIcons.SymbolDrawable) {
                    ((SfIcons.SymbolDrawable) iconViews[i].getDrawable()).setTintColor(c);
                }
                labelViews[i].setTextColor(active ? UiStyle.textPrimary(getContext()) : idleColor);
                if (active) Fonts.applyUiBold(labelViews[i]); else Fonts.applyUi(labelViews[i]);
            }
        }

        @Override protected void onDetachedFromWindow() {
            pillSpring.stop();
            super.onDetachedFromWindow();
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (rowViews.length > 0 && rowViews[0].getHeight() > 0) {
                int idx0 = Math.max(0, Math.min(rowViews.length - 1, (int) Math.floor(pillY)));
                int idx1 = Math.max(0, Math.min(rowViews.length - 1, idx0 + 1));
                float frac = pillY - idx0;
                View v0 = rowViews[idx0];
                View v1 = rowViews[idx1];
                int[] off0 = new int[2], off1 = new int[2], self = new int[2];
                getLocationInWindow(self);
                v0.getLocationInWindow(off0);
                v1.getLocationInWindow(off1);
                float y0 = off0[1] - self[1];
                float y1 = off1[1] - self[1];
                float top = y0 + (y1 - y0) * frac;
                float left = off0[0] - self[0];
                float right = left + v0.getWidth();
                float bottom = top + v0.getHeight();
                float r = (bottom - top) * 0.5f;

                pillRect.set(left, top, right, bottom);
                pillPaint.setColor(UiStyle.glassActivePillFill(getContext()));
                canvas.drawRoundRect(pillRect, r, r, pillPaint);

                pillRim.setShader(new LinearGradient(left, top, right, bottom,
                        new int[]{UiStyle.glassRimTopLeft(getContext()), 0x14FFFFFF, UiStyle.glassRimBottomRight(getContext())},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(pillRect, r, r, pillRim);
            }
            super.dispatchDraw(canvas);
        }
    }

    // =========================================================================
    // 5. Floating Liquid Glass Top Header (Large Title Collapsing on Scroll)
    // =========================================================================
    public static final class LiquidHeader extends FrameLayout {
        private final LiquidGlass.GlassFrame pillBar;
        private final TextView compactTitle;
        private final LinearLayout rightActions;
        private final TextView largeTitle;
        private final TextView largeSubtitle;
        private final LinearLayout largeWrap;

        public LiquidHeader(Context context, String titleText, String subtitleText) {
            super(context);
            setClipChildren(false);
            setClipToPadding(false);

            // Large title beneath/top
            largeWrap = new LinearLayout(context);
            largeWrap.setOrientation(LinearLayout.VERTICAL);
            largeWrap.setPadding(UiStyle.dp(context, 4), UiStyle.dp(context, 4), UiStyle.dp(context, 4), UiStyle.dp(context, 8));
            largeTitle = new TextView(context);
            largeTitle.setText(titleText);
            largeTitle.setTextSize(28f);
            largeTitle.setTextColor(UiStyle.textPrimary(context));
            Fonts.applyUiBold(largeTitle);
            largeSubtitle = new TextView(context);
            largeSubtitle.setText(subtitleText);
            largeSubtitle.setTextSize(12.5f);
            largeSubtitle.setTextColor(UiStyle.textTertiary(context));
            Fonts.applyUi(largeSubtitle);
            largeWrap.addView(largeTitle);
            if (subtitleText != null && subtitleText.length() > 0) {
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
                slp.topMargin = UiStyle.dp(context, 2);
                largeWrap.addView(largeSubtitle, slp);
            }
            addView(largeWrap, new LayoutParams(-1, -2));

            // Compact floating glass pill (cross-fades in as content scrolls)
            pillBar = new LiquidGlass.GlassFrame(context);
            pillBar.setCornerRadiusDp(UiStyle.R_CAPSULE);
            pillBar.setElevated(true);
            pillBar.setAlpha(0f);
            pillBar.setVisibility(GONE);

            LinearLayout barInner = new LinearLayout(context);
            barInner.setGravity(Gravity.CENTER_VERTICAL);
            barInner.setPadding(UiStyle.dp(context, 16), UiStyle.dp(context, 9), UiStyle.dp(context, 12), UiStyle.dp(context, 9));
            compactTitle = new TextView(context);
            compactTitle.setText(titleText);
            compactTitle.setTextSize(16f);
            compactTitle.setTextColor(UiStyle.textPrimary(context));
            Fonts.applyUiBold(compactTitle);
            barInner.addView(compactTitle, new LinearLayout.LayoutParams(0, -2, 1f));
            rightActions = new LinearLayout(context);
            rightActions.setGravity(Gravity.CENTER_VERTICAL);
            barInner.addView(rightActions, new LinearLayout.LayoutParams(-2, -2));
            pillBar.addView(barInner, new LayoutParams(-1, -2));
            addView(pillBar, new LayoutParams(-1, -2));
        }

        public void bindBackdrop(View backdrop) {
            pillBar.bindBackdrop(backdrop);
        }

        public void setCompactOnly(boolean compactOnly) {
            largeWrap.setVisibility(compactOnly ? GONE : VISIBLE);
        }

        public void setTitle(String title, String subtitle) {
            largeTitle.setText(title);
            compactTitle.setText(title);
            largeSubtitle.setText(subtitle == null ? "" : subtitle);
            largeSubtitle.setVisibility(subtitle == null || subtitle.length() == 0 ? GONE : VISIBLE);
        }

        public void addCompactAction(View v) {
            rightActions.addView(v);
        }

        public void updateScroll(int scrollY) {
            float threshold = UiStyle.dpf(getContext(), 44f);
            float p = Math.max(0f, Math.min(1f, scrollY / threshold));
            largeWrap.setAlpha(1f - p);
            largeWrap.setTranslationY(-p * UiStyle.dpf(getContext(), 10f));
            if (p > 0.08f) {
                if (pillBar.getVisibility() != VISIBLE) pillBar.setVisibility(VISIBLE);
                pillBar.setAlpha(Math.min(1f, (p - 0.08f) / 0.6f));
                pillBar.markBackdropDirty();
            } else {
                pillBar.setAlpha(0f);
                if (pillBar.getVisibility() != GONE) pillBar.setVisibility(GONE);
            }
        }
    }

    // =========================================================================
    // 6. Inset Grouped Section & Rows (Clean HIG Content Substrate)
    // =========================================================================
    public static LinearLayout insetSection(Context context, String header, String footer) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        if (header != null && header.length() > 0) {
            TextView h = new TextView(context);
            h.setText(header);
            h.setTextSize(12.5f);
            h.setTextColor(UiStyle.textSecondary(context));
            h.setPadding(UiStyle.dp(context, 14), 0, UiStyle.dp(context, 14), UiStyle.dp(context, 6));
            Fonts.applyUiBold(h);
            wrap.addView(h);
        }
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyle.cardDrawable(context, UiStyle.R_CARD));
        card.setTag("card");
        wrap.addView(card, new LinearLayout.LayoutParams(-1, -2));

        if (footer != null && footer.length() > 0) {
            TextView f = new TextView(context);
            f.setText(footer);
            f.setTextSize(11.5f);
            f.setTextColor(UiStyle.textTertiary(context));
            f.setPadding(UiStyle.dp(context, 14), UiStyle.dp(context, 6), UiStyle.dp(context, 14), 0);
            Fonts.applyUi(f);
            wrap.addView(f);
        }
        return wrap;
    }

    public static LinearLayout sectionCard(LinearLayout section) {
        Object tag = section.getTag();
        View found = section.findViewWithTag("card");
        return found instanceof LinearLayout ? (LinearLayout) found : section;
    }

    public static void addDivider(LinearLayout card, Context c, int leftInsetDp) {
        if (card.getChildCount() == 0) return;
        View div = new View(c);
        div.setBackgroundColor(UiStyle.separator(c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
        lp.leftMargin = UiStyle.dp(c, leftInsetDp);
        lp.rightMargin = UiStyle.dp(c, 14);
        card.addView(div, lp);
    }

    public static View groupedRow(final Context c, int icon, int badgeBg, String title, String subtitle,
                                  String trailingText, int trailingColor, boolean showChevron, final Runnable onClick) {
        final LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiStyle.dp(c, 14), UiStyle.dp(c, 11), UiStyle.dp(c, 14), UiStyle.dp(c, 11));
        row.setMinimumHeight(UiStyle.dp(c, 52));

        if (icon > 0) {
            FrameLayout badge = SfIcons.badge(c, icon, badgeBg, Color.WHITE, 30);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(UiStyle.dp(c, 30), UiStyle.dp(c, 30));
            blp.rightMargin = UiStyle.dp(c, 12);
            row.addView(badge, blp);
        }

        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(c);
        tvTitle.setText(title);
        tvTitle.setTextSize(14.5f);
        tvTitle.setTextColor(UiStyle.textPrimary(c));
        Fonts.applyUi(tvTitle);
        words.addView(tvTitle);
        if (subtitle != null && subtitle.length() > 0) {
            TextView tvSub = new TextView(c);
            tvSub.setText(subtitle);
            tvSub.setTextSize(11.5f);
            tvSub.setTextColor(UiStyle.textTertiary(c));
            tvSub.setPadding(0, UiStyle.dp(c, 2), 0, 0);
            Fonts.applyUi(tvSub);
            words.addView(tvSub);
        }
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));

        if (trailingText != null && trailingText.length() > 0) {
            TextView tvState = new TextView(c);
            tvState.setText(trailingText);
            tvState.setTextSize(12.5f);
            tvState.setTextColor(trailingColor);
            tvState.setGravity(Gravity.END);
            tvState.setPadding(UiStyle.dp(c, 8), 0, UiStyle.dp(c, showChevron ? 6 : 0), 0);
            Fonts.applyTabular(tvState);
            row.addView(tvState);
        }

        if (showChevron) {
            ImageView chev = SfIcons.view(c, SfIcons.CHEVRON_RIGHT, UiStyle.textTertiary(c), 15);
            row.addView(chev, new LinearLayout.LayoutParams(UiStyle.dp(c, 16), UiStyle.dp(c, 16)));
        }

        if (onClick != null) {
            attachRowPressFx(row, onClick);
        }
        return row;
    }

    public static View groupedSwitchRow(final Context c, int icon, int badgeBg, String title, String subtitle,
                                        boolean checked, final LiquidSwitch.OnCheckedChangeListener onChanged) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiStyle.dp(c, 14), UiStyle.dp(c, 10), UiStyle.dp(c, 14), UiStyle.dp(c, 10));
        row.setMinimumHeight(UiStyle.dp(c, 54));

        if (icon > 0) {
            FrameLayout badge = SfIcons.badge(c, icon, badgeBg, Color.WHITE, 30);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(UiStyle.dp(c, 30), UiStyle.dp(c, 30));
            blp.rightMargin = UiStyle.dp(c, 12);
            row.addView(badge, blp);
        }

        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(c);
        tvTitle.setText(title);
        tvTitle.setTextSize(14.5f);
        tvTitle.setTextColor(UiStyle.textPrimary(c));
        Fonts.applyUi(tvTitle);
        words.addView(tvTitle);
        if (subtitle != null && subtitle.length() > 0) {
            TextView tvSub = new TextView(c);
            tvSub.setText(subtitle);
            tvSub.setTextSize(11.5f);
            tvSub.setTextColor(UiStyle.textTertiary(c));
            tvSub.setPadding(0, UiStyle.dp(c, 2), UiStyle.dp(c, 8), 0);
            Fonts.applyUi(tvSub);
            words.addView(tvSub);
        }
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));

        final LiquidSwitch sw = new LiquidSwitch(c);
        sw.setChecked(checked, false);
        sw.setOnCheckedChangeListener(onChanged);
        row.addView(sw);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sw.toggle();
            }
        });
        return row;
    }

    public static void attachRowPressFx(final View row, final Runnable onClick) {
        row.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    v.setBackgroundColor(UiStyle.pressHighlight(v.getContext()));
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.setBackgroundColor(Color.TRANSPARENT);
                }
                return false;
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiStyle.hapticClick(v);
                onClick.run();
            }
        });
    }

    // =========================================================================
    // 7. Interactive Liquid Glass Capsule / Pill Buttons
    // =========================================================================
    public static LiquidGlass.GlassFrame glassPillButton(Context c, String label, int icon, int tintFill,
                                                         int contentColor, View backdropSource, final View.OnClickListener onClick) {
        return glassPillButton(c, label, icon, tintFill, contentColor, backdropSource, false, onClick);
    }

    public static LiquidGlass.GlassFrame compactGlassPillButton(Context c, String label, int icon, int tintFill,
                                                                int contentColor, View backdropSource, final View.OnClickListener onClick) {
        return glassPillButton(c, label, icon, tintFill, contentColor, backdropSource, true, onClick);
    }

    private static LiquidGlass.GlassFrame glassPillButton(Context c, String label, int icon, int tintFill,
                                                          int contentColor, View backdropSource, boolean compact,
                                                          final View.OnClickListener onClick) {
        LiquidGlass.GlassFrame btn = new LiquidGlass.GlassFrame(c);
        btn.setCornerRadiusDp(UiStyle.R_CAPSULE);
        btn.setElevated(true);
        btn.setInteractive(true);
        btn.setPressScale(0.96f);
        if (tintFill != 0) btn.setTintOverride(tintFill);
        if (backdropSource != null) btn.bindBackdrop(backdropSource);

        LinearLayout inner = new LinearLayout(c);
        inner.setGravity(Gravity.CENTER);
        inner.setPadding(
                UiStyle.dp(c, compact ? 12 : 16),
                UiStyle.dp(c, compact ? 5 : 11),
                UiStyle.dp(c, compact ? 12 : 16),
                UiStyle.dp(c, compact ? 5 : 11));
        if (icon > 0) {
            ImageView iv = SfIcons.view(c, icon, contentColor, compact ? 15 : 17);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    UiStyle.dp(c, compact ? 15 : 18), UiStyle.dp(c, compact ? 15 : 18));
            if (label != null && label.length() > 0) ilp.rightMargin = UiStyle.dp(c, compact ? 5 : 6);
            inner.addView(iv, ilp);
        }
        if (label != null && label.length() > 0) {
            TextView tv = new TextView(c);
            tv.setText(label);
            tv.setTextSize(compact ? 12.5f : 14f);
            tv.setSingleLine(true);
            tv.setIncludeFontPadding(false);
            tv.setTextColor(contentColor);
            Fonts.applyUiBold(tv);
            inner.addView(tv);
        }
        btn.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        btn.setMinimumHeight(UiStyle.dp(c, compact ? 34 : 46));
        if (onClick != null) {
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    UiStyle.hapticClick(v);
                    onClick.onClick(v);
                }
            });
        }
        return btn;
    }

    public static LiquidGlass.GlassFrame circularIconButton(Context c, int icon, int iconColor, View backdrop, final View.OnClickListener onClick) {
        LiquidGlass.GlassFrame btn = new LiquidGlass.GlassFrame(c);
        btn.setCornerRadiusDp(UiStyle.R_CAPSULE);
        btn.setElevated(true);
        btn.setInteractive(true);
        btn.setPressScale(0.92f);
        if (backdrop != null) btn.bindBackdrop(backdrop);
        ImageView iv = SfIcons.view(c, icon, iconColor, 18);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER;
        btn.addView(iv, lp);
        if (onClick != null) {
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    UiStyle.hapticClick(v);
                    onClick.onClick(v);
                }
            });
        }
        return btn;
    }

    // =========================================================================
    // 8. Apple HIG Liquid Sheet (Drag-to-dismiss + Background depth scale-down)
    // =========================================================================
    public static final class LiquidSheet {
        private final FrameLayout hostRoot;
        private final View depthTarget;
        private final FrameLayout overlay;
        private final View scrim;
        private final LiquidGlass.GlassFrame sheetCard;
        private final ScrollView scroll;
        private final LinearLayout body;
        private final LiquidGlass.SpringAnimator slideSpring;
        private boolean dismissed = false;
        private Runnable onDismissListener;

        public LiquidSheet(Activity activity, View depthTarget, String title, String subtitle, boolean large) {
            this.depthTarget = depthTarget;
            this.hostRoot = (FrameLayout) activity.findViewById(android.R.id.content);

            overlay = new FrameLayout(activity);
            overlay.setClickable(true);
            overlay.setTag("hg_active_modal");
            overlay.setTag(R_MODAL_CALLBACK, new Runnable() {
                @Override public void run() { dismiss(); }
            });

            scrim = new View(activity);
            scrim.setBackgroundColor(0x6E000000);
            scrim.setAlpha(0f);
            scrim.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dismiss(); }
            });
            overlay.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

            sheetCard = new LiquidGlass.GlassFrame(activity);
            sheetCard.setCornerRadiusDp(UiStyle.R_SHEET);
            sheetCard.setElevated(true);
            sheetCard.setTintOverride(UiStyle.isDark(activity) ? 0xEA161C24 : 0xF2F7F9FC);
            if (depthTarget != null) sheetCard.bindBackdrop(depthTarget);

            LinearLayout shell = new LinearLayout(activity);
            shell.setOrientation(LinearLayout.VERTICAL);

            // Drag handle + Header
            LinearLayout handleArea = new LinearLayout(activity);
            handleArea.setOrientation(LinearLayout.VERTICAL);
            handleArea.setGravity(Gravity.CENTER_HORIZONTAL);
            handleArea.setPadding(UiStyle.dp(activity, 18), UiStyle.dp(activity, 10), UiStyle.dp(activity, 18), UiStyle.dp(activity, 10));

            View grabber = new View(activity);
            grabber.setBackground(UiStyle.capsule(activity, UiStyle.isDark(activity) ? 0x55FFFFFF : 0x33000000, 0));
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(UiStyle.dp(activity, 40), UiStyle.dp(activity, 5));
            glp.bottomMargin = UiStyle.dp(activity, 12);
            handleArea.addView(grabber, glp);

            LinearLayout header = new LinearLayout(activity);
            header.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout titles = new LinearLayout(activity);
            titles.setOrientation(LinearLayout.VERTICAL);
            TextView tvTitle = new TextView(activity);
            tvTitle.setText(title);
            tvTitle.setTextSize(19f);
            tvTitle.setTextColor(UiStyle.textPrimary(activity));
            Fonts.applyUiBold(tvTitle);
            titles.addView(tvTitle);
            if (subtitle != null && subtitle.length() > 0) {
                TextView tvSub = new TextView(activity);
                tvSub.setText(subtitle);
                tvSub.setTextSize(12f);
                tvSub.setTextColor(UiStyle.textTertiary(activity));
                Fonts.applyUi(tvSub);
                titles.addView(tvSub);
            }
            header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));

            View closeBtn = circularIconButton(activity, SfIcons.CLOSE, UiStyle.textSecondary(activity), null, new View.OnClickListener() {
                @Override public void onClick(View v) { dismiss(); }
            });
            header.addView(closeBtn, new LinearLayout.LayoutParams(UiStyle.dp(activity, 34), UiStyle.dp(activity, 34)));
            handleArea.addView(header, new LinearLayout.LayoutParams(-1, -2));
            shell.addView(handleArea, new LinearLayout.LayoutParams(-1, -2));

            View sep = new View(activity);
            sep.setBackgroundColor(UiStyle.separator(activity));
            shell.addView(sep, new LinearLayout.LayoutParams(-1, 1));

            scroll = new ScrollView(activity);
            scroll.setSmoothScrollingEnabled(true);
            body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(UiStyle.dp(activity, 18), UiStyle.dp(activity, 14), UiStyle.dp(activity, 18), UiStyle.dp(activity, 28));
            scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
            shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

            sheetCard.addView(shell, new FrameLayout.LayoutParams(-1, -1));

            int widthDp = activity.getResources().getConfiguration().screenWidthDp;
            int heightPx = activity.getResources().getDisplayMetrics().heightPixels;
            int sheetW = widthDp >= 640 ? UiStyle.dp(activity, Math.min(560, widthDp - 48)) : -1;
            int sheetH = large ? (int) (heightPx * 0.88f) : (int) (heightPx * 0.72f);
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(sheetW, sheetH);
            slp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            if (widthDp >= 640) slp.bottomMargin = UiStyle.dp(activity, 16);
            overlay.addView(sheetCard, slp);

            slideSpring = new LiquidGlass.SpringAnimator(heightPx).setSpring(310f, 0.84f);
            slideSpring.setListener(new LiquidGlass.SpringAnimator.Listener() {
                @Override public void onUpdate(float y) {
                    sheetCard.setTranslationY(Math.max(0f, y));
                    float openFrac = 1f - Math.max(0f, Math.min(1f, y / Math.max(1f, sheetCard.getHeight())));
                    scrim.setAlpha(openFrac);
                    if (LiquidSheet.this.depthTarget != null) {
                        float ds = 1f - 0.055f * openFrac;
                        LiquidSheet.this.depthTarget.setScaleX(ds);
                        LiquidSheet.this.depthTarget.setScaleY(ds);
                    }
                }
            });

            attachDragToDismiss(handleArea);
        }

        public LinearLayout body() { return body; }

        public LiquidSheet setOnDismiss(Runnable r) {
            this.onDismissListener = r;
            return this;
        }

        private void attachDragToDismiss(View handle) {
            handle.setOnTouchListener(new View.OnTouchListener() {
                float downY = 0f, startTy = 0f;
                @Override public boolean onTouch(View v, MotionEvent e) {
                    int act = e.getActionMasked();
                    if (act == MotionEvent.ACTION_DOWN) {
                        downY = e.getRawY();
                        startTy = sheetCard.getTranslationY();
                        return true;
                    } else if (act == MotionEvent.ACTION_MOVE) {
                        float dy = Math.max(0f, startTy + (e.getRawY() - downY));
                        slideSpring.snapTo(dy);
                        return true;
                    } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                        float dy = sheetCard.getTranslationY();
                        if (dy > Math.max(UiStyle.dp(v.getContext(), 110), sheetCard.getHeight() * 0.24f)) {
                            dismiss();
                        } else {
                            slideSpring.animateTo(0f);
                        }
                        return true;
                    }
                    return false;
                }
            });
        }

        public void show() {
            if (hostRoot == null) return;
            hostRoot.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
            sheetCard.setTranslationY(hostRoot.getResources().getDisplayMetrics().heightPixels);
            overlay.post(new Runnable() {
                @Override public void run() {
                    slideSpring.snapTo(Math.max(300, sheetCard.getHeight()));
                    slideSpring.animateTo(0f);
                }
            });
        }

        public void dismiss() {
            if (dismissed) return;
            dismissed = true;
            float targetY = Math.max(600, sheetCard.getHeight() + 80);
            slideSpring.animateTo(targetY, new Runnable() {
                @Override public void run() {
                    if (depthTarget != null) {
                        depthTarget.setScaleX(1f);
                        depthTarget.setScaleY(1f);
                    }
                    try { hostRoot.removeView(overlay); } catch (Throwable ignored) {}
                    if (onDismissListener != null) onDismissListener.run();
                }
            });
        }
    }

    /** Dismisses the top-most active LiquidSheet or LiquidAlert if present; returns true if handled. */
    public static boolean dismissTopModal(Activity activity) {
        if (activity == null) return false;
        FrameLayout root = (FrameLayout) activity.findViewById(android.R.id.content);
        if (root == null) return false;
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View child = root.getChildAt(i);
            Object tag = child.getTag();
            if ("hg_active_modal".equals(tag) && child.getTag(R_MODAL_CALLBACK) instanceof Runnable) {
                ((Runnable) child.getTag(R_MODAL_CALLBACK)).run();
                return true;
            }
        }
        return false;
    }

    private static final int R_MODAL_CALLBACK = 0x7f090011;

    // =========================================================================
    // 9. Apple HIG Liquid Glass Alert / Action Modal
    // =========================================================================
    public static final class LiquidAlert {
        public static final int STYLE_DEFAULT = 0;
        public static final int STYLE_PRIMARY = 1;
        public static final int STYLE_DESTRUCTIVE = 2;

        private final Activity activity;
        private final FrameLayout hostRoot;
        private final FrameLayout overlay;
        private final LiquidGlass.GlassFrame card;
        private final LinearLayout contentSlot;
        private final LinearLayout actionsCol;
        private final TextView titleView;
        private final TextView msgView;
        private boolean dismissed = false;
        private Runnable onCancel;

        public LiquidAlert(Activity activity, String title, String message) {
            this.activity = activity;
            this.hostRoot = (FrameLayout) activity.findViewById(android.R.id.content);

            overlay = new FrameLayout(activity);
            overlay.setClickable(true);
            overlay.setTag("hg_active_modal");
            overlay.setTag(R_MODAL_CALLBACK, new Runnable() {
                @Override public void run() {
                    if (onCancel != null) onCancel.run();
                    dismiss();
                }
            });

            View scrim = new View(activity);
            scrim.setBackgroundColor(0x6B000000);
            scrim.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (onCancel != null) onCancel.run();
                    dismiss();
                }
            });
            overlay.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

            card = new LiquidGlass.GlassFrame(activity);
            card.setCornerRadiusDp(28);
            card.setElevated(true);
            card.setTintOverride(UiStyle.isDark(activity) ? 0xEE181F29 : 0xF5F8FAFC);

            LinearLayout box = new LinearLayout(activity);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(UiStyle.dp(activity, 20), UiStyle.dp(activity, 20), UiStyle.dp(activity, 20), UiStyle.dp(activity, 18));

            titleView = new TextView(activity);
            titleView.setText(title == null ? "" : title);
            titleView.setTextSize(17.5f);
            titleView.setTextColor(UiStyle.textPrimary(activity));
            titleView.setGravity(Gravity.CENTER);
            Fonts.applyUiBold(titleView);
            box.addView(titleView);

            msgView = new TextView(activity);
            if (message != null && message.length() > 0) {
                msgView.setText(message);
                msgView.setTextSize(13.5f);
                msgView.setTextColor(UiStyle.textSecondary(activity));
                msgView.setGravity(Gravity.CENTER);
                msgView.setLineSpacing(UiStyle.dp(activity, 3), 1f);
                msgView.setPadding(0, UiStyle.dp(activity, 8), 0, 0);
                Fonts.applyUi(msgView);
                box.addView(msgView);
            }

            contentSlot = new LinearLayout(activity);
            contentSlot.setOrientation(LinearLayout.VERTICAL);
            contentSlot.setPadding(0, UiStyle.dp(activity, 10), 0, 0);
            contentSlot.setVisibility(View.GONE);
            box.addView(contentSlot);

            actionsCol = new LinearLayout(activity);
            actionsCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
            alp.topMargin = UiStyle.dp(activity, 16);
            box.addView(actionsCol, alp);

            card.addView(box, new FrameLayout.LayoutParams(-1, -2));

            int widthDp = activity.getResources().getConfiguration().screenWidthDp;
            int w = UiStyle.dp(activity, Math.min(340, Math.max(270, widthDp - 48)));
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(w, -2);
            clp.gravity = Gravity.CENTER;
            overlay.addView(card, clp);
        }

        public LiquidAlert setCustomView(View v) {
            contentSlot.removeAllViews();
            if (v != null) {
                contentSlot.addView(v, new LinearLayout.LayoutParams(-1, -2));
                contentSlot.setVisibility(View.VISIBLE);
            }
            return this;
        }

        public LiquidAlert setOnCancel(Runnable onCancel) {
            this.onCancel = onCancel;
            return this;
        }

        public LiquidAlert addAction(String label, int style, final Runnable action) {
            int fill;
            int textColor;
            if (style == STYLE_PRIMARY) {
                fill = UiStyle.withAlpha(UiStyle.accentBlue(activity), 232);
                textColor = Color.WHITE;
            } else if (style == STYLE_DESTRUCTIVE) {
                fill = UiStyle.withAlpha(UiStyle.accentDanger(activity), 228);
                textColor = Color.WHITE;
            } else {
                fill = UiStyle.isDark(activity) ? 0x33FFFFFF : 0xCCEBEEF3;
                textColor = UiStyle.textPrimary(activity);
            }
            LiquidGlass.GlassFrame btn = glassPillButton(activity, label, 0, fill, textColor, null, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismiss();
                    if (action != null) action.run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, UiStyle.dp(activity, 46));
            if (actionsCol.getChildCount() > 0) lp.topMargin = UiStyle.dp(activity, 8);
            actionsCol.addView(btn, lp);
            return this;
        }

        /** Adds an action whose handler controls dismissal manually (e.g., validation). */
        public LiquidAlert addActionKeepOpen(String label, int style, final View.OnClickListener onClick) {
            int fill = style == STYLE_PRIMARY ? UiStyle.withAlpha(UiStyle.accentBlue(activity), 232)
                    : (UiStyle.isDark(activity) ? 0x33FFFFFF : 0xCCEBEEF3);
            int textColor = style == STYLE_PRIMARY ? Color.WHITE : UiStyle.textPrimary(activity);
            LiquidGlass.GlassFrame btn = glassPillButton(activity, label, 0, fill, textColor, null, onClick);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, UiStyle.dp(activity, 46));
            if (actionsCol.getChildCount() > 0) lp.topMargin = UiStyle.dp(activity, 8);
            actionsCol.addView(btn, lp);
            return this;
        }

        public void show() {
            if (hostRoot == null) return;
            hostRoot.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
            overlay.setAlpha(0f);
            card.setScaleX(0.88f);
            card.setScaleY(0.88f);
            overlay.animate().alpha(1f).setDuration(190).start();
            card.animate().scaleX(1f).scaleY(1f).setDuration(240)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }

        public void dismiss() {
            if (dismissed) return;
            dismissed = true;
            overlay.animate().alpha(0f).setDuration(150).withEndAction(new Runnable() {
                @Override public void run() {
                    try { hostRoot.removeView(overlay); } catch (Throwable ignored) {}
                }
            }).start();
        }
    }

    /** Convenience binder for LiquidSheet back-dismissal registration. */
    public static void bindSheetBackKey(final LiquidSheet sheet, final FrameLayout root) {
        if (root == null || sheet == null) return;
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View v = root.getChildAt(i);
            if ("hg_active_modal".equals(v.getTag()) && v.getTag(R_MODAL_CALLBACK) == null) {
                v.setTag(R_MODAL_CALLBACK, new Runnable() {
                    @Override public void run() { sheet.dismiss(); }
                });
                break;
            }
        }
    }

    private static int lerpColor(int a, int b, float t) {
        int aa = Color.alpha(a), ar = Color.red(a), ag = Color.green(a), ab = Color.blue(a);
        int ba = Color.alpha(b), br = Color.red(b), bg = Color.green(b), bb = Color.blue(b);
        return Color.argb(
                Math.round(aa + (ba - aa) * t),
                Math.round(ar + (br - ar) * t),
                Math.round(ag + (bg - ag) * t),
                Math.round(ab + (bb - ab) * t));
    }
}
