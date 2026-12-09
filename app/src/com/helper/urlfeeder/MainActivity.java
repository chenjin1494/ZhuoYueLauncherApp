package com.helper.urlfeeder;

import android.app.WallpaperManager;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class MainActivity extends LoggedActivity {
    static final String EXTRA_URL = "extra_url";
    static final String FW_PKG = "cn.com.microtrust.firewall";
    static final String FW_IFACE = "cn.com.microtrust.firewall.aidl.IAFWService";
    static final String FW_ACTION = "cn.com.microtrust.firewall.IAFWService";
    static final String ACT_FIX_BROWSER = "com.helper.urlfeeder.action.FIX_DEFAULT_BROWSER";
    static final String ROLE_BROWSER = "android.app.role.BROWSER";
    static final String ROLE_HOME = "android.app.role.HOME";
    static final int REQ_RESTORE = 92;
    static final int REQ_SHOT = 90;
    static final int REQ_VPN = 91;

    static final String[] TAB_LABELS = {"总览", "应用", "设备", "控制", "系统"};
    static final int[] TAB_ICONS = {
            SfIcons.HOME_GRID, SfIcons.APPS, SfIcons.DEVICE, SfIcons.CONTROL, SfIcons.SYSTEM
    };
    static final String SHIZUKU_START_CMD =
            "adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh";

    String pendingUrl;
    FrameLayout rootF;
    FrameLayout depthContainer;
    FrameLayout backdropHost;
    ImageView bgWall;
    View dim;

    HgComponents.LiquidTabBar bottomTabBar;
    HgComponents.LiquidSidebar sidebar;
    HgComponents.LiquidHeader floatingHeader;
    LiquidGlass.ScrollEdgeOverlay topEdgeOverlay;
    LiquidGlass.ScrollEdgeOverlay bottomEdgeOverlay;

    FrameLayout pagesHost;
    View[] tabPages = new View[5];
    ScrollView[] tabScrolls = new ScrollView[5];
    HgComponents.LiquidHeader[] tabLargeHeaders = new HgComponents.LiquidHeader[5];

    LinearLayout settingsBody, controlBody, systemBody;
    LinearLayout appsList, histRow, floatOrderList;
    EditText urlInput, appSearch;
    TextView netResult, logView;
    ScrollView webScroll, appsScroll;

    List<AppEntry> allApps = new ArrayList<AppEntry>();
    boolean appsReady = false, appsLoading = false, appsDirty = true;
    Runnable searchTick = null;
    String appQuery = "";

    LinearLayout pullHead;
    TextView pullTv;
    RefreshArrow arrowView;
    boolean refreshing = false, spinning = false, hapticFired = false;
    int triggerPx = 52, lockPx = 150;
    float spinDeg = 0f;
    Runnable spinTick = null;

    int curTab = 0;
    boolean isWideLayout = false;
    int topInsetPx = 0, bottomInsetPx = 0;
    int lastWidthDp = 0;
    int lastOrientation = 0;

    List<String> logLines = new ArrayList<String>();
    List<String> hist = new ArrayList<String>();
    android.os.Handler uiH = new android.os.Handler();
    SharedPreferences prefs;
    boolean pendingGuard = false;

    String[] FO_ID = {"home", "app", "sweep", "shot", "net"};
    String[] FO_NAME = {"主页", "万能转发器", "清理后台", "截图", "开放网络"};

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("pf", 0);
        loadLogLines();
        loadHist();
        // If wallpaper backdrop is chosen, sample its luminance early for auto Light/Dark
        if (prefs.getInt(UiStyle.PREF_BG_STYLE, 0) == 3) {
            primeWallpaperLuminance();
        }
        UiStyle.systemBars(this);
        buildUi();
        applyInsets();
        applyBg();

        boolean fromLink = handleIntent(getIntent());
        int initialTab = b == null ? 0 : b.getInt("active_tab", 0);
        selectTab(initialTab >= 0 && initialTab <= 4 ? initialTab : 0);
        if (fromLink && pendingUrl != null && urlInput != null) urlInput.setText(pendingUrl);

        if (getIntent() != null && ACT_FIX_BROWSER.equals(getIntent().getAction())) {
            depthContainer.postDelayed(new Runnable() {
                public void run() { fixDefaultBrowser(); }
            }, 700);
        }
        checkManageIntent(getIntent());
        depthContainer.postDelayed(new Runnable() {
            public void run() { autoEnsureGuard(); }
        }, 1200);
        depthContainer.postDelayed(new Runnable() {
            public void run() { try { buildApps(); } catch (Exception ignored) {} }
        }, 900);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("active_tab", curTab);
        super.onSaveInstanceState(out);
    }

    @Override protected void onResume() {
        super.onResume();
        try { FloatBallService.collapseMenu(); } catch (Exception ignored) {}
        if (settingsBody != null && settingsBody.getChildCount() > 0) {
            try { buildSettings(); } catch (Exception ignored) {}
        }
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (newConfig != null && (newConfig.screenWidthDp != lastWidthDp
                || newConfig.orientation != lastOrientation
                || UiStyle.themeMode(this) == UiStyle.THEME_AUTO)) {
            UiStyle.systemBars(this);
            rebuildUi();
        }
    }

    @Override public void onBackPressed() {
        if (HgComponents.dismissTopModal(this)) return;
        super.onBackPressed();
    }

    int dp(int v) { return UiStyle.dp(this, v); }

    void primeWallpaperLuminance() {
        try {
            Drawable wd = WallpaperManager.getInstance(this).getDrawable();
            if (wd != null) {
                Bitmap b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                wd.setBounds(0, 0, 64, 64);
                wd.draw(c);
                UiStyle.updateWallpaperLuminance(b);
                b.recycle();
            }
        } catch (Throwable ignored) {}
    }

    // =========================================================================
    // UI Construction (Apple HIG Edge-to-Edge + Responsive Liquid Glass)
    // =========================================================================
    void buildUi() {
        android.content.res.Configuration cfg = getResources().getConfiguration();
        int widthDp = cfg.screenWidthDp;
        lastWidthDp = widthDp;
        lastOrientation = cfg.orientation;
        isWideLayout = widthDp >= 840;
        int contentWidthDp = isWideLayout ? (widthDp - 224) : widthDp;

        rootF = new FrameLayout(this);
        depthContainer = new FrameLayout(this);
        rootF.addView(depthContainer, new FrameLayout.LayoutParams(-1, -1));

        // Backdrop host holds wallpaper + dim + scrollable page substrates
        // Floating Liquid Glass bars sit ABOVE backdropHost so they refract live content cleanly!
        backdropHost = new FrameLayout(this);
        backdropHost.setBackground(UiStyle.appBackground(this));
        bgWall = new ImageView(this);
        bgWall.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bgWall.setVisibility(View.GONE);
        backdropHost.addView(bgWall, new FrameLayout.LayoutParams(-1, -1));

        dim = new View(this);
        dim.setVisibility(View.GONE);
        backdropHost.addView(dim, new FrameLayout.LayoutParams(-1, -1));

        pagesHost = new FrameLayout(this);
        tabPages[0] = makeDashboardPage(contentWidthDp >= 720);
        tabPages[1] = makeAppsPage();
        tabPages[2] = makeTaskPage(2, "设备与网络", "权限、桌面环境、防火墙与网络守护");
        settingsBody = (LinearLayout) tabPages[2].getTag();
        tabPages[3] = makeTaskPage(3, "悬浮控制", "悬浮球手势、尺寸与两级轮盘菜单");
        controlBody = (LinearLayout) tabPages[3].getTag();
        tabPages[4] = makeTaskPage(4, "系统与外观", "自适应外观、液态玻璃、备份与诊断");
        systemBody = (LinearLayout) tabPages[4].getTag();

        for (int i = 0; i < 5; i++) {
            pagesHost.addView(tabPages[i], new FrameLayout.LayoutParams(-1, -1));
        }

        if (isWideLayout) {
            FrameLayout.LayoutParams php = new FrameLayout.LayoutParams(-1, -1);
            php.leftMargin = dp(224);
            backdropHost.addView(pagesHost, php);
        } else {
            backdropHost.addView(pagesHost, new FrameLayout.LayoutParams(-1, -1));
        }
        depthContainer.addView(backdropHost, new FrameLayout.LayoutParams(-1, -1));

        // Scroll Edge Progressive Overlays
        topEdgeOverlay = new LiquidGlass.ScrollEdgeOverlay(this, true);
        FrameLayout.LayoutParams telp = new FrameLayout.LayoutParams(-1, dp(72));
        telp.gravity = Gravity.TOP;
        depthContainer.addView(topEdgeOverlay, telp);

        if (!isWideLayout) {
            bottomEdgeOverlay = new LiquidGlass.ScrollEdgeOverlay(this, false);
            FrameLayout.LayoutParams belp = new FrameLayout.LayoutParams(-1, dp(104));
            belp.gravity = Gravity.BOTTOM;
            depthContainer.addView(bottomEdgeOverlay, belp);
        } else {
            bottomEdgeOverlay = null;
        }

        // Floating Liquid Header (Compact collapsed top glass capsule)
        floatingHeader = new HgComponents.LiquidHeader(this, TAB_LABELS[0], "");
        floatingHeader.setCompactOnly(true);
        floatingHeader.bindBackdrop(backdropHost);
        View statusShortcut = HgComponents.circularIconButton(this, SfIcons.RADAR, UiStyle.accent(this), null,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this, StatusActivity.class));
                    }
                });
        floatingHeader.addCompactAction(statusShortcut);
        statusShortcut.setLayoutParams(new LinearLayout.LayoutParams(dp(32), dp(32)));
        FrameLayout.LayoutParams fhlp = new FrameLayout.LayoutParams(-1, -2);
        fhlp.gravity = Gravity.TOP;
        depthContainer.addView(floatingHeader, fhlp);

        // Navigation Chrome: Tablet Sidebar vs Phone Bottom Floating Capsule TabBar
        if (isWideLayout) {
            bottomTabBar = null;
            sidebar = new HgComponents.LiquidSidebar(this, TAB_LABELS, TAB_ICONS, "v" + Updater.myVersionName(this));
            sidebar.bindBackdrop(backdropHost);
            sidebar.setOnTabSelectedListener(new HgComponents.LiquidSidebar.OnTabSelectedListener() {
                @Override public void onTabSelected(int index) {
                    selectTab(index);
                }
            });
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(204), -1);
            slp.gravity = Gravity.START;
            slp.leftMargin = dp(12);
            slp.topMargin = dp(12);
            slp.bottomMargin = dp(12);
            depthContainer.addView(sidebar, slp);
        } else {
            sidebar = null;
            bottomTabBar = new HgComponents.LiquidTabBar(this, TAB_LABELS, TAB_ICONS);
            bottomTabBar.bindBackdrop(backdropHost);
            bottomTabBar.setOnTabSelectedListener(new HgComponents.LiquidTabBar.OnTabSelectedListener() {
                @Override public void onTabSelected(int index) {
                    selectTab(index);
                }
            });
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-1, -2);
            blp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            blp.leftMargin = dp(16);
            blp.rightMargin = dp(16);
            blp.bottomMargin = dp(12);
            depthContainer.addView(bottomTabBar, blp);
        }

        setContentView(rootF);
        applyChromeInsets();
    }

    void applyInsets() {
        if (Build.VERSION.SDK_INT >= 20 && depthContainer != null) {
            depthContainer.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                    topInsetPx = insets.getSystemWindowInsetTop();
                    bottomInsetPx = insets.getSystemWindowInsetBottom();
                    applyChromeInsets();
                    return insets;
                }
            });
        }
    }

    void applyChromeInsets() {
        int topSafe = topInsetPx > 0 ? topInsetPx : dp(24);
        int botSafe = bottomInsetPx;

        if (topEdgeOverlay != null) {
            ViewGroup.LayoutParams lp = topEdgeOverlay.getLayoutParams();
            lp.height = topSafe + dp(58);
            topEdgeOverlay.setLayoutParams(lp);
        }
        if (bottomEdgeOverlay != null) {
            ViewGroup.LayoutParams lp = bottomEdgeOverlay.getLayoutParams();
            lp.height = botSafe + dp(96);
            bottomEdgeOverlay.setLayoutParams(lp);
        }
        if (floatingHeader != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) floatingHeader.getLayoutParams();
            lp.topMargin = topSafe + dp(6);
            lp.leftMargin = isWideLayout ? dp(238) : dp(14);
            lp.rightMargin = dp(14);
            floatingHeader.setLayoutParams(lp);
        }
        if (sidebar != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sidebar.getLayoutParams();
            lp.topMargin = topSafe + dp(10);
            lp.bottomMargin = botSafe + dp(12);
            sidebar.setLayoutParams(lp);
        }
        if (bottomTabBar != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bottomTabBar.getLayoutParams();
            lp.bottomMargin = botSafe + dp(12);
            bottomTabBar.setLayoutParams(lp);
        }
        for (int i = 0; i < 5; i++) {
            if (tabScrolls[i] != null) {
                int padH = dp(isWideLayout ? 20 : 14);
                int padTop = (i == 1) ? dp(6) : (topSafe + dp(10));
                int padBot = botSafe + (isWideLayout ? dp(28) : dp(102));
                tabScrolls[i].setPadding(padH, padTop, padH, padBot);
            }
            if (i == 1 && tabPages[1] != null) {
                View searchWrap = tabPages[1].findViewWithTag("apps_search_wrap");
                if (searchWrap != null) {
                    LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) searchWrap.getLayoutParams();
                    slp.topMargin = topSafe + dp(8);
                    searchWrap.setLayoutParams(slp);
                }
            }
        }
    }

    // =========================================================================
    // Tab Pages
    // =========================================================================
    View makeTaskPage(final int tabIdx, String title, String subtitle) {
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout bodyWrap = new LinearLayout(this);
        bodyWrap.setOrientation(LinearLayout.VERTICAL);
        bodyWrap.setGravity(Gravity.CENTER_HORIZONTAL);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);

        HgComponents.LiquidHeader largeHead = new HgComponents.LiquidHeader(this, title, subtitle);
        // Hide the compact pill inside scroll because top floatingHeader handles collapsed state
        if (largeHead.getChildCount() > 1) largeHead.getChildAt(1).setVisibility(View.GONE);
        tabLargeHeaders[tabIdx] = largeHead;
        inner.addView(largeHead);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(6), 0, 0);
        inner.addView(body);

        int maxW = isWideLayout ? dp(760) : -1;
        bodyWrap.addView(inner, new LinearLayout.LayoutParams(maxW, -2));
        scroll.addView(bodyWrap, new ScrollView.LayoutParams(-1, -2));
        scroll.setTag(body);
        tabScrolls[tabIdx] = scroll;
        attachScrollChoreography(scroll, tabIdx, title, subtitle);
        return scroll;
    }

    View makeDashboardPage(boolean wide) {
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setVerticalScrollBarEnabled(false);
        webScroll = scroll;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        HgComponents.LiquidHeader largeHead = new HgComponents.LiquidHeader(this, "总览", "从一个工作台完成核心连接与设备任务");
        if (largeHead.getChildCount() > 1) largeHead.getChildAt(1).setVisibility(View.GONE);
        tabLargeHeaders[0] = largeHead;
        root.addView(largeHead);

        LinearLayout columns = new LinearLayout(this);
        columns.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout primary = new LinearLayout(this);
        primary.setOrientation(LinearLayout.VERTICAL);
        primary.addView(commandPanel());

        LinearLayout secondary = new LinearLayout(this);
        secondary.setOrientation(LinearLayout.VERTICAL);
        secondary.addView(runtimePanel());
        secondary.addView(historyPanel(), sectionLp());
        secondary.addView(logPanel(), sectionLp());

        if (wide) {
            LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -2, 0.55f);
            left.rightMargin = dp(14);
            columns.addView(primary, left);
            columns.addView(secondary, new LinearLayout.LayoutParams(0, -2, 0.45f));
        } else {
            columns.addView(primary);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(14);
            columns.addView(secondary, rp);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = dp(6);
        root.addView(columns, clp);

        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        tabScrolls[0] = scroll;
        attachScrollChoreography(scroll, 0, "总览", "从一个工作台完成核心连接与设备任务");
        return scroll;
    }

    void attachScrollChoreography(final ScrollView scroll, final int tabIdx, final String title, final String subtitle) {
        scroll.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            int lastY = 0;
            @Override public void onScrollChanged() {
                if (curTab != tabIdx) return;
                int y = scroll.getScrollY();
                if (tabLargeHeaders[tabIdx] != null) tabLargeHeaders[tabIdx].updateScroll(y);
                if (floatingHeader != null) {
                    floatingHeader.setTitle(title, subtitle);
                    floatingHeader.updateScroll(y);
                }
                if (bottomTabBar != null) {
                    int dy = y - lastY;
                    if (dy > dp(8) && y > dp(48)) bottomTabBar.setMinimized(true);
                    else if (dy < -dp(6) || y <= dp(12)) bottomTabBar.setMinimized(false);
                    bottomTabBar.markBackdropDirty();
                }
                if (sidebar != null) sidebar.markBackdropDirty();
                lastY = y;
            }
        });
    }

    // =========================================================================
    // Dashboard Sections (Tab 0)
    // =========================================================================
    View commandPanel() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // 1) URL Composer Inset Card
        LinearLayout urlSection = HgComponents.insetSection(this, "链接转发", "设为默认浏览器后，任何应用的链接都将先落到这里");
        LinearLayout urlCard = HgComponents.sectionCard(urlSection);
        urlCard.setPadding(dp(14), dp(14), dp(14), dp(14));

        urlInput = new EditText(this);
        urlInput.setHint("输入网址或粘贴链接 (https://...)");
        urlInput.setSingleLine(true);
        urlInput.setTextSize(14.5f);
        urlInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        urlInput.setBackground(UiStyle.field(this));
        urlInput.setTextColor(UiStyle.textPrimary(this));
        urlInput.setHintTextColor(UiStyle.textTertiary(this));
        Fonts.applyMono(urlInput);
        urlCard.addView(urlInput, new LinearLayout.LayoutParams(-1, dp(48)));

        LinearLayout openRow = new LinearLayout(this);
        openRow.setOrientation(LinearLayout.HORIZONTAL);
        View pasteBtn = HgComponents.glassPillButton(this, "粘贴", SfIcons.PASTE,
                UiStyle.isDark(this) ? 0x30FFFFFF : 0xCCEAEEF4,
                UiStyle.textPrimary(this), null,
                new View.OnClickListener() { public void onClick(View v) { runUiAction("粘贴", new Runnable() { public void run() { paste(); } }); } });
        View openBtn = HgComponents.glassPillButton(this, "打开链接", SfIcons.COMPASS,
                UiStyle.withAlpha(UiStyle.accentBlue(this), 232),
                Color.WHITE, null,
                new View.OnClickListener() { public void onClick(View v) { runUiAction("打开链接", new Runnable() { public void run() { openWeb(urlInput.getText().toString().trim()); } }); } });
        openRow.addView(pasteBtn, new LinearLayout.LayoutParams(0, dp(46), 0.36f));
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(0, dp(46), 0.64f);
        op.leftMargin = dp(10);
        openRow.addView(openBtn, op);
        LinearLayout.LayoutParams orp = new LinearLayout.LayoutParams(-1, -2);
        orp.topMargin = dp(10);
        urlCard.addView(openRow, orp);
        wrap.addView(urlSection);

        // 2) Quick Device Commands Inset Section
        LinearLayout cmdSection = HgComponents.insetSection(this, "快捷设备动作", null);
        LinearLayout cmdCard = HgComponents.sectionCard(cmdSection);

        cmdCard.addView(HgComponents.groupedRow(this, SfIcons.WIFI_UNLOCK, UiStyle.accentGreen(this),
                "开放网络", "清除管控拦截规则并恢复连接", "执行", UiStyle.accent(this), true,
                actionRunner("开放网络", new Runnable() { public void run() { doOpenNet(); } })));
        HgComponents.addDivider(cmdCard, this, 56);

        cmdCard.addView(HgComponents.groupedRow(this, SfIcons.RADAR, UiStyle.accentBlue(this),
                "检测外网连接", "实测 bilibili / bing / qq / 163 连通性", null, 0, true,
                actionRunner("检测连接", new Runnable() { public void run() { runNetDetect(); } })));

        netResult = new TextView(this);
        netResult.setText("尚未检测连接");
        netResult.setTextSize(11.5f);
        netResult.setTextColor(UiStyle.textTertiary(this));
        netResult.setPadding(dp(56), 0, dp(14), dp(10));
        Fonts.applyMono(netResult);
        cmdCard.addView(netResult);
        HgComponents.addDivider(cmdCard, this, 56);

        cmdCard.addView(HgComponents.groupedRow(this, SfIcons.SPARKLES, UiStyle.ACCENT_TEAL,
                "清理后台进程", "保留当前前台、系统进程与浏览器", null, 0, true,
                actionRunner("清理后台", new Runnable() { public void run() { doClearBg(); } })));
        HgComponents.addDivider(cmdCard, this, 56);

        cmdCard.addView(HgComponents.groupedRow(this, SfIcons.TERMINAL, UiStyle.accentAmber(this),
                "ADB / USB 调试", "打开开发者调试入口", null, 0, true,
                actionRunner("ADB 调试", new Runnable() { public void run() { openAdb(); } })));

        wrap.addView(cmdSection, sectionLp());
        return wrap;
    }

    View runtimePanel() {
        LinearLayout sec = HgComponents.insetSection(this, "核心状态", null);
        LinearLayout card = HgComponents.sectionCard(sec);
        boolean sh = ShizukuUtil.running(), auth = sh && ShizukuUtil.permission() == 0;
        boolean gd = prefs.getBoolean("guard_on", false);
        boolean ov = android.provider.Settings.canDrawOverlays(this);
        boolean br = isDefaultBrowser();

        card.addView(HgComponents.groupedRow(this, SfIcons.KEY, auth ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this),
                "Shizuku", null, auth ? "已授权" : (sh ? "等待授权" : "未运行"),
                auth ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this), false, null));
        HgComponents.addDivider(card, this, 56);

        card.addView(HgComponents.groupedRow(this, SfIcons.SHIELD, gd ? UiStyle.accentGreen(this) : 0xFF6B7280,
                "网络守护", null, gd ? "运行中" : "已停止",
                gd ? UiStyle.accentGreen(this) : UiStyle.textTertiary(this), false, null));
        HgComponents.addDivider(card, this, 56);

        card.addView(HgComponents.groupedRow(this, SfIcons.ORB, ov ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this),
                "悬浮控制", null, ov ? "已授权" : "需要授权",
                ov ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this), false, null));
        HgComponents.addDivider(card, this, 56);

        card.addView(HgComponents.groupedRow(this, SfIcons.GLOBE, br ? UiStyle.accentBlue(this) : 0xFF6B7280,
                "默认浏览器", null, br ? "当前应用" : "未设置",
                br ? UiStyle.accentBlue(this) : UiStyle.textTertiary(this), false, null));
        HgComponents.addDivider(card, this, 56);

        card.addView(HgComponents.groupedRow(this, SfIcons.RADAR, UiStyle.INDIGO,
                "完整状态总览", "查看权限、服务与诊断报告", null, 0, true,
                actionRunner("查看状态总览", new Runnable() {
                    public void run() { startActivity(new Intent(MainActivity.this, StatusActivity.class)); }
                })));
        return sec;
    }

    View historyPanel() {
        LinearLayout sec = HgComponents.insetSection(this, "最近打开", null);
        LinearLayout card = HgComponents.sectionCard(sec);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        histRow = new LinearLayout(this);
        histRow.setOrientation(LinearLayout.HORIZONTAL);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(histRow, new android.widget.HorizontalScrollView.LayoutParams(-2, -2));
        card.addView(hs);
        refreshHist();
        return sec;
    }

    View logPanel() {
        LinearLayout sec = HgComponents.insetSection(this, "最近活动", null);
        LinearLayout card = HgComponents.sectionCard(sec);
        card.setPadding(dp(14), dp(12), dp(14), dp(14));

        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        TextView hint = uiText("本机操作记录", 12, UiStyle.textTertiary(this), false);
        tools.addView(hint, new LinearLayout.LayoutParams(0, -2, 1f));

        View clearPill = HgComponents.compactGlassPillButton(this, "清空", SfIcons.TRASH,
                UiStyle.controlFill(this), UiStyle.textSecondary(this), null,
                new View.OnClickListener() { public void onClick(View v) { clearLog(); } });
        View copyPill = HgComponents.compactGlassPillButton(this, "复制", SfIcons.COPY,
                UiStyle.controlFill(this), UiStyle.textPrimary(this), null,
                new View.OnClickListener() { public void onClick(View v) { copyLog(); } });

        tools.addView(clearPill, new LinearLayout.LayoutParams(-2, dp(36)));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, dp(36));
        cp.leftMargin = dp(8);
        tools.addView(copyPill, cp);
        card.addView(tools);

        logView = new TextView(this);
        logView.setTextSize(11.5f);
        logView.setTextColor(UiStyle.textSecondary(this));
        logView.setPadding(0, dp(10), 0, 0);
        logView.setMaxLines(6);
        logView.setLineSpacing(dp(2), 1f);
        Fonts.applyMono(logView);
        card.addView(logView);
        refreshLogView();
        return sec;
    }

    // =========================================================================
    // Apps Page (Tab 1: Floating Glass Search + Responsive List/Grid)
    // =========================================================================
    View makeAppsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // Floating Liquid Glass Search Capsule
        LinearLayout searchWrap = new LinearLayout(this);
        searchWrap.setOrientation(LinearLayout.VERTICAL);
        searchWrap.setTag("apps_search_wrap");
        int padH = dp(isWideLayout ? 20 : 14);
        searchWrap.setPadding(padH, 0, padH, dp(8));

        if (isWideLayout) {
            TextView title = new TextView(this);
            title.setText("应用");
            title.setTextSize(28f);
            title.setTextColor(UiStyle.textPrimary(this));
            title.setPadding(dp(4), 0, dp(4), dp(8));
            Fonts.applyUiBold(title);
            searchWrap.addView(title);
        }

        LiquidGlass.GlassFrame searchCapsule = new LiquidGlass.GlassFrame(this);
        searchCapsule.setCornerRadiusDp(UiStyle.R_CAPSULE);
        searchCapsule.setElevated(true);
        searchCapsule.bindBackdrop(backdropHost);

        LinearLayout searchInner = new LinearLayout(this);
        searchInner.setGravity(Gravity.CENTER_VERTICAL);
        searchInner.setPadding(dp(14), dp(4), dp(8), dp(4));
        searchInner.addView(SfIcons.view(this, SfIcons.SEARCH, UiStyle.textTertiary(this), 18),
                new LinearLayout.LayoutParams(dp(20), dp(20)));

        appSearch = new EditText(this);
        appSearch.setHint("搜索应用名称或包名");
        appSearch.setSingleLine(true);
        appSearch.setTextSize(14.5f);
        appSearch.setBackground(null);
        appSearch.setTextColor(UiStyle.textPrimary(this));
        appSearch.setHintTextColor(UiStyle.textTertiary(this));
        appSearch.setPadding(dp(10), dp(8), dp(8), dp(8));
        Fonts.applyUi(appSearch);

        final View clearBtn = HgComponents.circularIconButton(this, SfIcons.CLOSE, UiStyle.textSecondary(this), null,
                new View.OnClickListener() {
                    public void onClick(View v) { appSearch.setText(""); }
                });
        clearBtn.setVisibility(View.GONE);

        appSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                appQuery = s == null ? "" : s.toString().trim().toLowerCase();
                appsDirty = true;
                if (searchTick == null) {
                    searchTick = new Runnable() {
                        public void run() { if (appsReady && curTab == 1) renderApps(); }
                    };
                }
                uiH.removeCallbacks(searchTick);
                uiH.postDelayed(searchTick, 120);
            }
            public void afterTextChanged(Editable e) {
                clearBtn.setVisibility(e != null && e.length() > 0 ? View.VISIBLE : View.GONE);
            }
        });

        searchInner.addView(appSearch, new LinearLayout.LayoutParams(0, dp(42), 1f));
        searchInner.addView(clearBtn, new LinearLayout.LayoutParams(dp(32), dp(32)));
        searchCapsule.addView(searchInner, new FrameLayout.LayoutParams(-1, -2));
        searchWrap.addView(searchCapsule, new LinearLayout.LayoutParams(-1, -2));
        page.addView(searchWrap, new LinearLayout.LayoutParams(-1, -2));

        appsScroll = new ScrollView(this);
        appsScroll.setClipToPadding(false);
        appsScroll.setSmoothScrollingEnabled(true);
        appsScroll.setVerticalScrollBarEnabled(false);
        tabScrolls[1] = appsScroll;

        makePullHead();
        appsList = new LinearLayout(this);
        appsList.setOrientation(LinearLayout.VERTICAL);
        if (pullHead != null) appsList.addView(pullHead);
        appsScroll.addView(appsList, new ScrollView.LayoutParams(-1, -2));

        PullLayout pl = new PullLayout(this);
        pl.addView(appsScroll, new FrameLayout.LayoutParams(-1, -1));
        page.addView(pl, new LinearLayout.LayoutParams(-1, 0, 1f));

        appsScroll.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            int lastY = 0;
            @Override public void onScrollChanged() {
                if (curTab != 1 || bottomTabBar == null) return;
                int y = appsScroll.getScrollY();
                int dy = y - lastY;
                if (dy > dp(8) && y > dp(48)) bottomTabBar.setMinimized(true);
                else if (dy < -dp(6) || y <= dp(12)) bottomTabBar.setMinimized(false);
                bottomTabBar.markBackdropDirty();
                lastY = y;
            }
        });

        return page;
    }

    // =========================================================================
    // Settings / Device / Control / System Tabs (Tab 2, 3, 4)
    // =========================================================================
    void buildSettings() {
        if (settingsBody == null || controlBody == null || systemBody == null) return;
        settingsBody.removeAllViews();
        controlBody.removeAllViews();
        systemBody.removeAllViews();
        buildDeviceTasks(settingsBody);
        buildControlTasks(controlBody);
        buildSystemTasks(systemBody);
    }

    void buildDeviceTasks(LinearLayout body) {
        boolean sh = ShizukuUtil.running(), auth = sh && ShizukuUtil.permission() == 0;

        LinearLayout shSec = HgComponents.insetSection(this, "Shizuku 与高权限能力", "需要 shell 权限的桌面切换与静默控制由它提供");
        LinearLayout shCard = HgComponents.sectionCard(shSec);
        shCard.addView(HgComponents.groupedRow(this, SfIcons.KEY, auth ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this),
                "授权连接", "授予本应用 Shizuku 权限", auth ? "已授权" : (sh ? "等待授权" : "未运行"),
                auth ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this), true,
                actionRunner("授权 Shizuku", new Runnable() { public void run() { ShizukuUtil.requestPerm(); } })));
        HgComponents.addDivider(shCard, this, 56);
        shCard.addView(HgComponents.groupedRow(this, SfIcons.TERMINAL, UiStyle.accentBlue(this),
                "打开 Shizuku", "启动服务与无线调试配对", null, 0, true,
                actionRunner("打开 Shizuku", new Runnable() { public void run() { openShizukuApp(); } })));
        HgComponents.addDivider(shCard, this, 56);
        shCard.addView(HgComponents.groupedRow(this, SfIcons.REFRESH, 0xFF64748B,
                "重新检测连接", "连接断开时重新握手校验", null, 0, true,
                actionRunner("重新检测", new Runnable() { public void run() { checkShizukuNow(); } })));
        HgComponents.addDivider(shCard, this, 56);
        shCard.addView(HgComponents.groupedRow(this, SfIcons.COPY, 0xFF64748B,
                "复制 ADB 启动命令", "复制到电脑终端执行激活", null, 0, true,
                actionRunner("复制启动命令", new Runnable() { public void run() { copyShizukuCmd(); } })));
        HgComponents.addDivider(shCard, this, 56);
        boolean shotReady = ShotAccessibilityService.ready();
        shCard.addView(HgComponents.groupedRow(this, SfIcons.CAMERA, shotReady ? UiStyle.accentGreen(this) : 0xFF64748B,
                "无障碍截图辅助", "无需录屏授权框的静默截图", shotReady ? "已开启" : "未开启",
                shotReady ? UiStyle.accentGreen(this) : UiStyle.textTertiary(this), true,
                actionRunner("截图辅助", new Runnable() { public void run() { openAccessibilitySettings(); } })));
        body.addView(shSec);

        LinearLayout deskSec = HgComponents.insetSection(this, "桌面环境", null);
        LinearLayout deskCard = HgComponents.sectionCard(deskSec);
        deskCard.addView(HgComponents.groupedRow(this, SfIcons.DESKTOP, UiStyle.accentGreen(this),
                "切换至 Lawnchair 桌面", "停用卓越桌面并设为主桌面", null, 0, true,
                actionRunner("使用 Lawnchair", new Runnable() { public void run() { szToLawnchair(); } })));
        HgComponents.addDivider(deskCard, this, 56);
        deskCard.addView(HgComponents.groupedRow(this, SfIcons.HOME, UiStyle.accentAmber(this),
                "恢复卓越原桌面", "重新启用原始受管桌面", null, 0, true,
                actionRunner("恢复卓越桌面", new Runnable() { public void run() { szRestoreZy(); } })));
        HgComponents.addDivider(deskCard, this, 56);
        deskCard.addView(HgComponents.groupedRow(this, SfIcons.INFO, 0xFF64748B,
                "查询当前桌面状态", "检测 HOME 角色与组件启用状态", null, 0, true,
                actionRunner("查询桌面状态", new Runnable() { public void run() { szStatus(); } })));
        HgComponents.addDivider(deskCard, this, 56);
        deskCard.addView(HgComponents.groupedRow(this, SfIcons.LAYERS, UiStyle.accentBlue(this),
                "设为默认 HOME 桌面", "将本应用注册为系统桌面入口", null, 0, true,
                actionRunner("设为默认桌面", new Runnable() { public void run() { fixDefaultHome(); } })));
        body.addView(deskSec, sectionLp());

        final boolean gd = prefs.getBoolean("guard_on", false);
        final boolean vpn = prefs.getBoolean("vpn_block_zy", false);
        final boolean fw = prefs.getBoolean("fw_block_zy", false);
        final boolean sup = prefs.getBoolean("suppress_zy", false);

        LinearLayout netSec = HgComponents.insetSection(this, "网络守护与拦截治理", "开关状态实时生效并支持开机恢复");
        LinearLayout netCard = HgComponents.sectionCard(netSec);
        netCard.addView(HgComponents.groupedSwitchRow(this, SfIcons.SHIELD, UiStyle.accentGreen(this),
                "网络守护", "被拦时自动清理限制并恢复联网", gd,
                new HgComponents.LiquidSwitch.OnCheckedChangeListener() {
                    public void onCheckedChanged(HgComponents.LiquidSwitch v, boolean checked) {
                        if (checked) startGuard(); else stopGuard();
                    }
                }));
        HgComponents.addDivider(netCard, this, 56);
        netCard.addView(HgComponents.groupedSwitchRow(this, SfIcons.RADAR, UiStyle.accentBlue(this),
                "上报域名拦截 (内置 VPN)", "黑洞阻断追踪域名，保留其它云服务", vpn && BlockVpnService.running,
                new HgComponents.LiquidSwitch.OnCheckedChangeListener() {
                    public void onCheckedChanged(HgComponents.LiquidSwitch v, boolean checked) {
                        toggleBlockVpn();
                    }
                }));
        HgComponents.addDivider(netCard, this, 56);
        netCard.addView(HgComponents.groupedRow(this, SfIcons.SHARE, UiStyle.INDIGO,
                "导入 FlClash 覆写脚本", "FlClash 运行时自动接管相同的域名拦截规则", null, 0, true,
                actionRunner("导入 FlClash 覆写", new Runnable() {
                    public void run() { FlClashOverride.showImportDialog(MainActivity.this); }
                })));
        HgComponents.addDivider(netCard, this, 56);
        netCard.addView(HgComponents.groupedSwitchRow(this, SfIcons.LOCK, UiStyle.accentAmber(this),
                "防火墙 IP 拦截", "写入快照可一键复原的系统黑名单规则", fw,
                new HgComponents.LiquidSwitch.OnCheckedChangeListener() {
                    public void onCheckedChanged(HgComponents.LiquidSwitch v, boolean checked) {
                        toggleFwBlock();
                    }
                }));
        HgComponents.addDivider(netCard, this, 56);
        netCard.addView(HgComponents.groupedRow(this, SfIcons.DOC, UiStyle.accentBlue(this),
                "防火墙规则管理器", "增删黑白名单、保存及恢复规则快照", null, 0, true,
                actionRunner("规则管理", new Runnable() {
                    public void run() { startActivity(new Intent(MainActivity.this, RulesActivity.class)); }
                })));
        HgComponents.addDivider(netCard, this, 56);
        netCard.addView(HgComponents.groupedSwitchRow(this, SfIcons.TOOLS, UiStyle.accentDanger(this),
                "持续抑制卓越监控", "定期强停监控服务（需 Shizuku 与 Lawnchair）", sup,
                new HgComponents.LiquidSwitch.OnCheckedChangeListener() {
                    public void onCheckedChanged(HgComponents.LiquidSwitch v, boolean checked) {
                        toggleSuppressZy();
                    }
                }));
        body.addView(netSec, sectionLp());
    }

    void buildControlTasks(LinearLayout body) {
        final boolean overlay = android.provider.Settings.canDrawOverlays(this);
        final boolean floatActive = FloatBallService.running || prefs.getBoolean("float_on", false);

        LinearLayout svcSec = HgComponents.insetSection(this, "悬浮球服务", "单击展开极坐标轮盘 · 双击截图 · 长按清理后台");
        LinearLayout svcCard = HgComponents.sectionCard(svcSec);
        svcCard.addView(HgComponents.groupedSwitchRow(this, SfIcons.ORB, UiStyle.accentGreen(this),
                "启用液态玻璃悬浮球", overlay ? "退出应用后仍可贴边常驻" : "开启前需先授予悬浮窗权限",
                overlay && floatActive,
                new HgComponents.LiquidSwitch.OnCheckedChangeListener() {
                    public void onCheckedChanged(final HgComponents.LiquidSwitch sw, boolean checked) {
                        if (checked) {
                            if (!android.provider.Settings.canDrawOverlays(MainActivity.this)) {
                                sw.setChecked(false, true);
                                requestOverlay();
                            } else {
                                startFloatBall();
                            }
                        } else {
                            stopFloatBall();
                        }
                    }
                }));
        if (!overlay) {
            HgComponents.addDivider(svcCard, this, 56);
            svcCard.addView(HgComponents.groupedRow(this, SfIcons.KEY, UiStyle.accentAmber(this),
                    "授予悬浮窗权限", "前往系统设置允许显示在其他应用上层", "去授权", UiStyle.accentAmber(this), true,
                    actionRunner("授权悬浮窗", new Runnable() { public void run() { requestOverlay(); } })));
        }
        body.addView(svcSec);

        // Orb Size Segmented Pill
        LinearLayout sizeSec = HgComponents.insetSection(this, "悬浮球尺寸", null);
        LinearLayout sizeCard = HgComponents.sectionCard(sizeSec);
        sizeCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        int eff = prefs.getInt("float_size", 0);
        if (eff <= 0) eff = 46;
        final int[] sizeVals = {36, 46, 56, 68};
        String[] sizeNames = {"小", "中", "大", "特大"};
        int sizeIdx = 1;
        for (int i = 0; i < sizeVals.length; i++) if (sizeVals[i] == eff) sizeIdx = i;
        HgComponents.LiquidSegmentedControl sizeSeg = new HgComponents.LiquidSegmentedControl(
                this, sizeNames, sizeIdx, new HgComponents.LiquidSegmentedControl.OnSelectListener() {
            public void onSelect(int index) { setFloatSize(sizeVals[index]); }
        });
        sizeCard.addView(sizeSeg);
        body.addView(sizeSec, sectionLp());

        // Two-level Menu Configuration
        boolean quick = prefs.getBoolean("float_quick", true);
        LinearLayout menuSec = HgComponents.insetSection(this, "两级轮盘菜单", "一级固定为「前往 / 工具 / 应用」，以下可调整二级项顺序");
        LinearLayout menuCard = HgComponents.sectionCard(menuSec);
        menuCard.addView(HgComponents.groupedSwitchRow(this, SfIcons.TOOLS, UiStyle.accentBlue(this),
                "设备快捷动作", "在「工具」盘显示音量、亮度、静音与锁屏", quick,
                new HgComponents.LiquidSwitch.OnCheckedChangeListener() {
                    public void onCheckedChanged(HgComponents.LiquidSwitch v, boolean checked) {
                        toggleQuickDisc();
                    }
                }));
        HgComponents.addDivider(menuCard, this, 56);
        menuCard.addView(HgComponents.groupedRow(this, SfIcons.PLUS, UiStyle.INDIGO,
                "添加应用到「应用」盘", "选择本机应用并设置轮盘显示名称", null, 0, true,
                actionRunner("添加悬浮应用", new Runnable() { public void run() { pickCustomApp(); } })));
        body.addView(menuSec, sectionLp());

        floatOrderList = new LinearLayout(this);
        floatOrderList.setOrientation(LinearLayout.VERTICAL);
        body.addView(floatOrderList, sectionLp());
        refreshFloatOrder();
    }

    void buildSystemTasks(LinearLayout body) {
        // 1) Diagnostics & Info
        LinearLayout diagSec = HgComponents.insetSection(this, "诊断与记录", null);
        LinearLayout diagCard = HgComponents.sectionCard(diagSec);
        diagCard.addView(HgComponents.groupedRow(this, SfIcons.RADAR, UiStyle.accentGreen(this),
                "状态总览", "权限、服务、网络与诊断报告", null, 0, true,
                actionRunner("状态总览", new Runnable() {
                    public void run() { startActivity(new Intent(MainActivity.this, StatusActivity.class)); }
                })));
        HgComponents.addDivider(diagCard, this, 56);
        diagCard.addView(HgComponents.groupedRow(this, SfIcons.CHECK, UiStyle.accentBlue(this),
                "设备自检与修复", "读取关键组件状态并提供一键修复", null, 0, true,
                actionRunner("设备自检", new Runnable() { public void run() { openCheck(); } })));
        HgComponents.addDivider(diagCard, this, 56);
        diagCard.addView(HgComponents.groupedRow(this, SfIcons.DOC, 0xFF64748B,
                "完整操作日志", "Activity / Intent / Shizuku / 命令输出", null, 0, true,
                actionRunner("完整操作日志", new Runnable() {
                    public void run() { startActivity(new Intent(MainActivity.this, AuditActivity.class)); }
                })));
        HgComponents.addDivider(diagCard, this, 56);
        diagCard.addView(HgComponents.groupedRow(this, SfIcons.INFO, UiStyle.INDIGO,
                "关于万能转发器", null, "v" + Updater.myVersionName(this), UiStyle.textTertiary(this), true,
                actionRunner("关于应用", new Runnable() { public void run() { openAbout(); } })));
        body.addView(diagSec);

        // 2) System Defaults
        LinearLayout sysSec = HgComponents.insetSection(this, "系统关联入口", null);
        LinearLayout sysCard = HgComponents.sectionCard(sysSec);
        boolean defBr = isDefaultBrowser();
        sysCard.addView(HgComponents.groupedRow(this, SfIcons.GLOBE, defBr ? UiStyle.accentGreen(this) : UiStyle.accentBlue(this),
                "默认浏览器", "让所有网页链接先进入万能转发器", defBr ? "已设置" : "未设置",
                defBr ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this), true,
                actionRunner("默认浏览器", new Runnable() { public void run() { fixDefaultBrowser(); } })));
        HgComponents.addDivider(sysCard, this, 56);
        sysCard.addView(HgComponents.groupedRow(this, SfIcons.LAYERS, 0xFF64748B,
                "系统默认应用设置", "查看和修改全部默认角色关联", null, 0, true,
                actionRunner("默认应用设置", new Runnable() { public void run() { openDefaultAppsSettings(); } })));
        HgComponents.addDivider(sysCard, this, 56);
        sysCard.addView(HgComponents.groupedRow(this, SfIcons.TERMINAL, UiStyle.accentAmber(this),
                "ADB / USB 调试", "用于激活 Shizuku 与设备调试", null, 0, true,
                actionRunner("ADB 调试", new Runnable() { public void run() { openAdb(); } })));
        body.addView(sysSec, sectionLp());

        // 3) Appearance & Liquid Glass Controls
        LinearLayout visSec = HgComponents.insetSection(this, "外观与液态玻璃", "浅色/深色自适应，支持通透玻璃与壁纸动态适配");
        LinearLayout visCard = HgComponents.sectionCard(visSec);
        visCard.setPadding(dp(14), dp(14), dp(14), dp(14));

        visCard.addView(settingLabel("色彩外观"));
        int mode = UiStyle.themeMode(this);
        visCard.addView(new HgComponents.LiquidSegmentedControl(this, new String[]{"自动", "浅色", "深色"}, mode,
                new HgComponents.LiquidSegmentedControl.OnSelectListener() {
                    public void onSelect(int idx) {
                        prefs.edit().putInt(UiStyle.PREF_THEME_MODE, idx).commit();
                        UiStyle.systemBars(MainActivity.this);
                        rebuildUi();
                    }
                }));

        visCard.addView(settingLabel("玻璃材质"));
        int clear = prefs.getInt(UiStyle.PREF_GLASS_CLEAR, 0);
        visCard.addView(new HgComponents.LiquidSegmentedControl(this, new String[]{"标准磨砂", "极透清澈"}, clear,
                new HgComponents.LiquidSegmentedControl.OnSelectListener() {
                    public void onSelect(int idx) {
                        prefs.edit().putInt(UiStyle.PREF_GLASS_CLEAR, idx).commit();
                        rebuildUi();
                    }
                }));

        visCard.addView(settingLabel("环境背景"));
        int curBg = prefs.getInt(UiStyle.PREF_BG_STYLE, 0);
        visCard.addView(new HgComponents.LiquidSegmentedControl(this, new String[]{"极简", "青岚", "晴海", "壁纸"}, curBg,
                new HgComponents.LiquidSegmentedControl.OnSelectListener() {
                    public void onSelect(int idx) {
                        setBgStyle(idx);
                        rebuildUi();
                    }
                }));

        visCard.addView(settingLabel("玻璃浓度"));
        int ga = UiStyle.glassLevel(this);
        visCard.addView(new HgComponents.LiquidSegmentedControl(this, new String[]{"极透", "轻", "标准", "实", "高"}, ga,
                new HgComponents.LiquidSegmentedControl.OnSelectListener() {
                    public void onSelect(int idx) { setGlassAlpha(idx); }
                }));
        body.addView(visSec, sectionLp());

        // 4) Desktop Wallpaper Presets
        LinearLayout wallSec = HgComponents.insetSection(this, "桌面壁纸", "点按即设为系统桌面壁纸");
        LinearLayout wallCard = HgComponents.sectionCard(wallSec);
        wallCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout wallRow = new LinearLayout(this);
        String[] wallNames = {"暮色", "海岸", "暖阳", "森林"};
        int[][] wallColors = {
                {0xFF8E2DE2, 0xFF4A00E0},
                {0xFF00C9FF, 0xFF38BDF8},
                {0xFFF7971E, 0xFFFFB703},
                {0xFF11998E, 0xFF38EF7D}
        };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            GradientDrawable sw = new GradientDrawable(GradientDrawable.Orientation.TL_BR, wallColors[i]);
            sw.setCornerRadius(dp(14));
            sw.setStroke(dp(1), 0x44FFFFFF);
            TextView pill = new TextView(this);
            pill.setText(wallNames[i]);
            pill.setTextSize(12.5f);
            pill.setTextColor(Color.WHITE);
            pill.setGravity(Gravity.CENTER);
            pill.setBackground(sw);
            pill.setShadowLayer(dp(2), 0, dp(1), 0x66000000);
            Fonts.applyUiBold(pill);
            pill.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    UiStyle.hapticClick(v);
                    setWall(idx);
                }
            });
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, dp(46), 1f);
            if (i > 0) wlp.leftMargin = dp(8);
            wallRow.addView(pill, wlp);
        }
        wallCard.addView(wallRow);
        body.addView(wallSec, sectionLp());

        // 5) Backup & Update
        LinearLayout dataSec = HgComponents.insetSection(this, "数据与更新", "备份格式完全兼容历史版本偏好设置");
        LinearLayout dataCard = HgComponents.sectionCard(dataSec);
        dataCard.addView(HgComponents.groupedRow(this, SfIcons.UPLOAD, UiStyle.accentBlue(this),
                "备份设置", "写入下载目录与 App 专属目录", null, 0, true,
                actionRunner("备份设置", new Runnable() { public void run() { backupSettings(); } })));
        HgComponents.addDivider(dataCard, this, 56);
        dataCard.addView(HgComponents.groupedRow(this, SfIcons.DOWNLOAD, UiStyle.INDIGO,
                "从备份恢复设置", "选择本机历史备份并即时刷新界面", null, 0, true,
                actionRunner("恢复设置", new Runnable() { public void run() { restoreSettings(); } })));
        HgComponents.addDivider(dataCard, this, 56);
        dataCard.addView(HgComponents.groupedRow(this, SfIcons.REFRESH, UiStyle.accentGreen(this),
                "检查应用更新", "GitHub 更新通道 · 同签名覆盖升级", null, 0, true,
                actionRunner("检查更新", new Runnable() {
                    public void run() {
                        Updater.checkAndPrompt(MainActivity.this, new Updater.Cb() {
                            public void log(final String m) {
                                runOnUiThread(new Runnable() { public void run() { addLog(m); } });
                            }
                        });
                    }
                })));
        body.addView(dataSec, sectionLp());
    }

    TextView settingLabel(String title) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(12f);
        tv.setTextColor(UiStyle.textSecondary(this));
        tv.setPadding(dp(4), dp(10), 0, dp(6));
        Fonts.applyUiBold(tv);
        if (title.equals("色彩外观")) tv.setPadding(dp(4), 0, 0, dp(6));
        return tv;
    }

    LinearLayout.LayoutParams sectionLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(16);
        return lp;
    }

    Runnable actionRunner(final String label, final Runnable action) {
        return new Runnable() {
            public void run() { runUiAction(label, action); }
        };
    }

    void runUiAction(String label, Runnable action) {
        OperationLog.Span span = OperationLog.begin("UI", "ACTION", "activity=MainActivity label=" + label);
        try {
            action.run();
            OperationLog.result(span, "DISPATCHED", "handler returned");
        } catch (Throwable error) {
            OperationLog.fail(span, error);
            if (error instanceof RuntimeException) throw (RuntimeException) error;
            if (error instanceof Error) throw (Error) error;
            throw new RuntimeException(error);
        }
    }

    TextView uiText(String value, float size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) Fonts.applyUiBold(v); else Fonts.applyUi(v);
        return v;
    }

    // =========================================================================
    // Tab Switching & Backdrop
    // =========================================================================
    void selectTab(int idx) {
        if (idx < 0 || idx > 4) idx = 0;
        int previous = curTab;
        curTab = idx;
        OperationLog.event("UI", "SELECT_TAB", "OK",
                "from=" + previous + " to=" + idx + " reselected=" + (previous == idx));
        if (idx >= 2 && settingsBody != null && settingsBody.getChildCount() == 0) buildSettings();

        for (int i = 0; i < 5; i++) {
            if (tabPages[i] != null) tabPages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
        }
        if (bottomTabBar != null) {
            bottomTabBar.selectTab(idx, false);
            bottomTabBar.setMinimized(false);
        }
        if (sidebar != null) sidebar.selectTab(idx, false);
        if (floatingHeader != null) {
            int sy = tabScrolls[idx] != null ? tabScrolls[idx].getScrollY() : 0;
            String[] subs = {
                    "从一个工作台完成核心连接与设备任务", "",
                    "权限、桌面环境、防火墙与网络守护",
                    "悬浮球手势、尺寸与两级轮盘菜单",
                    "自适应外观、液态玻璃、备份与诊断"
            };
            floatingHeader.setTitle(TAB_LABELS[idx], subs[idx]);
            floatingHeader.updateScroll(idx == 1 ? 0 : sy);
        }
        if (idx == 1) buildApps();
        animateIn(tabPages[idx]);
        if (bottomTabBar != null) bottomTabBar.markBackdropDirty();
        if (sidebar != null) sidebar.markBackdropDirty();
    }

    void animateIn(final View v) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dp(12));
        v.animate().alpha(1f).translationY(0f).setDuration(280)
                .setInterpolator(new DecelerateInterpolator(1.5f)).start();
    }

    void setBgStyle(int s) {
        prefs.edit().putInt(UiStyle.PREF_BG_STYLE, s).commit();
        if (s != 3) UiStyle.clearWallpaperLuminance();
        else primeWallpaperLuminance();
        UiStyle.systemBars(this);
        applyBg();
    }

    void setGlassAlpha(int l) {
        prefs.edit().putInt(UiStyle.PREF_GLASS_ALPHA, l).commit();
        if (bottomTabBar != null) bottomTabBar.invalidate();
        if (sidebar != null) sidebar.invalidate();
        if (floatingHeader != null) floatingHeader.invalidate();
        toast("玻璃浓度已更新");
    }

    void rebuildUi() {
        String u = urlInput != null ? urlInput.getText().toString() : "";
        String q = appSearch == null ? appQuery : appSearch.getText().toString();
        int t = curTab;
        buildUi();
        applyInsets();
        applyBg();
        if (urlInput != null && u.length() > 0) urlInput.setText(u);
        if (appSearch != null && q != null && q.length() > 0) appSearch.setText(q);
        else if (q == null || q.length() == 0) appQuery = "";
        appsDirty = true;
        selectTab(t);
        if (t == 1) buildApps();
    }

    void applyBg() {
        int s = prefs.getInt(UiStyle.PREF_BG_STYLE, 0);
        bgWall.setVisibility(View.GONE);
        dim.setVisibility(View.GONE);
        backdropHost.setBackground(UiStyle.appBackground(this));
        if (s == 3) wallpaperBackdrop();
    }

    void wallpaperBackdrop() {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(this);
            Drawable wd = wm.getDrawable();
            if (wd == null) { toast("无系统壁纸"); return; }
            int w = 720, h = 1280;
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            wd.setBounds(0, 0, w, h);
            wd.draw(c);
            UiStyle.updateWallpaperLuminance(bmp);
            bgWall.setImageBitmap(bmp);
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    android.graphics.RenderEffect ef = android.graphics.RenderEffect.createChainEffect(
                            android.graphics.RenderEffect.createBlurEffect(36f, 36f, Shader.TileMode.CLAMP),
                            android.graphics.RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(sat(1.30f))));
                    bgWall.setRenderEffect(ef);
                } catch (Throwable ignored) {}
            }
            bgWall.setVisibility(View.VISIBLE);
            dim.setBackgroundColor(UiStyle.isDark(this) ? 0x4A05080D : 0x36FFFFFF);
            dim.setVisibility(View.VISIBLE);
        } catch (Throwable e) {
            toast("壁纸背景不可用");
        }
    }

    void setWall(int preset) {
        int[] cs;
        if (preset == 0) cs = new int[]{0xFF8E2DE2, 0xFF4A00E0};
        else if (preset == 1) cs = new int[]{0xFF00C9FF, 0xFF92FE9D};
        else if (preset == 2) cs = new int[]{0xFFF7971E, 0xFFFFD200};
        else cs = new int[]{0xFF11998E, 0xFF38EF7D};
        Bitmap bmp = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, 0, 0, 1920, cs[0], cs[1], Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 1080, 1920, p);
        try {
            WallpaperManager.getInstance(this).setBitmap(bmp);
            toast("壁纸已设置 ✓");
            if (prefs.getInt(UiStyle.PREF_BG_STYLE, 0) == 3) {
                UiStyle.updateWallpaperLuminance(bmp);
                UiStyle.systemBars(this);
                rebuildUi();
            }
        } catch (Exception e) { toast("设置失败"); }
    }

    // =========================================================================
    // LiquidSheet Modals: About, Device Check, App Info, Custom App Picker, Backup Picker
    // =========================================================================
    void openAbout() {
        try { FloatBallService.collapseMenu(); } catch (Exception ignored) {}
        HgComponents.LiquidSheet sheet = new HgComponents.LiquidSheet(
                this, depthContainer, "关于万能转发器", "版本信息与功能范围", false);
        LinearLayout body = sheet.body();

        LinearLayout heroSec = HgComponents.insetSection(this, null, null);
        LinearLayout heroCard = HgComponents.sectionCard(heroSec);
        heroCard.setPadding(dp(18), dp(18), dp(18), dp(18));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        try { icon.setImageDrawable(getPackageManager().getApplicationIcon(getPackageName())); } catch (Exception ignored) {}
        top.addView(icon, new LinearLayout.LayoutParams(dp(58), dp(58)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(14), 0, 0, 0);
        words.addView(uiText("万能转发器", 18, UiStyle.textPrimary(this), true));
        words.addView(uiText("连接 · 应用 · 权限 · 网络 · 悬浮控制", 12, UiStyle.textTertiary(this), false));
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        heroCard.addView(top);
        body.addView(heroSec);

        String vn = "?", vc = "?";
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            vn = pi.versionName; vc = "" + pi.versionCode;
        } catch (Exception ignored) {}

        LinearLayout infoSec = HgComponents.insetSection(this, "构建信息", null);
        LinearLayout infoCard = HgComponents.sectionCard(infoSec);
        addMetaRow(infoCard, "版本", "v" + vn + " (" + vc + ")", true);
        addMetaRow(infoCard, "开发者", "chenjin1494", true);
        addMetaRow(infoCard, "包名", "com.helper.urlfeeder", true);
        addMetaRow(infoCard, "兼容范围", "Android 7.0 – 14 (API 24–34)", false);
        body.addView(infoSec, sectionLp());

        LinearLayout scopeSec = HgComponents.insetSection(this, "核心能力", "遵循 Apple HIG 与 Liquid Glass 交互重构");
        LinearLayout scopeCard = HgComponents.sectionCard(scopeSec);
        scopeCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView details = uiText(
                "· 链接分发与智能浏览器轮换\n" +
                "· 本机应用搜索、启动与详情管理\n" +
                "· Shizuku 桌面切换与无障碍静默截图\n" +
                "· 网络恢复、常驻守护与防火墙规则管理\n" +
                "· 液态玻璃悬浮球手势与两级极坐标轮盘\n" +
                "· 设置备份、恢复与同签名安全升级",
                13, UiStyle.textSecondary(this), false);
        details.setLineSpacing(dp(5), 1f);
        scopeCard.addView(details);
        body.addView(scopeSec, sectionLp());

        sheet.show();
    }

    void addMetaRow(LinearLayout card, String k, String v, boolean mono) {
        HgComponents.addDivider(card, this, 16);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(11), dp(16), dp(11));
        TextView kt = uiText(k, 13.5f, UiStyle.textSecondary(this), false);
        TextView vt = new TextView(this);
        vt.setText(v == null ? "—" : v);
        vt.setTextSize(13f);
        vt.setTextColor(UiStyle.textPrimary(this));
        vt.setGravity(Gravity.END);
        if (mono) Fonts.applyMono(vt); else Fonts.applyUi(vt);
        row.addView(kt, new LinearLayout.LayoutParams(-2, -2));
        row.addView(vt, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(row);
    }

    void openCheck() {
        try { FloatBallService.collapseMenu(); } catch (Exception ignored) {}
        final HgComponents.LiquidSheet sheet = new HgComponents.LiquidSheet(
                this, depthContainer, "设备自检", "读取关键组件状态并提供定向修复", true);
        final LinearLayout body = sheet.body();
        renderCheckSheet(body);
        sheet.show();
    }

    void renderCheckSheet(final LinearLayout body) {
        body.removeAllViews();

        View refreshBtn = HgComponents.glassPillButton(this, "重新检测", SfIcons.REFRESH,
                UiStyle.withAlpha(UiStyle.accentBlue(this), 232), Color.WHITE, null,
                new View.OnClickListener() {
                    public void onClick(View v) { renderCheckSheet(body); }
                });
        body.addView(refreshBtn, new LinearLayout.LayoutParams(-1, dp(46)));

        LinearLayout stateSec = HgComponents.insetSection(this, "检查结果", "仅读取状态，不会自动修改设备");
        LinearLayout stateCard = HgComponents.sectionCard(stateSec);
        String fw = pmState(FW_PKG);
        boolean fwOk = fw.indexOf("停用") < 0 && fw.indexOf("未装") < 0;
        stateCard.addView(HgComponents.groupedRow(this, SfIcons.SHIELD, fwOk ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this),
                "管控防火墙", null, fw, fwOk ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this), false, null));
        HgComponents.addDivider(stateCard, this, 56);

        List<String[]> browsers = webBrowsers();
        stateCard.addView(HgComponents.groupedRow(this, SfIcons.GLOBE, browsers.size() > 0 ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this),
                "可用浏览器", null, browsers.size() + " 个", browsers.size() > 0 ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this), false, null));
        HgComponents.addDivider(stateCard, this, 56);

        String home = "未知";
        try {
            Intent h = new Intent(Intent.ACTION_MAIN);
            h.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager().resolveActivity(h, PackageManager.MATCH_DEFAULT_ONLY);
            home = (ri != null && ri.activityInfo != null) ? ri.activityInfo.packageName : "无";
        } catch (Exception ignored) {}
        boolean homeOk = home.indexOf("lawnchair") >= 0 || home.indexOf("urlfeeder") >= 0;
        stateCard.addView(HgComponents.groupedRow(this, SfIcons.HOME, homeOk ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this),
                "默认桌面", null, home, homeOk ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this), false, null));
        HgComponents.addDivider(stateCard, this, 56);

        boolean gr = gRunning();
        stateCard.addView(HgComponents.groupedRow(this, SfIcons.RADAR, gr ? UiStyle.accentGreen(this) : 0xFF64748B,
                "网络守护", null, gr ? "运行中" : "未运行", gr ? UiStyle.accentGreen(this) : UiStyle.textTertiary(this), false, null));
        HgComponents.addDivider(stateCard, this, 56);

        boolean sh = ShizukuUtil.running(), auth = sh && ShizukuUtil.permission() == 0;
        stateCard.addView(HgComponents.groupedRow(this, SfIcons.KEY, auth ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this),
                "Shizuku", null, auth ? "已授权" : (sh ? "运行但未授权" : "未运行"),
                auth ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this), false, null));
        body.addView(stateSec, sectionLp());

        LinearLayout repSec = HgComponents.insetSection(this, "定向修复动作", null);
        LinearLayout repCard = HgComponents.sectionCard(repSec);
        repCard.addView(HgComponents.groupedRow(this, SfIcons.TOOLS, UiStyle.accentBlue(this),
                "启用防火墙应用", "仅在组件被停用时使用", null, 0, true,
                new Runnable() { public void run() { szFix("enable", FW_PKG, body); } }));
        HgComponents.addDivider(repCard, this, 56);
        repCard.addView(HgComponents.groupedRow(this, SfIcons.WIFI_UNLOCK, UiStyle.accentGreen(this),
                "恢复联网", "清理限制规则并重新连接", null, 0, true,
                new Runnable() { public void run() { doOpenNet(); } }));
        HgComponents.addDivider(repCard, this, 56);
        repCard.addView(HgComponents.groupedRow(this, SfIcons.SHIELD, UiStyle.accentAmber(this),
                "启动网络守护", "已运行时不会重复启动", null, 0, true,
                new Runnable() { public void run() { if (!gRunning()) launchGuardSilent(); else toast("网络守护已在运行"); } }));
        body.addView(repSec, sectionLp());
    }

    void showInfo(final AppEntry e) {
        try {
            final HgComponents.LiquidSheet sheet = new HgComponents.LiquidSheet(
                    this, depthContainer, e.label, e.pkg, false);
            LinearLayout body = sheet.body();

            LinearLayout headerCard = HgComponents.insetSection(this, null, null);
            LinearLayout card = HgComponents.sectionCard(headerCard);
            card.setPadding(dp(16), dp(18), dp(16), dp(18));
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView ic = new ImageView(this);
            if (e.icon != null) ic.setImageDrawable(e.icon);
            card.addView(ic, new LinearLayout.LayoutParams(dp(64), dp(64)));
            TextView title = uiText(e.label, 18, UiStyle.textPrimary(this), true);
            title.setGravity(Gravity.CENTER);
            title.setPadding(0, dp(10), 0, 0);
            card.addView(title);
            body.addView(headerCard);

            String ver = "未知", uid = "未知";
            try {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(e.pkg, 0);
                ver = (pi.versionName == null ? "?" : pi.versionName) + " · code " + pi.versionCode;
                uid = "uid " + pi.applicationInfo.uid;
            } catch (Exception ignored) {}

            LinearLayout metaSec = HgComponents.insetSection(this, "应用信息", null);
            LinearLayout metaCard = HgComponents.sectionCard(metaSec);
            addMetaRow(metaCard, "包名", e.pkg, true);
            addMetaRow(metaCard, "版本", ver, true);
            addMetaRow(metaCard, "UID", uid, true);
            addMetaRow(metaCard, "入口", e.act, true);
            body.addView(metaSec, sectionLp());

            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            View openBtn = HgComponents.glassPillButton(this, "打开应用", SfIcons.COMPASS,
                    UiStyle.withAlpha(UiStyle.accentBlue(this), 232), Color.WHITE, null,
                    new View.OnClickListener() { public void onClick(View v) { sheet.dismiss(); launch(e); } });
            View delBtn = HgComponents.glassPillButton(this, "卸载", SfIcons.TRASH,
                    UiStyle.withAlpha(UiStyle.accentDanger(this), 228), Color.WHITE, null,
                    new View.OnClickListener() { public void onClick(View v) { sheet.dismiss(); uninstallApp(e); } });
            btnRow.addView(openBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(48), 1f);
            dlp.leftMargin = dp(10);
            btnRow.addView(delBtn, dlp);
            body.addView(btnRow, sectionLp());

            sheet.show();
        } catch (Throwable x) {
            OperationLog.event("UI", "SHOW_APP_INFO", "FAIL", "package=" + e.pkg + "\n" + OperationLog.stack(x));
            toast("无法显示详情");
        }
    }

    void pickCustomApp() {
        try {
            try { FloatBallService.collapseMenu(); } catch (Exception ignored) {}
            final HgComponents.LiquidSheet sheet = new HgComponents.LiquidSheet(
                    this, depthContainer, "添加悬浮球应用", "选择要加入「应用」二级轮盘的应用", true);
            LinearLayout body = sheet.body();
            LinearLayout sec = HgComponents.insetSection(this, "已安装应用", null);
            LinearLayout card = HgComponents.sectionCard(sec);

            Intent mi = new Intent(Intent.ACTION_MAIN);
            mi.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> ri = getPackageManager().queryIntentActivities(mi, 0);
            List<String[]> apps = new ArrayList<String[]>();
            for (ResolveInfo rr : ri) {
                try { apps.add(new String[]{rr.loadLabel(getPackageManager()).toString(), rr.activityInfo.packageName}); }
                catch (Exception ignored) {}
            }
            Collections.sort(apps, new Comparator<String[]>() {
                public int compare(String[] a, String[] b) { return a[0].compareToIgnoreCase(b[0]); }
            });
            for (int i = 0; i < apps.size(); i++) {
                final String[] a = apps.get(i);
                if (i > 0) HgComponents.addDivider(card, this, 16);
                card.addView(HgComponents.groupedRow(this, 0, 0, a[0], a[1], null, 0, true, new Runnable() {
                    public void run() {
                        sheet.dismiss();
                        askCustomName(a[0], a[1]);
                    }
                }));
            }
            body.addView(sec);
            sheet.show();
        } catch (Exception e) { toast("无法打开应用列表"); }
    }

    void askCustomName(final String defLabel, final String pkg) {
        final EditText et = new EditText(this);
        et.setHint("自定义名称（留空用应用原名）");
        et.setText(defLabel);
        et.setSingleLine(true);
        et.setTextSize(14.5f);
        et.setTextColor(UiStyle.textPrimary(this));
        et.setHintTextColor(UiStyle.textTertiary(this));
        et.setBackground(UiStyle.field(this));
        et.setPadding(dp(14), dp(10), dp(14), dp(10));
        Fonts.applyUi(et);

        final HgComponents.LiquidAlert alert = new HgComponents.LiquidAlert(
                this, "加入悬浮应用", "名称将显示在悬浮球「应用」菜单中");
        alert.setCustomView(et);
        alert.addAction("添加", HgComponents.LiquidAlert.STYLE_PRIMARY, new Runnable() {
            public void run() {
                String nm = et.getText() == null ? "" : et.getText().toString().trim();
                if (nm.length() == 0) nm = defLabel;
                addCustomApp(nm, pkg);
            }
        });
        alert.addAction("取消", HgComponents.LiquidAlert.STYLE_DEFAULT, null);
        alert.show();
    }

    void manageFloatApp(final int idx) {
        final List<String[]> list = customList();
        if (idx < 0 || idx >= list.size()) { toast("应用已不存在"); return; }
        final String[] it = list.get(idx);
        new HgComponents.LiquidAlert(this, it[0], it[1])
                .addAction("重命名", HgComponents.LiquidAlert.STYLE_PRIMARY, new Runnable() {
                    public void run() { renameFloatApp(idx, it[0]); }
                })
                .addAction("从轮盘移除", HgComponents.LiquidAlert.STYLE_DESTRUCTIVE, new Runnable() {
                    public void run() { removeFloatApp(idx, it[0]); }
                })
                .addAction("取消", HgComponents.LiquidAlert.STYLE_DEFAULT, null)
                .show();
    }

    void renameFloatApp(final int idx, final String oldName) {
        final EditText et = new EditText(this);
        et.setText(oldName);
        et.setSingleLine(true);
        et.setTextSize(14.5f);
        et.setTextColor(UiStyle.textPrimary(this));
        et.setBackground(UiStyle.field(this));
        et.setPadding(dp(14), dp(10), dp(14), dp(10));
        Fonts.applyUi(et);

        new HgComponents.LiquidAlert(this, "重命名应用", null)
                .setCustomView(et)
                .addAction("保存", HgComponents.LiquidAlert.STYLE_PRIMARY, new Runnable() {
                    public void run() {
                        String nm = et.getText() == null ? "" : et.getText().toString().trim();
                        if (nm.length() == 0) nm = oldName;
                        List<String[]> lst = customList();
                        if (idx >= 0 && idx < lst.size()) { lst.get(idx)[0] = nm; saveCustom(lst); }
                        refreshFloatOrder();
                        reloadFloatBall();
                        toast("已改名 → " + nm);
                    }
                })
                .addAction("取消", HgComponents.LiquidAlert.STYLE_DEFAULT, null)
                .show();
    }

    void removeFloatApp(final int idx, String name) {
        if (idx < 0) return;
        new HgComponents.LiquidAlert(this, "移除悬浮应用", "确定从悬浮球移除「" + name + "」?")
                .addAction("移除", HgComponents.LiquidAlert.STYLE_DESTRUCTIVE, new Runnable() {
                    public void run() { delCustom("c" + idx); }
                })
                .addAction("取消", HgComponents.LiquidAlert.STYLE_DEFAULT, null)
                .show();
    }

    void restoreSettings() {
        final List<String[]> found = findBackups();
        if (found.isEmpty()) {
            toast("没有找到备份文件\n请先点击「备份设置」");
            return;
        }
        final HgComponents.LiquidSheet sheet = new HgComponents.LiquidSheet(
                this, depthContainer, "恢复设置备份", "共找到 " + found.size() + " 个本机备份", false);
        LinearLayout body = sheet.body();
        LinearLayout sec = HgComponents.insetSection(this, "选择备份文件", null);
        LinearLayout card = HgComponents.sectionCard(sec);
        for (int i = 0; i < found.size(); i++) {
            final String[] item = found.get(i);
            if (i > 0) HgComponents.addDivider(card, this, 56);
            card.addView(HgComponents.groupedRow(this, SfIcons.DOC, UiStyle.accentBlue(this),
                    item[0], item[2], null, 0, true, new Runnable() {
                        public void run() {
                            sheet.dismiss();
                            applyRestoreUri(android.net.Uri.parse(item[1]));
                        }
                    }));
        }
        body.addView(sec);
        sheet.show();
    }

    // =========================================================================
    // Business Logic, Services, Shizuku & Apps List (Preserved Intact)
    // =========================================================================
    void autoEnsureGuard() {
        try {
            if (gRunning()) return;
            if (prefs.getBoolean("guard_off", false)) return;
            Intent s = new Intent(this, GuardService.class);
            s.setAction("start");
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
            prefs.edit().putBoolean("guard_on", true).commit();
            addLog("网络守护已自动启动");
        } catch (Exception ignored) {}
    }

    boolean gRunning() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            List<android.app.ActivityManager.RunningServiceInfo> l = am.getRunningServices(300);
            if (l != null) for (android.app.ActivityManager.RunningServiceInfo si : l) {
                if (si.service != null && "com.helper.urlfeeder.GuardService".equals(si.service.getClassName())) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    String pmState(String pkg) {
        try {
            int st = getPackageManager().getApplicationEnabledSetting(pkg);
            if (st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED || st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER) return "停用";
            return "启用";
        } catch (Exception e) { return "未装"; }
    }

    void szFix(final String action, final String pkg, final LinearLayout checkBody) {
        if (!ShizukuUtil.running()) { toast("Shizuku 未运行"); return; }
        if (ShizukuUtil.permission() != 0) { toast("请先授权 Shizuku"); return; }
        toast("执行中…");
        new Thread(new Runnable() {
            public void run() {
                final String res = ShizukuUtil.pm(action, pkg);
                runOnUiThread(new Runnable() {
                    public void run() {
                        toast("结果: " + res);
                        if (checkBody != null) renderCheckSheet(checkBody);
                    }
                });
            }
        }).start();
    }

    void launchGuardSilent() {
        try {
            Intent s = new Intent(this, GuardService.class);
            s.setAction("start");
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
            prefs.edit().putBoolean("guard_on", true).putBoolean("guard_off", false).commit();
            toast("守护已启动");
            addLog("网络守护已启动");
        } catch (Exception e) { toast("启动失败:" + e.getMessage()); }
    }

    boolean isDefaultBrowser() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                android.app.role.RoleManager rm = (android.app.role.RoleManager) getSystemService("role");
                if (rm != null && rm.isRoleHeld(ROLE_BROWSER)) return true;
            } catch (Throwable ignored) {}
        }
        try {
            Intent v = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"));
            ResolveInfo ri = getPackageManager().resolveActivity(v, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    void fixDefaultBrowser() {
        if (isDefaultBrowser()) { toast("万能转发器已是默认浏览器 ✓"); return; }
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                android.app.role.RoleManager rm = (android.app.role.RoleManager) getSystemService("role");
                if (rm != null) { startActivityForResult(rm.createRequestRoleIntent(ROLE_BROWSER), 88); return; }
            } catch (Throwable ignored) {}
        }
        try { startActivity(new Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS")); }
        catch (Exception e) { openDefaultAppsSettings(); }
    }

    boolean isDefaultHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                android.app.role.RoleManager rm = (android.app.role.RoleManager) getSystemService("role");
                if (rm != null && rm.isRoleHeld(ROLE_HOME)) return true;
            } catch (Throwable ignored) {}
        }
        try {
            Intent h = new Intent(Intent.ACTION_MAIN);
            h.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager().resolveActivity(h, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    void fixDefaultHome() {
        if (isDefaultHome()) { toast("万能转发器已是默认桌面 ✓ 按 HOME 键生效"); return; }
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                android.app.role.RoleManager rm = (android.app.role.RoleManager) getSystemService("role");
                if (rm != null) { startActivityForResult(rm.createRequestRoleIntent(ROLE_HOME), 89); return; }
            } catch (Throwable ignored) {}
        }
        try { startActivity(new Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS")); }
        catch (Exception e) { openDefaultAppsSettings(); }
    }

    void openDefaultAppsSettings() {
        try { startActivity(new Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS")); }
        catch (Exception e) {
            try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
            catch (Exception e2) { toast("无法打开设置"); }
        }
    }

    @Override public void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 88) toast(res == RESULT_OK ? "已设为默认浏览器 ✓" : "未设为默认（下次可再试）");
        if (req == 89) toast(res == RESULT_OK ? "已设为默认桌面 ✓" : "未设为桌面（下次可再试）");
        if (req == REQ_VPN) { if (res == RESULT_OK) startBlockVpn(); else { toast("未授予 VPN 权限，拦截未开启"); buildSettings(); } }
        if (req == REQ_RESTORE) { if (res == RESULT_OK && data != null) applyRestore(data); else toast("未选择备份文件"); }
        if (req == REQ_SHOT) {
            if (res == RESULT_OK && data != null) {
                try {
                    Intent s = new Intent(this, ShotService.class);
                    s.putExtra("code", res);
                    s.putExtra("data", data);
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
                    toast("正在截图…");
                    addLog("截图已触发");
                } catch (Exception e) { toast("截图服务启动失败: " + e.getClass().getSimpleName()); }
            } else toast("已取消截图");
        }
    }

    void backupSettings() {
        try {
            java.util.Map<String, ?> all = prefs.getAll();
            StringBuilder sb = new StringBuilder();
            sb.append("# 万能转发器 设置备份 v1\n");
            sb.append("# 版本 ").append(Updater.myVersionName(this)).append("  时间 ").append(new java.util.Date().toString()).append("\n");
            for (java.util.Map.Entry<String, ?> en : all.entrySet()) {
                String k = en.getKey();
                Object v = en.getValue();
                if (v == null) continue;
                if (v instanceof String) sb.append(k).append("\tS\t").append(((String) v).replace("\n", "\\n")).append("\n");
                else if (v instanceof Integer) sb.append(k).append("\tI\t").append(v).append("\n");
                else if (v instanceof Boolean) sb.append(k).append("\tB\t").append(v).append("\n");
                else if (v instanceof Long) sb.append(k).append("\tL\t").append(v).append("\n");
                else if (v instanceof Float) sb.append(k).append("\tF\t").append(v).append("\n");
                else if (v instanceof java.util.Set) {
                    StringBuilder j = new StringBuilder();
                    for (Object o : (java.util.Set<?>) v) {
                        if (j.length() > 0) j.append('\u0001');
                        j.append(String.valueOf(o).replace("\n", "\\n"));
                    }
                    sb.append(k).append("\tSS\t").append(j).append("\n");
                }
            }
            String name = "万能转发器设置备份_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(new java.util.Date()) + ".txt";
            String where = saveToDownloads(name, sb.toString());
            String local = saveToAppDir(name, sb.toString());
            toast("已备份 " + all.size() + " 项设置 ✓\n" + where);
            addLog("设置已备份(" + all.size() + "项): " + where + " | " + local);
        } catch (Exception e) { toast("备份失败: " + e); }
    }

    java.io.File appBackupDir() {
        java.io.File d = new java.io.File(getExternalFilesDir(null), "backup");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    String saveToAppDir(String name, String content) throws Exception {
        java.io.File f = new java.io.File(appBackupDir(), name);
        java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
        fo.write(content.getBytes("UTF-8"));
        fo.flush();
        fo.close();
        return f.getAbsolutePath();
    }

    String saveToDownloads(String name, String content) throws Exception {
        byte[] bytes = content.getBytes("UTF-8");
        if (Build.VERSION.SDK_INT >= 29) {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            cv.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/万能转发器备份");
            android.net.Uri u = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (u == null) throw new Exception("无法在下载目录创建文件");
            java.io.OutputStream os = getContentResolver().openOutputStream(u);
            if (os == null) throw new Exception("无法写入");
            os.write(bytes);
            os.flush();
            os.close();
            return "下载/万能转发器备份/" + name;
        }
        java.io.File d = new java.io.File(getExternalFilesDir(null), "backup");
        d.mkdirs();
        java.io.File f = new java.io.File(d, name);
        java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
        fo.write(bytes);
        fo.flush();
        fo.close();
        return f.getAbsolutePath();
    }

    List<String[]> findBackups() {
        List<String[]> out = new ArrayList<String[]>();
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("MM-dd HH:mm");
        try {
            java.io.File[] fs = appBackupDir().listFiles();
            if (fs != null) {
                java.util.Arrays.sort(fs, new Comparator<java.io.File>() {
                    public int compare(java.io.File a, java.io.File b) { return Long.compare(b.lastModified(), a.lastModified()); }
                });
                for (java.io.File f : fs) {
                    if (!f.isFile() || !f.getName().endsWith(".txt")) continue;
                    out.add(new String[]{f.getName(), android.net.Uri.fromFile(f).toString(),
                            "应用内 · " + fmt.format(new java.util.Date(f.lastModified()))});
                }
            }
        } catch (Exception ignored) {}
        if (Build.VERSION.SDK_INT >= 29) {
            android.database.Cursor c = null;
            try {
                android.net.Uri col = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                c = getContentResolver().query(col,
                        new String[]{android.provider.MediaStore.MediaColumns._ID,
                                android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                                android.provider.MediaStore.MediaColumns.DATE_MODIFIED},
                        android.provider.MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                        new String[]{"Download/万能转发器备份%"},
                        android.provider.MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
                while (c != null && c.moveToNext()) {
                    long id = c.getLong(0);
                    String nm = c.getString(1);
                    long ts = c.getLong(2) * 1000L;
                    if (nm == null || !nm.endsWith(".txt")) continue;
                    android.net.Uri u = android.content.ContentUris.withAppendedId(col, id);
                    out.add(new String[]{nm, u.toString(), "下载目录 · " + fmt.format(new java.util.Date(ts))});
                }
            } catch (Exception ignored) {
            } finally {
                try { if (c != null) c.close(); } catch (Exception ignored) {}
            }
        }
        return out;
    }

    void applyRestore(Intent data) { if (data != null) applyRestoreUri(data.getData()); }

    void applyRestoreUri(final android.net.Uri u) {
        if (u == null) { toast("未选择文件"); return; }
        final String scheme = u.getScheme();
        toast("正在恢复…");
        new Thread(new Runnable() {
            public void run() {
                int n = 0;
                String err = null;
                try {
                    java.io.InputStream in = getContentResolver().openInputStream(u);
                    if (in == null && "file".equals(scheme)) in = new java.io.FileInputStream(u.getPath());
                    if (in == null) throw new Exception("无法读取该文件");
                    java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"));
                    SharedPreferences.Editor ed = prefs.edit();
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.length() == 0 || line.charAt(0) == '#') continue;
                        String[] f = line.split("\t", -1);
                        if (f.length < 3) continue;
                        String k = f[0];
                        try {
                            if ("S".equals(f[1])) ed.putString(k, f[2].replace("\\n", "\n"));
                            else if ("I".equals(f[1])) ed.putInt(k, Integer.parseInt(f[2].trim()));
                            else if ("B".equals(f[1])) ed.putBoolean(k, Boolean.parseBoolean(f[2].trim()));
                            else if ("L".equals(f[1])) ed.putLong(k, Long.parseLong(f[2].trim()));
                            else if ("F".equals(f[1])) ed.putFloat(k, Float.parseFloat(f[2].trim()));
                            else if ("SS".equals(f[1])) {
                                java.util.Set<String> s = new java.util.HashSet<String>();
                                if (f[2].length() > 0) for (String x : f[2].split("\u0001", -1)) s.add(x.replace("\\n", "\n"));
                                ed.putStringSet(k, s);
                            } else continue;
                            n++;
                        } catch (Exception ignored) {}
                    }
                    br.close();
                    in.close();
                    ed.commit();
                } catch (Exception e) { err = String.valueOf(e); }
                final int fn = n;
                final String fe = err;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (fe != null) { toast("恢复失败: " + fe); return; }
                        toast("已恢复 " + fn + " 项设置 ✓");
                        addLog("设置已恢复: " + fn + " 项");
                        UiStyle.systemBars(MainActivity.this);
                        rebuildUi();
                        reloadFloatBall();
                    }
                });
            }
        }).start();
    }

    void copyShizukuCmd() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("shizuku", SHIZUKU_START_CMD));
            toast("已复制启动命令：\n" + SHIZUKU_START_CMD);
        } catch (Exception e) { toast(SHIZUKU_START_CMD); }
    }

    void openShizukuApp() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
            if (launch != null) { launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(launch); return; }
        } catch (Exception ignored) {}
        String[][] tryList = {
                {"moe.shizuku.privileged.api", "moe.shizuku.privileged.api.StartActivity"},
                {"moe.shizuku.privileged.api", "moe.shizuku.privileged.api.SettingsActivity"},
                {"moe.shizuku.privileged.api", null}
        };
        for (String[] t : tryList) {
            try {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_LAUNCHER);
                i.setClassName(t[0], t[1] != null ? t[1] : t[0] + ".MainActivity");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                toast("请手动启动 Shizuku → 「通过无线调试启动」");
                return;
            } catch (Exception ignored) {}
        }
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=moe.shizuku.privileged.api"))); }
        catch (Exception e2) { toast("未安装 Shizuku\n" + SHIZUKU_START_CMD); }
    }

    void checkShizukuNow() {
        boolean r = ShizukuUtil.running();
        boolean a = r && ShizukuUtil.permission() == 0;
        if (!r) toast("Shizuku 未运行\n" + SHIZUKU_START_CMD);
        else if (!a) { toast("Shizuku 已运行但未授权"); ShizukuUtil.requestPerm(); }
        else {
            toast("Shizuku 连接正常 ✓ 正在自检…");
            new Thread(new Runnable() {
                public void run() {
                    final String o = ShizukuUtil.sh("echo ok; id");
                    runOnUiThread(new Runnable() { public void run() { toast("Shizuku 连接正常 ✓\n" + o); } });
                }
            }).start();
        }
    }

    void toggleQuickDisc() {
        boolean on = prefs.getBoolean("float_quick", true);
        prefs.edit().putBoolean("float_quick", !on).apply();
        toast(!on ? "设备快捷动作已加入「工具」菜单" : "设备快捷动作已隐藏");
        reloadFloatBall();
    }

    void szToLawnchair() {
        if (!ShizukuUtil.running()) { toast("Shizuku 未运行"); return; }
        if (ShizukuUtil.permission() != 0) { toast("请先授权 Shizuku"); return; }
        toast("正在切换到 Lawnchair…");
        new Thread(new Runnable() {
            public void run() {
                StringBuilder sb = new StringBuilder();
                sb.append("1停用卓越:").append(ShizukuUtil.pm("disable-user", "--user", "0", "com.zy.ai.launcher")).append("\n");
                sb.append("2设HOME:").append(ShizukuUtil.pm("set-home-activity", "app.lawnchair")).append("\n");
                sb.append("3role:").append(ShizukuUtil.cmd("role", "add-role-holder", "--user", "0", ROLE_HOME, "app.lawnchair")).append("\n");
                final String res = sb.toString();
                runOnUiThread(new Runnable() { public void run() { toast("结果:\n" + res); } });
            }
        }).start();
    }

    void szRestoreZy() {
        if (!ShizukuUtil.running()) { toast("Shizuku 未运行"); return; }
        if (ShizukuUtil.permission() != 0) { toast("请先授权 Shizuku"); return; }
        toast("正在恢复卓越Launcher…");
        new Thread(new Runnable() {
            public void run() {
                StringBuilder sb = new StringBuilder();
                sb.append("1启用:").append(ShizukuUtil.pm("enable", "com.zy.ai.launcher")).append("\n");
                sb.append("2设HOME:").append(ShizukuUtil.pm("set-home-activity", "com.zy.ai.launcher")).append("\n");
                sb.append("3role:").append(ShizukuUtil.cmd("role", "add-role-holder", "--user", "0", ROLE_HOME, "com.zy.ai.launcher")).append("\n");
                final String res = sb.toString();
                runOnUiThread(new Runnable() { public void run() { toast("结果:\n" + res); } });
            }
        }).start();
    }

    void szStatus() {
        if (!ShizukuUtil.running()) { toast("Shizuku 未运行"); return; }
        if (ShizukuUtil.permission() != 0) { toast("请先授权 Shizuku"); return; }
        new Thread(new Runnable() {
            public void run() {
                StringBuilder sb = new StringBuilder();
                sb.append("HOME=").append(ShizukuUtil.cmd("role", "get-role-holder", "--user", "0", ROLE_HOME)).append("\n");
                sb.append("卓越enabled:").append(ShizukuUtil.pm("list", "packages", "-d").contains("com.zy.ai.launcher") ? "已停用" : "启用中");
                final String res = sb.toString();
                runOnUiThread(new Runnable() { public void run() { toast(res); } });
            }
        }).start();
    }

    void runNetDetect() {
        if (netResult != null) {
            netResult.setTextColor(UiStyle.textSecondary(this));
            netResult.setText("正在探测 bilibili / bing / qq / 163 …");
        }
        new Thread(new Runnable() {
            public void run() {
                final String[][] hs = {{"www.bilibili.com", "443"}, {"www.bing.com", "443"}, {"www.qq.com", "443"}, {"www.163.com", "443"}};
                final StringBuilder sb = new StringBuilder();
                int ok = 0;
                for (String[] h : hs) {
                    boolean up = probe(h[0], Integer.parseInt(h[1]));
                    if (up) ok++;
                    sb.append(h[0].replace("www.", "")).append(" ").append(up ? "✓" : "✗").append("  ");
                }
                final int fok = ok;
                final String det = sb.toString().trim();
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (netResult != null) {
                            if (fok == hs.length) {
                                netResult.setTextColor(UiStyle.accentGreen(MainActivity.this));
                                netResult.setText("全通 (" + fok + "/" + hs.length + ") · " + det);
                            } else if (fok > 0) {
                                netResult.setTextColor(UiStyle.accentAmber(MainActivity.this));
                                netResult.setText("部分通 (" + fok + "/" + hs.length + ") · " + det);
                            } else {
                                netResult.setTextColor(UiStyle.accentDanger(MainActivity.this));
                                netResult.setText("全被拦 · 请点击上方「开放网络」 · " + det);
                            }
                        }
                        String st = fok == hs.length ? "全通" : (fok > 0 ? "部分通" : "被拦");
                        addLog("网络检测(" + st + ") " + det);
                    }
                });
            }
        }).start();
    }

    boolean probe(String host, int port) {
        java.net.Socket sck = null;
        try { sck = new java.net.Socket(); sck.connect(new java.net.InetSocketAddress(host, port), 3000); return true; }
        catch (Exception e) { return false; }
        finally { try { if (sck != null) sck.close(); } catch (Exception ignored) {} }
    }

    void openAdb() {
        boolean ok = false;
        try { ok = android.provider.Settings.Global.putInt(getContentResolver(), "adb_enabled", 1); }
        catch (Throwable ignored) {}
        try {
            toast(ok ? "ADB 已开启 ✓" : "请在下页打开「USB 调试」");
            startActivity(new Intent("android.settings.APPLICATION_DEVELOPMENT_SETTINGS"));
        } catch (Exception e) { toast("无法打开开发者选项"); }
    }

    void doOpenNet() {
        try {
            Intent i = new Intent(FW_ACTION);
            i.setPackage(FW_PKG);
            bindService(i, conn, Context.BIND_AUTO_CREATE);
            addLog("发起一键开网…");
        } catch (Exception e) { toast("开网失败(bind)"); addLog("一键开网失败: bind"); }
    }

    void doClearBg() {
        addLog("发起一键清理后台…");
        new Thread(new Runnable() {
            public void run() {
                try {
                    final int n = BgCleaner.clear(MainActivity.this);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            toast("清理完成：已结束 " + n + " 个后台应用");
                            addLog("一键清理后台 → 处理 " + n + " 个应用");
                        }
                    });
                } catch (Exception ignored) {}
            }
        }).start();
    }

    void startGuard() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                boolean has = checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
                if (!has) {
                    pendingGuard = true;
                    OperationLog.event("PERMISSION", "REQUEST", "DISPATCHED",
                            "permission=android.permission.POST_NOTIFICATIONS requestCode=77 reason=start_guard");
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
                    return;
                }
            } catch (Exception e) { OperationLog.event("PERMISSION", "REQUEST", "FAIL", OperationLog.stack(e)); }
        }
        launchGuard();
    }

    void launchGuard() {
        try {
            Intent s = new Intent(this, GuardService.class);
            s.setAction("start");
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
            prefs.edit().putBoolean("guard_on", true).putBoolean("guard_off", false).commit();
            toast("守护已启动 · 被拦后自动开网");
            addLog("网络守护已启动");
        } catch (Exception e) {
            toast("守护启动失败:" + e.getMessage());
            addLog("守护启动失败: " + e.getMessage());
        }
    }

    void stopGuard() {
        try {
            Intent s = new Intent(this, GuardService.class);
            s.setAction("stop");
            startService(s);
        } catch (Exception ignored) {}
        prefs.edit().putBoolean("guard_on", false).putBoolean("guard_off", true).commit();
        toast("守护已停止");
        addLog("网络守护已停止");
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] gr) {
        super.onRequestPermissionsResult(code, perms, gr);
        if (code == 77 && pendingGuard) {
            pendingGuard = false;
            launchGuard();
            buildSettings();
        }
    }

    void startFloatBall() {
        try {
            if (!android.provider.Settings.canDrawOverlays(this)) { requestOverlay(); return; }
            startService(new Intent(this, FloatBallService.class));
            prefs.edit().putBoolean("float_on", true).commit();
            toast("悬浮球已启动");
            addLog("悬浮球导航已启动");
        } catch (Exception e) { toast("启动失败:" + e.getMessage()); }
    }

    void stopFloatBall() {
        try {
            stopService(new Intent(this, FloatBallService.class));
            prefs.edit().putBoolean("float_on", false).commit();
            toast("悬浮球已停止");
            addLog("悬浮球已停止");
        } catch (Exception ignored) {}
    }

    void toggleFwBlock() {
        if (prefs.getBoolean("fw_block_zy", false)) restoreFwRules(); else enableFwBlock();
    }

    void enableFwBlock() {
        toast("正在读取原规则并写入…");
        addLog("防火墙拦截: 快照原规则…");
        new Thread(new Runnable() {
            public void run() {
                FwRules.Res blk = FwRules.getBlackRules(MainActivity.this);
                FwRules.Res wht = FwRules.getWhiteRules(MainActivity.this);
                if (!blk.good() || !wht.good()) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            toast("读取防火墙原规则失败");
                            addLog("防火墙拦截失败: 读规则失败");
                            buildSettings();
                        }
                    });
                    return;
                }
                prefs.edit().putString("fw_snap_black", FwRules.join(blk.data))
                        .putString("fw_snap_white", FwRules.join(wht.data)).commit();
                java.util.Set<String> ips = new java.util.LinkedHashSet<String>();
                for (String h : BlockVpnService.BLOCK_HOSTS) {
                    try { for (java.net.InetAddress a : java.net.InetAddress.getAllByName(h)) ips.add(a.getHostAddress()); }
                    catch (Exception ignored) {}
                }
                int n = 0;
                for (String ip : ips) { FwRules.Res r = FwRules.addBlackRule(MainActivity.this, ip); if (r.applied()) n++; }
                FwRules.writeToFile(MainActivity.this);
                final int fn = n, fw = wht.data.size(), fb = blk.data.size();
                prefs.edit().putBoolean("fw_block_zy", true).putInt("fw_rule_count", fn).commit();
                runOnUiThread(new Runnable() {
                    public void run() {
                        toast("已写入 " + fn + " 条上报IP黑名单");
                        addLog("防火墙拦截开启: +" + fn + " 条黑名单, 快照 白" + fw + "/黑" + fb);
                        buildSettings();
                    }
                });
            }
        }, "fw-block").start();
    }

    void restoreFwRules() {
        toast("正在复原防火墙规则…");
        addLog("防火墙拦截: 复原中…");
        new Thread(new Runnable() {
            public void run() {
                List<String> w = FwRules.split(prefs.getString("fw_snap_white", ""));
                List<String> b = FwRules.split(prefs.getString("fw_snap_black", ""));
                FwRules.clearIpHostRules(MainActivity.this);
                for (String r : w) FwRules.addWhiteRule(MainActivity.this, r);
                for (String r : b) FwRules.addBlackRule(MainActivity.this, r);
                FwRules.writeToFile(MainActivity.this);
                prefs.edit().putBoolean("fw_block_zy", false).commit();
                final int fn = w.size(), fb = b.size();
                runOnUiThread(new Runnable() {
                    public void run() {
                        toast("已复原防火墙规则（白" + fn + " 黑" + fb + "）");
                        addLog("防火墙拦截已复原: 白" + fn + "/黑" + fb);
                        buildSettings();
                    }
                });
            }
        }, "fw-restore").start();
    }

    void toggleBlockVpn() {
        boolean on = prefs.getBoolean("vpn_block_zy", false);
        try {
            if (on) {
                prefs.edit().putBoolean("vpn_block_zy", false).commit();
                Intent st = new Intent(this, BlockVpnService.class);
                st.setAction("stop");
                startService(st);
                toast("已关闭卓越网络拦截");
                addLog("关闭卓越上报拦截");
                return;
            }
            Intent p = android.net.VpnService.prepare(this);
            if (p != null) { startActivityForResult(p, REQ_VPN); return; }
            startBlockVpn();
        } catch (Exception e) { toast("操作失败: " + e.getClass().getSimpleName()); }
    }

    void startBlockVpn() {
        prefs.edit().putBoolean("vpn_block_zy", true).commit();
        try { startService(new Intent(this, BlockVpnService.class)); } catch (Exception ignored) {}
        toast("已开启：卓越的上报流量将被黑洞拦截");
        addLog("开启卓越上报拦截(VPN黑洞)");
    }

    void toggleSuppressZy() {
        boolean on = prefs.getBoolean("suppress_zy", false);
        prefs.edit().putBoolean("suppress_zy", !on).commit();
        if (!on) {
            toast("已开启持续抑制卓越监控");
            addLog("开启卓越监控持续抑制");
            try { startGuard(); } catch (Exception ignored) {}
        } else {
            toast("已关闭持续抑制卓越监控");
            addLog("关闭卓越监控持续抑制");
        }
    }

    void openAccessibilitySettings() {
        try {
            toast(ShotAccessibilityService.ready() ? "可在列表里关闭「万能转发器·截图辅助」" : "请在列表里开启「万能转发器·截图辅助」");
            Intent i = new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) { toast("无法打开无障碍设置"); }
    }

    void setFloatSize(int d) {
        prefs.edit().putInt("float_size", d).commit();
        if (FloatBallService.running) {
            try {
                Intent s = new Intent(this, FloatBallService.class);
                s.setAction("resize");
                startService(s);
            } catch (Exception ignored) {}
        }
        toast("悬浮球大小 → " + d + "dp");
        addLog("悬浮球大小 → " + d);
    }

    List<String> floatOrder() {
        List<String> ord = new ArrayList<String>();
        String saved = prefs.getString("float_order", null);
        if (saved != null) {
            for (String x : saved.split(",")) {
                for (String id : FO_ID) if (id.equals(x) && !ord.contains(id)) ord.add(id);
            }
        }
        for (String id : FO_ID) if (!ord.contains(id)) ord.add(id);
        return ord;
    }

    void saveFloatOrder(List<String> ord) {
        StringBuilder sb = new StringBuilder();
        for (String x : ord) sb.append(x).append(",");
        prefs.edit().putString("float_order", sb.toString()).commit();
        reloadFloatBall();
    }

    void refreshFloatOrder() {
        if (floatOrderList == null) return;
        floatOrderList.removeAllViews();
        final String[] go = {"home", "app"}, tools = {"sweep", "shot", "net"};

        LinearLayout goSec = HgComponents.insetSection(this, "「前往」盘顺序", null);
        LinearLayout goCard = HgComponents.sectionCard(goSec);
        List<String> goList = orderedForUi(go);
        for (int i = 0; i < goList.size(); i++) {
            if (i > 0) HgComponents.addDivider(goCard, this, 16);
            addBuiltInOrderRow(goCard, goList.get(i), go);
        }
        floatOrderList.addView(goSec);

        LinearLayout toolsSec = HgComponents.insetSection(this, "「工具」盘顺序", null);
        LinearLayout toolsCard = HgComponents.sectionCard(toolsSec);
        List<String> toolsList = orderedForUi(tools);
        for (int i = 0; i < toolsList.size(); i++) {
            if (i > 0) HgComponents.addDivider(toolsCard, this, 16);
            addBuiltInOrderRow(toolsCard, toolsList.get(i), tools);
        }
        floatOrderList.addView(toolsSec, sectionLp());

        LinearLayout appSec = HgComponents.insetSection(this, "「应用」盘自定义列表", null);
        LinearLayout appCard = HgComponents.sectionCard(appSec);
        List<String[]> custom = customList();
        if (custom.isEmpty()) {
            TextView empty = uiText("尚未添加自定义应用", 12.5f, UiStyle.textTertiary(this), false);
            empty.setPadding(dp(16), dp(14), dp(16), dp(14));
            appCard.addView(empty);
        } else {
            for (int i = 0; i < custom.size(); i++) {
                if (i > 0) HgComponents.addDivider(appCard, this, 16);
                addCustomOrderRow(appCard, i, custom.get(i)[0]);
            }
        }
        floatOrderList.addView(appSec, sectionLp());
    }

    List<String> orderedForUi(String[] allowed) {
        List<String> out = new ArrayList<String>();
        List<String> all = floatOrder();
        for (String id : all) for (String ok : allowed) if (ok.equals(id) && !out.contains(id)) out.add(id);
        return out;
    }

    String floatName(String id) {
        for (int i = 0; i < FO_ID.length; i++) if (FO_ID[i].equals(id)) return FO_NAME[i];
        return id;
    }

    void addBuiltInOrderRow(LinearLayout card, final String id, final String[] group) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(8), dp(10), dp(8));
        row.addView(uiText(floatName(id), 14, UiStyle.textPrimary(this), false), new LinearLayout.LayoutParams(0, -2, 1f));
        View up = HgComponents.circularIconButton(this, SfIcons.UP, UiStyle.textSecondary(this), null,
                new View.OnClickListener() { public void onClick(View v) { moveFloatId(id, group, -1); } });
        View down = HgComponents.circularIconButton(this, SfIcons.DOWN, UiStyle.textSecondary(this), null,
                new View.OnClickListener() { public void onClick(View v) { moveFloatId(id, group, 1); } });
        row.addView(up, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(34), dp(34));
        dl.leftMargin = dp(6);
        row.addView(down, dl);
        card.addView(row);
    }

    void addCustomOrderRow(LinearLayout card, final int index, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(8), dp(10), dp(8));
        row.addView(uiText(label, 14, UiStyle.textPrimary(this), false), new LinearLayout.LayoutParams(0, -2, 1f));
        View up = HgComponents.circularIconButton(this, SfIcons.UP, UiStyle.textSecondary(this), null,
                new View.OnClickListener() { public void onClick(View v) { moveCustom(index, -1); } });
        View down = HgComponents.circularIconButton(this, SfIcons.DOWN, UiStyle.textSecondary(this), null,
                new View.OnClickListener() { public void onClick(View v) { moveCustom(index, 1); } });
        View del = HgComponents.circularIconButton(this, SfIcons.TRASH, UiStyle.accentDanger(this), null,
                new View.OnClickListener() { public void onClick(View v) { delCustom("c" + index); } });
        row.addView(up, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(34), dp(34));
        dl.leftMargin = dp(6);
        row.addView(down, dl);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(dp(34), dp(34));
        xl.leftMargin = dp(6);
        row.addView(del, xl);
        card.addView(row);
    }

    void moveCustom(int index, int dir) {
        List<String[]> list = customList();
        int to = index + dir;
        if (index < 0 || to < 0 || index >= list.size() || to >= list.size()) return;
        String[] item = list.remove(index);
        list.add(to, item);
        saveCustom(list);
        reloadFloatBall();
        refreshFloatOrder();
    }

    void moveFloatId(String id, String[] group, int dir) {
        List<String> all = floatOrder(), visible = orderedForUi(group);
        int p = visible.indexOf(id), to = p + dir;
        if (p < 0 || to < 0 || to >= visible.size()) return;
        int a = all.indexOf(id), b = all.indexOf(visible.get(to));
        String tmp = all.get(a);
        all.set(a, all.get(b));
        all.set(b, tmp);
        saveFloatOrder(all);
        refreshFloatOrder();
    }

    List<String[]> customList() {
        List<String[]> out = new ArrayList<String[]>();
        String saved = prefs.getString("float_custom", "");
        if (saved != null && saved.length() > 0) {
            for (String ln : saved.split("\n")) {
                String[] f = ln.split("\\|", -1);
                if (f.length >= 2 && f[0].trim().length() > 0) out.add(new String[]{f[0], f[1]});
            }
        }
        return out;
    }

    void saveCustom(List<String[]> list) {
        StringBuilder sb = new StringBuilder();
        for (String[] it : list) sb.append(it[0]).append("|").append(it[1]).append("\n");
        prefs.edit().putString("float_custom", sb.toString()).commit();
    }

    void delCustom(String id) {
        int n = -1;
        try { n = Integer.parseInt(id.substring(1)); } catch (Exception ignored) {}
        if (n < 0) return;
        List<String[]> l = customList();
        if (n >= l.size()) return;
        l.remove(n);
        saveCustom(l);
        reloadFloatBall();
        refreshFloatOrder();
        toast("已从应用菜单移除");
    }

    void addCustomApp(String label, String pkg) {
        List<String[]> l = customList();
        for (String[] it : l) { if (it[1].equals(pkg)) { toast("该应用已在菜单中"); return; } }
        l.add(new String[]{label, pkg});
        saveCustom(l);
        reloadFloatBall();
        refreshFloatOrder();
        toast("已加入应用菜单：" + label);
    }

    void reloadFloatBall() {
        try {
            if (FloatBallService.running) {
                Intent s = new Intent(this, FloatBallService.class);
                s.setAction("reload");
                startService(s);
            }
        } catch (Exception ignored) {}
    }

    void requestOverlay() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) { toast("无法打开悬浮窗授权页"); }
    }

    ServiceConnection conn = new ServiceConnection() {
        public void onServiceConnected(ComponentName n, IBinder b) {
            new Thread(new Runnable() {
                public void run() {
                    String r = call(b, 9, null) + " " + call(b, 10, null) + " " + call(b, 1, 1) + " " + call(b, 11, null);
                    final String fr = r;
                    runOnUiThread(new Runnable() {
                        public void run() { toast("开网完成 " + fr); addLog("一键开网 → " + fr); }
                    });
                    try { unbindService(conn); } catch (Exception ignored) {}
                }
            }).start();
        }
        public void onServiceDisconnected(ComponentName n) {}
        public void onBindingDied(ComponentName n) {}
        public void onNullBinding(ComponentName n) {}
    };

    String call(IBinder b, int code, Integer arg) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(FW_IFACE);
            if (arg != null) d.writeInt(arg);
            b.transact(code, d, r, 0);
            r.readException();
            return "c" + code + "=" + r.readInt();
        } catch (Exception e) { return "c" + code + "ERR"; }
        finally { d.recycle(); r.recycle(); }
    }

    // =========================================================================
    // Pull-to-refresh + Responsive Apps List / Grid
    // =========================================================================
    void makePullHead() {
        pullHead = new LinearLayout(this);
        pullHead.setOrientation(LinearLayout.VERTICAL);
        pullHead.setGravity(Gravity.CENTER);
        triggerPx = dp(52);
        lockPx = dp(150);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        arrowView = new RefreshArrow(this);
        inner.addView(arrowView, new LinearLayout.LayoutParams(dp(24), dp(24)));
        pullTv = uiText("下拉刷新应用列表", 12.5f, UiStyle.textSecondary(this), false);
        pullTv.setPadding(dp(8), 0, 0, 0);
        inner.addView(pullTv);
        pullHead.addView(inner, new LinearLayout.LayoutParams(-2, -2));
        pullHead.setLayoutParams(new LinearLayout.LayoutParams(-1, 0));
    }

    void setPullH(int px) {
        if (pullHead == null) return;
        if (px < 0) px = 0;
        ViewGroup.LayoutParams lp = pullHead.getLayoutParams();
        if (lp == null) { lp = new LinearLayout.LayoutParams(-1, 0); pullHead.setLayoutParams(lp); }
        lp.height = px;
        pullHead.requestLayout();
        if (!spinning) syncArrow(px);
    }

    int getPullH() { return (pullHead == null || pullHead.getLayoutParams() == null) ? 0 : pullHead.getLayoutParams().height; }

    void syncArrow(int h) {
        if (arrowView == null) return;
        float p = Math.max(0f, Math.min(1f, h / (float) triggerPx));
        arrowView.setAngle(p * 360f);
        boolean reached = p >= 1f;
        if (reached && !hapticFired && !refreshing) {
            hapticFired = true;
            UiStyle.hapticTick(pullHead);
            if (pullTv != null) pullTv.setText("松手立即刷新");
        } else if (!reached) {
            hapticFired = false;
            if (!refreshing && pullTv != null) pullTv.setText("下拉刷新应用列表");
        }
    }

    void collapsePull() {
        if (pullHead == null || refreshing) return;
        if (getPullH() <= 0) {
            if (pullTv != null) pullTv.setText("下拉刷新应用列表");
            if (arrowView != null) arrowView.setAngle(0);
            return;
        }
        final float omega = 11.2f, zeta = 0.78f, k = omega * omega, c = 2 * zeta * omega;
        final float[] x = {getPullH()}, v = {0f};
        final long[] last = {android.os.SystemClock.uptimeMillis()};
        uiH.postDelayed(new Runnable() {
            public void run() {
                long now = android.os.SystemClock.uptimeMillis();
                float dt = Math.min(0.033f, (now - last[0]) / 1000f);
                last[0] = now;
                float a = -k * x[0] - c * v[0];
                v[0] += a * dt;
                x[0] += v[0] * dt;
                if (x[0] <= 0f) { x[0] = 0f; v[0] = v[0] < -60f ? -v[0] * 0.24f : 0f; }
                setPullH((int) x[0]);
                if (Math.abs(x[0]) < 0.8f && Math.abs(v[0]) < 14f) {
                    setPullH(0);
                    if (arrowView != null) arrowView.setAngle(0);
                    if (pullTv != null) pullTv.setText("下拉刷新应用列表");
                } else {
                    uiH.postDelayed(this, 16);
                }
            }
        }, 16);
    }

    void doRefreshApps() {
        refreshing = true;
        spinning = true;
        hapticFired = false;
        if (pullTv != null) pullTv.setText("正在刷新…");
        setPullH(dp(56));
        spinDeg = 0f;
        spinTick = new Runnable() {
            public void run() {
                if (!spinning) return;
                spinDeg = (spinDeg + 14f) % 360f;
                if (arrowView != null) arrowView.setAngle(spinDeg);
                uiH.postDelayed(this, 16);
            }
        };
        uiH.postDelayed(spinTick, 16);
        uiH.postDelayed(new Runnable() {
            public void run() {
                try { appsReady = false; appsDirty = true; buildApps(); } catch (Exception ignored) {}
                if (pullTv != null) pullTv.setText("已刷新 ✓");
                if (appsScroll != null) appsScroll.scrollTo(0, 0);
                toast("应用列表已刷新 ✓");
                uiH.postDelayed(new Runnable() {
                    public void run() {
                        refreshing = false;
                        spinning = false;
                        spinDeg = 0;
                        if (arrowView != null) arrowView.setAngle(0);
                        collapsePull();
                    }
                }, 900);
            }
        }, 320);
    }

    void buildApps() {
        if (appsList == null) return;
        if (appsReady) {
            if (appsDirty && curTab == 1) renderApps();
            return;
        }
        if (appsLoading) return;
        appsLoading = true;
        showAppsLoading();
        new Thread(new Runnable() {
            public void run() {
                final List<AppEntry> tmp = new ArrayList<AppEntry>();
                long t0 = System.currentTimeMillis();
                try {
                    PackageManager pm = getPackageManager();
                    Intent mi = new Intent(Intent.ACTION_MAIN);
                    mi.addCategory(Intent.CATEGORY_LAUNCHER);
                    List<ResolveInfo> ri = pm.queryIntentActivities(mi, 0);
                    for (ResolveInfo rr : ri) {
                        try {
                            String pkg = rr.activityInfo.packageName, act = rr.activityInfo.name;
                            String lb = rr.loadLabel(pm).toString();
                            Drawable ic = null;
                            try { ic = rr.loadIcon(pm); } catch (Exception ignored) {}
                            tmp.add(new AppEntry(lb, pkg, act, ic));
                        } catch (Exception ignored) {}
                    }
                    Collections.sort(tmp, new Comparator<AppEntry>() {
                        public int compare(AppEntry x, AppEntry y) { return x.label.compareToIgnoreCase(y.label); }
                    });
                } catch (Exception ignored) {}
                final long ms = System.currentTimeMillis() - t0;
                runOnUiThread(new Runnable() {
                    public void run() {
                        allApps.clear();
                        allApps.addAll(tmp);
                        appsLoading = false;
                        appsReady = true;
                        appsDirty = true;
                        OperationLog.event("APP_LIST", "LOAD", "OK", "count=" + tmp.size() + " durationMs=" + ms);
                        if (curTab == 1) renderApps();
                    }
                });
            }
        }, "apps-loader").start();
    }

    void showAppsLoading() {
        try {
            appsList.removeAllViews();
            if (pullHead != null) appsList.addView(pullHead);
            TextView t = uiText("正在加载应用列表…", 13, UiStyle.textTertiary(this), false);
            t.setPadding(dp(6), dp(24), dp(6), dp(6));
            appsList.addView(t);
        } catch (Exception ignored) {}
    }

    void renderApps() {
        if (appsList == null) return;
        long t0 = System.currentTimeMillis();
        appsList.removeAllViews();
        if (pullHead != null) appsList.addView(pullHead);

        String q = appQuery;
        List<AppEntry> filtered = new ArrayList<AppEntry>();
        for (AppEntry e : allApps) {
            if (q != null && q.length() > 0) {
                if (!(e.label + " " + e.pkg).toLowerCase().contains(q)) continue;
            }
            filtered.add(e);
        }

        if (isWideLayout) {
            int cols = lastWidthDp >= 980 ? 3 : 2;
            LinearLayout row = null;
            for (int i = 0; i < filtered.size(); i++) {
                if (i % cols == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                    if (i > 0) rlp.topMargin = dp(10);
                    appsList.addView(row, rlp);
                }
                View card = makeAppGridCard(filtered.get(i));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (i % cols > 0) clp.leftMargin = dp(10);
                row.addView(card, clp);
            }
            // Fill trailing grid placeholders for clean alignment
            if (row != null && filtered.size() % cols != 0) {
                int rem = cols - (filtered.size() % cols);
                for (int r = 0; r < rem; r++) {
                    View spc = new View(this);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1, 1f);
                    slp.leftMargin = dp(10);
                    row.addView(spc, slp);
                }
            }
        } else {
            LinearLayout sec = HgComponents.insetSection(this, null, null);
            LinearLayout card = HgComponents.sectionCard(sec);
            for (int i = 0; i < filtered.size(); i++) {
                if (i > 0) HgComponents.addDivider(card, this, 68);
                card.addView(makeAppListRow(filtered.get(i)));
            }
            if (!filtered.isEmpty()) appsList.addView(sec);
        }

        TextView c = uiText(
                (q != null && q.length() > 0)
                        ? ("共 " + filtered.size() + " 个匹配 / " + allApps.size() + " 个应用 · 点按启动 · 长按查看详情")
                        : ("共 " + filtered.size() + " 个应用 · 点按启动 · 长按查看详情"),
                12, UiStyle.textTertiary(this), false);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(4), dp(14), dp(4), dp(6));
        appsList.addView(c);

        appsDirty = false;
        long renderMs = System.currentTimeMillis() - t0;
        OperationLog.event("APP_LIST", "RENDER", "OK",
                "shown=" + filtered.size() + " total=" + allApps.size() + " query=" + q + " durationMs=" + renderMs);
    }

    View makeAppListRow(final AppEntry e) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(10), dp(14), dp(10));

        ImageView iv = new ImageView(this);
        if (e.icon != null) iv.setImageDrawable(e.icon);
        row.addView(iv, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, dp(8), 0);
        TextView nn = uiText(e.label, 14.5f, UiStyle.textPrimary(this), true);
        nn.setSingleLine(true);
        nn.setEllipsize(TextUtils.TruncateAt.END);
        TextView pp = new TextView(this);
        pp.setText(e.pkg);
        pp.setTextSize(11f);
        pp.setTextColor(UiStyle.textTertiary(this));
        pp.setSingleLine(true);
        pp.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        Fonts.applyMono(pp);
        tx.addView(nn);
        tx.addView(pp);
        row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));

        row.addView(SfIcons.view(this, SfIcons.CHEVRON_RIGHT, UiStyle.textTertiary(this), 14),
                new LinearLayout.LayoutParams(dp(15), dp(15)));

        HgComponents.attachRowPressFx(row, new Runnable() {
            public void run() {
                OperationLog.event("UI", "APP_ROW_CLICK", "DISPATCHED", "label=" + e.label + " package=" + e.pkg);
                launch(e);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                UiStyle.hapticLong(v);
                OperationLog.event("UI", "APP_ROW_LONG_PRESS", "OK", "label=" + e.label + " package=" + e.pkg);
                showInfo(e);
                return true;
            }
        });
        return row;
    }

    View makeAppGridCard(final AppEntry e) {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(UiStyle.cardDrawable(this, UiStyle.R_CARD));

        ImageView iv = new ImageView(this);
        if (e.icon != null) iv.setImageDrawable(e.icon);
        card.addView(iv, new LinearLayout.LayoutParams(dp(46), dp(46)));

        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, 0, 0);
        TextView nn = uiText(e.label, 14.5f, UiStyle.textPrimary(this), true);
        nn.setSingleLine(true);
        nn.setEllipsize(TextUtils.TruncateAt.END);
        TextView pp = new TextView(this);
        pp.setText(e.pkg);
        pp.setTextSize(11f);
        pp.setTextColor(UiStyle.textTertiary(this));
        pp.setSingleLine(true);
        pp.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        Fonts.applyMono(pp);
        tx.addView(nn);
        tx.addView(pp);
        card.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));

        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                UiStyle.hapticClick(v);
                OperationLog.event("UI", "APP_ROW_CLICK", "DISPATCHED", "label=" + e.label + " package=" + e.pkg);
                launch(e);
            }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                UiStyle.hapticLong(v);
                OperationLog.event("UI", "APP_ROW_LONG_PRESS", "OK", "label=" + e.label + " package=" + e.pkg);
                showInfo(e);
                return true;
            }
        });
        return card;
    }

    void launch(AppEntry e) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setComponent(new ComponentName(e.pkg, e.act));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            addLog("打开应用 " + e.label);
        } catch (Exception x) {
            toast("启动失败: " + e.label);
            addLog("应用启动失败 " + e.label);
        }
    }

    void uninstallApp(AppEntry e) {
        try {
            if (e.pkg != null && e.pkg.equals(getPackageName())) {
                toast("不能卸载本应用（可用系统设置卸载）");
                return;
            }
            Intent i = new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + e.pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            addLog("发起卸载 " + e.label + " (" + e.pkg + ")");
        } catch (Exception x) { toast("无法发起卸载: " + e.label); }
    }

    // =========================================================================
    // Intent Handling, Web Dispatch, History & Logs
    // =========================================================================
    boolean handleIntent(Intent i) {
        if (i == null) return false;
        try {
            android.net.Uri d = i.getData();
            String ex = i.getStringExtra(EXTRA_URL);
            if (ex != null && ex.length() > 0) { pendingUrl = ex; return true; }
            if (d != null && ("http".equalsIgnoreCase(d.getScheme()) || "https".equalsIgnoreCase(d.getScheme()))) {
                pendingUrl = d.toString();
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i != null && ACT_FIX_BROWSER.equals(i.getAction())) {
            runOnUiThread(new Runnable() { public void run() { fixDefaultBrowser(); } });
            return;
        }
        if (i != null && "com.helper.urlfeeder.action.OPEN_MAIN".equals(i.getAction())) {
            runOnUiThread(new Runnable() { public void run() { selectTab(0); } });
            return;
        }
        checkManageIntent(i);
        if (handleIntent(i)) {
            runOnUiThread(new Runnable() {
                public void run() {
                    selectTab(0);
                    if (pendingUrl != null && urlInput != null) urlInput.setText(pendingUrl);
                }
            });
        }
    }

    void checkManageIntent(Intent i) {
        try {
            if (i == null) return;
            if ("com.helper.urlfeeder.action.MANAGE_FLOAT_APP".equals(i.getAction())) {
                final int ix = i.getIntExtra("idx", -1);
                depthContainer.post(new Runnable() { public void run() { manageFloatApp(ix); } });
                return;
            }
            if ("com.helper.urlfeeder.action.SCREENSHOT".equals(i.getAction())) {
                depthContainer.post(new Runnable() { public void run() { requestShot(); } });
            }
        } catch (Exception ignored) {}
    }

    void requestShot() {
        try {
            android.media.projection.MediaProjectionManager mpm =
                    (android.media.projection.MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) { toast("此设备不支持截图"); return; }
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_SHOT);
        } catch (Exception e) { toast("无法发起截图: " + e.getClass().getSimpleName()); }
    }

    void openWeb(String raw) {
        String u = norm(raw);
        if (u == null) { toast("请输入网址"); return; }
        List<String[]> bs = webBrowsers();
        if (bs.isEmpty()) { toast("没有可用浏览器"); addLog("无可用浏览器打开 " + u); return; }
        int last = prefs.getInt("lastBrowser", -1);
        int idx = (last + 1) % bs.size();
        prefs.edit().putInt("lastBrowser", idx).commit();
        String[] b = bs.get(idx);
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u));
            i.setComponent(new ComponentName(b[0], b[1]));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            addLog("浏览器[" + (idx + 1) + "/" + bs.size() + " " + b[0] + "] 打开 " + u);
            addHist(u);
        } catch (Exception e) {
            addLog("浏览器打开失败 " + b[0]);
            toast("该浏览器不可用，再点一次换下一个");
        }
    }

    List<String[]> webBrowsers() {
        List<String[]> out = new ArrayList<String[]>();
        try {
            Intent v = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"));
            List<ResolveInfo> ri = getPackageManager().queryIntentActivities(v, PackageManager.MATCH_ALL);
            for (ResolveInfo r : ri) {
                String p = r.activityInfo.packageName;
                if ("com.android.chrome".equals(p)) { out.add(0, new String[]{p, r.activityInfo.name}); break; }
            }
            for (ResolveInfo r : ri) {
                String p = r.activityInfo.packageName;
                if (p.equals(getPackageName())) continue;
                if ("com.zy.ai.browser".equals(p)) continue;
                if ("com.android.chrome".equals(p)) continue;
                out.add(new String[]{p, r.activityInfo.name});
            }
        } catch (Exception ignored) {}
        return out;
    }

    void paste() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemAt(0) != null) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (t != null && urlInput != null) urlInput.setText(t.toString().trim());
            } else toast("剪贴板为空");
        } catch (Exception e) { toast("读取失败"); }
    }

    String norm(String raw) {
        if (raw == null || raw.length() == 0) return null;
        String s = raw.trim();
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://" + s;
        return s;
    }

    ColorMatrix sat(float v) { ColorMatrix m = new ColorMatrix(); m.setSaturation(v); return m; }

    void loadHist() {
        hist.clear();
        try {
            String saved = prefs.getString("hist", "");
            if (saved != null && saved.length() > 0) {
                for (String s : saved.split("\n")) if (s.trim().length() > 0) hist.add(s);
            }
        } catch (Exception ignored) {}
    }

    void addHist(String url) {
        try {
            if (url == null || url.length() == 0) return;
            hist.remove(url);
            hist.add(0, url);
            while (hist.size() > 6) hist.remove(hist.size() - 1);
            StringBuilder sb = new StringBuilder();
            for (String h : hist) sb.append(h).append("\n");
            prefs.edit().putString("hist", sb.toString()).commit();
            refreshHist();
        } catch (Exception ignored) {}
    }

    void refreshHist() {
        if (histRow == null) return;
        histRow.removeAllViews();
        if (hist.isEmpty()) {
            histRow.addView(uiText("暂无打开记录", 12, UiStyle.textTertiary(this), false));
            return;
        }
        for (int i = 0; i < hist.size(); i++) {
            final String u = hist.get(i);
            String show = u.replace("https://", "").replace("http://", "");
            if (show.length() > 18) show = show.substring(0, 18) + "…";
            TextView chip = new TextView(this);
            chip.setText(show);
            chip.setTextSize(12f);
            chip.setTextColor(UiStyle.textPrimary(this));
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setBackground(UiStyle.capsule(this, UiStyle.controlFill(this), UiStyle.subtleStroke(this)));
            Fonts.applyMono(chip);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { UiStyle.hapticClick(v); openWeb(u); }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) blp.leftMargin = dp(8);
            histRow.addView(chip, blp);
        }
    }

    void clearLog() {
        logLines.clear();
        try { prefs.edit().remove("runlog").commit(); } catch (Exception ignored) {}
        refreshLogView();
        toast("日志已清空");
    }

    void copyLog() {
        try {
            StringBuilder sb = new StringBuilder();
            for (String l : logLines) sb.append(l).append("\n");
            String txt = sb.toString();
            if (txt.length() == 0) { toast("暂无日志可复制"); return; }
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("runlog", txt));
                toast("日志已复制到剪贴板");
            }
        } catch (Exception e) { toast("复制失败"); }
    }

    void addLog(String m) {
        try {
            OperationLog.event("APP", "RUN_MESSAGE", "INFO", m);
            String ts = android.text.format.DateFormat.format("HH:mm:ss", new java.util.Date()).toString();
            logLines.add("[" + ts + "] " + m);
            while (logLines.size() > 80) logLines.remove(0);
            StringBuilder sb = new StringBuilder();
            for (String l : logLines) sb.append(l).append("\n");
            prefs.edit().putString("runlog", sb.toString()).commit();
            refreshLogView();
        } catch (Exception ignored) {}
    }

    void loadLogLines() {
        try {
            String saved = prefs.getString("runlog", "");
            logLines.clear();
            if (saved != null && saved.length() > 0) {
                for (String l : saved.split("\n")) if (l.trim().length() > 0) logLines.add(l);
            }
        } catch (Exception ignored) {}
    }

    void refreshLogView() {
        if (logView == null) return;
        String saved = prefs.getString("runlog", "");
        StringBuilder sb = new StringBuilder(saved);
        if (sb.length() == 0 && !logLines.isEmpty()) for (String l : logLines) sb.append(l).append("\n");
        String txt = sb.toString().trim();
        logView.setText(txt.length() == 0 ? "（暂无操作日志）" : txt);
    }

    void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); }

    // =========================================================================
    // Custom Pull Spinner & PullLayout
    // =========================================================================
    class RefreshArrow extends View {
        float angle = 0f;
        Paint p1 = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint p2 = new Paint(Paint.ANTI_ALIAS_FLAG);

        public RefreshArrow(Context c) {
            super(c);
            int color = UiStyle.accent(c);
            p1.setStyle(Paint.Style.STROKE);
            p1.setColor(color);
            p1.setStrokeCap(Paint.Cap.ROUND);
            p1.setStrokeWidth(dp(2.5f));
            p2.setStyle(Paint.Style.FILL);
            p2.setColor(color);
        }

        private float dp(float v) { return UiStyle.dpf(getContext(), v); }
        void setAngle(float a) { angle = a; invalidate(); }

        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            int cx = getWidth() / 2, cy = getHeight() / 2;
            float r = Math.min(cx, cy) - dp(3.5f);
            if (r <= 1) return;
            cv.save();
            cv.rotate(angle, cx, cy);
            android.graphics.RectF o = new android.graphics.RectF(cx - r, cy - r, cx + r, cy + r);
            cv.drawArc(o, -90f, 300f, false, p1);
            double end = Math.toRadians(210), back = Math.toRadians(196);
            float ex = cx + (float) (r * Math.cos(end)), ey = cy + (float) (r * Math.sin(end));
            float bx = cx + (float) (r * Math.cos(back)), by = cy + (float) (r * Math.sin(back));
            float dx = ex - bx, dy = ey - by;
            float len = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy));
            dx /= len; dy /= len;
            float nx = -dy, ny = dx, al = r * 0.30f, half = al * 0.55f;
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(ex, ey);
            path.lineTo(ex - dx * al + nx * half, ey - dy * al + ny * half);
            path.lineTo(ex - dx * al - nx * half, ey - dy * al - ny * half);
            path.close();
            cv.drawPath(path, p2);
            cv.restore();
        }
    }

    class PullLayout extends FrameLayout {
        float downY = 0;
        boolean pulling = false;

        PullLayout(Context c) { super(c); }

        @Override public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
            int a = e.getAction();
            if (a == android.view.MotionEvent.ACTION_DOWN) { downY = e.getRawY(); pulling = false; return false; }
            if (a == android.view.MotionEvent.ACTION_MOVE) {
                if (pulling) return true;
                float dy = e.getRawY() - downY;
                if (!refreshing && dy > dp(8) && appsScroll != null && appsScroll.getScrollY() <= 0) {
                    pulling = true;
                    return true;
                }
                return false;
            }
            return super.onInterceptTouchEvent(e);
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            int a = e.getAction();
            if (a == android.view.MotionEvent.ACTION_MOVE) {
                if (pulling) {
                    float dy = Math.max(e.getRawY() - downY, 0f);
                    setPullH((int) Math.min(dy * 0.5f, lockPx));
                    appsScroll.scrollTo(0, 0);
                }
                return true;
            }
            if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                if (pulling) {
                    pulling = false;
                    if (!refreshing && getPullH() >= dp(52)) doRefreshApps();
                    else collapsePull();
                }
                return true;
            }
            return true;
        }
    }

    static class AppEntry {
        String label, pkg, act;
        Drawable icon;
        AppEntry(String l, String p, String a, Drawable ic) { label = l; pkg = p; act = a; icon = ic; }
    }
}
