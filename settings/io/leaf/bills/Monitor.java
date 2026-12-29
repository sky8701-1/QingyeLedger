package io.leaf.bills;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.*;

final class Monitor {
    final Main a;
    Trace.Journal journal = new Trace.Journal();
    long window;
    static long counter;
    boolean fetching, unreadable;
    int filter, limit = 12;
    AlertDialog detail;
    final String[] tabs = {"全部", "微信", "支付宝", "银行", "监听", "模拟"};

    Monitor(Main activity) { a = activity; }

    void resume() {
        Diagnostics.observer = new WeakReference<>(this);
        visit();
    }

    void pause() {
        if (Diagnostics.observer.get() == this) Diagnostics.observer.clear();
        forgetPreviews();
    }

    void forgetPreviews() {
        if (detail != null) { detail.dismiss(); detail = null; }
        for (Trace.Entry e : journal.entries) e.foreground = "";
        window = 0;
        journal = new Trace.Journal();
    }

    void visit() {
        forgetPreviews();
        fetching = false;
        unreadable = false;
        if (a.page != Page.DIAGNOSTICS || Diagnostics.observer.get() != this || !Diagnostics.enabled(a.app)) return;
        final long id = window = ++counter;
        fetching = true;
        Vault.IO.execute(() -> {
            Trace.Journal loaded = null;
            try { loaded = Diagnostics.read(a.app); } catch (Exception ignored) {}
            Trace.Journal j = loaded;
            a.runOnUiThread(() -> {
                if (id != window || !a.alive()) return;
                fetching = false;
                unreadable = j == null;
                if (j != null) journal = j;
                a.render(true);
            });
        });
    }

    void arrived(Trace.Entry e) {
        if (window == 0 || a.page != Page.DIAGNOSTICS || !a.alive()) return;
        if (e.window != window) e.foreground = "";
        journal.append(e);
        a.render(true);
    }

    void stateChanged() {
        if (a.alive() && (a.page == Page.CAPTURE || a.page == Page.SETTINGS || a.page == Page.DIAGNOSTICS)) a.render(true);
    }

    /** 统一融入设置首页「识别与通知」分组卡片。 */
    void addSettingsRow(LinearLayout card) {
        boolean on = Diagnostics.enabled(a.app);
        if (card.getChildCount() > 0) card.addView(Ui.divider(a, 48));
        LinearLayout row = a.box(true);
        a.pad(row, 4, 12, 4, 12);
        row.addView(Ui.iconBox(a, Icons.Kind.PULSE, on ? a.t.warnBg : a.t.surfaceAlt, on ? a.t.warn : a.t.sub, 36, 18));
        a.gap(row, 12);
        LinearLayout desc = a.box(false);
        a.weight(row, desc);
        a.txt(desc, "通知诊断", 16, a.t.ink, true);
        a.gap(desc, 3);
        a.txt(desc, on ? "已开启 · 仅本机加密保存最近 100 条" : "默认关闭 · 开启后可查过滤原因与模拟测试", 12, a.t.sub, false);
        a.gap(row, 8);
        Switch toggle = Ui.toggle(a, on, "通知诊断");
        toggle.setOnClickListener(v -> { toggle.setChecked(on); confirm(!on, false); });
        row.addView(toggle);
        a.fill(card, row);

        if (on) {
            card.addView(Ui.divider(a, 48));
            LinearLayout sub = a.box(true);
            sub.setBackground(Ui.rippleRound(a, 0x00000000, 12));
            a.pad(sub, 52, 11, 4, 11);
            a.weight(sub, a.label("打开通知诊断中心", 14, a.t.primary, true));
            sub.addView(Ui.iconView(a, Icons.Kind.CHEVRON_RIGHT, 16, a.t.primary));
            sub.setFocusable(true);
            sub.setOnClickListener(v -> { filter = 0; limit = 12; a.go(Page.DIAGNOSTICS); });
            a.fill(card, sub);
        }
    }

