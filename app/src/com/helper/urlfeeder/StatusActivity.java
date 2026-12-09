package com.helper.urlfeeder;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full device-status overview with Apple HIG Liquid Glass chrome & privacy-safe diagnostic report actions. */
public class StatusActivity extends LoggedActivity {
    private static final int REQ_EXPORT_REPORT = 701;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayList<View> reportActions = new ArrayList<View>();
    private FrameLayout depthContainer;
    private FrameLayout backdropHost;
    private LinearLayout topBarWrap;
    private ScrollView scroll;
    private LinearLayout content;
    private TextView subtitle;
    private DiagnosticReport.Snapshot snapshot;
    private String pendingExportText;
    private boolean stopped;
    private boolean collecting;
    private int refreshGeneration;
    private int topInsetPx = 0, bottomInsetPx = 0;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) pendingExportText = state.getString("pending_export_text");
        UiStyle.systemBars(this);
        setContentView(buildContent());
        applyInsets();
        refresh();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        if (pendingExportText != null) out.putString("pending_export_text", pendingExportText);
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        stopped = true;
        refreshGeneration++;
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (HgComponents.dismissTopModal(this)) return;
        super.onBackPressed();
    }

    private View buildContent() {
        depthContainer = new FrameLayout(this);
        backdropHost = new FrameLayout(this);
        backdropHost.setBackground(UiStyle.appBackground(this));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setVerticalScrollBarEnabled(false);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        backdropHost.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        depthContainer.addView(backdropHost, new FrameLayout.LayoutParams(-1, -1));

        LiquidGlass.ScrollEdgeOverlay topEdge = new LiquidGlass.ScrollEdgeOverlay(this, true);
        depthContainer.addView(topEdge, new FrameLayout.LayoutParams(-1, dp(126)));

        // Floating Liquid Glass Header + Action Pill Bar
        topBarWrap = new LinearLayout(this);
        topBarWrap.setOrientation(LinearLayout.VERTICAL);
        topBarWrap.setPadding(dp(14), dp(8), dp(14), dp(8));

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        View back = HgComponents.circularIconButton(this, SfIcons.CHEVRON_LEFT, UiStyle.textPrimary(this), backdropHost,
                new View.OnClickListener() { public void onClick(View view) { finish(); } });
        heading.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LiquidGlass.GlassFrame titlePill = new LiquidGlass.GlassFrame(this);
        titlePill.setCornerRadiusDp(UiStyle.R_CAPSULE);
        titlePill.setElevated(true);
        titlePill.bindBackdrop(backdropHost);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(16), dp(7), dp(16), dp(7));
        TextView title = text("状态总览", 16, UiStyle.textPrimary(this), true);
        subtitle = text("正在采集设备状态…", 11, UiStyle.textTertiary(this), false);
        Fonts.applyTabular(subtitle);
        titles.addView(title);
        titles.addView(subtitle);
        titlePill.addView(titles, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = dp(10);
        heading.addView(titlePill, tlp);
        topBarWrap.addView(heading);

        HorizontalScrollView actionScroll = new HorizontalScrollView(this);
        actionScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, dp(8), 0, 0);
        View refreshAction = pillAction("刷新", SfIcons.REFRESH, "刷新状态", new View.OnClickListener() { public void onClick(View v) { refresh(); } });
        View previewAction = pillAction("预览报告", SfIcons.DOC, "预览诊断报告", new View.OnClickListener() { public void onClick(View v) { preview(); } });
        View copyAction = pillAction("复制", SfIcons.COPY, "复制诊断报告", new View.OnClickListener() { public void onClick(View v) { copy(); } });
        View exportAction = pillAction("导出", SfIcons.DOWNLOAD, "导出诊断报告", new View.OnClickListener() { public void onClick(View v) { export(); } });
        View shareAction = pillAction("分享", SfIcons.SHARE, "分享诊断报告文件", new View.OnClickListener() { public void onClick(View v) { share(); } });
        reportActions.add(refreshAction); reportActions.add(previewAction); reportActions.add(copyAction);
        reportActions.add(exportAction); reportActions.add(shareAction);
        actions.addView(refreshAction, actionParams());
        actions.addView(previewAction, actionParams());
        actions.addView(copyAction, actionParams());
        actions.addView(exportAction, actionParams());
        actions.addView(shareAction, actionParams());
        actionScroll.addView(actions);
        topBarWrap.addView(actionScroll, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(-1, -2);
        wlp.gravity = Gravity.TOP;
        depthContainer.addView(topBarWrap, wlp);
        return depthContainer;
    }

    private void applyInsets() {
        if (Build.VERSION.SDK_INT >= 20 && depthContainer != null) {
            depthContainer.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets ins) {
                    topInsetPx = ins.getSystemWindowInsetTop();
                    bottomInsetPx = ins.getSystemWindowInsetBottom();
                    int topSafe = topInsetPx > 0 ? topInsetPx : dp(24);
                    topBarWrap.setPadding(dp(14), topSafe + dp(6), dp(14), dp(8));
                    scroll.setPadding(dp(14), topSafe + dp(112), dp(14), bottomInsetPx + dp(28));
                    return ins;
                }
            });
        } else {
            scroll.setPadding(dp(14), dp(126), dp(14), dp(28));
        }
    }

    private void refresh() {
        if (collecting) return;
        collecting = true;
        final int generation = ++refreshGeneration;
        setActionsEnabled(false);
        subtitle.setText("正在采集设备状态…");
        content.removeAllViews();
        TextView loading = text("正在读取权限、服务、网络和数据状态", 13, UiStyle.textTertiary(this), false);
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(dp(12), dp(48), dp(12), dp(48));
        content.addView(loading);
        worker.execute(new Runnable() {
            public void run() {
                DiagnosticReport.Snapshot result = null;
                try { result = DiagnosticReport.collect(StatusActivity.this); } catch (Throwable ignored) {}
                final DiagnosticReport.Snapshot loaded = result;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (stopped || generation != refreshGeneration) return;
                        collecting = false;
                        setActionsEnabled(true);
                        if (loaded == null) {
                            subtitle.setText("状态采集失败");
                            content.removeAllViews();
                            TextView error = text("无法读取设备状态，请稍后重试", 13, UiStyle.accentAmber(StatusActivity.this), false);
                            error.setGravity(Gravity.CENTER);
                            error.setPadding(dp(12), dp(48), dp(12), dp(48));
                            content.addView(error);
                            return;
                        }
                        snapshot = loaded;
                        render();
                    }
                });
            }
        });
    }

    private void render() {
        content.removeAllViews();
        if (snapshot == null) return;
        subtitle.setText("正常 " + snapshot.okCount + " · 需关注 " + snapshot.warningCount + " · 共 " + snapshot.items.size() + " 项");

        LinearLayout summarySec = HgComponents.insetSection(this, null, "诊断报告不包含网址历史、剪贴板、密钥、规则正文或审计详情");
        LinearLayout summaryCard = HgComponents.sectionCard(summarySec);
        summaryCard.addView(HgComponents.groupedRow(
                this,
                snapshot.warningCount == 0 ? SfIcons.CHECK : SfIcons.WARN,
                snapshot.warningCount == 0 ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this),
                snapshot.warningCount == 0 ? "全部关键状态正常" : snapshot.warningCount + " 项状态需要关注",
                "共检测 " + snapshot.items.size() + " 项设备与服务指标",
                snapshot.warningCount == 0 ? "就绪" : "请检查",
                snapshot.warningCount == 0 ? UiStyle.accentGreen(this) : UiStyle.accentAmber(this),
                false, null));
        content.addView(summarySec);

        Map<String, List<DiagnosticReport.Item>> groups = DiagnosticReport.grouped(snapshot);
        for (Map.Entry<String, List<DiagnosticReport.Item>> entry : groups.entrySet()) {
            LinearLayout sec = HgComponents.insetSection(this, entry.getKey(), null);
            LinearLayout card = HgComponents.sectionCard(sec);
            List<DiagnosticReport.Item> items = entry.getValue();
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) HgComponents.addDivider(card, this, 56);
                DiagnosticReport.Item item = items.get(i);
                int tone = item.level == DiagnosticReport.OK ? UiStyle.accentGreen(this)
                        : (item.level == DiagnosticReport.WARN ? UiStyle.accentAmber(this) : UiStyle.textTertiary(this));
                int ic = item.level == DiagnosticReport.OK ? SfIcons.CHECK
                        : (item.level == DiagnosticReport.WARN ? SfIcons.WARN : SfIcons.INFO);
                card.addView(HgComponents.groupedRow(this, ic, tone, item.label, item.detail, item.value, tone, false, null));
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = dp(16);
            content.addView(sec, params);
        }
    }

    private void preview() {
        if (!ready()) return;
        HgComponents.LiquidSheet sheet = new HgComponents.LiquidSheet(
                this, depthContainer, "诊断报告预览", "可直接选中并复制报告全文", true);
        TextView report = new TextView(this);
        report.setText(DiagnosticReport.text(snapshot));
        report.setTextSize(12f);
        report.setTextColor(UiStyle.textSecondary(this));
        report.setTextIsSelectable(true);
        report.setLineSpacing(dp(3), 1f);
        Fonts.applyMono(report);
        sheet.body().addView(report);
        sheet.show();
    }

    private void copy() {
        if (!ready()) return;
        try {
            ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager == null) throw new IllegalStateException("clipboard unavailable");
            manager.setPrimaryClip(ClipData.newPlainText("万能转发器诊断报告", DiagnosticReport.text(snapshot)));
            Toast.makeText(this, "诊断报告已复制", Toast.LENGTH_SHORT).show();
            OperationLog.event("DIAGNOSTIC", "COPY_REPORT", "OK", "诊断报告已复制");
        } catch (Exception e) { Toast.makeText(this, "复制诊断报告失败", Toast.LENGTH_LONG).show(); }
    }

    private void export() {
        if (!ready()) return;
        if (Build.VERSION.SDK_INT < 29) {
            pendingExportText = DiagnosticReport.text(snapshot);
            try {
                Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                create.addCategory(Intent.CATEGORY_OPENABLE);
                create.setType("text/plain");
                create.putExtra(Intent.EXTRA_TITLE, DiagnosticReport.reportFileName());
                startActivityForResult(create, REQ_EXPORT_REPORT);
            } catch (Exception e) {
                pendingExportText = null;
                Toast.makeText(this, "无法打开系统文件保存器", Toast.LENGTH_LONG).show();
            }
            return;
        }
        subtitle.setText("正在导出诊断报告…");
        setActionsEnabled(false);
        final DiagnosticReport.Snapshot target = snapshot;
        worker.execute(new Runnable() {
            public void run() {
                try {
                    final String path = DiagnosticReport.export(StatusActivity.this, target);
                    OperationLog.event("DIAGNOSTIC", "EXPORT_REPORT", "OK", "path=" + path);
                    postToast("诊断报告已导出\n" + path);
                } catch (final Exception e) {
                    OperationLog.event("DIAGNOSTIC", "EXPORT_REPORT", "FAIL", OperationLog.stack(e));
                    postToast("导出失败：" + e.getClass().getSimpleName());
                }
            }
        });
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_EXPORT_REPORT) return;
        final String reportText = pendingExportText != null ? pendingExportText
                : (snapshot == null ? null : DiagnosticReport.text(snapshot));
        pendingExportText = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null || reportText == null) {
            Toast.makeText(this, "未选择导出位置", Toast.LENGTH_SHORT).show();
            return;
        }
        final Uri destination = data.getData();
        setActionsEnabled(false);
        subtitle.setText("正在写入诊断报告…");
        worker.execute(new Runnable() {
            public void run() {
                try {
                    DiagnosticReport.writeTextUri(StatusActivity.this, destination, reportText);
                    OperationLog.event("DIAGNOSTIC", "EXPORT_REPORT", "OK", "uri=" + destination);
                    postToast("诊断报告已保存到所选位置");
                } catch (Exception e) {
                    OperationLog.event("DIAGNOSTIC", "EXPORT_REPORT", "FAIL", OperationLog.stack(e));
                    postToast("导出失败：" + e.getClass().getSimpleName());
                }
            }
        });
    }

    private void share() {
        if (!ready()) return;
        setActionsEnabled(false);
        subtitle.setText("正在生成分享文件…");
        final DiagnosticReport.Snapshot target = snapshot;
        worker.execute(new Runnable() {
            public void run() {
                try {
                    final File file = DiagnosticReport.writeCache(StatusActivity.this, target);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (stopped) return;
                            setActionsEnabled(true);
                            restoreSubtitle();
                            try {
                                Uri uri = Uri.parse("content://" + ApkProvider.AUTHORITY + "/" + file.getName());
                                Intent send = new Intent(Intent.ACTION_SEND);
                                send.setType("text/plain");
                                send.putExtra(Intent.EXTRA_STREAM, uri);
                                send.putExtra(Intent.EXTRA_SUBJECT, "万能转发器诊断报告");
                                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                send.setClipData(ClipData.newRawUri("诊断报告", uri));
                                startActivity(Intent.createChooser(send, "分享诊断报告"));
                                OperationLog.event("DIAGNOSTIC", "SHARE_REPORT", "OK", "uri=" + uri);
                            } catch (Exception e) { Toast.makeText(StatusActivity.this, "无法打开分享面板", Toast.LENGTH_LONG).show(); }
                        }
                    });
                } catch (Exception e) { postToast("生成分享文件失败"); }
            }
        });
    }

    private boolean ready() {
        if (snapshot != null && !collecting) return true;
        Toast.makeText(this, "状态尚未采集完成", Toast.LENGTH_SHORT).show();
        return false;
    }

    private void setActionsEnabled(boolean enabled) {
        for (View button : reportActions) {
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : 0.45f);
        }
    }

    private void restoreSubtitle() {
        if (snapshot != null) {
            subtitle.setText("正常 " + snapshot.okCount + " · 需关注 " + snapshot.warningCount + " · 共 " + snapshot.items.size() + " 项");
        }
    }

    private void postToast(final String message) {
        runOnUiThread(new Runnable() {
            public void run() {
                if (stopped) return;
                setActionsEnabled(true);
                Toast.makeText(StatusActivity.this, message, Toast.LENGTH_LONG).show();
                restoreSubtitle();
            }
        });
    }

    private View pillAction(String label, int icon, final String description, final View.OnClickListener listener) {
        return HgComponents.compactGlassPillButton(this, label, icon, 0, UiStyle.textPrimary(this), backdropHost,
                new View.OnClickListener() {
                    public void onClick(View view) {
                        OperationLog.Span span = OperationLog.begin("UI", "BUTTON_CLICK", "activity=StatusActivity action=" + description);
                        try { listener.onClick(view); OperationLog.result(span, "DISPATCHED", "handler returned"); }
                        catch (Throwable error) { OperationLog.fail(span, error); if (error instanceof RuntimeException) throw (RuntimeException) error; if (error instanceof Error) throw (Error) error; throw new RuntimeException(error); }
                    }
                });
    }

    private LinearLayout.LayoutParams actionParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(38));
        params.rightMargin = dp(8);
        return params;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) Fonts.applyUiBold(view); else Fonts.applyUi(view);
        return view;
    }

    private int dp(int value) { return UiStyle.dp(this, value); }
}
