package io.leaf.bills;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SamplerActivity extends Activity {
    private static final int EXPORT = 40;
    private static final int STATUS_PERMISSION = 41;
    private static final int FOREGROUND_PERMISSION = 42;
    private static final ExecutorService FILES = Executors.newSingleThreadExecutor();
    private final List<Sample> filtered = new ArrayList<>();
    private final Rows rows = new Rows();
    private final Runnable reload = this::load;
    private final SimpleDateFormat clock = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA);
    private List<Sample> all = Collections.emptyList(), pending;
    private SamplerStore store;
    private Theme t;
    private BackgroundPanel background;
    private TextView status, help, toggle, snapshot, permission, tally, choose, find, export, empty;
    private String source = "", query = "";
    private boolean visible, scheduled, loading, refreshAgain, failed;

    // User text and the frozen export selection stay in memory, never in saved instance state.
    private static final class Selection {
        String source, query;
        List<Sample> pending;
    }

    @Override public Object onRetainNonConfigurationInstance() {
        Selection state = new Selection();
        state.source = source;
        state.query = query;
        state.pending = pending;
        return state;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        store = SamplerStore.get(this);
        Selection selection = (Selection)getLastNonConfigurationInstance();
        if (selection != null) {
            source = selection.source;
            query = selection.query;
            pending = selection.pending;
        }
        t = Theme.of(Theme.isDark(this, Theme.FOLLOW));
        ListView list = new ListView(this);
        list.setBackgroundColor(t.bg);
        list.setDivider(new ColorDrawable(t.bg));
        list.setDividerHeight(dp(8));
        list.setItemsCanFocus(true);
        list.setPadding(dp(16), dp(8), dp(16), dp(24));
        if (Build.VERSION.SDK_INT >= 35) {
            list.setOnApplyWindowInsetsListener((v, in) -> {
                Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(dp(16) + bars.left, dp(8) + bars.top, dp(16) + bars.right, dp(24) + bars.bottom);
                return in;
            });
        }
        list.addHeaderView(header(), null, false);
        empty = label("正在读取本机样本…", 14, t.sub, false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(12), dp(32), dp(12), dp(32));
        list.addFooterView(empty, null, false);
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, view, at, id) -> {
            Object item = parent.getItemAtPosition(at);
            if (item instanceof Sample) detail((Sample)item);
        });
        setContentView(list);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private LinearLayout box(boolean horizontal) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (horizontal) l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private void stretch(LinearLayout row, View v) {
        row.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void gap(LinearLayout view, int size) {
        view.addView(new Space(this), dp(size), dp(size));
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLineSpacing(dp(2), 1);
        return v;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private TextView action(String title, int fg, int bg, Runnable run) {
        Button b = new Button(this, null, 0);
        b.setText(title);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinimumHeight(dp(48));
        b.setMinWidth(dp(64));
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setSingleLine();
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(t.ripple), rounded(bg, 14), rounded(0xffffffff, 14)));
        b.setOnClickListener(v -> run.run());
        return b;
    }

    private LinearLayout header() {
        LinearLayout head = box(false), line = box(true);
        TextView title = label("青叶通知采样", 23, t.ink, true);
        TextView running = action("后台运行", t.tintInk, t.tint, this::backgroundPanel);
        TextView guide = action("使用说明", t.tintInk, 0, this::instructions);
        Configuration config = getResources().getConfiguration();
        if (config.screenWidthDp < 80 + 250 * config.fontScale) {
            head.addView(title);
            gap(head, 6);
            stretch(line, running);
            stretch(line, guide);
        } else {
            stretch(line, title);
            line.addView(running);
            line.addView(guide);
        }
        head.addView(line);
        gap(head, 10);
        LinearLayout card = box(false);
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{t.heroStart, t.heroEnd});
        gradient.setCornerRadius(dp(22));
        card.setBackground(gradient);
        card.setPadding(dp(18), dp(12), dp(18), dp(16));
        line = box(true);
        status = label("", 18, t.heroInk, true);
        stretch(line, status);
        permission = action("管理权限", t.heroLime, t.heroPill, this::permission);
        line.addView(permission);
        card.addView(line);
        gap(card, 4);
        help = label("", 13, t.heroSub, false);
        card.addView(help);
        gap(card, 14);
        line = box(true);
        toggle = action("", 0xff124438, t.heroLime, this::toggle);
        snapshot = action("采集当前通知", t.heroInk, t.heroPill, this::snapshot);
        stretch(line, toggle);
        gap(line, 10);
        stretch(line, snapshot);
        card.addView(line);
        head.addView(card);
        gap(head, 12);
        line = box(true);
        tally = label("本机样本", 17, t.ink, true);
        stretch(line, tally);
        export = action("导出", t.tintInk, 0, () -> preview(filtered));
        line.addView(export);
        line.addView(action("清空", t.danger, 0, () -> confirm("暂停并清空？",
            "删除本机全部样本和加密密钥，包括筛选之外的记录。已导出的文件需单独删除。", "暂停并清空",
            () -> { source = query = ""; store.erase(null); })));
        head.addView(line);
        line = box(true);
        choose = action("全部应用 ▾", t.tintInk, t.tint, this::chooseApp);
        find = action("搜索关键词", t.sub, t.surface, this::search);
        stretch(line, choose);
        gap(line, 8);
        stretch(line, find);
        head.addView(line);
        gap(head, 6);
        return head;
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        SamplerHealth.check(this);
        store.observer = this::changed;
        changed();
    }

    @Override protected void onResume() {
        super.onResume();
        if (background != null) background.refresh();
    }

    @Override protected void onStop() {
        visible = scheduled = false;
        store.observer = null;
        SamplerStore.UI.removeCallbacks(reload);
        all = Collections.emptyList();
        filtered.clear();
        rows.notifyDataSetChanged();
        super.onStop();
    }

    private void changed() {
        boolean access = store.allowed(), active = store.enabled(), ready = SamplerListener.connected() && access;
        status.setText(failed || store.failed() ? "本机存储异常" : !access ? "未授权通知访问" :
            !active ? "采集已暂停" : !ready ? "等待系统连接" :
            SamplerForeground.session() != null ? "正在前台采集" : "正在采集");
        help.setText(failed || store.failed() ? "请检查可用空间和本机密钥，退出后重试。清空将永久删除全部样本。" :
            !access ? "先在系统设置中允许「青叶通知采样」访问通知，再回来开始采集。" :
            active && !ready ? "点「后台运行」检查连接。恢复后会尝试补采仍在通知栏的通知。" :
            active ? "在后台接收新通知和更新。仅在本机加密保留最近 " + SamplerStore.LIMIT + " 条。" :
            "开始后接收所有应用的通知。仅本机加密保存，不联网，不写入账本。");
        permission.setVisibility(access || active ? View.VISIBLE : View.GONE);
        toggle.setText(active ? "暂停采集" : access ? "开始采集" : "授权通知访问");
        snapshot.setEnabled(active && ready);
        snapshot.setAlpha(snapshot.isEnabled() ? 1f : .55f);
        if (background != null) background.timeline(access, active, ready);
        if (loading) refreshAgain = true;
        else if (!scheduled) {
            scheduled = true;
            SamplerStore.UI.postDelayed(reload, 120);
        }
    }

    private void load() {
        scheduled = false;
        loading = true;
        refreshAgain = false;
        List<Sample> cache = all;
        SamplerStore.IO.execute(() -> {
            try {
                List<Sample> result = store.load(cache);
                SamplerStore.UI.post(() -> loaded(result));
            } catch (Exception e) {
                SamplerStore.UI.post(() -> loaded(null));
            }
        });
    }

    private void loaded(List<Sample> data) {
        loading = false;
        if (!visible) return;
        boolean previous = failed;
        failed = data == null;
        all = failed ? Collections.emptyList() : data;
        filter();
        if (previous != failed || refreshAgain) changed();
    }

    private void filter() {
        filtered.clear();
        String name = source;
        for (Sample sample : all) {
            if (source.equals(sample.pkg)) name = sample.app;
            if (sample.matches(source, query)) filtered.add(sample);
        }
        choose.setText((source.isEmpty() ? "全部应用" : name) + " ▾");
        find.setText(query.isEmpty() ? "搜索关键词" : "搜索 · " + query);
        tally.setText("本机样本  " + filtered.size() + (source.isEmpty() && query.isEmpty() ? "" : " / " + all.size()));
        export.setEnabled(!filtered.isEmpty());
        export.setAlpha(export.isEnabled() ? 1f : .45f);
        empty.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText(failed ? "样本读取失败" : !source.isEmpty() || !query.isEmpty() ? "没有匹配的样本，试试清除筛选" :
            store.enabled() ? "等待新通知，也可以点「采集当前通知」" : "暂无样本\n采集后，点任意通知查看字段和识别结果");
        rows.notifyDataSetChanged();
    }

    private final class Rows extends BaseAdapter {
        public int getCount() { return filtered.size(); }
        public Sample getItem(int at) { return filtered.get(at); }
        public long getItemId(int at) { return getItem(at).row; }
        public View getView(int at, View recycled, ViewGroup parent) {
            Sample sample = getItem(at);
            LinearLayout cell = (LinearLayout)recycled;
            if (cell == null) {
                cell = box(false);
                cell.setBackground(rounded(t.surface, 16));
                cell.setPadding(dp(16), dp(13), dp(16), dp(14));
                LinearLayout top = box(true);
                TextView app = label("", 14, t.tintInk, true);
                app.setSingleLine();
                app.setEllipsize(TextUtils.TruncateAt.END);
                stretch(top, app);
                top.addView(label("", 12, t.sub, false));
                cell.addView(top);
                gap(cell, 6);
                TextView body = label("", 15, t.ink, false);
                body.setMaxLines(2);
                body.setEllipsize(TextUtils.TruncateAt.END);
                cell.addView(body);
            }
            LinearLayout top = (LinearLayout)cell.getChildAt(0);
            ((TextView)top.getChildAt(0)).setText(sample.app);
            ((TextView)top.getChildAt(1)).setText(eventName(sample, false) + " · " + clock.format(new Date(sample.received)));
            String body = !sample.text.isEmpty() ? sample.text : !sample.big.isEmpty() ? sample.big : sample.extra;
            String combined = (sample.title + "  " + body).trim();
            ((TextView)cell.getChildAt(2)).setText(sample.hidden ? "敏感通知 · 文字已隐藏" :
                sample.unreadable ? "字段读取失败" : combined.isEmpty() ? "未提供可读文字" : combined);
            return cell;
        }
    }

    private void show(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private void confirm(String title, String message, String yes, Runnable action) {
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton("取消", null).setPositiveButton(yes, (d, i) -> action.run()));
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private void instructions() {
        show(new AlertDialog.Builder(this).setTitle("采集与使用")
            .setMessage("1　授权通知访问后点「开始采集」。离开页面后仍会在后台采集，手机重启后会尝试恢复。可随时暂停或在系统设置撤销权限。\n\n"
                + "2　点「后台运行」检查连接。可开启「前台采集」，在通知栏查看本次实时入库条数和时间。断开后会尝试重连，并补采仍在通知栏的漏接通知。已消失的通知和系统隐藏的文字无法找回。"
                + "通知更新会单独记录。「采集当前通知」会手动保存快照，可能与已有样本重复。\n\n"
                + "3　按应用或关键词查找，点一条查看本机原文与账本规则的模拟结果。筛选只影响显示和导出。可单条删除或暂停并清空。\n\n"
                + "4　导出前请逐条核对脱敏预览。JSONL 文件未加密，建议只保存在本地，用完即删。")
            .setPositiveButton("知道了", null));
    }

    private void permission() {
        openSettings(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            "请在系统设置搜索「通知使用权」，选择「青叶通知采样」。");
    }

    private void openSettings(Intent intent, String fallback) {
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            toast(fallback);
        }
    }

    private void backgroundPanel() {
        background = new BackgroundPanel();
        background.open();
    }

    private final class BackgroundPanel {
        final TextView connection = label("", 15, t.tintInk, true);
        final TextView times = label("", 13, t.ink, false);
        final TextView power = label("", 14, t.ink, false);
        final TextView note = label("", 13, t.sub, false);
        final Switch foreground = new Switch(SamplerActivity.this);
        final Switch showStatus = new Switch(SamplerActivity.this);
        final SimpleDateFormat stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA);
        boolean binding;

        void open() {
            SamplerActivity app = SamplerActivity.this;
            LinearLayout pane = box(false);
            pane.setPadding(dp(20), dp(8), dp(20), dp(4));
            LinearLayout top = box(true);
            stretch(top, connection);
            top.addView(action("立即检查", t.tintInk, t.tint, () -> {
                SamplerHealth.check(app);
                refresh();
                toast(!store.allowed() ? "请先授权通知访问" : !store.enabled() ? "采集已暂停" :
                    SamplerListener.connected() ? "系统已连接" : "正在等待系统连接");
            }));
            pane.addView(top);
            foreground.setText("前台采集");
            foreground.setTextColor(t.ink);
            foreground.setTextSize(16);
            foreground.setMinimumHeight(dp(48));
            foreground.setOnCheckedChangeListener((v, checked) -> {
                if (!binding) toggleNotification(FOREGROUND_PERMISSION, checked);
            });
            pane.addView(foreground);
            pane.addView(label("先开始采集。开启后在通知栏看本次实时入库条数和时间，可直接暂停。仅本次运行有效，可能增加耗电。关闭开关回到普通采集。", 13, t.sub, false));
            gap(pane, 8);
            times.setLineSpacing(dp(5), 1);
            pane.addView(times);
            gap(pane, 8);
            pane.addView(label("采集时计划每 " + Recovery.PERIOD / 60_000 + " 分钟检查一次，系统可能延后执行。申请重连后仍需等待系统连接。", 13, t.sub, false));

            LinearLayout row = box(true);
            showStatus.setText("状态通知");
            showStatus.setTextColor(t.ink);
            showStatus.setTextSize(15);
            showStatus.setSwitchPadding(dp(6));
            showStatus.setMinimumHeight(dp(48));
            showStatus.setOnCheckedChangeListener((v, checked) -> {
                if (!binding) toggleNotification(STATUS_PERMISSION, checked);
            });
            stretch(row, showStatus);
            row.addView(action("通知设置", t.tintInk, 0, () ->
                openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()), "请在系统设置中查找本应用的通知设置。")));
            pane.addView(row);
            pane.addView(note);
            gap(pane, 16);
            pane.addView(label("系统省电设置", 15, t.ink, true));
            gap(pane, 6);
            pane.addView(power);
            gap(pane, 8);
            row = box(true);
            stretch(row, action("应用详情", t.tintInk, t.tint, () ->
                openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())), "请在系统应用管理中选择「青叶通知采样」。")));
            gap(row, 8);
            stretch(row, action("电池优化", t.tintInk, t.tint, () ->
                openSettings(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    "请在系统设置中搜索「电池优化」。")));
            pane.addView(row);
            gap(pane, 8);
            String tip = "vivo".equalsIgnoreCase(Build.MANUFACTURER)
                ? "vivo 一键清理前，先在最近任务中锁定本工具，确认卡片有小锁。可在设置中搜索「后台耗电管理」「自启动」，仅对本工具放宽限制。"
                : "若一键清理后经常漏采，可在最近任务中锁定本工具，并按机型允许后台运行和自启动。";
            pane.addView(label(tip + "放宽限制可能增加耗电。\n\n"
                + "请勿「强行停止」。若已强行停止，请重新打开本工具。断开期间已消失的通知无法补采。", 13, t.sub, false));
            ScrollView scroll = new ScrollView(app);
            scroll.addView(pane);
            refresh();
            show(new AlertDialog.Builder(app).setTitle("后台运行").setView(scroll)
                .setOnDismissListener(d -> background = null).setPositiveButton("完成", null));
        }

        String last(String key) {
            long value = SamplerHealth.last(SamplerActivity.this, key);
            return value > 0 ? stamp.format(new Date(value)) : "暂无记录";
        }

        void timeline(boolean access, boolean active, boolean ready) {
            connection.setText(!access ? "未授权通知访问" : (ready ? "系统已连接" : "系统未连接")
                + (active ? "" : "\n采集已暂停"));
            connection.setTextColor(ready ? t.tintInk : t.warn);
            binding = true;
            foreground.setEnabled(access && active);
            foreground.setChecked(SamplerForeground.session() != null);
            showStatus.setEnabled(!foreground.isChecked());
            binding = false;
            times.setText("实时入库　" + last("posted") + "\n最近补采　" + last("recovered")
                + "\n最近连接　" + last("connected") + "\n最近断开　" + last("disconnected")
                + "\n申请重连　" + last("requested")
                + "\n最近检查　" + last("checked")
                + "\n定时执行　" + last("periodic")
                + "\n定时检查　" + (SamplerHealth.scheduled(SamplerActivity.this) ? "已安排" : "未安排"));
        }

        void refresh() {
            boolean access = store.allowed();
            timeline(access, store.enabled(), access && SamplerListener.connected());
            String restriction = "无法读取", optimization = "无法读取";
            try {
                restriction = getSystemService(ActivityManager.class).isBackgroundRestricted() ? "已开启" : "未开启";
            } catch (RuntimeException unavailable) {}
            try {
                optimization = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())
                    ? "已豁免" : "未豁免";
            } catch (RuntimeException unavailable) {}
            power.setText("后台限制　" + restriction + "\n电池优化　" + optimization);
            refreshStatus();
        }

        void refreshStatus() {
            boolean enabled = SamplerStatus.enabled(SamplerActivity.this);
            binding = true;
            showStatus.setChecked(enabled);
            binding = false;
            boolean blocked = enabled && !SamplerStatus.available(SamplerActivity.this);
            note.setTextColor(blocked ? t.warn : t.sub);
            note.setText(blocked ? "系统未允许显示。请在「通知设置」中检查应用通知和「采集状态」频道。采集不受影响。"
                : "仅普通模式下显示上次确认的连接状态，可能延迟。前台采集时只显示实时计数通知。两种通知都不含样本内容。");
        }
    }

    private void toggleNotification(int request, boolean enable) {
        if (enable && Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            background.refresh();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, request);
            return;
        }
        if (request == STATUS_PERMISSION) {
            SamplerStatus.setEnabled(this, enable);
        } else if (!enable) {
            stopService(new Intent(this, SamplerForeground.class));
        } else if (!visible || !store.enabled() || !store.allowed()) {
            toast("请先在工具内开始采集。");
        } else if (!SamplerStatus.available(this)) {
            toast("请在「通知设置」允许应用通知及「采集状态」频道。");
        } else {
            try {
                // The activity is visible. Validate again in the service before promotion,
                // so a pause or permission change can safely cancel a pending start.
                if (startService(new Intent(this, SamplerForeground.class)) != null) return;
                toast("前台采集未启动，请稍后重试。");
            } catch (RuntimeException rejected) {
                toast("系统未允许前台采集，请检查后台运行权限。");
            }
        }
        if (background != null) background.refresh();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request != STATUS_PERMISSION && request != FOREGROUND_PERMISSION) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
            toggleNotification(request, true);
        } else {
            toast("未允许通知，仍可普通采集。可在「通知设置」中允许通知。");
            if (background != null) background.refresh();
        }
    }

    private void toggle() {
        if (store.enabled()) {
            store.setEnabled(false);
            return;
        }
        if (!store.allowed()) { permission(); return; }
        confirm("开始采集所有应用的通知？",
            "会在后台保存系统交付的通知，包括聊天、短信通知和支付内容。采集期间会定时检查连接，断开或手机重启后尝试重连，并自动补采仍在通知栏的漏接通知。\n\n"
            + "识别到验证码或口令时只留元数据，自动识别可能遗漏隐私。"
            + "最近 " + SamplerStore.LIMIT + " 条在本机加密保存，超出后从最早的记录开始移除。仅手动导出时写出脱敏文件。请在采样结束后暂停。",
            "开始采集", () -> {
                if (store.allowed()) store.setEnabled(true);
                else toast("请先授权通知访问");
            });
    }

    private void snapshot() {
        int count = SamplerListener.snapshot();
        toast(count < 0 ? "尚未连接，请检查通知使用权" : count == 0 ? "当前没有可读取的通知" :
            "已收到 " + count + " 条当前通知，快照可能与已有样本重复");
    }

    private void chooseApp() {
        Map<String, String> apps = new LinkedHashMap<>();
        apps.put("", "全部应用");
        for (Sample s : all) apps.put(s.pkg, s.app.equals(s.pkg) ? s.pkg : s.app + "\n" + s.pkg);
        List<String> keys = new ArrayList<>(apps.keySet());
        show(new AlertDialog.Builder(this).setTitle("按来源筛选")
            .setSingleChoiceItems(apps.values().toArray(new String[0]), keys.indexOf(source), (d, i) -> {
                source = keys.get(i);
                filter();
                d.dismiss();
            }).setNegativeButton("取消", null));
    }

    private void search() {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setHint("应用名、包名或通知文字");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        input.setText(query);
        input.selectAll();
        LinearLayout form = box(false);
        form.setPadding(dp(20), dp(10), dp(20), 0);
        form.addView(input);
        show(new AlertDialog.Builder(this).setTitle("搜索样本").setView(form)
            .setPositiveButton("搜索", (d, i) -> { query = input.getText().toString().trim(); filter(); })
            .setNegativeButton("取消", null)
            .setNeutralButton("清除关键词", (d, i) -> { query = ""; filter(); }));
    }

    private void field(LinearLayout box, String name, String value) {
        box.addView(label(name, 13, t.tintInk, true));
        gap(box, 3);
        box.addView(label(value.isEmpty() ? "（空）" : value, 15, t.ink, false));
        gap(box, 14);
    }

    private String eventName(Sample s, boolean detail) {
        if ("snapshot".equals(s.event)) return detail ? "手动快照" : "快照";
        if ("recovered".equals(s.event)) return detail ? "自动补采" : "补采";
        return detail ? "实时发布或更新" : "实时";
    }

    private void detail(Sample s) {
        LinearLayout content = box(false);
        content.setPadding(dp(22), dp(16), dp(22), dp(6));
        field(content, "来源", s.pkg + "  ·  ID " + s.id + (s.group ? "  ·  分组摘要" : "")
            + (s.ongoing ? "  ·  常驻" : "") + (s.truncated ? "  ·  字段已截短" : ""));
        SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.CHINA);
        field(content, eventName(s, true),
            "发布  " + time.format(new Date(s.posted)) + "\n接收  " + time.format(new Date(s.received)));
        field(content, "账本宽松识别模拟 · 不入账", s.verdict());
        if (!s.hidden && !s.unreadable) {
            field(content, "标题", s.title);
            field(content, "正文", s.text);
            field(content, "展开正文", s.big);
            field(content, "辅助行与最新消息", s.extra);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        show(new AlertDialog.Builder(this).setTitle(s.app).setView(scroll)
            .setNeutralButton("删除", (d, i) -> confirm("删除此样本？", "其他记录不受影响。", "删除", () -> store.erase(s)))
            .setNegativeButton("关闭", null)
            .setPositiveButton("导出此条", (d, i) -> preview(Collections.singletonList(s))));
    }

    private void preview(List<Sample> selection) {
        if (selection.isEmpty()) return;
        // Freeze the exact selection before opening the picker, even if new posts arrive.
        List<Sample> chosen = new ArrayList<>(selection);
        LinearLayout pane = box(false);
        pane.setPadding(dp(20), dp(10), dp(20), 0);
        pane.addView(label("将保存为未加密的 JSONL。脱敏后仍可能有聊天、人名、商户和金额，请滑动核对后再选本地目录。", 14, t.warn, true));
        ListView lines = new ListView(this);
        lines.setAdapter(new BaseAdapter() {
            public int getCount() { return chosen.size(); }
            public Object getItem(int i) { return chosen.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup parent) {
                TextView line = old == null ? label("", 13, t.ink, false) : (TextView)old;
                line.setPadding(0, dp(10), 0, dp(10));
                line.setText(chosen.get(i).exportLine());
                return line;
            }
        });
        pane.addView(lines, -1, dp(300));
        show(new AlertDialog.Builder(this).setTitle("脱敏预览 · " + chosen.size() + " 条").setView(pane)
            .setNegativeButton("取消", null)
            .setPositiveButton("选择保存位置", (d, i) -> {
                pending = chosen;
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
                Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/octet-stream").putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                    .putExtra(Intent.EXTRA_TITLE, "Qingye-" + stamp + ".jsonl");
                try {
                    startActivityForResult(save, EXPORT);
                } catch (RuntimeException error) {
                    pending = null;
                    toast("无法打开系统文件选择器");
                }
            }));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT) return;
        List<Sample> chosen = pending;
        pending = null;
        if (result != RESULT_OK) return;
        Uri file = data == null ? null : data.getData();
        if (chosen == null || file == null || !"content".equals(file.getScheme())) {
            toast("未写出样本，请重新选择并导出");
            return;
        }
        FILES.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(file, "wt");
                 Writer writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8))) {
                for (Sample s : chosen) {
                    writer.write(s.exportLine());
                    writer.write('\n');
                }
            } catch (Exception e) {
                SamplerStore.UI.post(() -> toast("导出失败，文件可能不完整，请检查保存位置"));
                return;
            }
            SamplerStore.UI.post(() -> toast("已导出 " + chosen.size() + " 条脱敏样本"));
        });
    }
}