    void confirm(boolean enable, boolean clear) {
        String title = clear ? "清空本机诊断日志？" : enable ? "开启通知诊断？" : "关闭诊断并清空日志？";
        String note = clear
            ? "清除所有诊断事件与时间记录，之后继续监控。不会删除任何流水。"
            : enable
                ? "只诊断微信、支付宝和已选银行。即使暂停自动记账，诊断仍会接收通知。支付相关标题和正文会脱敏后加密保存，可能含商户、人名、时间和金额。\n\n普通消息仅在诊断页打开时可临时查看，验证码等敏感消息隐藏。模拟测试不会入账。关闭时清除本机日志。"
                : "本机诊断记录会被清除，正常记账、付款通知访问权限和同步设置保持不变。";
        Ui.showDialog(a, Ui.dialogBuilder(a).setTitle(title).setMessage(note).setNegativeButton("取消", null)
            .setPositiveButton(clear ? "清空" : enable ? "开启" : "关闭并清空", (d, i) -> {
                a.run(Vault.IO, "更新本机诊断设置", () -> {
                    Diagnostics.configure(a.app, enable, clear);
                    a.runOnUiThread(() -> {
                        if (a.alive()) {
                            filter = 0; limit = 12;
                            if (!clear) a.go(enable ? Page.DIAGNOSTICS : Page.SETTINGS); else a.go(a.page);
                        }
                    });
                    return clear ? "诊断日志已清空" : enable ? "本机诊断已开启" : "诊断已关闭，日志已清空";
                });
            }), false);
    }

