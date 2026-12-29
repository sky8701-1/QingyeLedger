package io.leaf.bills;

import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;

/** Read-only analytics. The sample period and rows never replace the activity's ledger. */
final class StatsPage {
    private static final String[] METRICS = {"支出", "收入", "退款"};
    private final Main a;
    private boolean yearly, priorYearly;
    private int metric, priorMetric, limit = 6;
    private YearMonth sample;
    private List<Book.Row> source;
    private YearMonth period;
    private boolean annual;
    private Stats data;
    private int generation;

    StatsPage(Main owner) { a = owner; }

    void leave() {
        if (sample != null) { yearly = priorYearly; metric = priorMetric; sample = null; }
        invalidate();
    }

    boolean exitSample() {
        if (sample == null) return false;
        leave();
        a.render(false);
        return true;
    }

    private void invalidate() {
        source = null; data = null; limit = 6; generation++;
    }

    private YearMonth current() { return sample == null ? a.month : sample; }

    private void move(YearMonth target) {
        if (sample == null) { a.month = target; a.limit = 35; }
        else sample = target;
        a.render(false);
    }

    private void choose() {
        if (!yearly && sample == null) { a.selectMonth(); return; }
        TreeSet<String> options = new TreeSet<>(Collections.reverseOrder());
        if (sample != null) {
            for (int i = 0; i < 12; i++) options.add(yearly ? String.valueOf(sample.getYear() + 1 - i) : sample.withMonth(i + 1).toString());
        } else {
            for (Book.Row r : a.visible) if (!r.notice) options.add(Book.stamp(r.time).substring(0, 4));
            options.add(String.valueOf(YearMonth.now(Book.ZONE).getYear()));
            options.add(String.valueOf(a.month.getYear()));
        }
        String[] list = options.toArray(new String[0]);
        Ui.showDialog(a, Ui.dialogBuilder(a).setTitle(yearly ? "选择年份" : "选择月份").setItems(list, (dlg, i) ->
            move(yearly ? current().withYear(Integer.parseInt(list[i])) : YearMonth.parse(list[i]))), false);
    }

    void show() {
        LinearLayout h = a.box(true);
        a.fill(a.content, h);
        a.weight(h, a.label("统计分析", 24, a.t.ink, true));
        Ui.Segmented range = Ui.segmentedWrap(a, new String[]{"月度", "年度"}, yearly ? 1 : 0, idx -> {
            yearly = idx == 1;
            a.render(false);
        });
        h.addView(range.view, new LinearLayout.LayoutParams(-2, -2));
        a.gap(a.content, 12);

        if (sample != null) {
            LinearLayout banner = a.box(true);
            banner.setBackground(Ui.round(a, a.t.warnBg, 15));
            a.pad(banner, 13, 8, 8, 8);
            banner.addView(Ui.iconView(a, Icons.Kind.INFO, 16, a.t.warn));
            a.gap(banner, 8);
            a.weight(banner, a.label("示例数据 · 不计入账本", 13, a.t.warn, true));
            banner.addView(Ui.btnCompact(a, "退出示例", null, a.t.surface, a.t.warn, a.t.border, this::exitSample));
            a.fill(a.content, banner);
            a.gap(a.content, 10);
        }

        YearMonth date = current();
        if (source != a.visible || !date.equals(period) || annual != yearly) {
            invalidate();
            period = date; annual = yearly; source = a.visible;
            if (sample != null) {
                data = Stats.calculate(StatsDemo.rows(date), date, yearly, new Categories(Collections.emptyMap())::resolve);
            } else {
                List<Book.Row> snapshot = source;
                Function<Book.Row, String> resolve = a.settings.categories.resolver();
                boolean year = annual;
                if (snapshot.size() < 500) data = Stats.calculate(snapshot, date, year, resolve);
                else {
                    int request = generation;
                    Vault.IO.execute(() -> {
                        Stats result = Stats.calculate(snapshot, date, year, resolve);
                        a.runOnUiThread(() -> {
                            if (a.alive() && generation == request && a.page == Page.STATS) {
                                data = result;
                                a.render(true);
                            }
                        });
                    });
                }
            }
        }
        if (data == null) { a.hint(a.content, "正在汇总流水…"); return; }

        overview(date);
        if (data.count == 0) {
            LinearLayout empty = Ui.emptyCard(a, a.content,
                (yearly ? "本年" : "本月") + "暂无正式流水",
                "可以切换日期，或用示例查看趋势和分类。待核对记录确认后才计入统计。");
            a.action(empty, "查看示例", () -> {
                priorYearly = yearly; priorMetric = metric; metric = 0;
                sample = a.month;
                invalidate();
                a.render(false);
            });
            a.gap(empty, 8);
            a.fill(empty, Ui.btnTonal(a, "回到账本记一笔", () -> { a.go(Page.HOME); a.edit(null); }));
            return;
        }
        trend();
        if (metric == 2) {
            if (!data.refundRows.isEmpty()) {
                a.fill(a.content, Ui.banner(a, Icons.Kind.INFO, "查看退款明细  ·  " + data.refundRows.size() + " 笔",
                    a.t.surface, a.t.primary, () -> details("退款", data.refundRows)));
                a.gap(a.content, 10);
            }
        } else {
            List<Stats.Group> groups = metric == 0 ? data.expenseGroups : data.incomeGroups;
            if (!groups.isEmpty()) {
                breakdown(groups, metric == 0 ? data.expense : data.income);
                ranking(metric == 0 ? data.topExpenses : data.topIncomes);
            }
        }
        a.hint(a.content, "按北京时间汇总正式流水。支出按原额统计，结余 = 收入 + 退款 − 支出。待核对记录不计入。");
    }

