package com.helper.urlfeeder;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Apple HIG Liquid Glass viewer and export utility for {@link AuditLog}. */
public class AuditActivity extends LoggedActivity {
    private static final int MAX_RECORDS = 5000;
    private static final String ALL = "全部分类";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayList<AuditLog.Entry> entries = new ArrayList<AuditLog.Entry>();
    private final ArrayList<AuditLog.Entry> visible = new ArrayList<AuditLog.Entry>();

    private FrameLayout depthContainer;
    private FrameLayout backdropHost;
    private LinearLayout topBarWrap;
    private ScrollView scroll;
    private Spinner category;
    private EditText search;
    private TextView body;
    private TextView subtitle;
    private boolean stopped;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiStyle.systemBars(this);
        setContentView(buildContent());
        applyInsets();
        load();
    }

    @Override protected void onDestroy() {
        stopped = true;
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

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);

        TextView privacy = text("完整 URL 可能含查询凭据/令牌；命令输出可能含系统数据，分享前请检查。", 11.5f, UiStyle.accentAmber(this), false);
        privacy.setPadding(dp(4), 0, dp(4), dp(10));
        inner.addView(privacy);

        LinearLayout logCard = new LinearLayout(this);
        logCard.setOrientation(LinearLayout.VERTICAL);
        logCard.setBackground(UiStyle.cardDrawable(this, UiStyle.R_CARD));
        body = new TextView(this);
        body.setTextSize(12f);
        body.setTextColor(UiStyle.textSecondary(this));
        body.setTextIsSelectable(true);
        body.setGravity(Gravity.TOP | Gravity.START);
        body.setLineSpacing(UiStyle.dpf(this, 2.5f), 1f);
        body.setPadding(dp(14), dp(14), dp(14), dp(18));
        Fonts.applyMono(body);
        logCard.addView(body, new LinearLayout.LayoutParams(-1, -2));
        inner.addView(logCard, new LinearLayout.LayoutParams(-1, -2));

        scroll.addView(inner, new ScrollView.LayoutParams(-1, -2));
        backdropHost.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        depthContainer.addView(backdropHost, new FrameLayout.LayoutParams(-1, -1));

        LiquidGlass.ScrollEdgeOverlay topEdge = new LiquidGlass.ScrollEdgeOverlay(this, true);
        depthContainer.addView(topEdge, new FrameLayout.LayoutParams(-1, dp(170)));

        // Floating Liquid Glass Top Chrome: Header + Actions + Filter/Search Capsules
        topBarWrap = new LinearLayout(this);
        topBarWrap.setOrientation(LinearLayout.VERTICAL);
        topBarWrap.setPadding(dp(14), dp(8), dp(14), dp(8));

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        View back = HgComponents.circularIconButton(this, SfIcons.CHEVRON_LEFT, UiStyle.textPrimary(this), backdropHost,
                loggedClick("返回", new View.OnClickListener() { public void onClick(View view) { finish(); } }));
        heading.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LiquidGlass.GlassFrame titlePill = new LiquidGlass.GlassFrame(this);
        titlePill.setCornerRadiusDp(UiStyle.R_CAPSULE);
        titlePill.setElevated(true);
        titlePill.bindBackdrop(backdropHost);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(16), dp(7), dp(16), dp(7));
        titles.addView(text("完整操作日志", 16f, UiStyle.textPrimary(this), true));
        subtitle = text("正在读取…", 11f, UiStyle.textTertiary(this), false);
        Fonts.applyTabular(subtitle);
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
        actions.setPadding(0, dp(8), 0, dp(8));
        actions.addView(pillAction("刷新", SfIcons.REFRESH, 0, UiStyle.textPrimary(this), "刷新",
                new View.OnClickListener() { public void onClick(View view) { load(); } }), actionParams());
        actions.addView(pillAction("复制", SfIcons.COPY, 0, UiStyle.textPrimary(this), "复制当前结果",
                new View.OnClickListener() { public void onClick(View view) { copyVisible(); } }), actionParams());
        actions.addView(pillAction("导出", SfIcons.DOWNLOAD, 0, UiStyle.textPrimary(this), "导出日志",
                new View.OnClickListener() { public void onClick(View view) { exportLog(); } }), actionParams());
        actions.addView(pillAction("清空", SfIcons.TRASH, UiStyle.withAlpha(UiStyle.accentDanger(this), 215), Color.WHITE, "清空日志",
                new View.OnClickListener() { public void onClick(View view) { confirmClear(); } }), actionParams());
        actionScroll.addView(actions);
        topBarWrap.addView(actionScroll, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout filters = new LinearLayout(this);
        filters.setGravity(Gravity.CENTER_VERTICAL);

        LiquidGlass.GlassFrame catWrap = new LiquidGlass.GlassFrame(this);
        catWrap.setCornerRadiusDp(UiStyle.R_CAPSULE);
        catWrap.setElevated(true);
        catWrap.bindBackdrop(backdropHost);
        category = new Spinner(this);
        category.setBackground(null);
        category.setPadding(dp(10), 0, dp(8), 0);
        category.setAdapter(new CategoryAdapter(singleton(ALL)));
        category.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { render(); }
            public void onNothingSelected(AdapterView<?> parent) { render(); }
        });
        catWrap.addView(category, new FrameLayout.LayoutParams(-1, dp(42)));
        filters.addView(catWrap, new LinearLayout.LayoutParams(0, dp(42), 0.38f));

        LiquidGlass.GlassFrame searchWrap = new LiquidGlass.GlassFrame(this);
        searchWrap.setCornerRadiusDp(UiStyle.R_CAPSULE);
        searchWrap.setElevated(true);
        searchWrap.bindBackdrop(backdropHost);
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(dp(12), 0, dp(10), 0);
        searchRow.addView(SfIcons.view(this, SfIcons.SEARCH, UiStyle.textTertiary(this), 16),
                new LinearLayout.LayoutParams(dp(18), dp(18)));
        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("搜索日志");
        search.setBackground(null);
        search.setHintTextColor(UiStyle.textTertiary(this));
        search.setTextColor(UiStyle.textPrimary(this));
        search.setTextSize(13f);
        search.setPadding(dp(8), 0, dp(4), 0);
        Fonts.applyUi(search);
        searchRow.addView(search, new LinearLayout.LayoutParams(0, dp(42), 1f));
        searchWrap.addView(searchRow, new FrameLayout.LayoutParams(-1, dp(42)));

        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(0, dp(42), 0.62f);
        searchParams.leftMargin = dp(8);
        filters.addView(searchWrap, searchParams);
        topBarWrap.addView(filters, new LinearLayout.LayoutParams(-1, -2));

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { render(); }
            public void afterTextChanged(Editable s) {}
        });

        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(-1, -2);
        hlp.gravity = Gravity.TOP;
        depthContainer.addView(topBarWrap, hlp);
        return depthContainer;
    }

    private void applyInsets() {
        if (Build.VERSION.SDK_INT >= 20 && depthContainer != null) {
            depthContainer.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets ins) {
                    int top = ins.getSystemWindowInsetTop();
                    int bot = ins.getSystemWindowInsetBottom();
                    int topSafe = top > 0 ? top : dp(24);
                    topBarWrap.setPadding(dp(14), topSafe + dp(6), dp(14), dp(8));
                    scroll.setPadding(dp(14), topSafe + dp(164), dp(14), bot + dp(28));
                    return ins;
                }
            });
        } else {
            scroll.setPadding(dp(14), dp(172), dp(14), dp(28));
        }
    }

    private void load() {
        subtitle.setText("正在读取…");
        worker.execute(new Runnable() {
            public void run() {
                final List<AuditLog.Entry> loaded = AuditLog.read(AuditActivity.this, MAX_RECORDS);
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (stopped) return;
                        entries.clear();
                        entries.addAll(loaded);
                        rebuildCategories();
                        render();
                    }
                });
            }
        });
    }

    private void rebuildCategories() {
        String selected = category.getSelectedItem() == null ? ALL : category.getSelectedItem().toString();
        ArrayList<String> values = new ArrayList<String>();
        values.add(ALL);
        Set<String> found = AuditLog.categories(entries);
        for (String value : found) if (value.length() > 0) values.add(value);
        category.setAdapter(new CategoryAdapter(values));
        int position = values.indexOf(selected);
        category.setSelection(position < 0 ? 0 : position);
    }

    private void render() {
        if (body == null || category == null || search == null) return;
        String selected = category.getSelectedItem() == null ? ALL : category.getSelectedItem().toString();
        String needle = search.getText().toString().trim().toLowerCase(Locale.getDefault());
        visible.clear();
        StringBuilder output = new StringBuilder();
        for (AuditLog.Entry entry : entries) {
            if (!ALL.equals(selected) && !selected.equals(entry.category)) continue;
            String haystack = (entry.category + "\n" + entry.action + "\n" + entry.result + "\n"
                    + entry.thread + "\n" + entry.durationMs + "\n" + entry.detail)
                    .toLowerCase(Locale.getDefault());
            if (needle.length() > 0 && !haystack.contains(needle)) continue;
            visible.add(entry);
            if (output.length() > 0) output.append("\n────────────────────────\n");
            output.append(entry.displayText());
        }
        body.setText(output.length() == 0 ? "没有匹配的审计记录" : output.toString());
        subtitle.setText("显示 " + visible.size() + " 条 · 共读取 " + entries.size() + " 条");
    }

    private void copyVisible() {
        if (visible.isEmpty()) { toast("没有可复制的记录"); return; }
        StringBuilder text = new StringBuilder();
        for (AuditLog.Entry entry : visible) {
            if (text.length() > 0) text.append("\n\n");
            text.append(entry.displayText());
        }
        ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager == null) { toast("剪贴板不可用"); return; }
        manager.setPrimaryClip(ClipData.newPlainText("operation log", text));
        OperationLog.event("LOG", "COPY_VISIBLE", "OK", "records=" + visible.size());
        toast("已复制 " + visible.size() + " 条记录");
    }

    private void exportLog() {
        subtitle.setText("正在导出…");
        worker.execute(new Runnable() {
            public void run() {
                String location = null;
                String error = null;
                try { location = AuditLog.export(AuditActivity.this); OperationLog.event("LOG", "EXPORT", "OK", "location=" + location); }
                catch (Exception e) { error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); OperationLog.event("LOG", "EXPORT", "FAIL", OperationLog.stack(e)); }
                final String finalLocation = location;
                final String finalError = error;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (stopped) return;
                        render();
                        if (finalError == null) toast("已导出到\n" + finalLocation);
                        else toast("导出失败: " + finalError);
                    }
                });
            }
        });
    }

    private void confirmClear() {
        new HgComponents.LiquidAlert(this, "清空审计日志？", "此操作无法撤销，建议先导出需要保留的记录。")
                .addAction("清空日志", HgComponents.LiquidAlert.STYLE_DESTRUCTIVE, new Runnable() {
                    public void run() { clearLog(); }
                })
                .addAction("取消", HgComponents.LiquidAlert.STYLE_DEFAULT, null)
                .show();
    }

    private void clearLog() {
        subtitle.setText("正在清空…");
        worker.execute(new Runnable() {
            public void run() {
                final boolean cleared = AuditLog.clear(AuditActivity.this);
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (stopped) return;
                        if (cleared) {
                            OperationLog.event("LOG", "CLEAR", "OK", "previous records removed");
                            load();
                            toast("操作日志已清空，已保留本次清空记录");
                        } else {
                            OperationLog.event("LOG", "CLEAR", "FAIL", "AuditLog.clear returned false");
                            render();
                            toast("清空失败");
                        }
                    }
                });
            }
        });
    }

    private View pillAction(String label, int icon, int fill, int color, final String description, final View.OnClickListener listener) {
        return HgComponents.compactGlassPillButton(this, label, icon, fill, color, backdropHost, loggedClick(description, listener));
    }

    private View.OnClickListener loggedClick(final String action, final View.OnClickListener listener) {
        return new View.OnClickListener() {
            public void onClick(View view) {
                OperationLog.Span span = OperationLog.begin("UI", "BUTTON_CLICK", "activity=AuditActivity action=" + action);
                try { listener.onClick(view); OperationLog.result(span, "DISPATCHED", "handler returned"); }
                catch (Throwable error) { OperationLog.fail(span, error); if (error instanceof RuntimeException) throw (RuntimeException) error; if (error instanceof Error) throw (Error) error; throw new RuntimeException(error); }
            }
        };
    }

    private LinearLayout.LayoutParams actionParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(38));
        params.rightMargin = dp(8);
        return params;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) Fonts.applyUiBold(view); else Fonts.applyUi(view);
        return view;
    }

    private ArrayList<String> singleton(String value) {
        ArrayList<String> values = new ArrayList<String>();
        values.add(value);
        return values;
    }

    private int dp(int value) { return UiStyle.dp(this, value); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    private final class CategoryAdapter extends ArrayAdapter<String> {
        CategoryAdapter(List<String> values) {
            super(AuditActivity.this, android.R.layout.simple_spinner_item, values);
        }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            return categoryView(position, convertView, false);
        }

        @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
            return categoryView(position, convertView, true);
        }

        private View categoryView(int position, View convertView, boolean dropdown) {
            TextView view = convertView instanceof TextView ? (TextView) convertView : new TextView(AuditActivity.this);
            view.setText(getItem(position));
            view.setTextColor(UiStyle.textPrimary(AuditActivity.this));
            view.setTextSize(12.5f);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(dp(12), 0, dp(12), 0);
            view.setSingleLine(true);
            view.setEllipsize(TextUtils.TruncateAt.END);
            view.setBackgroundColor(dropdown ? UiStyle.groupSurfaceElevated(AuditActivity.this) : Color.TRANSPARENT);
            view.setMinHeight(dp(44));
            Fonts.applyUi(view);
            return view;
        }
    }
}
