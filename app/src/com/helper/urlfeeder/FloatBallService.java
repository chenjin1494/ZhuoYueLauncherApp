package com.helper.urlfeeder;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Apple Liquid Glass 悬浮球导航：
 *  · 贴边吸附悬浮球支持闲置自动半隐、镜面高光与 API 31+ 跨窗模糊
 *  · 单击弹出双层极坐标液态玻璃轮盘（按压扇区实时点亮焦散光晕 + 弹性形变过渡）
 *  · 双击截图 · 长按清理后台 · 旋转自适应重锚定
 */
public class FloatBallService extends LoggedService {
    private WindowManager wm;
    private WindowManager.LayoutParams ballLp;
    private FrameLayout ball;
    private ImageView ballIcon;
    private FrameLayout menu;
    private WindowManager.LayoutParams menuLp;
    private boolean menuVisible = false;
    private int w, h;
    public static volatile boolean running = false;
    private static FloatBallService inst;

    private LiquidGlass.SpringAnimator snapSpring = null;
    private int ballSz = 0;
    private long lastBallDown = 0;
    private long lastHide = 0;
    private Runnable longPressShot = null;
    private Runnable pendingSingleTap = null;
    private Runnable idleDimTask = null;
    private long lastTapUp = 0;
    private static final int LONG_PRESS_MS = 520;
    private static final int DOUBLE_TAP_MS = 280;
    private static final int IDLE_DIM_MS = 3200;

    private int subMode = 0;
    private boolean subVisible = false;
    private boolean transitioning = false;
    private FrameLayout sub = null;
    private WindowManager.LayoutParams subLp;
    private LinearLayout scrim = null;
    private WindowManager.LayoutParams scrimLp;
    private int lastVisH = 0;
    private DisplayManager dmgr = null;
    private DisplayManager.DisplayListener dlistener = null;
    private Handler hd = new Handler();

    public static void collapseMenu() {
        try { if (inst != null) inst.hideMenu(); } catch (Exception ignored) {}
    }

    public static boolean overlayOk(Context c) {
        return Build.VERSION.SDK_INT < 23 || android.provider.Settings.canDrawOverlays(c);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int f, int s) {
        OperationLog.event("FLOAT", "START_COMMAND", "START",
                "startId=" + s + " flags=" + f + "\n" + OperationLog.intent(i));
        running = true;
        inst = this;
        try {
            String a = i == null ? null : i.getAction();
            if ("reload".equals(a) && ball != null) {
                try { if (menu != null) { wm.removeView(menu); menu = null; } } catch (Exception ignored) {}
                menu = newMenuView(false);
                buildMenu();
                try { wm.addView(menu, menuLp); } catch (Exception ignored) {}
                return START_STICKY;
            }
            if ("resize".equals(a) && ball != null) {
                try {
                    if (snapSpring != null) { snapSpring.stop(); snapSpring = null; }
                    int oldW = Math.max(1, ballLp.width);
                    styleBall();
                    ballLp.x += (oldW - ballSz) / 2;
                    ballLp.y += (oldW - ballSz) / 2;
                    clampBallOnScreen();
                    wm.updateViewLayout(ball, ballLp);
                } catch (Exception e) { Log.e("FloatBall", "resize err", e); }
                return START_STICKY;
            }
            if (ball == null) createBall();
        } catch (Exception e) {
            Log.e("FloatBall", "start err", e);
            stopSelf();
        }
        return START_STICKY;
    }

    private int overlayWindowType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private void enableWindowBlur(WindowManager.LayoutParams lp, int radiusDp) {
        // NOTE: Do NOT set FLAG_BLUR_BEHIND on overlay windows; on Android 12+ it blurs
        // the entire display behind the overlay rather than clipping to the orb/disc bounds.
    }

    void createBall() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        w = wm.getDefaultDisplay().getWidth();
        h = wm.getDefaultDisplay().getHeight();
        refreshScreen();
        registerDisplayListener();

        ballSz = dp(prefBallSize());
        ball = new OrbGlassView(this);
        ballIcon = SfIcons.view(this, SfIcons.ORB, Color.WHITE, Math.max(18, Math.round(prefBallSize() * 0.44f)));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(-2, -2);
        ilp.gravity = Gravity.CENTER;
        ball.addView(ballIcon, ilp);