    private TextView signedHeroMoney(long fen, int size, int color) {
        boolean neg = fen < 0;
        String text = BigDecimal.valueOf(fen, 2).abs().toPlainString();
        TextView tv = a.label("", size, color, true);
        tv.setText(Ui.moneySpan(neg ? "−¥ " : "¥ ", text, size >= 24 ? 0.65f : 0.72f, size >= 24 ? 0.76f : 0.82f));
        tv.setFontFeatureSettings("tnum");
        tv.setMaxLines(1);
        tv.setAutoSizeTextTypeUniformWithConfiguration(10, size, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        return tv;
    }

    private void overview(YearMonth date) {
        LinearLayout p = Ui.heroCard(a, a.content);
        LinearLayout line = a.box(true);
        a.fill(p, line);
        int step = yearly ? 12 : 1;
        line.addView(Ui.iconButton(a, Icons.Kind.CHEVRON_LEFT, a.t.heroPill, a.t.heroInk, 0,
            yearly ? "上一年" : "上一个月", () -> move(date.minusMonths(step))));
        a.gap(line, 8);

        String caption = date.getYear() + " 年" + (yearly ? "" : " " + date.getMonthValue() + " 月");
        LinearLayout pill = a.box(true);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(Ui.rippleRound(a, a.t.heroPill, 18));
        pill.setMinimumHeight(a.d(36));
        a.pad(pill, 14, 6, 10, 6);
        TextView capTxt = a.label(caption, 15, a.t.heroInk, true);
        capTxt.setFontFeatureSettings("tnum");
        pill.addView(capTxt);
        a.gap(pill, 4);
        pill.addView(Ui.iconView(a, Icons.Kind.CHEVRON_DOWN, 15, a.t.heroInk));
        pill.setFocusable(true);
        pill.setOnClickListener(v -> choose());
        a.weight(line, pill);

        a.gap(line, 8);
        line.addView(Ui.iconButton(a, Icons.Kind.CHEVRON_RIGHT, a.t.heroPill, a.t.heroInk, 0,
            yearly ? "下一年" : "下一个月", () -> move(date.plusMonths(step))));

        a.gap(p, 14);
        a.txt(p, "结余  ·  " + data.count + " 笔", 12, a.t.heroSub, false);
        a.gap(p, 4);
        a.fill(p, signedHeroMoney(data.balance(), 30, a.t.heroInk));

        a.gap(p, 14);
        View hLine = new View(a);
        hLine.setBackgroundColor(a.t.heroDivider);
        p.addView(hLine, new LinearLayout.LayoutParams(-1, Math.max(1, a.d(1))));
        a.gap(p, 12);

        LinearLayout totals = a.box(true);
        a.fill(p, totals);
        long[] sums = {data.expense, data.income, data.refund};
        int[] cols = {a.t.heroInk, a.t.heroInk, a.t.heroLime};
        for (int i = 0; i < sums.length; i++) {
            if (i > 0) {
                View vLine = new View(a);
                vLine.setBackgroundColor(a.t.heroDivider);
                LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(Math.max(1, a.d(1)), a.d(28));
                vLp.setMargins(a.d(8), 0, a.d(10), 0);
                totals.addView(vLine, vLp);
            }
            LinearLayout col = a.box(false);
            a.weight(totals, col);
            a.txt(col, METRICS[i], 11, a.t.heroSub, false);
            a.gap(col, 4);
            a.fill(col, signedHeroMoney(sums[i], 15, cols[i]));
        }
    }

    private String comparison(long value, long previous) {
        String prior = yearly ? "上年" : "上月";
        if (data.previousCount == 0) return prior + "暂无正式流水";
        String base = prior + " ¥ " + Book.money(previous);
        if (value == previous) return base + "  ·  持平";
        if (previous == 0) return base + "  ·  本期新增";
        return base + String.format(Locale.ROOT, "  ·  %s %.1f%%", value > previous ? "增加" : "减少",
            Math.abs(value - previous) * 100.0 / previous);
    }

    private void trend() {
        LinearLayout p = Ui.card(a, a.content);
        Ui.Segmented seg = Ui.segmented(a, METRICS, metric, false, choice -> {
            metric = choice;
            limit = 6;
            a.render(true);
        });
        a.fill(p, seg.view);

        long[] values = metric == 0 ? data.expenses : metric == 1 ? data.incomes : data.refunds;
        long total = metric == 0 ? data.expense : metric == 1 ? data.income : data.refund;
        long old = metric == 0 ? data.previousExpense : metric == 1 ? data.previousIncome : data.previousRefund;

        a.gap(p, 14);
        LinearLayout head = a.box(true);
        a.fill(p, head);
        a.weight(head, a.label(METRICS[metric] + "趋势", 17, a.t.ink, true));
        head.addView(Ui.moneyView(a, "¥ ", total, 17, a.t.primary, 0.75f, 0.85f, false));
        a.hint(p, comparison(total, old));
        if (total == 0) { a.hint(p, "本期暂无" + METRICS[metric] + "。"); return; }

        int peak = 0;
        for (int i = 1; i < values.length; i++) if (values[i] > values[peak]) peak = i;
        a.gap(p, 10);
        TextView selected = a.label("最高  ·  " + point(peak, values[peak]), 13, a.t.primary, true);
        selected.setFontFeatureSettings("tnum");
        View chart = StatsCharts.trend(a, values, yearly, peak, i -> selected.setText(point(i, values[i])));
        p.addView(chart, new LinearLayout.LayoutParams(-1, a.d(172)));
        a.gap(p, 10);
        LinearLayout legend = a.box(true);
        a.fill(p, legend);
        a.weight(legend, selected);
        a.gap(legend, 8);
        legend.addView(a.label("点按或滑动查看", 12, a.t.sub, false));
    }

    private String point(int index, long fen) {
        return (index + 1) + (yearly ? " 月" : " 日") + "   ¥ " + Book.money(fen);
    }

    private String share(long part, long total) {
        if (total <= 0) return "0%";
        double ratio = part * 100.0 / total;
        return ratio > 0 && ratio < 0.1 ? "<0.1%" : String.format(Locale.ROOT, "%.1f%%", ratio);
    }

    private TextView single(String name, int size) {
        TextView tv = a.label(name, size, a.t.ink, true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }

    private void breakdown(List<Stats.Group> groups, long total) {
        int[] colors = a.t.chartColors;
        LinearLayout p = Ui.card(a, a.content);
        a.txt(p, "分类占比", 17, a.t.ink, true);
        a.gap(p, 14);

        long[] slices = new long[Math.min(groups.size(), colors.length)];
        for (int i = 0; i < groups.size(); i++) slices[Math.min(i, slices.length - 1)] += groups.get(i).fen;
        LinearLayout overview = a.box(true);
        a.fill(p, overview);
        View ring = StatsCharts.donut(a, slices, colors, METRICS[metric] + "分类", groups.size() + " 类");
        overview.addView(ring, new LinearLayout.LayoutParams(a.d(124), a.d(124)));
        a.gap(overview, 18);

        LinearLayout summary = a.box(false);
        a.weight(overview, summary);
        Stats.Group top = groups.get(0);
        a.txt(summary, "占比最高", 12, a.t.sub, false);
        a.gap(summary, 4);
        a.fill(summary, single(top.name, 17));
        a.gap(summary, 4);
        TextView topShare = a.label(share(top.fen, total), 22, a.t.primary, true);
        topShare.setFontFeatureSettings("tnum");
        a.fill(summary, topShare);
        a.gap(summary, 3);
        a.fill(summary, Ui.moneyView(a, "¥ ", top.fen, 13, a.t.sub, 0.85f, 0.90f, false));

        a.hint(p, "点击分类查看流水" + (groups.size() > 6 ? "，第七类起合并为灰色。" : "。"));
        a.gap(p, 6);

        int n = Math.min(groups.size(), limit);
        for (int i = 0; i < n; i++) {
            if (i > 0) p.addView(Ui.divider(a, 0));
            Stats.Group group = groups.get(i);
            int sliceColor = colors[Math.min(i, colors.length - 1)];

            LinearLayout item = a.box(false);
            item.setBackground(Ui.rippleRound(a, 0x00000000, 12));
            a.pad(item, 4, 11, 4, 11);
            a.fill(p, item);

            LinearLayout row = a.box(true);
            a.fill(item, row);
            View dot = new View(a);
            dot.setBackground(Ui.round(a, sliceColor, 5));
            row.addView(dot, new LinearLayout.LayoutParams(a.d(10), a.d(10)));
            a.gap(row, 9);
            a.weight(row, single(group.name, 15));
            a.gap(row, 6);
            TextView pct = a.label(share(group.fen, total), 12, a.t.sub, false);
            pct.setFontFeatureSettings("tnum");
            row.addView(pct);
            a.gap(row, 10);
            row.addView(Ui.moneyView(a, "¥ ", group.fen, 15, a.t.ink, 0.80f, 0.86f, false));
            a.gap(row, 4);
            row.addView(Ui.iconView(a, Icons.Kind.CHEVRON_RIGHT, 15, a.t.sub));

            a.gap(item, 7);
            float ratio = total > 0 ? Math.max(0.02f, Math.min(1f, (float) group.fen / total)) : 0f;
            LinearLayout track = a.box(true);
            track.setBackground(Ui.round(a, a.t.surfaceAlt, 2));
            View bar = new View(a);
            bar.setBackground(Ui.round(a, sliceColor, 2));
            track.addView(bar, new LinearLayout.LayoutParams(0, a.d(4), ratio));
            if (ratio < 1f) {
                track.addView(new Space(a), new LinearLayout.LayoutParams(0, a.d(4), 1f - ratio));
            }
            item.addView(track, new LinearLayout.LayoutParams(-1, a.d(4)));

            item.setFocusable(true);
            item.setOnClickListener(v -> details(group.name, group.rows));
        }
        if (n < groups.size()) {
            a.gap(p, 8);
            a.fill(p, Ui.btnTonal(a, "更多分类  ·  还有 " + (groups.size() - n) + " 类",
                () -> { limit += 20; a.render(true); }));
        }
    }

    private void ranking(List<Book.Row> top) {
        LinearLayout p = Ui.card(a, a.content);
        a.txt(p, "大额" + METRICS[metric] + "  ·  前 " + top.size() + " 笔", 17, a.t.ink, true);
        a.gap(p, 6);
        for (int i = 0; i < top.size(); i++) {
            if (i > 0) p.addView(Ui.divider(a, 34));
            Book.Row r = top.get(i);
            LinearLayout line = a.box(true);
            line.setBackground(Ui.rippleRound(a, 0x00000000, 12));
            a.pad(line, 4, 11, 4, 11);
            a.fill(p, line);

            boolean top3 = i < 3;
            TextView rank = a.label(String.valueOf(i + 1), 12, top3 ? a.t.tintInk : a.t.sub, true);
            rank.setGravity(Gravity.CENTER);
            rank.setBackground(Ui.round(a, top3 ? a.t.tint : a.t.surfaceAlt, 12));
            line.addView(rank, new LinearLayout.LayoutParams(a.d(24), a.d(24)));
            a.gap(line, 10);

            LinearLayout desc = a.box(false);
            a.weight(line, desc);
            a.fill(desc, single(r.title(), 15));
            a.gap(desc, 2);
            TextView dt = a.label(Book.stamp(r.time).substring(5, 10), 12, a.t.sub, false);
            dt.setFontFeatureSettings("tnum");
            a.fill(desc, dt);

            a.gap(line, 8);
            line.addView(Ui.moneyView(a, "¥ ", r.fen, 15, a.t.ink, 0.80f, 0.86f, false));
            a.gap(line, 4);
            line.addView(Ui.iconView(a, Icons.Kind.CHEVRON_RIGHT, 15, a.t.sub));
            line.setFocusable(true);
            line.setOnClickListener(v -> open(r));
        }
    }

    private void details(String name, List<Book.Row> rows) {
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Book.Row getItem(int position) { return rows.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int i, View reuse, ViewGroup parent) {
                Book.Row r = getItem(i);
                LinearLayout row = reuse == null ? a.box(true) : (LinearLayout) reuse;
                row.removeAllViews();
                a.pad(row, 20, 11, 20, 11);
                LinearLayout desc = a.box(false);
                a.weight(row, desc);
                a.fill(desc, single(r.title(), 14));
                a.gap(desc, 2);
                TextView dt = a.label(Book.stamp(r.time).substring(0, 10), 12, a.t.sub, false);
                dt.setFontFeatureSettings("tnum");
                a.fill(desc, dt);
                a.gap(row, 8);
                row.addView(Ui.moneyView(a, "¥ ", r.fen, 14, a.t.primary, 0.82f, 0.88f, false));
                return row;
            }
        };
        Ui.showDialog(a, Ui.dialogBuilder(a)
            .setTitle((sample == null ? "" : "示例  ·  ") + name + "  ·  " + rows.size() + " 笔")
            .setAdapter(adapter, (d, i) -> open(rows.get(i)))
            .setPositiveButton("关闭", null), true);
    }

    private void open(Book.Row row) {
        if (sample == null) a.detail(row);
        else a.dialog("示例数据  ·  " + row.title(), row.displayTime() + "\n" + row.direction()
            + "  ¥ " + Book.money(row.fen) + "\n该示例仅供查看，不计入账本。");
    }
}
