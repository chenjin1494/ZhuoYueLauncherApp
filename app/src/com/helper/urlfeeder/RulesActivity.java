package com.helper.urlfeeder;

import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.InetAddress;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Apple HIG Liquid Glass editor for the system firewall's IP/host rules. */
public class RulesActivity extends LoggedActivity {
    private static final String PREFS = "pf";
    private static final String SNAP_BLACK = "rules_snap_black";
    private static final String SNAP_WHITE = "rules_snap_white";
    private static final String SNAP_TIME = "rules_snap_time";

    private final Handler ui = new Handler();
    private SharedPreferences prefs;
    private FrameLayout depthContainer;
    private FrameLayout backdropHost;
    private LinearLayout topBarWrap;
    private ScrollView scroll;
    private LinearLayout blackList;
    private LinearLayout whiteList;
    private TextView blackHeader;
    private TextView whiteHeader;
    private TextView status;
    private TextView warning;
    private View restoreButton;
    private TextView restoreLabel;
    private EditText input;
    private volatile boolean busy;

    private interface Change {
        void apply(List<String> black, List<String> white) throws Exception;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, 0);
        UiStyle.systemBars(this);
        buildUi();
        applyInsets();
        refreshRules(true);
    }

    @Override protected void onResume() {
        super.onResume();
        updateWarning();
    }

    @Override public void onBackPressed() {
        if (HgComponents.dismissTopModal(this)) return;
        super.onBackPressed();
    }

    private void buildUi() {
        depthContainer = new FrameLayout(this);
        backdropHost = new FrameLayout(this);
        backdropHost.setBackground(UiStyle.appBackground(this));

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        warning = text("", 12, UiStyle.accentAmber(this), false);
        warning.setPadding(dp(14), dp(10), dp(14), dp(10));
        warning.setBackground(UiStyle.cardDrawable(this, UiStyle.R_ROW));
        LinearLayout.LayoutParams wlp = lp(-1, -2);
        wlp.bottomMargin = dp(12);
        body.addView(warning, wlp);

        // Rule Composer Inset Card
        LinearLayout addSec = HgComponents.insetSection(this, "添加规则", null);
        LinearLayout addCard = HgComponents.sectionCard(addSec);
        addCard.setPadding(dp(14), dp(14), dp(14), dp(14));

        input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(14f);
        input.setHint("输入 IP 或主机名");
        input.setPadding(dp(14), dp(11), dp(14), dp(11));
        input.setTextColor(UiStyle.textPrimary(this));
        input.setHintTextColor(UiStyle.textTertiary(this));
        input.setBackground(UiStyle.field(this));
        Fonts.applyMono(input);
        addCard.addView(input, lp(-1, dp(46)));

        LinearLayout addBtns = new LinearLayout(this);
        addBtns.setOrientation(LinearLayout.HORIZONTAL);
        View addBlack = HgComponents.glassPillButton(this, "加入黑名单", SfIcons.MINUS,
                UiStyle.withAlpha(UiStyle.accentDanger(this), 224), Color.WHITE, null,
                loggedClick("加入黑名单", new View.OnClickListener() { public void onClick(View v) { addRule(true); } }));
        View addWhite = HgComponents.glassPillButton(this, "加入白名单", SfIcons.PLUS,
                UiStyle.withAlpha(UiStyle.accentGreen(this), 224), Color.WHITE, null,
                loggedClick("加入白名单", new View.OnClickListener() { public void onClick(View v) { addRule(false); } }));
        addBtns.addView(addBlack, new LinearLayout.LayoutParams(0, dp(42), 1f));
        LinearLayout.LayoutParams awp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        awp.leftMargin = dp(8);
        addBtns.addView(addWhite, awp);
        LinearLayout.LayoutParams ablp = lp(-1, -2);
        ablp.topMargin = dp(10);
        addCard.addView(addBtns, ablp);
        body.addView(addSec);

        // Snapshot & Preset Tools
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        LiquidGlass.GlassFrame rBtn = HgComponents.glassPillButton(this, "恢复快照", SfIcons.REFRESH,
                UiStyle.controlFill(this), UiStyle.textPrimary(this), null,
                loggedClick("恢复快照", new View.OnClickListener() { public void onClick(View v) { restoreSnapshot(); } }));
        restoreButton = rBtn;
        restoreLabel = findFirstTextView(rBtn);
        View presetBtn = HgComponents.glassPillButton(this, "上报拦截", SfIcons.SHIELD,
                UiStyle.withAlpha(UiStyle.accentBlue(this), 224), Color.WHITE, null,
                loggedClick("加入上报拦截", new View.OnClickListener() { public void onClick(View v) { addBlockingPreset(); } }));
        View clearBtn = HgComponents.glassPillButton(this, "清空", SfIcons.TRASH,
                UiStyle.withAlpha(UiStyle.accentDanger(this), 210), Color.WHITE, null,
                loggedClick("清空全部", new View.OnClickListener() { public void onClick(View v) { confirmClear(); } }));
        tools.addView(rBtn, new LinearLayout.LayoutParams(0, dp(40), 1.15f));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        pp.leftMargin = dp(8);
        tools.addView(presetBtn, pp);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(40), 0.78f);
        cp.leftMargin = dp(8);
        tools.addView(clearBtn, cp);
        LinearLayout.LayoutParams tlp = lp(-1, -2);
        tlp.topMargin = dp(12);
        body.addView(tools, tlp);

        // Black & White Sections
        LinearLayout bSec = HgComponents.insetSection(this, "阻止规则（黑名单）", null);
        blackHeader = (TextView) bSec.getChildAt(0);
        blackList = HgComponents.sectionCard(bSec);
        LinearLayout.LayoutParams bslp = lp(-1, -2);
        bslp.topMargin = dp(16);
        body.addView(bSec, bslp);

        LinearLayout wSec = HgComponents.insetSection(this, "允许规则（白名单）", null);
        whiteHeader = (TextView) wSec.getChildAt(0);
        whiteList = HgComponents.sectionCard(wSec);
        LinearLayout.LayoutParams wslp = lp(-1, -2);
        wslp.topMargin = dp(16);
        body.addView(wSec, wslp);

        scroll.addView(body, lp(-1, -2));
        backdropHost.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        depthContainer.addView(backdropHost, new FrameLayout.LayoutParams(-1, -1));

        LiquidGlass.ScrollEdgeOverlay topEdge = new LiquidGlass.ScrollEdgeOverlay(this, true);
        depthContainer.addView(topEdge, new FrameLayout.LayoutParams(-1, dp(96)));

        // Floating Liquid Glass Header
        topBarWrap = new LinearLayout(this);
        topBarWrap.setGravity(Gravity.CENTER_VERTICAL);
        topBarWrap.setPadding(dp(14), dp(8), dp(14), dp(8));

        View back = HgComponents.circularIconButton(this, SfIcons.CHEVRON_LEFT, UiStyle.textPrimary(this), backdropHost,
                loggedClick("返回", new View.OnClickListener() { public void onClick(View v) { finish(); } }));
        topBarWrap.addView(back, lp(dp(42), dp(42)));

        LiquidGlass.GlassFrame titlePill = new LiquidGlass.GlassFrame(this);
        titlePill.setCornerRadiusDp(UiStyle.R_CAPSULE);
        titlePill.setElevated(true);
        titlePill.bindBackdrop(backdropHost);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(16), dp(7), dp(16), dp(7));
        titles.addView(text("规则管理", 16, UiStyle.textPrimary(this), true));
        status = text("正在读取规则…", 11, UiStyle.textTertiary(this), false);
        Fonts.applyTabular(status);
        titles.addView(status);
        titlePill.addView(titles, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams ttlp = new LinearLayout.LayoutParams(0, -2, 1f);
        ttlp.leftMargin = dp(10);
        ttlp.rightMargin = dp(10);
        topBarWrap.addView(titlePill, ttlp);

        View refresh = HgComponents.circularIconButton(this, SfIcons.REFRESH, UiStyle.accent(this), backdropHost,
                loggedClick("刷新规则", new View.OnClickListener() { public void onClick(View v) { refreshRules(false); } }));
        topBarWrap.addView(refresh, lp(dp(42), dp(42)));

        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(-1, -2);
        hlp.gravity = Gravity.TOP;
        depthContainer.addView(topBarWrap, hlp);

        setContentView(depthContainer);
        updateWarning();
        updateSnapshotLabel();
    }

    private void applyInsets() {
        if (Build.VERSION.SDK_INT >= 20 && depthContainer != null) {
            depthContainer.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets ins) {
                    int top = ins.getSystemWindowInsetTop();
                    int bot = ins.getSystemWindowInsetBottom();
                    int topSafe = top > 0 ? top : dp(24);
                    topBarWrap.setPadding(dp(14), topSafe + dp(6), dp(14), dp(8));
                    scroll.setPadding(dp(14), topSafe + dp(70), dp(14), bot + dp(28));
                    return ins;
                }
            });
        } else {
            scroll.setPadding(dp(14), dp(76), dp(14), dp(28));
        }
    }

    private TextView findFirstTextView(android.view.ViewGroup vg) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c instanceof TextView) return (TextView) c;
            if (c instanceof android.view.ViewGroup) {
                TextView t = findFirstTextView((android.view.ViewGroup) c);
                if (t != null) return t;
            }
        }
        return null;
    }

    private void refreshRules(final boolean initial) {
        if (!beginWork("正在读取规则…")) return;
        new Thread(new Runnable() {
            public void run() {
                FwRules.Res b = FwRules.getBlackRules(RulesActivity.this);
                FwRules.Res w = FwRules.getWhiteRules(RulesActivity.this);
                if (!b.good() || !w.good()) {
                    finishWork(false, "读取失败，管控防火墙服务可能未启用");
                    audit("rules_refresh", "failure", errors(b, w));
                    return;
                }
                final List<String> black = cleanCopy(b.data);
                final List<String> white = cleanCopy(w.data);
                ui.post(new Runnable() {
                    public void run() {
                        busy = false;
                        render(black, white);
                        status.setText("已读取：黑 " + black.size() + " / 白 " + white.size());
                        updateSnapshotLabel();
                        if (!initial) Toast.makeText(RulesActivity.this, "规则已刷新", Toast.LENGTH_SHORT).show();
                    }
                });
                audit("rules_refresh", "success", "black=" + black.size() + ", white=" + white.size());
            }
        }, "rules-refresh").start();
    }

    private void addRule(final boolean black) {
        final String rule = input.getText().toString();
        String invalid = validate(rule);
        if (invalid != null) {
            input.setError(invalid);
            audit(black ? "rules_add_black" : "rules_add_white", "failure", invalid);
            return;
        }
        mutate(black ? "rules_add_black" : "rules_add_white", black ? "添加黑名单" : "添加白名单", new Change() {
            public void apply(List<String> blacks, List<String> whites) {
                List<String> target = black ? blacks : whites;
                if (!target.contains(rule)) target.add(rule);
            }
        }, new Runnable() {
            public void run() {
                input.setText("");
                try {
                    ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                            .hideSoftInputFromWindow(input.getWindowToken(), 0);
                } catch (Exception ignored) {}
            }
        });
    }

    private void deleteRule(final boolean black, final String rule) {
        mutate(black ? "rules_delete_black" : "rules_delete_white", "删除规则", new Change() {
            public void apply(List<String> blacks, List<String> whites) {
                (black ? blacks : whites).remove(rule);
            }
        }, null);
    }

    private void confirmClear() {
        new HgComponents.LiquidAlert(this, "清空全部规则", "黑名单和白名单都会被清空。操作前会保存快照，可随时恢复。")
                .addAction("清空全部", HgComponents.LiquidAlert.STYLE_DESTRUCTIVE, new Runnable() {
                    public void run() {
                        mutate("rules_clear", "清空全部", new Change() {
                            public void apply(List<String> black, List<String> white) {
                                black.clear();
                                white.clear();
                            }
                        }, null);
                    }
                })
                .addAction("取消", HgComponents.LiquidAlert.STYLE_DEFAULT, null)
                .show();
    }

    private void addBlockingPreset() {
        mutate("rules_preset", "加入上报拦截", new Change() {
            public void apply(List<String> black, List<String> white) throws Exception {
                Set<String> ips = new LinkedHashSet<String>();
                for (String host : BlockVpnService.BLOCK_HOSTS) {
                    try {
                        InetAddress[] addresses = InetAddress.getAllByName(host);
                        for (InetAddress address : addresses) ips.add(address.getHostAddress());
                    } catch (Exception ignored) {}
                }
                if (ips.isEmpty()) throw new Exception("未能解析任何拦截主机");
                for (String ip : ips) if (!black.contains(ip)) black.add(ip);
            }
        }, null);
    }

    private void restoreSnapshot() {
        if (!prefs.contains(SNAP_TIME)) {
            Toast.makeText(this, "没有可恢复的快照", Toast.LENGTH_SHORT).show();
            audit("rules_restore", "failure", "snapshot missing");
            return;
        }
        final String savedBlack = prefs.getString(SNAP_BLACK, "");
        final String savedWhite = prefs.getString(SNAP_WHITE, "");
        mutate("rules_restore", "恢复快照", new Change() {
            public void apply(List<String> black, List<String> white) {
                black.clear();
                black.addAll(FwRules.split(savedBlack));
                white.clear();
                white.addAll(FwRules.split(savedWhite));
            }
        }, null);
    }

    private void mutate(final String category, final String label, final Change change, final Runnable successUi) {
        if (!beginWork(label + "…")) return;
        new Thread(new Runnable() {
            public void run() {
                FwRules.Res oldBlackRes = FwRules.getBlackRules(RulesActivity.this);
                FwRules.Res oldWhiteRes = FwRules.getWhiteRules(RulesActivity.this);
                if (!oldBlackRes.good() || !oldWhiteRes.good()) {
                    finishWork(false, label + "失败：无法读取当前规则");
                    audit(category, "failure", "read current: " + errors(oldBlackRes, oldWhiteRes));
                    return;
                }
                List<String> oldBlack = cleanCopy(oldBlackRes.data);
                List<String> oldWhite = cleanCopy(oldWhiteRes.data);
                if (!snapshot(oldBlack, oldWhite)) {
                    finishWork(false, label + "失败：无法保存快照");
                    audit(category, "failure", "snapshot commit failed");
                    return;
                }
                List<String> nextBlack = new ArrayList<String>(oldBlack);
                List<String> nextWhite = new ArrayList<String>(oldWhite);
                try { change.apply(nextBlack, nextWhite); }
                catch (Exception e) {
                    finishWork(false, label + "失败：" + message(e));
                    audit(category, "failure", message(e));
                    return;
                }
                String failure = rebuild(nextBlack, nextWhite);
                if (failure != null) {
                    String rollback = rebuild(oldBlack, oldWhite);
                    String detail = failure + (rollback == null ? "; rolled back" : "; rollback failed: " + rollback);
                    finishWork(false, label + "失败，" + (rollback == null ? "已回退" : "回退也失败"));
                    audit(category, "failure", detail);
                    return;
                }
                final List<String> shownBlack = cleanCopy(nextBlack);
                final List<String> shownWhite = cleanCopy(nextWhite);
                ui.post(new Runnable() {
                    public void run() {
                        busy = false;
                        render(shownBlack, shownWhite);
                        status.setText(label + "完成：黑 " + shownBlack.size() + " / 白 " + shownWhite.size());
                        updateSnapshotLabel();
                        if (successUi != null) successUi.run();
                        Toast.makeText(RulesActivity.this, label + "完成", Toast.LENGTH_SHORT).show();
                    }
                });
                audit(category, "success", "black=" + shownBlack.size() + ", white=" + shownWhite.size());
            }
        }, "rules-mutate").start();
    }

    private String rebuild(List<String> black, List<String> white) {
        FwRules.Res clear = FwRules.clearIpHostRules(this);
        if (!clear.applied()) return "clear failed: " + error(clear);
        for (String rule : white) {
            FwRules.Res result = FwRules.addWhiteRule(this, rule);
            if (!result.applied()) return "white rule failed: " + rule + ": " + error(result);
        }
        for (String rule : black) {
            FwRules.Res result = FwRules.addBlackRule(this, rule);
            if (!result.applied()) return "black rule failed: " + rule + ": " + error(result);
        }
        FwRules.Res write = FwRules.writeToFile(this);
        return write.applied() ? null : "write failed: " + error(write);
    }

    private boolean snapshot(List<String> black, List<String> white) {
        return prefs.edit()
                .putString(SNAP_BLACK, FwRules.join(black))
                .putString(SNAP_WHITE, FwRules.join(white))
                .putLong(SNAP_TIME, System.currentTimeMillis())
                .commit();
    }

    private void render(List<String> black, List<String> white) {
        blackList.removeAllViews();
        whiteList.removeAllViews();
        blackHeader.setText("阻止规则（黑名单 · " + black.size() + "）");
        whiteHeader.setText("允许规则（白名单 · " + white.size() + "）");
        renderList(blackList, black, true);
        renderList(whiteList, white, false);
    }

    private void renderList(LinearLayout parent, List<String> rules, final boolean black) {
        if (rules.isEmpty()) {
            TextView empty = text("暂无规则", 13, UiStyle.textTertiary(this), false);
            empty.setPadding(dp(16), dp(14), dp(16), dp(14));
            parent.addView(empty, lp(-1, -2));
            return;
        }
        for (int i = 0; i < rules.size(); i++) {
            final String rule = rules.get(i);
            if (i > 0) HgComponents.addDivider(parent, this, 16);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(10), dp(10), dp(10));
            TextView name = new TextView(this);
            name.setText(rule);
            name.setTextSize(13.5f);
            name.setTextColor(UiStyle.textPrimary(this));
            Fonts.applyMono(name);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            View del = HgComponents.circularIconButton(this, SfIcons.TRASH, UiStyle.accentDanger(this), null,
                    loggedClick("删除 " + rule, new View.OnClickListener() {
                        public void onClick(View v) { deleteRule(black, rule); }
                    }));
            row.addView(del, lp(dp(34), dp(34)));
            parent.addView(row);
        }
    }

    private boolean beginWork(String message) {
        if (busy) { Toast.makeText(this, "请等待当前操作完成", Toast.LENGTH_SHORT).show(); return false; }
        busy = true;
        status.setText(message);
        return true;
    }

    private void finishWork(final boolean success, final String message) {
        ui.post(new Runnable() {
            public void run() {
                busy = false;
                status.setText(message);
                Toast.makeText(RulesActivity.this, message, success ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
                updateSnapshotLabel();
            }
        });
    }

    private void updateWarning() {
        boolean active = prefs.getBoolean("fw_block_zy", false);
        warning.setVisibility(active ? View.VISIBLE : View.GONE);
        warning.setText("提示：卓越防火墙拦截 fw_block_zy 正在生效，手动编辑可能影响其一键复原状态。");
    }

    private void updateSnapshotLabel() {
        long time = prefs.getLong(SNAP_TIME, 0);
        restoreButton.setEnabled(time > 0 && !busy);
        restoreButton.setAlpha(time > 0 ? 1f : 0.45f);
        if (restoreLabel != null) {
            restoreLabel.setText(time > 0
                    ? "恢复 " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(time))
                    : "恢复快照");
        }
    }

    private String validate(String value) {
        if (value == null || value.length() == 0) return "规则不能为空";
        if (value.length() > 255) return "规则不能超过 255 个字符";
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) return "规则不能包含空白字符";
        }
        return null;
    }

    private List<String> cleanCopy(List<String> source) {
        ArrayList<String> copy = new ArrayList<String>();
        if (source != null) for (String rule : source) if (rule != null && rule.length() > 0) copy.add(rule);
        return copy;
    }

    private void audit(String category, String result, String detail) {
        try { OperationLog.event(category, "RULE_ACTION", result, detail); } catch (Throwable ignored) {}
    }

    private String errors(FwRules.Res black, FwRules.Res white) {
        return "black=" + error(black) + ", white=" + error(white);
    }

    private String error(FwRules.Res result) {
        return result == null ? "null result" : (result.err == null ? "operation rejected" : result.err);
    }

    private String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private View.OnClickListener loggedClick(final String action, final View.OnClickListener listener) {
        return new View.OnClickListener() {
            public void onClick(View view) {
                OperationLog.Span span = OperationLog.begin("UI", "BUTTON_CLICK", "activity=RulesActivity action=" + action);
                try { listener.onClick(view); OperationLog.result(span, "DISPATCHED", "handler returned"); }
                catch (Throwable error) { OperationLog.fail(span, error); if (error instanceof RuntimeException) throw (RuntimeException) error; if (error instanceof Error) throw (Error) error; throw new RuntimeException(error); }
            }
        };
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) Fonts.applyUiBold(view); else Fonts.applyUi(view);
        return view;
    }

    private LinearLayout.LayoutParams lp(int width, int height) { return new LinearLayout.LayoutParams(width, height); }
    private int dp(int value) { return UiStyle.dp(this, value); }
}
