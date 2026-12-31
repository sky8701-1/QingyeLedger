package io.leaf.bills;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ExecutorService;

public final class Main extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    Theme t = Theme.of(false);
    Context themed;
    int themeMode = Theme.FOLLOW;

    LinearLayout shell, content, navWrap, nav;
    FrameLayout stage;
    View navDivider;
    TextView fab;
    ScrollView scroll;
    Context app;
    SharedPreferences prefs;
    Book book = new Book();
    List<Book.Row> visible = new ArrayList<>();
    YearMonth month = YearMonth.now(Book.ZONE);
    Page page = Page.HOME;
    int filter = 0, limit = 35, request = 0;
    boolean loading = true, busy = false;
    String error = "";
    Dav.Settings cfg;
    final SettingsPage settings = new SettingsPage(this);
    final StatsPage stats = new StatsPage(this);
    SpacePage space;
    final ReviewPanel reviewPanel = new ReviewPanel(this);
    final String[] filters = {"全部", "支出", "收入", "退款", "待核对"};
    private static final String[] WEEKDAYS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        app = getApplicationContext();
        if (state != null) settings.updates.pending = state.getString("pendingInstall");
        prefs = Vault.info(app);
        themeMode = clampTheme(prefs.getInt(Theme.PREF_KEY, Theme.FOLLOW));
        t = Theme.of(Theme.isDark(this, themeMode));
        themed = new ContextThemeWrapper(this, t.dark
            ? android.R.style.Theme_Material_NoActionBar
            : android.R.style.Theme_Material_Light_NoActionBar);

        shell = box(false);
        shell.setBackgroundColor(t.bg);

        stage = new FrameLayout(this);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = box(false);
        pad(content, 18, 16, 18, 28);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        stage.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        space = new SpacePage(this, stage);
        if (state != null && state.getBoolean("space")) page = Page.SPACE;

        fab = Ui.fab(this, "记一笔", () -> edit(null));
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        fabLp.setMargins(0, 0, d(18), d(16));
        stage.addView(fab, fabLp);

        shell.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        navWrap = box(false);
        navWrap.setBackgroundColor(t.surface);
        navDivider = new View(this);
        navDivider.setBackgroundColor(t.border);
        navWrap.addView(navDivider, new LinearLayout.LayoutParams(-1, Math.max(1, d(1))));
        nav = box(true);
        pad(nav, 8, 6, 8, 6);
        navWrap.addView(nav, new LinearLayout.LayoutParams(-1, -2));
        shell.addView(navWrap, new LinearLayout.LayoutParams(-1, -2));

        if (Build.VERSION.SDK_INT >= 35) {
            shell.setOnApplyWindowInsetsListener((v, in) -> {
                Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = in.getInsets(WindowInsets.Type.ime());
                boolean imeOpen = ime.bottom > bars.bottom;
                shell.setPadding(bars.left, bars.top, bars.right, imeOpen ? ime.bottom : 0);
                navWrap.setPadding(0, 0, 0, imeOpen ? 0 : bars.bottom);
                return in;
            });
        }

        setContentView(shell);
        applyWindowBars();
        render(false);
    }

    private int clampTheme(int mode) {
        return mode >= Theme.FOLLOW && mode <= Theme.DARK ? mode : Theme.FOLLOW;
    }

    void setThemeMode(int mode) {
        int next = clampTheme(mode);
        if (next == themeMode) return;
        themeMode = next;
        prefs.edit().putInt(Theme.PREF_KEY, next).apply();
        applyTheme(true);
    }

    private void applyTheme(boolean forceRedraw) {
        boolean dark = Theme.isDark(this, themeMode);
        boolean changed = dark != t.dark;
        if (!changed && !forceRedraw) return;
        t = Theme.of(dark);
        themed = new ContextThemeWrapper(this, dark
            ? android.R.style.Theme_Material_NoActionBar
            : android.R.style.Theme_Material_Light_NoActionBar);
        shell.setBackgroundColor(t.bg);
        navWrap.setBackgroundColor(t.surface);
        navDivider.setBackgroundColor(t.border);
        applyWindowBars();
        rebuildFab();
        if (space != null) space.onThemeChanged();
        render(true);
    }

    private void rebuildFab() {
        int vis = fab.getVisibility();
        stage.removeView(fab);
        fab = Ui.fab(this, "记一笔", () -> edit(null));
        fab.setVisibility(vis);
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        fabLp.setMargins(0, 0, d(18), d(16));
        stage.addView(fab, fabLp);
    }

    @SuppressWarnings("deprecation")
    private void applyWindowBars() {
        Window w = getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(t.bg));
        w.setStatusBarColor(t.bg);
        w.setNavigationBarColor(t.surface);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ctrl = w.getInsetsController();
            if (ctrl != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(t.dark ? 0 : mask, mask);
            }
        } else {
            View decor = w.getDecorView();
            int flags = decor.getSystemUiVisibility();
            int lightMask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility(t.dark ? (flags & ~lightMask) : (flags | lightMask));
        }
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyTheme(false);
        applyWindowBars();
    }

    @Override public void onSaveInstanceState(Bundle state) {
        state.putBoolean("space", page == Page.SPACE);
        state.putString("pendingInstall", settings.updates.pending);
        super.onSaveInstanceState(state);
    }

    @Override public void onResume() {
        super.onResume();
        CaptureHealth.resume(app);
        space.resume();
        prefs.registerOnSharedPreferenceChangeListener(this);
        settings.monitor.resume();
        refresh(true);
    }

    @Override public void onPause() {
        space.pause();
        settings.monitor.pause();
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        super.onPause();
    }

    @Override public void onDestroy() {
        settings.updates.close();
        space.destroy();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (page == Page.SPACE) { if (!space.back()) go(Page.HOME); return; }
        if (page == Page.STATS && stats.exitSample()) return;
        if (page.parent != null) go(page.parent); else super.onBackPressed();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String k) {
        if ("updated".equals(k) || "reviews".equals(k) || "last".equals(k) || "sync".equals(k) || "error".equals(k)) {
            refresh(true);
        }
    }

    boolean alive() { return !isFinishing() && !isDestroyed(); }

    void refresh(boolean keep) {
        int n = ++request;
        Vault.IO.execute(() -> {
            try {
                Book b = Vault.load(app);
                List<Book.Row> rows = b.visible();
                Dav.Settings c = Vault.settings(app);
                Inbox inbox;
                try { inbox = Vault.inbox(app); } catch (Exception problem) { inbox = null; }
                final Inbox q = inbox;
                Map<String, String> memory;
                try { memory = CategorySettings.read(app); } catch (Exception problem) { memory = null; }
                final Map<String, String> learned = memory;
                AiClient.Config ai = AiAssist.read(app);
                runOnUiThread(() -> {
                    if (alive() && n == request) {
                        settings.categories.loaded(learned);
                        settings.categories.ai.saved = ai;
                        reviewPanel.box = q == null ? new Inbox() : q;
                        reviewPanel.error = q == null;
                        book = b;
                        visible = rows;
                        cfg = c;
                        loading = false;
                        error = "";
                        render(keep);
                    }
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (alive() && n == request) {
                        loading = false;
                        error = Vault.message(ex);
                        render(keep);
                    }
                });
            }
        });
    }

    int d(int px) { return Math.round(getResources().getDisplayMetrics().density * px); }
    void pad(View v, int l, int t, int r, int b) { v.setPadding(d(l), d(t), d(r), d(b)); }

    LinearLayout box(boolean row) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(row ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (row) l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    void fill(LinearLayout l, View v) { l.addView(v, new LinearLayout.LayoutParams(-1, -2)); }
    void weight(LinearLayout l, View v) { l.addView(v, new LinearLayout.LayoutParams(0, -2, 1)); }
    void gap(LinearLayout l, int n) { l.addView(new Space(this), new LinearLayout.LayoutParams(d(n), d(n))); }

    TextView label(String s, int size, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(color);
        tv.setTextSize(size);
        tv.setIncludeFontPadding(false);
        tv.setLineSpacing(d(3), 1f);
        if (bold) tv.setTypeface(Ui.MEDIUM);
        return tv;
    }

    void txt(LinearLayout l, String s, int size, int color, boolean bold) { fill(l, label(s, size, color, bold)); }
    void hint(LinearLayout l, String s) { gap(l, 7); txt(l, s, 13, t.sub, false); }

    TextView button(String s, int bgc, int tc, Runnable click) {
        TextView tv = label(s, 14, tc, true);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(d(44));
        tv.setBackground(Ui.rippleRound(this, bgc, 14));
        pad(tv, 10, 8, 10, 8);
        tv.setOnClickListener(v -> click.run());
        tv.setFocusable(true);
        return tv;
    }

    void action(LinearLayout l, String s, Runnable r) { gap(l, 14); fill(l, Ui.btnPrimary(this, s, r)); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    void dialog(String h, String s) {
        Ui.showDialog(this, Ui.dialogBuilder(this).setTitle(h).setMessage(s).setPositiveButton("知道了", null));
    }

    void go(Page next) {
        if (next != Page.STATS) stats.leave();
        page = next;
        limit = 35;
        reviewPanel.limit = 10;
        settings.monitor.visit();
        render(false);
    }

    void showMonth(YearMonth dest) {
        if (!alive()) return;
        month = dest;
        filter = 0;
        go(Page.HOME);
    }

    private Icons.Kind navIcon(Page tab, boolean selected) {
        switch (tab) {
            case HOME: return selected ? Icons.Kind.LEDGER_FILL : Icons.Kind.LEDGER;
            case STATS: return selected ? Icons.Kind.STATS_FILL : Icons.Kind.STATS;
            case SPACE: return selected ? Icons.Kind.SPACE_FILL : Icons.Kind.SPACE;
            default: return selected ? Icons.Kind.SETTINGS_FILL : Icons.Kind.SETTINGS;
        }
    }

    private void renderNav() {
        nav.removeAllViews();
        for (Page tab : Page.values()) {
            if (tab.parent != null) continue;
            boolean selected = page.tab() == tab;
            LinearLayout item = box(false);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setBackground(Ui.rippleRound(this, 0x00000000, 14));
            pad(item, 4, 4, 4, 4);

            LinearLayout indicator = box(true);
            indicator.setGravity(Gravity.CENTER);
            if (selected) indicator.setBackground(Ui.round(this, t.tint, 15));
            indicator.addView(Ui.iconView(this, navIcon(tab, selected), 20, selected ? t.tintInk : t.sub));
            item.addView(indicator, new LinearLayout.LayoutParams(d(54), d(30)));

            gap(item, 3);
            String caption = tab == Page.HOME ? "账本" : tab.title;
            TextView tv = label(caption, 11, selected ? t.primary : t.sub, selected);
            tv.setGravity(Gravity.CENTER);
            tv.setMaxLines(1);
            item.addView(tv);

            item.setSelected(selected);
            item.setContentDescription(tab.title);
            item.setFocusable(true);
            item.setOnClickListener(v -> go(tab));
            weight(nav, item);
        }
    }

    void render(boolean keep) {
        int y = keep ? scroll.getScrollY() : 0;
        content.removeAllViews();
        renderNav();

        boolean showSpace = page == Page.SPACE;
        scroll.setVisibility(showSpace ? View.GONE : View.VISIBLE);
        space.setVisible(showSpace);
        boolean showFab = page == Page.HOME && !loading && error.isEmpty();
        fab.setVisibility(showFab ? View.VISIBLE : View.GONE);
        pad(content, 18, 16, 18, showFab ? 92 : 28);

        if (showSpace) return;
        if (loading) {
            Ui.emptyCard(this, content, "青叶账本", "正在打开本机加密账本…");
            return;
        }
        if (!error.isEmpty() && page.needsLedger()) {
            LinearLayout card = Ui.emptyCard(this, content, "暂时无法读取", error);
            action(card, "重试", () -> refresh(false));
            if (page.parent != null) {
                gap(card, 8);
                fill(card, Ui.btnTonal(this, "返回设置", () -> go(Page.SETTINGS)));
            }
        } else if (page == Page.HOME) {
            home();
        } else if (page == Page.STATS) {
            stats.show();
        } else {
            settings.show();
        }
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    void step(int n) { month = month.plusMonths(n); limit = 35; render(false); }

    void selectMonth() {
        TreeSet<String> options = new TreeSet<>(Collections.reverseOrder());
        for (Book.Row r : visible) options.add(Book.stamp(r.time).substring(0, 7));
        for (Inbox.Item item : reviewPanel.box.list(book, false)) options.add(item.stamp().substring(0, 7));
        options.add(YearMonth.now(Book.ZONE).toString());
        String[] list = options.toArray(new String[0]);
        Ui.showDialog(this, Ui.dialogBuilder(this).setTitle("选择有记录的月份").setItems(list, (a, i) -> {
            month = YearMonth.parse(list[i]);
            limit = 35;
            render(false);
        }));
    }

    private String formatDayTitle(String isoDay) {
        LocalDate d = LocalDate.parse(isoDay);
        return d.getMonthValue() + " 月 " + d.getDayOfMonth() + " 日  " + WEEKDAYS[d.getDayOfWeek().getValue() - 1];
    }

    private String formatDaySummary(long[] s) {
        if (s == null) return "";
        if (filter == 4) return s[3] > 0 ? "暂记 ¥" + Book.money(s[3]) : "";
        if (filter == 1) return s[0] > 0 ? "支 ¥" + Book.money(s[0]) : "";
        if (filter == 2) return s[1] > 0 ? "收 ¥" + Book.money(s[1]) : "";
        if (filter == 3) return s[2] > 0 ? "退 ¥" + Book.money(s[2]) : "";
        if (s[0] > 0 && s[1] > 0) return "支 ¥" + Book.money(s[0]) + "  收 ¥" + Book.money(s[1]);
        if (s[0] > 0) return "支 ¥" + Book.money(s[0]);
        if (s[1] > 0) return "收 ¥" + Book.money(s[1]);
        if (s[2] > 0) return "退 ¥" + Book.money(s[2]);
        if (s[3] > 0) return "暂记 ¥" + Book.money(s[3]);
        return "";
    }

    void home() {
        LinearLayout head = box(true);
        fill(content, head);
        ImageView brand = new ImageView(this);
        brand.setImageDrawable(Icons.leaf(this, 28));
        head.addView(brand, new LinearLayout.LayoutParams(d(28), d(28)));
        gap(head, 9);
        TextView appTitle = label("青叶账本", 22, t.ink, true);
        appTitle.setMaxLines(1);
        appTitle.setEllipsize(TextUtils.TruncateAt.END);
        weight(head, appTitle);
        head.addView(Ui.btnCompact(this, "导入", Icons.Kind.IMPORT, t.surface, t.ink, t.border, this::pick));
        gap(head, 6);
        ImageView exportBtn = Ui.iconButton(this, Icons.Kind.EXPORT, t.surface,
            visible.isEmpty() ? t.hint : t.primary, t.border, "导出全部月份 CSV", this::exportPrompt);
        head.addView(exportBtn);
        gap(content, 14);

        List<Book.Row> monthRows = new ArrayList<>();
        long spend = 0, refund = 0, pending = 0, income = 0;
        int wait = 0, verified = 0;
        long start = month.atDay(1).atStartOfDay(Book.ZONE).toEpochSecond();
        long end = month.plusMonths(1).atDay(1).atStartOfDay(Book.ZONE).toEpochSecond();
        List<Inbox.Item> reviews = reviewPanel.month(start, end);
        wait += reviews.size();
        Map<String, long[]> dayTotals = new HashMap<>();
        for (Book.Row r : visible) {
            if (r.time < start || r.time >= end) continue;
            if (r.notice) {
                wait++;
                if (!r.refund) pending += r.fen;
            } else if (r.refund) {
                refund += r.fen;
            } else if (r.income) {
                income += r.fen;
            } else {
                spend += r.fen;
                verified++;
            }
            if (filter == 0 || filter == 1 && !r.notice && !r.refund && !r.income
                || filter == 2 && r.income || filter == 3 && r.refund && !r.notice || filter == 4 && r.notice) {
                monthRows.add(r);
                String iso = Book.stamp(r.time).substring(0, 10);
                long[] s = dayTotals.computeIfAbsent(iso, k -> new long[4]);
                if (r.notice) { if (!r.refund) s[3] += r.fen; }
                else if (r.refund) s[2] += r.fen;
                else if (r.income) s[1] += r.fen;
                else s[0] += r.fen;
            }
        }

        LinearLayout card = Ui.heroCard(this, content);
        LinearLayout dateRow = box(true);
        fill(card, dateRow);
        dateRow.addView(Ui.iconButton(this, Icons.Kind.CHEVRON_LEFT, t.heroPill, t.heroInk, 0, "上一个月", () -> step(-1)));
        gap(dateRow, 8);
        LinearLayout monthPill = box(true);
        monthPill.setGravity(Gravity.CENTER);
        monthPill.setBackground(Ui.rippleRound(this, t.heroPill, 18));
        monthPill.setMinimumHeight(d(36));
        pad(monthPill, 14, 6, 10, 6);
        TextView monthTxt = label(month.getYear() + " 年 " + month.getMonthValue() + " 月", 15, t.heroInk, true);
        monthTxt.setFontFeatureSettings("tnum");
        monthPill.addView(monthTxt);
        gap(monthPill, 4);
        monthPill.addView(Ui.iconView(this, Icons.Kind.CHEVRON_DOWN, 15, t.heroInk));
        monthPill.setFocusable(true);
        monthPill.setOnClickListener(v -> selectMonth());
        weight(dateRow, monthPill);
        gap(dateRow, 8);
        dateRow.addView(Ui.iconButton(this, Icons.Kind.CHEVRON_RIGHT, t.heroPill, t.heroInk, 0, "下一个月", () -> step(1)));

        gap(card, 14);
        txt(card, "账单支出原额  ·  " + verified + " 笔", 12, t.heroSub, false);
        gap(card, 4);
        fill(card, Ui.moneyView(this, "¥ ", spend, 32, t.heroInk, 0.64f, 0.76f, true));
        gap(card, 14);
        View heroLine = new View(this);
        heroLine.setBackgroundColor(t.heroDivider);
        card.addView(heroLine, new LinearLayout.LayoutParams(-1, Math.max(1, d(1))));
        gap(card, 12);

        LinearLayout pair = box(true), colA = box(false), colB = box(false);
        fill(card, pair);
        weight(pair, colA);
        txt(colA, "收入（不含退款）", 11, t.heroSub, false);
        gap(colA, 4);
        fill(colA, Ui.moneyView(this, "¥ ", income, 17, t.heroInk, 0.72f, 0.82f, true));

        View vLine = new View(this);
        vLine.setBackgroundColor(t.heroDivider);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(Math.max(1, d(1)), d(30));
        vLp.setMargins(d(10), 0, d(14), 0);
        pair.addView(vLine, vLp);

        weight(pair, colB);
        txt(colB, "退款", 11, t.heroSub, false);
        gap(colB, 4);
        fill(colB, Ui.moneyView(this, "¥ ", refund, 17, t.heroLime, 0.72f, 0.82f, true));

        gap(card, 12);
        TextView pendingNote = label("待核对 " + wait + " 笔  ·  暂记支出 ¥ " + Book.money(pending), 12, t.heroSub, false);
        pendingNote.setFontFeatureSettings("tnum");
        fill(card, pendingNote);

        if (!settings.capture.allowed() || !settings.capture.enabled()) {
            fill(content, Ui.banner(this, Icons.Kind.BELL, "支付通知记账未开启 · 去设置", t.tint, t.tintInk, () -> go(Page.CAPTURE)));
            gap(content, 10);
        }

        String[] chipLabels = filters.clone();
        if (wait > 0) chipLabels[4] = "待核对 " + wait;
        fill(content, Ui.chips(this, chipLabels, filter, f -> { filter = f; limit = 35; render(true); }));
        gap(content, 12);

        reviewPanel.show(reviews);
        if (monthRows.isEmpty() && (filter == 0 || filter == 4) && !reviews.isEmpty()) return;

        if (monthRows.isEmpty()) {
            LinearLayout p = Ui.emptyCard(this, content,
                visible.isEmpty() ? "从第一笔消费开始" : "本月没有符合条件的流水",
                visible.isEmpty()
                    ? "开启通知访问，自动记录新消费。已有历史账单可点右上角「导入」。"
                    : "点击上方月份切换到其他月份，或选择「全部」查看。");
            if (visible.isEmpty()) {
                action(p, "设置自动记账", () -> go(Page.CAPTURE));
                gap(p, 8);
                fill(p, Ui.btnTonal(this, "导入历史账单", this::pick));
            }
        } else {
            String day = "";
            LinearLayout list = null;
            int shown = 0;
            for (Book.Row r : monthRows) {
                if (++shown > limit) break;
                String stamp = Book.stamp(book.ledgerTime(r));
                String isoDay = stamp.substring(0, 10);
                if (!day.equals(isoDay)) {
                    day = isoDay;
                    LinearLayout dayHead = box(true);
                    pad(dayHead, 4, 4, 4, 6);
                    TextView dateLabel = label(formatDayTitle(isoDay), 12, t.sub, true);
                    dateLabel.setMaxLines(1);
                    dayHead.addView(dateLabel);
                    String sumText = formatDaySummary(dayTotals.get(isoDay));
                    if (!sumText.isEmpty()) {
                        gap(dayHead, 8);
                        TextView sumLabel = label(sumText, 12, t.sub, false);
                        sumLabel.setGravity(Gravity.END);
                        sumLabel.setFontFeatureSettings("tnum");
                        sumLabel.setMaxLines(1);
                        sumLabel.setEllipsize(TextUtils.TruncateAt.END);
                        weight(dayHead, sumLabel);
                    }
                    fill(content, dayHead);
                    list = Ui.listCard(this, content);
                } else if (list != null) {
                    list.addView(Ui.divider(this, 48));
                }

                LinearLayout row = box(true);
                pad(row, 4, 12, 4, 12);
                row.setBackground(Ui.rippleRound(this, 0x00000000, 12));
                fill(list, row);

                boolean wx = r.platform.equals(Book.WX);
                boolean ali = r.platform.equals(Book.ALI);
                String badgeChar = wx ? "微" : ali ? "支" : "账";
                int badgeBg = wx ? t.tint : ali ? t.alipayBg : t.localBg;
                int badgeFg = wx ? t.tintInk : ali ? t.alipay : t.local;
                TextView logo = label(badgeChar, 14, badgeFg, true);
                logo.setGravity(Gravity.CENTER);
                logo.setBackground(Ui.round(this, badgeBg, 12));
                row.addView(logo, new LinearLayout.LayoutParams(d(38), d(38)));
                gap(row, 11);

                LinearLayout desc = box(false);
                weight(row, desc);
                TextView mainTxt = label(book.title(r), 15, t.ink, true);
                mainTxt.setMaxLines(1);
                mainTxt.setEllipsize(TextUtils.TruncateAt.END);
                fill(desc, mainTxt);

                String cat = settings.categories.resolver().apply(r);
                String source = r.local() ? "本地 · " + r.direction() : stamp.substring(11, 16) + "  " + (r.notice ? "待核对" : "正式");
                if (book.confirmedNotices.containsKey(r.id)) {
                    String clock = book.ledgerTime(r) == book.confirmedNotices.get(r.id).time ? stamp.substring(11, 16) + "  " : "";
                    source = clock + (book.matchedOrders.containsKey(r.id) ? "已对账" : "已确认");
                }
                gap(desc, 4);
                LinearLayout subRow = box(true);
                View dot = new View(this);
                dot.setBackground(Ui.round(this, r.notice ? t.warn : t.categoryColor(cat), 3));
                subRow.addView(dot, new LinearLayout.LayoutParams(d(6), d(6)));
                gap(subRow, 5);
                TextView info = label(r.local() && cat.equals(r.direction()) ? source : source + " · " + cat,
                    12, r.notice ? t.warn : t.sub, false);
                info.setMaxLines(1);
                info.setEllipsize(TextUtils.TruncateAt.END);
                subRow.addView(info);
                fill(desc, subRow);

                gap(row, 8);
                int amtColor = r.notice ? t.warn : r.refund ? t.refund : r.income ? t.income : t.ink;
                String sign = (r.refund || r.income) ? "+" : "−";
                row.addView(Ui.moneyView(this, sign, r.fen, 16, amtColor, 0.90f, 0.84f, false));
                row.setFocusable(true);
                row.setOnClickListener(v -> detail(r));
            }
            if (monthRows.size() > limit) {
                fill(content, Ui.btnTonal(this, "继续查看  ·  还有 " + (monthRows.size() - limit) + " 笔",
                    () -> { limit += 35; render(true); }));
            }
        }
    }

    void detail(Book.Row r) {
        CategorySettings categories = settings.categories;
        String cat = categories.resolver().apply(r);
        boolean inferred = !r.refund && categories.enabled() && !cat.equals(CategorySettings.original(r));

        ScrollView wrap = new ScrollView(this);
        LinearLayout body = box(false);
        pad(body, 20, 14, 20, 8);
        wrap.addView(body);

        LinearLayout header = box(false);
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        fill(body, header);

        LinearLayout badges = box(true);
        badges.setGravity(Gravity.CENTER);
        boolean wx = r.platform.equals(Book.WX), ali = r.platform.equals(Book.ALI);
        badges.addView(Ui.badge(this, r.platform, wx ? t.tint : ali ? t.alipayBg : t.localBg,
            wx ? t.tintInk : ali ? t.alipay : t.local));
        gap(badges, 6);
        badges.addView(Ui.badge(this, r.direction(),
            r.refund ? t.refundBg : r.income ? t.tint : t.surfaceAlt,
            r.refund ? t.refund : r.income ? t.income : t.sub));
        if (r.notice) {
            gap(badges, 6);
            badges.addView(Ui.badge(this, "待核对", t.warnBg, t.warn));
        }
        header.addView(badges);

        gap(header, 12);
        int amtColor = r.notice ? t.warn : r.refund ? t.refund : r.income ? t.income : t.ink;
        String prefix = (r.refund || r.income ? "+¥ " : "−¥ ");
        TextView amt = Ui.moneyView(this, prefix, r.fen, 30, amtColor, 0.65f, 0.76f, true);
        amt.setGravity(Gravity.CENTER);
        fill(header, amt);

        gap(header, 6);
        TextView merchant = label(book.title(r), 15, t.ink, true);
        merchant.setGravity(Gravity.CENTER);
        merchant.setMaxLines(2);
        merchant.setEllipsize(TextUtils.TruncateAt.END);
        fill(header, merchant);

        gap(body, 16);
        LinearLayout infoBox = box(false);
        infoBox.setBackground(Ui.outlined(this, t.surfaceAlt, t.border, 1, 16));
        pad(infoBox, 2, 2, 2, 2);
        fill(body, infoBox);

        Book.Row order = book.matchedOrders.get(r.id);
        Ui.kvRow(this, infoBox, "来源", book.source(r), t.ink, false);
        Ui.kvRow(this, infoBox, "时间", book.displayTime(r), t.ink, false);
        String status = order != null ? order.state : book.confirmedNotices.containsKey(r.id) ? "已确认" : r.state;
        Ui.kvRow(this, infoBox, "状态", status, r.notice ? t.warn : t.ink, r.notice);
        Ui.kvRow(this, infoBox, "分类", cat + (inferred ? " · 智能分类" : ""), inferred ? t.primary : t.ink, true);
        if (inferred && !r.category.isEmpty()) Ui.kvRow(this, infoBox, "原分类", r.category, t.sub, false);
        if (!r.detail.isEmpty()) Ui.kvRow(this, infoBox, "备注", r.detail, t.ink, false);
        if (order != null) {
            Ui.kvRow(this, infoBox, "账单时间", order.displayTime(), t.ink, false);
            if (!order.party.isEmpty()) Ui.kvRow(this, infoBox, "交易对方", order.party, t.ink, false);
            if (!order.detail.isEmpty()) Ui.kvRow(this, infoBox, "商品", order.detail, t.sub, false);
        }
        String number = order == null ? r.order : order.order;
        if (!number.isEmpty()) Ui.kvRow(this, infoBox, "交易单号", number, t.sub, false);
        if (r.local()) {
            Ui.kvRow(this, infoBox, "原始 ID", r.localId, t.sub, false);
            if (r.createdMs > 0) Ui.kvRow(this, infoBox, "创建于", r.creationTime(), t.sub, false);
        }

        AlertDialog.Builder b = Ui.dialogBuilder(this).setView(wrap).setPositiveButton("关闭", null);
        if (r.notice) {
            hint(body, "确认后计入" + r.direction() + "并参与同步。以后导入同平台账单，方向和金额相同、时间相差不超过 3 分钟时自动去重。");
            b.setNegativeButton("取消", null)
                .setNeutralButton("忽略这条通知", (a, i) -> hide(r, false))
                .setPositiveButton("确认入账", (a, i) -> run(Vault.IO, "确认入账", () -> {
                    Vault.confirmNotice(app, r, cat);
                    runOnUiThread(() -> showMonth(YearMonth.parse(Book.stamp(r.time).substring(0, 7))));
                    return "已确认" + r.direction() + " ¥" + Book.money(r.fen);
                }));
        } else if (r.local()) b.setNegativeButton("编辑", (a, i) -> edit(r));
        boolean suggest = !r.refund && categories.enabled() && !categories.failed && Categories.generic(r.category);
        String key = suggest ? Categories.key(r.party, r.detail, r.income) : "";
        if (suggest && !r.notice) {
            if (categories.ai.eligible(r)) b.setNeutralButton("分类建议", (d, i) ->
                Ui.showDialog(this, Ui.dialogBuilder(this).setTitle("分类建议").setItems(
                    new String[]{"AI 推荐", "手动记住分类"}, (dialog, index) -> {
                        if (index == 0) categories.ai.recommend(r); else categories.edit(key, cat);
                    })));
            else if (!key.isEmpty()) b.setNeutralButton("记住分类", (a, i) -> categories.edit(key, cat));
        }
        AlertDialog details = Ui.showDialog(this, b);
        if (r.notice && !key.isEmpty()) {
            gap(body, 8);
            fill(body, Ui.btnTonal(this, "记住分类", () -> {
                details.dismiss();
                categories.edit(key, cat);
            }));
        }
    }

    void edit(Book.Row prev) { edit(prev, null); }

    void edit(Book.Row prev, Inbox.Item candidate) {
        LinearLayout p = box(false);
        pad(p, 20, 8, 20, 12);
        ScrollView wrap = new ScrollView(this);
        wrap.addView(p);

        int initialKind = prev == null ? 0 : prev.refund ? 2 : prev.income ? 1 : 0;
        if (candidate != null) {
            initialKind = "支出".equals(candidate.direction) ? 0
                : "收入".equals(candidate.direction) ? 1
                : "退款".equals(candidate.direction) ? 2 : -1;
        }
        Ui.Segmented kind = Ui.segmented(this, new String[]{"支出", "收入", "退款"}, initialKind, false, null);
        fill(p, kind.view);
        TextView directionWarn = label("请先选择收支方向", 12, t.warn, true);
        directionWarn.setVisibility(initialKind < 0 ? View.VISIBLE : View.GONE);
        gap(p, 6);
        fill(p, directionWarn);

        EditText amount = input(p, "金额（元）", false);
        amount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setTextSize(22);
        amount.setTypeface(Ui.MEDIUM);
        amount.setFontFeatureSettings("tnum");
        amount.setHint("0.00");

        EditText date = input(p, "日期（年-月-日）", false);
        date.setText(prev == null ? LocalDate.now(Book.ZONE).toString() : prev.displayTime());
        date.setFontFeatureSettings("tnum");

        EditText note = input(p, "备注", false);
        note.setHint("例如：青叶咖啡 / [微信] 超市购物");
        EditText category = input(p, "分类", false);
        category.setHint("如餐饮、交通、日用");
        if (prev != null) {
            amount.setText(Book.money(prev.fen));
            category.setText(prev.category);
            note.setText(prev.detail);
        }
        if (candidate != null) {
            if (candidate.fen > 0) amount.setText(Book.money(candidate.fen));
            date.setText(candidate.stamp().substring(0, 10));
            note.setText(candidate.memo());
            gap(p, 10);
            TextView banner = label(candidate.reason + "\n请核对收支方向、日期和金额。保存后作为正式流水参与同步。", 12, t.warn, false);
            banner.setBackground(Ui.round(this, t.warnBg, 12));
            pad(banner, 12, 9, 12, 9);
            fill(p, banner);
        }
        CategoryEditor categoryEditor = new CategoryEditor(this, p, kind, note, category, prev,
            idx -> directionWarn.setVisibility(idx < 0 ? View.VISIBLE : View.GONE));
        hint(p, "退款单列。备注开头的 [微信] 或 [支付宝] 会标记平台。");
        if (prev != null && book.confirmedNotices.containsKey(prev.id)) {
            hint(p, "修改金额、日期、方向或切换支付平台会影响自动去重。已匹配的官方流水可能重新单列。");
        }

        AlertDialog dlg = Ui.showDialog(this, Ui.dialogBuilder(this)
            .setTitle(candidate != null ? "核对入账" : prev == null ? "记一笔" : "编辑流水")
            .setView(wrap)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null));

        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                int index = kind.selected();
                if (index < 0 || index > 2) { toast("请先选择收支方向"); return; }
                String cat = categoryEditor.value(index), memo = note.getText().toString().trim();
                if (index == 1 && (cat.equals("退款") || cat.equals("退费"))) {
                    toast("退款请选择「退款」，普通收入请用其他分类");
                    return;
                }
                if (cat.length() > 50 || memo.length() > 240) {
                    toast("分类最多 50 个字符，备注最多 240 个字符");
                    return;
                }
                String when = date.getText().toString().trim();
                Bills parsed = new Bills();
                String id = candidate != null ? candidate.localId() : prev == null ? UUID.randomUUID().toString() : prev.localId;
                long created = candidate != null ? candidate.time : prev == null || prev.createdMs <= 0 ? System.currentTimeMillis() : prev.createdMs;
                parsed.local(id, when, index == 0 ? "expense" : "income", cat, memo, amount.getText().toString().trim(), Long.toString(created));
                if (parsed.lines.size() != 1) {
                    toast("请填写有效的年月日和正数金额，最多两位小数");
                    return;
                }
                Book.Row next = parsed.lines.get(0);
                String remember = categoryEditor.memoryKey();
                YearMonth dest = YearMonth.from(LocalDate.parse(when));
                String warning = candidate == null ? "" : reviewPanel.warning(candidate, next.fen);
                Runnable commit = () -> {
                    dlg.dismiss();
                    run(Vault.IO, "保存流水", () -> {
                        if (candidate == null) Vault.edit(app, prev, next);
                        else Vault.approve(app, candidate, next, !warning.isEmpty());
                        String result = "已保存。可在「设置 → 云端同步」立即同步。";
                        if (!remember.isEmpty() && !next.refund) {
                            try {
                                CategorySettings.change(app, remember, next.category);
                                result = "已保存流水并记住分类";
                            } catch (Exception e) {
                                result = "流水已保存，分类记忆未更新。" + Vault.message(e);
                            }
                        }
                        runOnUiThread(() -> showMonth(dest));
                        return result;
                    });
                };
                if (warning.isEmpty()) commit.run();
                else Ui.showDialog(this, Ui.dialogBuilder(this).setTitle("可能重复入账").setMessage(warning)
                    .setNegativeButton("返回核对", null)
                    .setNeutralButton("忽略此条", (d, i) -> { dlg.dismiss(); reviewPanel.hide(candidate, true); })
                    .setPositiveButton("仍然入账", (d, i) -> commit.run()));
            } catch (Exception ex) {
                toast("请检查金额、类别和日期");
            }
        });
    }

    void hide(Book.Row r, boolean restore) { run(Vault.IO, "更新通知", () -> { Vault.hide(app, r.id, !restore); return null; }); }

    void undo() {
        ArrayList<Book.Row> list = new ArrayList<>();
        for (Book.Row r : book.rows.values()) {
            if (r.hidden && (r.notice || r.local() || !book.rows.containsKey(Book.hash("history|" + r.externalId())))) list.add(r);
        }
        if (list.isEmpty()) { toast("没有可恢复的记录"); return; }
        list.sort((a, b) -> Long.compare(b.time, a.time));
        String[] s = new String[list.size()];
        for (int i = 0; i < s.length; i++) {
            Book.Row r = list.get(i);
            s[i] = Book.stamp(r.time) + "\n" + r.title() + "   ¥ " + Book.money(r.fen);
        }
        Ui.showDialog(this, Ui.dialogBuilder(this).setTitle("选择要恢复的记录").setItems(s, (a, i) -> hide(list.get(i), true)));
    }

    void jsonNow(Direct.Decision decision) {
        final Dav.Settings selected = cfg;
        if (selected == null || !selected.direct()) { toast("请先连接 WebDAV JSON"); return; }
        run(Vault.NET, decision == null ? "读取并比对原 JSON" : "复核并同步", () -> {
            try { Vault.direct(app, selected, false, decision); return "同步完成，详情见云端同步页"; }
            catch (Direct.Review review) { throw review; }
            catch (Exception ex) { Vault.report(app, Vault.message(ex)); throw ex; }
        });
    }

    void review(Direct.Review r, Direct.Decision d, int i) {
        if (!alive()) return;
        AlertDialog.Builder b = Ui.dialogBuilder(this).setNegativeButton("取消", null);
        if (i == r.issues.size()) {
            if (i > 0) { d.previewOnly = true; jsonNow(d); return; }
            b.setTitle("确认双向同步？").setMessage((cfg == null ? "" : cfg.base + "\n" + cfg.filename()) + "\n\n" + r.summary
                + (d.choosePhone.isEmpty() ? "" : "\n\n已逐笔核对 " + d.choosePhone.size() + " 项。")
                + "\n\n文件若有变化会重新核对。只更新上述文件和本机账本。")
                .setPositiveButton("确认同步", (a, n) -> jsonNow(d));
        } else {
            Direct.Issue issue = r.issues.get(i);
            b.setTitle((issue.possible ? "疑似重复" : "同一笔有不同修改") + "  " + (i + 1) + "/" + r.issues.size())
                .setMessage("手机\n" + issue.left + "\n\n云端\n" + issue.right + "\n\n"
                    + (issue.possible
                        ? "核对是否是同一笔。选择同一笔时，保留原 JSON 记录，手机原单隐藏，不重复统计。"
                        : "请选择冲突字段以哪一边为准，其他不冲突的修改将合并。"))
                .setPositiveButton(issue.possible ? "两笔都留" : "以手机为准", (a, n) -> { d.choosePhone.put(issue.key, true); review(r, d, i + 1); })
                .setNeutralButton(issue.possible ? "同一笔" : "以云端为准", (a, n) -> { d.choosePhone.put(issue.key, false); review(r, d, i + 1); });
        }
        Ui.showDialog(this, b);
    }

    void backup(int request) {
        Intent out = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(request == 12 ? "application/json" : "text/csv")
            .putExtra(Intent.EXTRA_TITLE, "青叶同步前-" + System.currentTimeMillis() + (request == 12 ? ".json" : ".csv"));
        try { startActivityForResult(out, request); } catch (Exception e) { toast("未找到系统文件选择器"); }
    }

    void syncNow(String choice) {
        run(Vault.NET, "正在合并加密账本", () -> {
            try { Vault.sync(app, false, choice); return prefs.getString("sync", "已同步"); }
            catch (Exception e) { Vault.report(app, Vault.message(e)); throw e; }
        });
    }

    EditText input(LinearLayout l, String name, boolean secret) {
        return Ui.input(this, l, name, secret);
    }

    interface Task { String work() throws Exception; }

    void run(ExecutorService executor, String title, Task task) {
        if (busy) { toast("请等待上一项操作完成"); return; }
        busy = true;
        ProgressBar spinner = Ui.progress(this);
        AlertDialog wait = Ui.showDialog(this, Ui.dialogBuilder(this).setTitle(title).setView(spinner).setCancelable(false));
        executor.execute(() -> {
            try {
                String msg = task.work();
                runOnUiThread(() -> {
                    busy = false;
                    if (!alive()) return;
                    wait.dismiss();
                    refresh(true);
                    if (msg != null) toast(msg);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    busy = false;
                    if (!alive()) return;
                    wait.dismiss();
                    refresh(true);
                    if (ex instanceof Direct.Review) {
                        Direct.Review r = (Direct.Review) ex;
                        review(r, r.pending, 0);
                    } else if (ex instanceof Dav.Conflict) {
                        String token = ((Dav.Conflict) ex).signature;
                        Ui.showDialog(this, Ui.dialogBuilder(this).setTitle("同一笔流水有不同修改")
                            .setMessage(ex.getMessage() + "\n本次选择仅用于当前冲突项。未核对时请取消，先导出本机和云端副本。")
                            .setPositiveButton("保留手机", (a, i) -> syncNow("phone/" + token))
                            .setNegativeButton("保留云端", (a, i) -> syncNow("cloud/" + token))
                            .setNeutralButton("取消", null));
                    } else {
                        dialog("操作未完成", Vault.message(ex));
                    }
                });
            }
        });
    }

    void pick() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(intent, 10); } catch (Exception ex) { toast("未找到系统文件选择器"); }
    }

    void exportPrompt() {
        if (visible.isEmpty()) { toast("暂无可导出的流水"); return; }
        Ui.showDialog(this, Ui.dialogBuilder(this).setTitle("导出明文 CSV？")
            .setMessage("包含商户、金额、订单号及待核对通知，共 " + visible.size() + " 条。请仅保存到可信位置。")
            .setNegativeButton("取消", null)
            .setPositiveButton("选择位置", (a, i) -> {
                Intent out = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv");
                out.putExtra(Intent.EXTRA_TITLE, "青叶流水-" + LocalDate.now(Book.ZONE) + ".csv");
                try { startActivityForResult(out, 11); } catch (Exception ex) { toast("未找到系统文件选择器"); }
            }));
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        settings.capture.permissionResult(request, grants);
    }

    @Override public void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == AppUpdates.INSTALL_ACCESS) {
            settings.updates.onAccessResult();
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { toast("请选择系统文件管理器中的文件"); return; }
        if (req == 12 || req == 13) {
            run(Vault.IO, "正在另存备份", () -> {
                byte[] raw = Vault.read(app, req == 12 ? "jsonbefore" : "bookbefore");
                if (raw == null) throw new IOException("暂无同步前备份");
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("无法写入指定位置");
                    if (req == 12) out.write(raw); else Book.decode(raw).export(out);
                }
                return "备份已导出，请妥善保管明文文件";
            });
            return;
        }
        if (req == 11) {
            run(Vault.IO, "正在导出", () -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("无法写入指定位置");
                    Vault.load(app).export(out);
                }
                return "已导出 CSV";
            });
            return;
        }
        if (req != 10) return;
        LinearLayout p = box(false);
        pad(p, 22, 6, 22, 10);
        EditText pw = input(p, "仅加密 ZIP 需要解压码，其他格式留空", true);
        hint(p, "仅在本机临时使用，不保存解压码。请勿填写支付密码。");
        Ui.showDialog(this, Ui.dialogBuilder(this).setTitle("读取个人账单").setView(p)
            .setNegativeButton("取消", null)
            .setPositiveButton("预览", (a, i) -> read(uri, pw.getText().toString().toCharArray())));
    }

    void read(Uri uri, char[] secret) {
        run(Vault.IO, "正在识别账单", () -> {
            File tmp = File.createTempFile("statement-", ".tmp", getCacheDir());
            try {
                try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
                    if (in == null) throw new IOException("无法打开文件");
                    byte[] buf = new byte[16384];
                    int n, sum = 0;
                    while ((n = in.read(buf)) != -1) {
                        sum += n;
                        if (sum > 16 * Bills.MB) throw new IOException("单个文件请控制在 16 MB 以内");
                        out.write(buf, 0, n);
                    }
                }
                Bills bill = Bills.read(tmp, secret);
                Bills.Preview result = bill.preview(Vault.load(app));
                runOnUiThread(() -> { if (alive()) preview(bill, result.counts, result.overlaps); });
                return null;
            } finally {
                Arrays.fill(secret, '\0');
                if (!tmp.delete()) tmp.deleteOnExit();
            }
        });
    }

    void preview(Bills b, int[] counts, int overlap) {
        long min = Long.MAX_VALUE, max = 0;
        int refunds = 0, incomes = 0;
        for (Book.Row row : b.lines) {
            min = Math.min(min, row.time);
            max = Math.max(max, row.time);
            if (row.refund) refunds++;
            if (row.income) incomes++;
        }
        final YearMonth dest = YearMonth.parse(Book.stamp(max).substring(0, 7));
        String msg = Book.stamp(min).substring(0, 10) + " 至 " + Book.stamp(max).substring(0, 10)
            + "\n\n支出 " + (b.lines.size() - refunds - incomes) + " 笔"
            + (b.history ? "   收入 " + incomes + " 笔" : "") + "   退款 " + refunds + " 笔"
            + "\n预计新增 " + counts[0] + "    更新 " + counts[1] + "    重复 " + counts[2]
            + (counts[3] == 0 ? "" : "\n自动去重 " + counts[3] + " 笔，保留手动确认的流水和分类。")
            + (b.history ? "\n\n按原 ID 去重。分类为退款的收入单列。" : "\n\n其他收支 " + b.other + " 笔，已关闭或未完成 " + b.closed + " 笔")
            + "\n格式异常 " + b.bad + " 笔" + (b.bad > 0 ? "，建议先核对原文件。" : "")
            + (b.budgets ? "\n只导入流水，预算设置不导入。" : "")
            + (b.history ? "\n原账本无订单号，请核对同期官方流水。通用 WebDAV 同步请使用 1.5 或更高版本。" : "\n将与待核对通知自动匹配。")
            + (overlap > 0 ? "\n\n注意：有 " + overlap + " 笔与另一来源的日期、平台和金额相同。继续导入将分别计入，请先核对。" : "");
        Ui.showDialog(this, Ui.dialogBuilder(this).setTitle(b.platform + "账单预览").setMessage(msg)
            .setNegativeButton("取消", null)
            .setPositiveButton(overlap > 0 ? "仍然导入" : "确认导入", (a, i) -> run(Vault.IO, "正在合并", () -> {
                int[] v = Vault.add(app, b.lines);
                String note = b.platform + " · 新增 " + v[0] + "，更新 " + v[1] + "，重复 " + v[2]
                    + (v[3] == 0 ? "" : "，自动去重 " + v[3]) + "，异常 " + b.bad;
                prefs.edit().putString("import", Book.stamp(Book.now()).substring(0, 16) + "\n" + note).apply();
                runOnUiThread(() -> showMonth(dest));
                return note;
            })));
    }
}