    void center() {
        if (!Diagnostics.enabled(a.app)) {
            a.hint(a.content, "通知诊断已关闭。开启后才能查看日志和模拟测试。");
            return;
        }
        LinearLayout p = Ui.heroCard(a, a.content);
        a.txt(p, a.settings.capture.listener(), 19, a.t.heroInk, true);
        a.gap(p, 8);
        TextView times = a.label("最近连接   " + Trace.time(journal.connected) + "\n最近断开   " + Trace.time(journal.disconnected),
            12, a.t.heroSub, false);
        times.setFontFeatureSettings("tnum");
        a.fill(p, times);
        boolean active = a.settings.capture.enabled();
        a.gap(p, 8);
        a.txt(p, active ? "自动记账已开启" : "自动记账已暂停 · 仅诊断", 13, a.t.heroLime, true);
        if (!a.settings.capture.allowed() || !Capture.connected) {
            a.gap(p, 10);
            a.fill(p, a.button("检查系统通知权限", a.t.heroPill, a.t.heroInk, a.settings.capture::permission));
        }
        a.gap(p, 12);
        a.fill(p, a.button("模拟支付通知", a.t.dark ? a.t.primary : a.t.surface, a.t.dark ? a.t.onPrimary : a.t.primary, this::simulate));

        if (unreadable || a.prefs.getBoolean(Diagnostics.ERROR, false)) {
            p = Ui.card(a, a.content);
            a.txt(p, "本机诊断日志读写失败", 16, a.t.warn, true);
            a.hint(p, "请检查存储空间。近期事件可能只在当前页面可见。可尝试清空日志重新开始。");
        }

        int received = 0, parsed = 0, partial = 0, repeated = 0;
        List<Trace.Entry> rows = new ArrayList<>();
        for (Trace.Entry e : journal.entries) {
            if (e.kind == Trace.LIVE) {
                received++;
                if (e.recognized) parsed++;
                if (!e.complete) partial++;
                if (e.duplicate) repeated++;
            }
            if (filter == 0 || filter == 1 && e.kind == Trace.LIVE && Book.WX.equals(e.platform)
                || filter == 2 && e.kind == Trace.LIVE && Book.ALI.equals(e.platform)
                || filter == 3 && e.kind == Trace.LIVE && Rules.BANKS.containsValue(e.platform)
                || filter == 4 && e.kind == Trace.LINK || filter == 5 && e.kind == Trace.SAMPLE) rows.add(e);
        }

        p = Ui.card(a, a.content);
        LinearLayout metrics = a.box(true);
        a.fill(p, metrics);
        metricCol(metrics, "实收", received, a.t.ink);
        metricCol(metrics, "识别", parsed, a.t.primary);
        metricCol(metrics, "重复", repeated, a.t.warn);
        a.hint(p, "未识别或跳过 " + (received - parsed) + " 条，字段不全或隐藏 " + partial + " 条。统计最近 100 条实际通知（不含模拟）。");
        a.hint(p, "仅显示系统交给本应用的通知。点开记录核对标题、正文、金额、商户和时间。");

        a.fill(a.content, Ui.chips(a, tabs, filter, index -> { filter = index; limit = 12; a.render(true); }));
        a.gap(a.content, 12);

        if (fetching) {
            a.txt(a.content, "正在读取本机记录…", 14, a.t.sub, false);
        } else if (rows.isEmpty()) {
            Ui.emptyCard(a, a.content, "暂无匹配记录", "可先模拟一条通知。实测时请在收到微信、支付宝或已选银行通知后打开此页。");
        } else {
            p = Ui.listCard(a, a.content);
            int shown = Math.min(limit, rows.size());
            for (int i = 0; i < shown; i++) {
                if (i > 0) p.addView(Ui.divider(a, 0));
                Trace.Entry e = rows.get(i);
                LinearLayout row = a.box(false);
                row.setBackground(Ui.rippleRound(a, 0x00000000, 12));
                a.pad(row, 4, 12, 4, 12);
                a.fill(p, row);

                int headColor = e.kind == Trace.SAMPLE ? a.t.alipay : e.problem() ? a.t.warn : a.t.primary;
                LinearLayout top = a.box(true);
                a.fill(row, top);
                a.weight(top, a.label(e.summary(), 15, headColor, true));
                top.addView(Ui.iconView(a, Icons.Kind.CHEVRON_RIGHT, 15, headColor));

                a.gap(row, 3);
                String meta = (Trace.validTime(e.at) ? Trace.time(e.at).substring(5) : "时间异常")
                    + (e.amount.startsWith("¥") ? "    " + e.amount : "");
                TextView metaTxt = a.label(meta, 12, a.t.sub, false);
                metaTxt.setFontFeatureSettings("tnum");
                a.fill(row, metaTxt);
                a.gap(row, 3);
                a.txt(row, e.reason, 13, a.t.ink, false);
                row.setOnClickListener(v -> show(e));
                row.setFocusable(true);
            }
            if (rows.size() > limit) {
                a.fill(a.content, Ui.btnTonal(a, "更多记录 · 余 " + (rows.size() - limit) + " 条",
                    () -> { limit += 20; a.render(true); }));
            }
        }
        a.gap(a.content, 10);
        a.fill(a.content, Ui.btnDanger(a, "清空本机诊断日志", () -> confirm(true, true)));
    }

    private void metricCol(LinearLayout row, String label, int count, int color) {
        LinearLayout col = a.box(false);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView num = a.label(String.valueOf(count), 20, color, true);
        num.setFontFeatureSettings("tnum");
        col.addView(num);
        a.gap(col, 2);
        col.addView(a.label(label, 12, a.t.sub, false));
        a.weight(row, col);
    }

    void show(Trace.Entry e) {
        detail = Ui.showDialog(a, Ui.dialogBuilder(a)
            .setTitle(e.kind == Trace.SAMPLE ? "模拟解析结果" : e.kind == Trace.LINK ? "监听记录" : "通知详情")
            .setMessage(e.detail()).setPositiveButton("关闭", null), true);
    }