        ballLp = new WindowManager.LayoutParams(
                ballSz, ballSz,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        ballLp.gravity = Gravity.TOP | Gravity.START;
        ballLp.x = w - dp(60);
        ballLp.y = h - dp(160);
        enableWindowBlur(ballLp, 16);

        try {
            android.content.SharedPreferences pp = getSharedPreferences("pf", 0);
            if (pp.contains("float_edge")) {
                int edge = pp.getInt("float_edge", 1);
                int margin = dp(12);
                int[] bd = ballBounds();
                ballLp.x = (edge == 0) ? Math.max(bd[0], margin) : Math.max(bd[0], w - ballSz - margin);
                int sy = pp.getInt("float_y", ballLp.y);
                if (sy < bd[2]) sy = bd[2];
                if (sy > bd[3]) sy = bd[3];
                ballLp.y = sy;
            }
        } catch (Exception ignored) {}

        styleBall();
        ball.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy, downX, downY;
            boolean downMenuVis, longFired, secondTap;

            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        wakeBall();
                        if (snapSpring != null) { snapSpring.stop(); snapSpring = null; }
                        ball.animate().scaleX(0.91f).scaleY(0.91f).setDuration(90).start();
                        lastBallDown = System.currentTimeMillis();
                        dx = e.getRawX() - ballLp.x;
                        dy = e.getRawY() - ballLp.y;
                        downX = e.getRawX();
                        downY = e.getRawY();
                        downMenuVis = menuVisible;
                        longFired = false;
                        secondTap = pendingSingleTap != null && System.currentTimeMillis() - lastTapUp <= DOUBLE_TAP_MS;
                        if (secondTap) hd.removeCallbacks(pendingSingleTap);
                        cancelLongPressShot();
                        longPressShot = new Runnable() {
                            public void run() {
                                longFired = true;
                                longPressShot = null;
                                if (pendingSingleTap != null) { hd.removeCallbacks(pendingSingleTap); pendingSingleTap = null; }
                                lastTapUp = 0;
                                UiStyle.hapticLong(ball);
                                OperationLog.event("FLOAT", "GESTURE_LONG_PRESS", "OK", "action=clear_background");
                                clearBackground();
                            }
                        };
                        ball.postDelayed(longPressShot, LONG_PRESS_MS);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        ballLp.x = (int) (e.getRawX() - dx);
                        ballLp.y = (int) (e.getRawY() - dy);
                        clampBallOnScreen();
                        try { wm.updateViewLayout(ball, ballLp); } catch (Exception ignored) {}
                        float md = (float) Math.hypot(e.getRawX() - downX, e.getRawY() - downY);
                        if (md > ViewConfiguration.get(FloatBallService.this).getScaledTouchSlop()) {
                            cancelLongPressShot();
                            ball.animate().scaleX(1.06f).scaleY(1.06f).setDuration(80).start();
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        cancelLongPressShot();
                        if (secondTap) { pendingSingleTap = null; lastTapUp = 0; }
                        ball.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
                        scheduleIdleDim();
                        return true;
                    case MotionEvent.ACTION_UP:
                        cancelLongPressShot();
                        ball.animate().scaleX(1f).scaleY(1f).setDuration(200)
                                .setInterpolator(new OvershootInterpolator(1.3f)).start();
                        if (longFired) { scheduleIdleDim(); return true; }
                        float dist = (float) Math.hypot(e.getRawX() - downX, e.getRawY() - downY);
                        int slop = ViewConfiguration.get(FloatBallService.this).getScaledTouchSlop();
                        if (dist < slop) {
                            UiStyle.hapticClick(ball);
                            if (secondTap) {
                                pendingSingleTap = null;
                                lastTapUp = 0;
                                OperationLog.event("FLOAT", "GESTURE_DOUBLE_TAP", "OK", "action=screenshot");
                                captureScreen();
                            } else {
                                final boolean wasSub = subVisible, wasMenu = downMenuVis;
                                lastTapUp = System.currentTimeMillis();
                                pendingSingleTap = new Runnable() {
                                    public void run() {
                                        pendingSingleTap = null;
                                        if (wasSub) {
                                            OperationLog.event("FLOAT", "GESTURE_SINGLE_TAP", "OK", "action=close_submenu");
                                            hideSubNow();
                                        } else if (wasMenu) {
                                            OperationLog.event("FLOAT", "GESTURE_SINGLE_TAP", "OK", "action=close_menu");
                                            hideMenu();
                                        } else if (!menuVisible && System.currentTimeMillis() - lastHide >= 120) {
                                            OperationLog.event("FLOAT", "GESTURE_SINGLE_TAP", "OK", "action=open_menu");
                                            menuVisible = true;
                                            showMenu(true);
                                        }
                                    }
                                };
                                hd.postDelayed(pendingSingleTap, DOUBLE_TAP_MS);
                            }
                        } else {
                            if (secondTap) { pendingSingleTap = null; lastTapUp = 0; }
                            OperationLog.event("FLOAT", "GESTURE_DRAG", "OK",
                                    "distance=" + (int) dist + " x=" + ballLp.x + " y=" + ballLp.y);
                            snapBall();
                        }
                        scheduleIdleDim();
                        return true;
                }
                return false;
            }
        });

        try {
            wm.addView(ball, ballLp);
            OperationLog.event("FLOAT", "ADD_OVERLAY", "OK", "x=" + ballLp.x + " y=" + ballLp.y + " size=" + ballSz);
            scheduleIdleDim();
        } catch (Exception e) {
            OperationLog.event("FLOAT", "ADD_OVERLAY", "FAIL", OperationLog.stack(e));
        }

        // Scrim overlay
        try {
            scrim = new LinearLayout(this);
            scrim.setBackgroundColor(0x36000000);
            scrimLp = new WindowManager.LayoutParams(
                    w, h,
                    overlayWindowType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            scrimLp.gravity = Gravity.TOP | Gravity.START;
            scrim.setVisibility(View.GONE);
            scrim.setOnTouchListener(new View.OnTouchListener() {
                public boolean onTouch(View v, MotionEvent e) {
                    OperationLog.event("FLOAT", "OUTSIDE_TAP", "OK", "action=hide_menu");
                    hideMenu();
                    return true;
                }
            });
            wm.addView(scrim, scrimLp);
        } catch (Exception e) { Log.e("FloatBall", "add scrim fail", e); }

        // Main Liquid Glass Radial Disc
        int dq = discSize();
        menu = newMenuView(false);
        buildMenu();
        menuLp = new WindowManager.LayoutParams(
                dq, dq,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        menuLp.gravity = Gravity.TOP | Gravity.START;
        menuLp.x = discCenterX(dq);
        menuLp.y = discCenterY(dq);
        enableWindowBlur(menuLp, 26);
        try { wm.addView(menu, menuLp); } catch (Exception e) { Log.e("FloatBall", "add wheel fail", e); }
    }

    void wakeBall() {
        if (idleDimTask != null) { hd.removeCallbacks(idleDimTask); idleDimTask = null; }
        if (ball != null) {
            ball.animate().cancel();
            ball.animate().alpha(1f).setDuration(140).start();
        }
    }

    void scheduleIdleDim() {
        if (idleDimTask != null) hd.removeCallbacks(idleDimTask);
        idleDimTask = new Runnable() {
            public void run() {
                if (!menuVisible && !subVisible && ball != null) {
                    ball.animate().alpha(0.46f).setDuration(420).start();
                }
            }
        };
        hd.postDelayed(idleDimTask, IDLE_DIM_MS);
    }

    void refreshScreen() {
        try {
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            if (dm.widthPixels > 0) w = dm.widthPixels;
            if (dm.heightPixels > 0) h = dm.heightPixels;
            int vh = h - topInsetNow();
            if (vh < dp(80)) vh = h;
            lastVisH = vh;
        } catch (Exception ignored) {}
    }

    void saveBallPos(int edge, int y) {
        try { getSharedPreferences("pf", 0).edit().putInt("float_edge", edge).putInt("float_y", y).commit(); }
        catch (Exception ignored) {}
    }

    void reanchorForRotation() {
        try {
            int oldVisH = lastVisH, oldW = w, oldH = h;
            refreshScreen();
            if (w == oldW && h == oldH) return;
            if (ball != null) {
                int bw = (ballSz > 0) ? ballSz : dp(46);
                int margin = dp(12);
                int edge = (ballLp.x + bw / 2 < oldW / 2) ? 0 : 1;
                float ratio = 0.5f;
                if (oldVisH > bw) ratio = (ballLp.y - dp(4)) / (float) (oldVisH - bw);
                ratio = Math.max(0f, Math.min(1f, ratio));
                int[] bd = ballBounds();
                int ny = bd[2] + Math.round(ratio * (bd[3] - bd[2]));
                ballLp.x = (edge == 0) ? Math.max(bd[0], margin) : Math.max(bd[0], w - bw - margin);
                ballLp.y = Math.max(bd[2], Math.min(bd[3], ny));
                try { wm.updateViewLayout(ball, ballLp); } catch (Exception ignored) {}
                saveBallPos(edge, ballLp.y);
            }
            int dq = discSize();
            if (menuVisible && menu != null) {
                menuLp.x = discCenterX(dq); menuLp.y = discCenterY(dq);
                try { wm.updateViewLayout(menu, menuLp); } catch (Exception ignored) {}
            }
            if (subVisible && sub != null) {
                subLp.x = discCenterX(dq); subLp.y = discCenterY(dq);
                try { wm.updateViewLayout(sub, subLp); } catch (Exception ignored) {}
            }
            if (scrim != null) {
                scrimLp.width = w; scrimLp.height = h;
                try { wm.updateViewLayout(scrim, scrimLp); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    void registerDisplayListener() {
        try {
            if (dmgr != null || wm == null) return;
            dmgr = (DisplayManager) getSystemService(DISPLAY_SERVICE);
            if (dmgr == null) return;
            dlistener = new DisplayManager.DisplayListener() {
                public void onDisplayAdded(int id) {}
                public void onDisplayRemoved(int id) {}
                public void onDisplayChanged(int id) { if (id == 0) reanchorForRotation(); }
            };
            dmgr.registerDisplayListener(dlistener, hd);
        } catch (Exception ignored) {}
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        reanchorForRotation();
    }

    int discCenterX(int dq) { return Math.max(0, (w - dq) / 2); }
    int discCenterY(int dq) {
        int visH = h - topInsetNow();
        if (visH < dq + dp(8)) visH = h;
        return Math.max(0, (visH - dq) / 2);
    }
    int discSize() { return dp(330); }

    int prefBallSize() {
        int d = 46;
        try { d = getSharedPreferences("pf", 0).getInt("float_size", 0); } catch (Exception ignored) {}
        if (d <= 0) d = 46;
        return Math.max(28, Math.min(96, d));
    }

    void styleBall() {
        if (ball == null || ballLp == null) return;
        int sizeDp = prefBallSize();
        ballSz = dp(sizeDp);
        ballLp.width = ballSz;
        ballLp.height = ballSz;
        if (ballIcon != null) {
            ballIcon.setImageDrawable(SfIcons.drawable(this, SfIcons.ORB, Color.WHITE, Math.max(16, Math.round(sizeDp * 0.46f))));
        }
        ball.invalidate();
    }

    // =========================================================================
    // Custom Liquid Glass Orb & Radial Disc Views
    // =========================================================================
    final class OrbGlassView extends FrameLayout {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lensPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        OrbGlassView(Context c) {
            super(c);
            setWillNotDraw(false);
            rimPaint.setStyle(Paint.Style.STROKE);
        }

        @Override protected void onDraw(Canvas canvas) {
            int sz = Math.min(getWidth(), getHeight());
            if (sz <= 0) return;
            float cx = sz * 0.5f, cy = sz * 0.5f;
            float r = cx - dp(1);

            fillPaint.setShader(new RadialGradient(cx * 0.7f, cy * 0.65f, r * 1.4f,
                    new int[]{0xE02A3948, 0xEC16202B, 0xF50B1118},
                    new float[]{0f, 0.58f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, fillPaint);

            // Top-left liquid catchlight
            lensPaint.setShader(new RadialGradient(cx * 0.68f, cy * 0.56f, r * 0.72f,
                    new int[]{0x55FFFFFF, 0x00FFFFFF}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r * 0.92f, lensPaint);

            // Directional specular rim
            float sw = UiStyle.dpf(getContext(), 1.35f);
            rimPaint.setStrokeWidth(sw);
            rimPaint.setShader(new LinearGradient(0, 0, sz, sz,
                    new int[]{0xD9FFFFFF, 0x337CEAD0, 0x9938C9A8},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r - sw * 0.5f, rimPaint);
        }
    }

    final class DiscGlassFrame extends FrameLayout {
        private int nSectors = 0;
        private int itemD = 0;
        private int ringR = 0;
        private int activeSector = -2; // -1 = center hub, >=0 = outer wedge

        private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint spokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final Path wedgePath = new Path();

        DiscGlassFrame(Context c) {
            super(c);
            setWillNotDraw(false);
            rimPaint.setStyle(Paint.Style.STROKE);
            spokePaint.setStyle(Paint.Style.STROKE);
            spokePaint.setStrokeWidth(UiStyle.dpf(c, 1f));
            hubPaint.setStyle(Paint.Style.STROKE);
            hubPaint.setStrokeWidth(UiStyle.dpf(c, 1f));
        }

        void configureGeometry(int n, int itemD, int ringR) {
            this.nSectors = n;
            this.itemD = itemD;
            this.ringR = ringR;
            invalidate();
        }

        void setActiveSector(int sector) {
            if (this.activeSector != sector) {
                this.activeSector = sector;
                if (sector >= -1) UiStyle.hapticTick(this);
                invalidate();
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            int dq = Math.min(getWidth(), getHeight());
            if (dq <= 0) return;
            float cx = dq * 0.5f, cy = dq * 0.5f;
            float outerR = cx - UiStyle.dpf(getContext(), 3f);

            // 1) Translucent smoked Liquid Glass disc body
            bodyPaint.setShader(new RadialGradient(cx, cy * 0.72f, outerR * 1.25f,
                    new int[]{0xE81A2430, 0xEC111822, 0xF20B1018},
                    new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, outerR, bodyPaint);

            // 2) Internal top refractive sheen
            sheenPaint.setShader(new LinearGradient(0, 0, 0, dq * 0.55f,
                    0x20FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, outerR, sheenPaint);

            int innerEdge = Math.max(dp(24), ringR - itemD / 2);
            int hubR = Math.max(dp(14), innerEdge - dp(8));

            // 3) Active Sector Real-Time Caustic Glow
            if (activeSector == -1) {
                glowPaint.setShader(new RadialGradient(cx, cy, hubR,
                        new int[]{0x6638C9A8, 0x2038C9A8}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, hubR, glowPaint);
            } else if (activeSector >= 0 && nSectors > 0) {
                float sweep = 360f / nSectors;
                float startDeg = -90f + sweep * (activeSector - 0.5f);
                oval.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR);
                RectF innerOval = new RectF(cx - hubR, cy - hubR, cx + hubR, cy + hubR);
                wedgePath.reset();
                wedgePath.arcTo(oval, startDeg, sweep, true);
                wedgePath.arcTo(innerOval, startDeg + sweep, -sweep, false);
                wedgePath.close();
                glowPaint.setShader(new RadialGradient(cx, cy, outerR,
                        new int[]{0x22FFFFFF, 0x4C38C9A8, 0x1EFFFFFF},
                        new float[]{0.2f, 0.72f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawPath(wedgePath, glowPaint);
            }

            // 4) Concentric hub ring & hairline sector dividers
            hubPaint.setColor(0x6638C9A8);
            canvas.drawCircle(cx, cy, hubR, hubPaint);
            if (nSectors > 0) {
                spokePaint.setColor(0x28FFFFFF);
                for (int i = 0; i < nSectors; i++) {
                    double rad = Math.toRadians(-90.0 + 360.0 * (i + 0.5) / nSectors);
                    float x1 = cx + (float) (hubR * Math.cos(rad));
                    float y1 = cy + (float) (hubR * Math.sin(rad));
                    float x2 = cx + (float) ((outerR - dp(2)) * Math.cos(rad));
                    float y2 = cy + (float) ((outerR - dp(2)) * Math.sin(rad));
                    canvas.drawLine(x1, y1, x2, y2, spokePaint);
                }
            }

            // 5) Crisp outer specular bevel rim
            float sw = UiStyle.dpf(getContext(), 1.35f);
            rimPaint.setStrokeWidth(sw);
            rimPaint.setShader(new LinearGradient(0, 0, dq, dq,
                    new int[]{0xB8FFFFFF, 0x26FFFFFF, 0x6E38C9A8},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, outerR - sw * 0.5f, rimPaint);
        }
    }

    DiscGlassFrame newMenuView(final boolean isSub) {
        DiscGlassFrame m = new DiscGlassFrame(this);
        m.setVisibility(View.GONE);
        m.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                int act = e.getAction();
                if (act == MotionEvent.ACTION_OUTSIDE) {
                    if (System.currentTimeMillis() - lastBallDown < 400) return true;
                    if (isSub) hideSubNow(); else hideMenu();
                    return true;
                }
                if (act == MotionEvent.ACTION_DOWN) {
                    int dq = discSize();
                    float cx = dq / 2f;
                    float dx = e.getX() - cx, dy = e.getY() - cx;
                    if (dx * dx + dy * dy > (cx - dp(2)) * (cx - dp(2))) {
                        if (isSub) hideSubNow(); else hideMenu();
                        return true;
                    }
                    return true;
                }
                return false;
            }
        });
        return m;
    }

    // =========================================================================
    // Wheel Items & Polar Sector Hit Layer
    // =========================================================================
    static final int SUB_GO = 0, SUB_TOOLS = 1, SUB_APPS = 2;

    void buildMenu() {
        List<Integer> icons = new ArrayList<Integer>();
        List<String> labs = new ArrayList<String>();
        List<Runnable> acts = new ArrayList<Runnable>();
        icons.add(SfIcons.COMPASS); labs.add("前往"); acts.add(new Runnable() { public void run() { openGoSub(); } });
        icons.add(SfIcons.TOOLS);   labs.add("工具"); acts.add(new Runnable() { public void run() { openToolsSub(); } });
        icons.add(SfIcons.APPS);    labs.add("应用"); acts.add(new Runnable() { public void run() { openAppsSub(); } });
        renderWheel(icons, labs, acts);
    }

    List<String> orderedGroup(String[] allowed) {
        List<String> out = new ArrayList<String>();
        String saved = null;
        try { saved = getSharedPreferences("pf", 0).getString("float_order", null); } catch (Exception ignored) {}
        if (saved != null) {
            for (String id : saved.split(",")) {
                for (String ok : allowed) if (ok.equals(id) && !out.contains(id)) out.add(id);
            }
        }
        for (String id : allowed) if (!out.contains(id)) out.add(id);
        return out;
    }

    int iconOf(String id) {
        if ("back".equals(id)) return SfIcons.CHEVRON_LEFT;
        if ("home".equals(id)) return SfIcons.HOME;
        if ("app".equals(id)) return SfIcons.HOME_GRID;
        if ("recent".equals(id)) return SfIcons.RECENT;
        if ("sweep".equals(id)) return SfIcons.SPARKLES;
        if ("shot".equals(id)) return SfIcons.CAMERA;
        if ("net".equals(id)) return SfIcons.WIFI_UNLOCK;
        return SfIcons.ORB;
    }

    String labelOf(String id) {
        if ("back".equals(id)) return "返回";
        if ("home".equals(id)) return "主页";
        if ("app".equals(id)) return "工作台";
        if ("recent".equals(id)) return "最近";
        if ("sweep".equals(id)) return "清理";
        if ("shot".equals(id)) return "截图";
        if ("net".equals(id)) return "开网";
        return id;
    }

    Runnable actOf(final String id) {
        if ("back".equals(id)) return new Runnable() { public void run() { shellKey("4"); hideMenu(); } };
        if ("home".equals(id)) return new Runnable() { public void run() { goHome(); hideMenu(); } };
        if ("app".equals(id)) return new Runnable() { public void run() { openApp(); hideMenu(); } };
        if ("recent".equals(id)) return new Runnable() { public void run() { shellKey("187"); hideMenu(); } };
        if ("sweep".equals(id)) return new Runnable() { public void run() { hideMenu(); clearBackground(); } };
        if ("shot".equals(id)) return new Runnable() { public void run() { hideMenu(); captureScreen(); } };
        if ("net".equals(id)) return new Runnable() { public void run() { fireOpenNet(); hideMenu(); } };
        return new Runnable() { public void run() { hideMenu(); } };
    }

    int[] ringFor(int n) {
        int d = 70, r = 104;
        if (n > 8) { d = 58; r = 108; }
        if (n > 13) { d = 50; r = 114; }
        if (n > 18) { d = 42; r = 118; }
        int dd = dp(d), rr = dp(r), dq = discSize();
        if (rr + dd / 2 > dq / 2 - dp(6)) rr = dq / 2 - dd / 2 - dp(6);
        return new int[]{dd, rr};
    }

    void addDiscTouch(DiscGlassFrame host, int n, int itemD, int R,
                      final Runnable centerAct, final Runnable[] acts, final Runnable[] longActs) {
        try {
            int dq = discSize();
            int innerEdge = R - itemD / 2;
            DiscTouchView tv = new DiscTouchView(this, host);
            tv.n = n;
            tv.hubR = Math.max(dp(10), innerEdge - dp(2));
            tv.outerR = dq / 2 - dp(4);
            tv.centerAct = centerAct;
            tv.acts = acts;
            tv.longActs = longActs;
            host.addView(tv, new FrameLayout.LayoutParams(dq, dq));
        } catch (Exception e) { Log.e("FloatBall", "addDiscTouch err", e); }
    }

    class DiscTouchView extends View {
        final DiscGlassFrame owner;
        int n = 0, hubR = 0, outerR = 0;
        Runnable centerAct;
        Runnable[] acts, longActs;
        float dx0, dy0;
        boolean moved, longDone;
        Runnable pendingLong;

        DiscTouchView(Context c, DiscGlassFrame owner) {
            super(c);
            this.owner = owner;
        }

        void cancelLong() { if (pendingLong != null) { removeCallbacks(pendingLong); pendingLong = null; } }

        int sectorOf(float x, float y) {
            int dq = getWidth();
            if (dq <= 0) dq = discSize();
            float cx = dq / 2f, cy = dq / 2f;
            float ddx = x - cx, ddy = y - cy;
            double r = Math.sqrt(ddx * ddx + ddy * ddy);
            if (r <= hubR) return -1;
            if (r > outerR) return -2;
            if (n <= 0 || acts == null) return -2;
            double deg = Math.toDegrees(Math.atan2(ddy, ddx));
            double a = deg + 90.0;
            if (a < 0) a += 360.0;
            int idx = (int) Math.round(a / (360.0 / n)) % n;
            if (idx < 0) idx += n;
            return idx;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            int idx = sectorOf(x, y);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dx0 = x; dy0 = y; moved = false; longDone = false;
                    owner.setActiveSector(idx);
                    if (idx >= 0 && longActs != null && idx < longActs.length && longActs[idx] != null) {
                        final int fi = idx;
                        pendingLong = new Runnable() {
                            public void run() {
                                longDone = true;
                                UiStyle.hapticLong(DiscTouchView.this);
                                owner.setActiveSector(-2);
                                try { longActs[fi].run(); } catch (Exception ignored) {}
                            }
                        };
                        postDelayed(pendingLong, 480);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    owner.setActiveSector(idx);
                    if (Math.hypot(x - dx0, y - dy0) > dp(14)) { moved = true; cancelLong(); }
                    return true;
                case MotionEvent.ACTION_UP:
                    cancelLong();
                    owner.setActiveSector(-2);
                    if (!moved && !longDone) {
                        UiStyle.hapticClick(this);
                        if (idx == -1) { if (centerAct != null) centerAct.run(); }
                        else if (idx == -2) { hideMenu(); }
                        else if (acts != null && idx < acts.length && acts[idx] != null) acts[idx].run();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    cancelLong();
                    owner.setActiveSector(-2);
                    return true;
            }
            return true;
        }
    }

    void openManageApp(int idx) {
        hideMenu();
        try {
            Intent mg = new Intent(FloatBallService.this, MainActivity.class);
            mg.setAction("com.helper.urlfeeder.action.MANAGE_FLOAT_APP");
            mg.putExtra("idx", idx);
            mg.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(mg);
        } catch (Exception e) { Log.e("FloatBall", "manage fail", e); }
    }

    void renderWheel(List<Integer> icons, List<String> labs, List<Runnable> acts) {
        if (!(menu instanceof DiscGlassFrame)) return;
        DiscGlassFrame host = (DiscGlassFrame) menu;
        host.removeAllViews();
        int n = labs.size();
        if (n == 0) return;
        int dq = discSize(), cx = dq / 2, cy = dq / 2;
        int[] ring = ringFor(n);
        int itemD = ring[0], R = ring[1];
        host.configureGeometry(n, itemD, R);

        int tw = labelBoxW(itemD, R, n), th = itemD + dp(20), bias = dp(6);
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(-90.0 + 360.0 * i / n);
            int px = cx + (int) Math.round((R + bias) * Math.cos(a)) - tw / 2;
            int py = cy + (int) Math.round((R + bias) * Math.sin(a)) - th / 2;
            View t = wheelTile(icons.get(i), labs.get(i), acts.get(i), itemD, false);
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(tw, th);
            flp.leftMargin = px;
            flp.topMargin = py;
            host.addView(t, flp);
        }
        int cd = dp(74);
        View cc = wheelTile(SfIcons.CLOSE, "收起", new Runnable() { public void run() { hideMenu(); } }, cd, true);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(cd, cd);
        clp.leftMargin = cx - cd / 2;
        clp.topMargin = cy - cd / 2;
        host.addView(cc, clp);

        Runnable[] arr = acts.toArray(new Runnable[0]);
        addDiscTouch(host, n, itemD, R, new Runnable() { public void run() { hideMenu(); } }, arr, null);
    }

    int labelBoxW(int itemD, int R, int n) {
        int arc = (int) (2 * Math.PI * R / Math.max(1, n));
        int w = (int) (itemD * 1.9f);
        int lim = (int) (arc * 0.95f);
        return Math.max(itemD, Math.min(w, lim));
    }

    View wheelTile(int iconId, String label, final Runnable act, int d, boolean center) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        if (center) {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(0xEB1D2C38);
            bg.setStroke(dp(1), 0xAA38C9A8);
            t.setBackground(bg);
        } else {
            t.setBackground(null);
        }
        t.setContentDescription(label);

        int iconDp = Math.max(18, Math.min(28, Math.round((d / getResources().getDisplayMetrics().density) * (center ? 0.34f : 0.42f))));
        ImageView iv = SfIcons.view(this, iconId, center ? 0xFFF5F7FA : 0xFFEFF4F8, iconDp);
        t.addView(iv, new LinearLayout.LayoutParams(dp(iconDp + 4), dp(iconDp + 4)));

        if (label != null && label.length() > 0) {
            TextView nv = new TextView(this);
            nv.setText(label);
            nv.setTextColor(center ? 0xFFB8F2E2 : 0xFFD9E2EC);
            int namePx = Math.max(dp(10), Math.min(dp(13), (int) (d * (center ? 0.17f : 0.19f))));
            nv.setTextSize(TypedValue.COMPLEX_UNIT_PX, namePx);
            nv.setGravity(Gravity.CENTER);
            nv.setMaxLines(1);
            nv.setSingleLine(true);
            nv.setIncludeFontPadding(false);
            nv.setMaxWidth((int) (d * (center ? 1.0f : 1.9f)));
            nv.setEllipsize(TextUtils.TruncateAt.END);
            Fonts.applyUi(nv);
            if (!center) nv.setShadowLayer(Math.max(2, dp(2)), 0, Math.max(1, dp(1)), 0xCC000000);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, -2);
            nlp.topMargin = dp(2);
            t.addView(nv, nlp);
        }
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                OperationLog.Span span = OperationLog.begin("FLOAT", "MENU_ACTION", "label=" + label);
                try { act.run(); OperationLog.result(span, "DISPATCHED", "handler returned"); }
                catch (Throwable error) { OperationLog.fail(span, error); }
            }
        });
        return t;
    }

    // =========================================================================
    // Submenus, Screenshots & Background Cleaning
    // =========================================================================
    void openGoSub() { openSub(SUB_GO); }
    void openToolsSub() { openSub(SUB_TOOLS); }
    void openAppsSub() { openSub(SUB_APPS); }

    String[] QUICK_ID = {"volup", "voldown", "mute", "brightup", "brightdown", "lock"};

    int quickIcon(String id) {
        if ("volup".equals(id)) return SfIcons.VOL_UP;
        if ("voldown".equals(id)) return SfIcons.VOL_DOWN;
        if ("mute".equals(id)) return SfIcons.VOL_MUTE;
        if ("brightup".equals(id)) return SfIcons.SUN_MAX;
        if ("brightdown".equals(id)) return SfIcons.SUN_MIN;
        if ("lock".equals(id)) return SfIcons.LOCK;
        return SfIcons.TOOLS;
    }

    String quickLabel(String id) {
        if ("volup".equals(id)) return "音量+";
        if ("voldown".equals(id)) return "音量-";
        if ("mute".equals(id)) return "静音";
        if ("brightup".equals(id)) return "亮度+";
        if ("brightdown".equals(id)) return "亮度-";
        if ("lock".equals(id)) return "锁屏";
        return id;
    }

    Runnable quickAct(final String id) {
        return new Runnable() {
            public void run() {
                if (!ShizukuUtil.ready()) { toast("该动作需要 Shizuku：主界面 → 设备 → Shizuku"); return; }
                new Thread(new Runnable() {
                    public void run() {
                        try {
                            if ("volup".equals(id)) ShizukuUtil.key(24);
                            else if ("voldown".equals(id)) ShizukuUtil.key(25);
                            else if ("mute".equals(id)) ShizukuUtil.key(164);
                            else if ("lock".equals(id)) ShizukuUtil.key(26);
                            else if ("brightup".equals(id)) ShizukuUtil.brightnessStep(28);
                            else if ("brightdown".equals(id)) ShizukuUtil.brightnessStep(-28);
                        } catch (Throwable t) { Log.e("FloatBall", "quick act " + id + " err", t); }
                    }
                }).start();
            }
        };
    }

    void createAppsSubWindow() {
        try {
            sub = newMenuView(true);
            subLp = new WindowManager.LayoutParams(
                    discSize(), discSize(),
                    overlayWindowType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                    PixelFormat.TRANSLUCENT);
            subLp.gravity = Gravity.TOP | Gravity.START;
            subLp.x = discCenterX(discSize());
            subLp.y = discCenterY(discSize());
            enableWindowBlur(subLp, 26);
            wm.addView(sub, subLp);
        } catch (Exception e) { Log.e("FloatBall", "createSub err", e); }
    }

    void openSub(final int mode) {
        try {
            if (sub == null) createAppsSubWindow();
            if (!(sub instanceof DiscGlassFrame)) return;
            DiscGlassFrame host = (DiscGlassFrame) sub;

            final List<String[]> apps = (mode == SUB_APPS) ? customList() : new ArrayList<String[]>();
            if (mode == SUB_APPS && apps.isEmpty()) { toast("尚未添加应用：主界面 → 控制 → 添加应用"); return; }
            final List<String> tokens = new ArrayList<String>();
            if (mode == SUB_GO) tokens.addAll(orderedGroup(new String[]{"home", "app"}));
            else if (mode == SUB_TOOLS) {
                tokens.addAll(orderedGroup(new String[]{"sweep", "shot", "net"}));
                boolean quick = true;
                try { quick = getSharedPreferences("pf", 0).getBoolean("float_quick", true); } catch (Exception ignored) {}
                if (quick) for (String q : QUICK_ID) tokens.add("q:" + q);
            }

            subMode = mode;
            host.removeAllViews();
            int n = (mode == SUB_APPS) ? apps.size() : tokens.size();
            int dq = discSize(), cx = dq / 2, cy = dq / 2;
            int[] ring = ringFor(n);
            int itemD = ring[0], R = ring[1];
            host.configureGeometry(n, itemD, R);

            final Runnable[] acts = new Runnable[n];
            final Runnable[] longActs = new Runnable[n];
            int tw2 = labelBoxW(itemD, R, n), th2 = itemD + dp(20), bias2 = dp(6);
            for (int i = 0; i < n; i++) {
                double ang = Math.toRadians(-90.0 + 360.0 * i / n);
                int px = cx + (int) Math.round((R + bias2) * Math.cos(ang)) - tw2 / 2;
                int py = cy + (int) Math.round((R + bias2) * Math.sin(ang)) - th2 / 2;
                final int ix = i;
                View tile;
                if (mode == SUB_APPS) {
                    final String[] a = apps.get(i);
                    tile = appTile(a, i, itemD);
                    acts[i] = new Runnable() { public void run() { hideSubNow(); launchApp(a[1]); } };
                    longActs[i] = new Runnable() { public void run() { openManageApp(ix); } };
                } else {
                    final String token = tokens.get(i);
                    if (token.startsWith("q:")) {
                        final String qid = token.substring(2);
                        tile = wheelTile(quickIcon(qid), quickLabel(qid), quickAct(qid), itemD, false);
                        acts[i] = new Runnable() { public void run() { hideSubNow(); quickAct(qid).run(); } };
                    } else {
                        tile = wheelTile(iconOf(token), labelOf(token), actOf(token), itemD, false);
                        acts[i] = new Runnable() { public void run() { actOf(token).run(); } };
                    }
                }
                FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(tw2, th2);
                flp.leftMargin = px;
                flp.topMargin = py;
                host.addView(tile, flp);
            }
            int cd = dp(74);
            View back = wheelTile(SfIcons.CHEVRON_LEFT, "返回", new Runnable() { public void run() { backToWheel(); } }, cd, true);
            FrameLayout.LayoutParams blp2 = new FrameLayout.LayoutParams(cd, cd);
            blp2.leftMargin = cx - cd / 2;
            blp2.topMargin = cy - cd / 2;
            host.addView(back, blp2);
            addDiscTouch(host, n, itemD, R, new Runnable() { public void run() { backToWheel(); } }, acts, longActs);

            if (transitioning) return;
            transitioning = true;
            if (menuVisible && menu != null) {
                menuVisible = false;
                try { menu.animate().cancel(); } catch (Exception ignored) {}
                menu.animate().alpha(0f).scaleX(0.76f).scaleY(0.76f).setDuration(140)
                        .setInterpolator(new AccelerateInterpolator())
                        .withEndAction(new Runnable() {
                            public void run() {
                                try { menu.setVisibility(View.GONE); } catch (Exception ignored) {}
                                menu.setAlpha(1f);
                                menu.setScaleX(1f);
                                menu.setScaleY(1f);
                                showAppsSubIn();
                            }
                        }).start();
            } else {
                showAppsSubIn();
            }
        } catch (Exception e) {
            transitioning = false;
            Log.e("FloatBall", "openSub err", e);
        }
    }

    void showAppsSubIn() {
        try {
            subVisible = true;
            try { sub.animate().cancel(); } catch (Exception ignored) {}
            sub.setAlpha(0f);
            sub.setScaleX(0.62f);
            sub.setScaleY(0.62f);
            try {
                int dq3 = discSize();
                subLp.x = discCenterX(dq3);
                subLp.y = discCenterY(dq3);
                wm.updateViewLayout(sub, subLp);
            } catch (Exception ignored) {}
            sub.setVisibility(View.VISIBLE);
            sub.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(new OvershootInterpolator(1.08f))
                    .withEndAction(new Runnable() { public void run() { transitioning = false; } }).start();
            scrimShow();
        } catch (Exception e) { transitioning = false; }
    }

    void backToWheel() {
        if (transitioning) return;
        transitioning = true;
        if (subVisible && sub != null) {
            subVisible = false;
            try { sub.animate().cancel(); } catch (Exception ignored) {}
            sub.animate().alpha(0f).scaleX(0.76f).scaleY(0.76f).setDuration(140)
                    .setInterpolator(new AccelerateInterpolator())
                    .withEndAction(new Runnable() {
                        public void run() {
                            try { sub.setVisibility(View.GONE); } catch (Exception ignored) {}
                            sub.setAlpha(1f);
                            sub.setScaleX(1f);
                            sub.setScaleY(1f);
                            showWheelIn();
                        }
                    }).start();
        } else {
            showWheelIn();
        }
    }

    void showWheelIn() {
        if (menu != null) {
            buildMenu();
            menuVisible = true;
            showMenu(true);
        }
        transitioning = false;
    }

    View appTile(final String[] a, final int idx, int d) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(null);
        t.setContentDescription(a[0]);
        ImageView iv = new ImageView(this);
        int is = (int) (d * 0.64f);
        Drawable ic = null;
        try { ic = getPackageManager().getApplicationIcon(a[1]); } catch (Exception ignored) {}
        if (ic != null) iv.setImageDrawable(ic);
        else iv.setImageDrawable(SfIcons.drawable(this, SfIcons.APPS, 0xFFEFF4F8, 26));
        t.addView(iv, new LinearLayout.LayoutParams(is, is));
        TextView nv = new TextView(this);
        nv.setText(a[0]);
        nv.setTextColor(0xFFD9E2EC);
        nv.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(dp(10), Math.min(dp(13), (int) (d * 0.19f))));
        nv.setGravity(Gravity.CENTER);
        nv.setMaxLines(1);
        nv.setSingleLine(true);
        nv.setMaxWidth((int) (d * 1.9f));
        nv.setEllipsize(TextUtils.TruncateAt.END);
        nv.setIncludeFontPadding(false);
        Fonts.applyUi(nv);
        nv.setShadowLayer(Math.max(2, dp(2)), 0, Math.max(1, dp(1)), 0xCC000000);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, -2);
        nlp.topMargin = dp(2);
        t.addView(nv, nlp);
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { hideSubNow(); launchApp(a[1]); } });
        t.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) { openManageApp(idx); return true; } });
        return t;
    }

    void showMenu(boolean show) {
        if (menu == null) return;
        if (show) {
            wakeBall();
            refreshScreen();
            try { clampBallOnScreen(); wm.updateViewLayout(ball, ballLp); } catch (Exception ignored) {}
            try { menu.animate().cancel(); menu.clearAnimation(); } catch (Exception ignored) {}
            menu.setVisibility(View.VISIBLE);
            try {
                int dq2 = discSize();
                menuLp.x = discCenterX(dq2);
                menuLp.y = discCenterY(dq2);
                wm.updateViewLayout(menu, menuLp);
            } catch (Exception ignored) {}
            menu.setAlpha(0f);
            menu.setScaleX(0.62f);
            menu.setScaleY(0.62f);
            menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(new OvershootInterpolator(1.08f)).start();
            scrimShow();
        } else {
            try { menu.animate().cancel(); menu.clearAnimation(); } catch (Exception ignored) {}
            menu.setAlpha(1f);
            menu.setScaleX(1f);
            menu.setScaleY(1f);
            menu.setVisibility(View.GONE);
            scheduleIdleDim();
        }
    }

    void animHide(final View v) {
        try { v.animate().cancel(); v.clearAnimation(); } catch (Exception ignored) {}
        v.animate().alpha(0f).scaleX(0.68f).scaleY(0.68f).setDuration(160)
                .setInterpolator(new AccelerateInterpolator(1.4f))
                .withEndAction(new Runnable() {
                    public void run() {
                        try { v.setVisibility(View.GONE); } catch (Exception ignored) {}
                        try { v.setAlpha(1f); v.setScaleX(1f); v.setScaleY(1f); } catch (Exception ignored) {}
                    }
                }).start();
    }

    void scrimShow() { try { if (scrim != null) scrim.setVisibility(View.VISIBLE); } catch (Exception ignored) {} }

    void scrimHideSoon() {
        try {
            hd.postDelayed(new Runnable() {
                public void run() {
                    try { if (scrim != null && !menuVisible && !subVisible) scrim.setVisibility(View.GONE); }
                    catch (Exception ignored) {}
                }
            }, 220);
        } catch (Exception ignored) {}
    }

    void hideSubNow() {
        if (subVisible) {
            subVisible = false;
            if (sub != null) animHide(sub);
            scrimHideSoon();
            scheduleIdleDim();
        }
    }

    void hideMenu() {
        boolean any = false;
        if (menuVisible) {
            menuVisible = false;
            lastHide = System.currentTimeMillis();
            if (menu != null) { animHide(menu); any = true; }
        }
        if (subVisible) {
            subVisible = false;
            if (sub != null) { animHide(sub); any = true; }
        }
        if (!any && menu != null && menu.getVisibility() == View.VISIBLE) animHide(menu);
        transitioning = false;
        scrimHideSoon();
        scheduleIdleDim();
    }

    List<String[]> customList() {
        List<String[]> out = new ArrayList<String[]>();
        try {
            String saved = getSharedPreferences("pf", 0).getString("float_custom", "");
            if (saved != null && saved.length() > 0) {
                for (String ln : saved.split("\n")) {
                    String[] f = ln.split("\\|", -1);
                    if (f.length >= 2 && f[0].trim().length() > 0) out.add(new String[]{f[0].trim(), f[1].trim()});
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    void launchApp(String pkg) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            Intent li = pm.getLaunchIntentForPackage(pkg);
            if (li == null) { li = new Intent(Intent.ACTION_MAIN); li.addCategory(Intent.CATEGORY_LAUNCHER); li.setPackage(pkg); }
            li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(li);
        } catch (Exception e) { Log.e("FloatBall", "launch fail " + pkg, e); }
    }

    void cancelLongPressShot() {
        if (longPressShot != null) {
            try { if (ball != null) ball.removeCallbacks(longPressShot); } catch (Exception ignored) {}
            longPressShot = null;
        }
    }

    void hideBallForShot() {
        try { if (ball != null) ball.setVisibility(View.GONE); } catch (Exception ignored) {}
        try { if (scrim != null) scrim.setVisibility(View.GONE); } catch (Exception ignored) {}
        try { if (menu != null) menu.setVisibility(View.GONE); } catch (Exception ignored) {}
        try { if (sub != null) sub.setVisibility(View.GONE); } catch (Exception ignored) {}
    }

    void showBallAfterShot() {
        try { if (ball != null) { ball.setAlpha(1f); ball.setVisibility(View.VISIBLE); scheduleIdleDim(); } }
        catch (Exception ignored) {}
    }

    void captureScreen() {
        hideBallForShot();
        hd.postDelayed(new Runnable() { public void run() { doCaptureScreen(); } }, 170);
    }

    void doCaptureScreen() {
        try {
            if (ShotAccessibilityService.ready()) {
                if (ShotAccessibilityService.capture(this, new Runnable() { public void run() { showBallAfterShot(); } })) {
                    toast("正在截图…");
                    return;
                }
            }
        } catch (Exception ignored) {}
        try {
            if (ShizukuUtil.running() && ShizukuUtil.permission() == 0) {
                final String name = "WFT_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(new java.util.Date()) + ".png";
                final String path = "/sdcard/Pictures/Screenshots/" + name;
                new Thread(new Runnable() {
                    public void run() {
                        String msg;
                        try {
                            ShizukuUtil.cmd("sh", "-c", "mkdir -p /sdcard/Pictures/Screenshots && screencap -p " + path);
                            msg = "截图已保存: Pictures/Screenshots/" + name;
                        } catch (Exception e) { msg = "截图失败(Shizuku)"; }
                        final String m = msg;
                        hd.post(new Runnable() { public void run() { toast(m); showBallAfterShot(); } });
                    }
                }, "shot-shizuku").start();
                toast("正在截图…");
                return;
            }
        } catch (Exception ignored) {}
        try {
            hd.postDelayed(new Runnable() { public void run() { showBallAfterShot(); } }, 1600);
            Intent a = new Intent(this, ShotActivity.class);
            a.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(a);
        } catch (Exception e) { toast("无法发起截图"); }
    }

    void clearBackground() {
        final Context c = this;
        new Thread(new Runnable() {
            public void run() {
                try {
                    final int n = BgCleaner.clear(c);
                    hd.post(new Runnable() { public void run() { toast("已清理后台：处理 " + n + " 个应用"); } });
                } catch (Exception ignored) {}
            }
        }).start();
    }

    void openApp() {
        try {
            Intent a = new Intent(this, MainActivity.class);
            a.setAction("com.helper.urlfeeder.action.OPEN_MAIN");
            a.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(a);
        } catch (Exception e) { Log.e("FloatBall", "openApp fail", e); }
    }

    void goHome() {
        try {
            Intent l = new Intent(Intent.ACTION_MAIN);
            l.addCategory(Intent.CATEGORY_HOME);
            l.setComponent(new ComponentName("app.lawnchair", "app.lawnchair.LawnchairLauncher"));
            l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(l);
        } catch (Exception e) {
            try {
                Intent h = new Intent(Intent.ACTION_MAIN);
                h.addCategory(Intent.CATEGORY_HOME);
                h.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(h);
            } catch (Exception ignored) {}
        }
    }

    void shellKey(String code) {
        try {
            if (!ShizukuUtil.running()) { toast("返回/最近需 Shizuku 授权"); return; }
            if (ShizukuUtil.permission() != 0) { toast("请先授权 Shizuku"); return; }
            final String c = code;
            new Thread(new Runnable() { public void run() { try { ShizukuUtil.cmd("input", "keyevent", c); } catch (Exception ignored) {} } }).start();
        } catch (Exception ignored) {}
    }

    void toast(String m) { try { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {} }

    void fireOpenNet() {
        try {
            Intent s = new Intent("cn.com.microtrust.firewall.IAFWService");
            s.setPackage("cn.com.microtrust.firewall");
            bindService(s, new android.content.ServiceConnection() {
                public void onServiceConnected(ComponentName n, IBinder b) {
                    try {
                        for (int code : new int[]{9, 10}) {
                            Parcel d = Parcel.obtain(), r = Parcel.obtain();
                            d.writeInterfaceToken("cn.com.microtrust.firewall.aidl.IAFWService");
                            b.transact(code, d, r, 0);
                            r.readException();
                            d.recycle();
                            r.recycle();
                        }
                    } catch (Exception ignored) {}
                    try { unbindService(this); } catch (Exception ignored) {}
                }
                public void onServiceDisconnected(ComponentName n) {}
                public void onBindingDied(ComponentName n) {}
                public void onNullBinding(ComponentName n) {}
            }, Context.BIND_AUTO_CREATE);
        } catch (Exception ignored) {}
    }

    int topInsetNow() {
        int t = 0;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sy = wm.getCurrentWindowMetrics().getWindowInsets()
                        .getInsets(android.view.WindowInsets.Type.systemBars());
                t = sy.top;
            }
        } catch (Exception ignored) {}
        return t;
    }

    int[] ballBounds() {
        int bw = (ballSz > 0) ? ballSz : dp(46);
        int visH = h - topInsetNow();
        if (visH < dp(100)) visH = h;
        int minY = dp(4), maxY = visH - bw - dp(4);
        if (maxY < minY) maxY = minY;
        return new int[]{0, w - bw, minY, maxY};
    }

    void clampBallOnScreen() {
        int[] bd = ballBounds();
        if (ballLp.x < bd[0]) ballLp.x = bd[0];
        if (ballLp.x > bd[1]) ballLp.x = bd[1];
        if (ballLp.y < bd[2]) ballLp.y = bd[2];
        if (ballLp.y > bd[3]) ballLp.y = bd[3];
    }

    void snapBall() {
        int bw = (ballSz > 0) ? ballSz : dp(46);
        int[] bd = ballBounds();
        int cx = ballLp.x + bw / 2;
        int margin = dp(12);
        int targetX = (cx < w / 2) ? margin : w - bw - margin;
        if (targetX < bd[0]) targetX = bd[0];
        if (targetX > bd[1]) targetX = bd[1];
        int targetY = Math.max(bd[2], Math.min(bd[3], ballLp.y));
        saveBallPos((cx < w / 2) ? 0 : 1, targetY);
        if (targetX == ballLp.x && targetY == ballLp.y) return;

        final int fx = ballLp.x, fy = ballLp.y, tx = targetX, ty = targetY;
        if (snapSpring != null) snapSpring.stop();
        snapSpring = new LiquidGlass.SpringAnimator(0f).setSpring(360f, 0.78f);
        snapSpring.setListener(new LiquidGlass.SpringAnimator.Listener() {
            @Override public void onUpdate(float f) {
                ballLp.x = fx + Math.round((tx - fx) * f);
                ballLp.y = fy + Math.round((ty - fy) * f);
                try { wm.updateViewLayout(ball, ballLp); } catch (Exception ignored) {}
            }
        });
        snapSpring.animateTo(1f, new Runnable() { public void run() { snapSpring = null; } });
    }

    @Override public void onDestroy() {
        running = false;
        cancelLongPressShot();
        if (pendingSingleTap != null) { hd.removeCallbacks(pendingSingleTap); pendingSingleTap = null; }
        if (idleDimTask != null) { hd.removeCallbacks(idleDimTask); idleDimTask = null; }
        lastTapUp = 0;
        try { if (dmgr != null && dlistener != null) dmgr.unregisterDisplayListener(dlistener); } catch (Exception ignored) {}
        dmgr = null;
        dlistener = null;
        if (snapSpring != null) { snapSpring.stop(); snapSpring = null; }
        if (wm != null) {
            try { if (ball != null) { wm.removeView(ball); ball = null; } } catch (Exception e) { ball = null; }
            try { if (menu != null) { wm.removeView(menu); menu = null; } } catch (Exception e) { menu = null; }
            try { if (sub != null) { wm.removeView(sub); sub = null; } } catch (Exception e) { sub = null; }
            try { if (scrim != null) { wm.removeView(scrim); scrim = null; } } catch (Exception e) { scrim = null; }
        }
        menuVisible = false;
        subVisible = false;
        transitioning = false;
        if (inst == this) inst = null;
        super.onDestroy();
    }

    int dp(int v) { return UiStyle.dp(this, v); }
}