    void simulate() {
        if (!Diagnostics.enabled(a.app)) return;
        LinearLayout p = a.box(false);
        a.pad(p, 20, 6, 20, 14);
        ScrollView wrap = new ScrollView(a);
        wrap.addView(p);
        a.hint(p, "仅在本机运行同一套识别规则，不发送通知、不记账。测试结果会标为模拟。请用虚构数据。");
        a.hint(p, "模拟银行消息无需开启银行监听，不会更改你的设置。");
        a.gap(p, 10);

        List<String> packages = new ArrayList<>(Arrays.asList(Book.WECHAT, Book.ALIPAY));
        packages.addAll(Rules.BANKS.keySet());
        List<String> labels = new ArrayList<>();
        for (String pkg : packages) labels.add(Rules.source(pkg));

        a.txt(p, "来源应用", 13, a.t.sub, false);
        a.gap(p, 5);
        LinearLayout sourceWrap = a.box(true);
        sourceWrap.setBackground(Ui.outlined(a, a.t.surfaceAlt, a.t.border, 1, 13));
        a.pad(sourceWrap, 6, 2, 12, 2);
        Spinner source = new Spinner(a.themed);
        source.setBackgroundColor(0x00000000);
        source.setAdapter(new ArrayAdapter<>(a.themed, android.R.layout.simple_spinner_dropdown_item, labels));
        a.weight(sourceWrap, source);
        sourceWrap.addView(Ui.iconView(a, Icons.Kind.CHEVRON_DOWN, 16, a.t.sub));
        a.fill(p, sourceWrap);

        EditText title = Ui.input(a, p, "通知标题", false);
        EditText body = Ui.input(a, p, "通知正文", false);
        body.setSingleLine(false);
        body.setMinLines(2);
        body.setMaxLines(5);
        body.setGravity(Gravity.TOP | Gravity.START);
        title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        body.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1200)});

        String[][] presets = {
            {"微信付款", "微信支付", "支付成功 ￥12.50，商户：星河超市"},
            {"支付宝付款", "支付宝", "你已成功付款 28.60 元，商户：青叶书店"},
            {"退款到账", "支付宝", "退款到账 8.80 元，商户：花园餐厅"},
            {"金额缺失", "微信支付", "付款成功，商户：青叶书店"},
            {"多个金额", "支付宝", "支出 20.00 元，另有交易 3.00 元"},
            {"转账通知", "微信支付", "已向小林转账 25.00 元"},
            {"招商银行", "招商银行", "您尾号1234的账户消费人民币18.50元，余额210.80元"},
            {"农业银行", "农业银行", "借记卡转入 200.00 元，可用余额 420.00 元"},
            {"建设银行", "建设银行", "账户支出人民币 39.90 元，商户：星河超市"},
            {"工商银行", "工商银行", "工资收入人民币 3500.00 元，余额 4200.00 元"},
            {"中国银行", "中国银行", "账户转出 200.00 元，余额 350.00 元"},
            {"交通银行", "交通银行", "信用卡消费 80.00 元，可用额度 5200.00 元"}
        };
        title.setText(presets[0][1]);
        body.setText(presets[0][2]);
        a.hint(p, "选择示例后可修改标题与正文");
        for (int i = 0; i < presets.length; i += 2) {
            LinearLayout pair = a.box(true);
            a.gap(p, 6);
            a.fill(p, pair);
            for (int k = i; k < i + 2; k++) {
                String[] sample = presets[k];
                if (k > i) a.gap(pair, 6);
                a.weight(pair, Ui.btnCompact(a, sample[0], null, a.t.tint, a.t.tintInk, 0, () -> {
                    source.setSelection(sample[1].equals("微信支付") ? 0 : labels.indexOf(sample[1]));
                    title.setText(sample[1]);
                    body.setText(sample[2]);
                }));
            }
        }
        Ui.showDialog(a, Ui.dialogBuilder(a).setTitle("模拟支付通知").setView(wrap).setNegativeButton("取消", null)
            .setPositiveButton("测试解析", (d, i) -> {
                String token = Diagnostics.session(a.app);
                if (token.isEmpty()) return;
                String pkg = packages.get(source.getSelectedItemPosition());
                Rules.Config config = NotificationPreferences.rules(a.prefs);
                if (Rules.BANKS.containsKey(pkg)) config.banks.add(pkg);
                Trace.Entry e = Trace.simulate(pkg, title.getText().toString(), body.getText().toString(), System.currentTimeMillis(), config);
                filter = 0; limit = 12;
                Vault.IO.execute(() -> Diagnostics.append(a.app, token, e));
                show(e);
            }), true);
    }
}
