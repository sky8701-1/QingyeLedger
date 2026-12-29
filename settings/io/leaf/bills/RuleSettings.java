package io.leaf.bills;

import android.app.AlertDialog;
import android.widget.*;
import java.util.*;

final class RuleSettings {
    final Main a;

    RuleSettings(Main owner) { a = owner; }

    void save(Rules.Config r) {
        NotificationPreferences.saveRules(a.prefs, r);
        a.render(true);
    }

    interface Change { void set(boolean on); }

    void toggle(LinearLayout p, String title, boolean on, Change action) {
        LinearLayout row = a.box(true);
        a.fill(p, row);
        a.weight(row, a.label(title, 16, a.t.ink, true));
        Switch sw = Ui.toggle(a, on, title);
        sw.setOnCheckedChangeListener((v, x) -> action.set(x));
        row.addView(sw);
    }

    /** 统一融入设置首页「识别与通知」分组卡片。 */
    void addSettingsRows(LinearLayout card) {
        Rules.Config r = NotificationPreferences.rules(a.prefs);
        if (card.getChildCount() > 0) card.addView(Ui.divider(a, 48));
        LinearLayout row = a.box(true);
        a.pad(row, 4, 12, 4, 12);
        row.addView(Ui.iconBox(a, Icons.Kind.INFO, a.t.tint, a.t.tintInk, 36, 18));
        a.gap(row, 12);
        LinearLayout desc = a.box(false);
        a.weight(row, desc);
        a.txt(desc, "宽松识别", 16, a.t.ink, true);
        a.gap(desc, 3);
        a.txt(desc, r.loose
            ? "不确定的付款和命中过滤词的消息先留在本机待核对"
            : "严格模式：跳过不确定付款及命中过滤词的消息", 12, a.t.sub, false);
        a.gap(row, 8);
        Switch sw = Ui.toggle(a, r.loose, "宽松识别");
        sw.setOnCheckedChangeListener((v, on) -> { r.loose = on; save(r); });
        row.addView(sw);
        a.fill(card, row);

        String wordSummary = r.useWords ? (r.words.size() - r.disabled.size()) + " 个已启用 · 验证码与密码始终保护" : "过滤词已暂停";
        SettingsPage.navRow(a, card, Icons.Kind.SLIDERS, a.t.tint, a.t.tintInk,
            "通知过滤词", wordSummary, () -> a.go(Page.WORDS));
        SettingsPage.navRow(a, card, Icons.Kind.BANK, a.t.alipayBg, a.t.alipay,
            "银行通知", "已启用 " + r.banks.size() + " 家手机银行 App", () -> a.go(Page.BANKS));
    }

    void banks() {
        Rules.Config r = NotificationPreferences.rules(a.prefs);
        LinearLayout p = Ui.card(a, a.content);
        a.txt(p, "选择手机银行 App", 17, a.t.ink, true);
        a.hint(p, "默认关闭。仅处理下方已开启的银行 App 通知，无需读取短信。请在银行 App 中开启动账提醒，并允许系统通知。");
        a.hint(p, "银行与微信、支付宝可能同时提醒。银行通知先进入「账本 → 待核对」。同额且时间相近的已有流水会在确认前提示。");
        if (!a.settings.capture.allowed()) a.action(p, "打开通知使用权", a.settings.capture::permission);

        LinearLayout list = Ui.listCard(a, a.content);
        int i = 0;
        for (Map.Entry<String, String> entry : Rules.BANKS.entrySet()) {
            if (i++ > 0) list.addView(Ui.divider(a, 0));
            String pkg = entry.getKey();
            String name = entry.getValue();
            LinearLayout row = a.box(true);
            a.pad(row, 4, 12, 4, 12);
            a.weight(row, a.label(name, 15, a.t.ink, true));
            Switch sw = Ui.toggle(a, r.banks.contains(pkg), name);
            sw.setOnCheckedChangeListener((v, on) -> {
                if (on) r.banks.add(pkg); else r.banks.remove(pkg);
                save(r);
            });
            row.addView(sw);
            a.fill(list, row);
        }

        LinearLayout actions = a.box(true);
        a.fill(a.content, actions);
        a.weight(actions, Ui.btnTonal(a, "全部开启", () -> { r.banks.addAll(Rules.BANKS.keySet()); save(r); }));
        a.gap(actions, 10);
        a.weight(actions, Ui.btnOutline(a, "全部关闭", a.t.sub, () -> { r.banks.clear(); save(r); }));
        a.hint(a.content, "仅按应用包名区分来源。请以银行官方账单核对交易。关闭不会删除已有待核对记录。");
    }

    void words() {
        Rules.Config r = NotificationPreferences.rules(a.prefs);
        LinearLayout p = Ui.card(a, a.content);
        toggle(p, "启用过滤词", r.useWords, b -> { r.useWords = b; save(r); });
        a.hint(p, "按通知标题和正文中的文字匹配，英文不区分大小写。关闭总开关保留各词状态。验证码和密码保护不能关闭。");
        a.hint(p, "宽松模式将命中词的支付消息送待核对。明确付款成功时，系统会区分红包抵扣、链接等附加提示。严格模式直接跳过命中的通知。");
        a.action(p, "添加过滤词", () -> {
            LinearLayout form = a.box(false);
            a.pad(form, 20, 6, 20, 12);
            EditText word = Ui.input(a, form, "输入关键词，不要输入真实验证码或密码", false);
            AlertDialog d = Ui.showDialog(a, Ui.dialogBuilder(a).setTitle("添加过滤词").setView(form)
                .setNegativeButton("取消", null).setPositiveButton("添加", null), true);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try { r.add(word.getText().toString()); d.dismiss(); save(r); }
                catch (IllegalArgumentException e) { word.setError(e.getMessage()); }
            });
        });
        a.gap(p, 8);
        a.fill(p, Ui.btnOutline(a, "恢复默认词表", a.t.sub, () -> Ui.showDialog(a, Ui.dialogBuilder(a)
            .setTitle("恢复默认过滤词？")
            .setMessage("移除自定义词，恢复所有默认词的启用状态。")
            .setNegativeButton("取消", null)
            .setPositiveButton("恢复", (d, i) -> {
                r.words.clear();
                r.words.addAll(Rules.DEFAULTS);
                r.disabled.clear();
                r.useWords = true;
                save(r);
            }), false)));

        LinearLayout list = Ui.card(a, a.content);
        LinearLayout head = a.box(true);
        a.fill(list, head);
        a.weight(head, a.label("过滤词列表", 17, a.t.ink, true));
        head.addView(Ui.badge(a, r.words.size() + " 个", a.t.surfaceAlt, a.t.sub));
        List<String> words = new ArrayList<>(r.words);
        words.sort(Comparator.comparingInt(w -> Rules.DEFAULTS.contains(w) ? 1 : 0));
        if (words.isEmpty()) { a.hint(list, "尚未设置过滤词。"); return; }

        a.gap(list, 6);
        for (int i = 0; i < words.size(); i++) {
            if (i > 0) list.addView(Ui.divider(a, 0));
            String word = words.get(i);
            LinearLayout line = a.box(true);
            a.pad(line, 2, 10, 2, 10);
            a.fill(list, line);
            a.weight(line, a.label(word, 15, r.disabled.contains(word) || !r.useWords ? a.t.sub : a.t.ink, true));
            Switch sw = Ui.toggle(a, !r.disabled.contains(word), "启用 " + word);
            sw.setEnabled(r.useWords);
            sw.setOnCheckedChangeListener((button, on) -> {
                if (on) r.disabled.remove(word); else r.disabled.add(word);
                save(r);
            });
            line.addView(sw);
            a.gap(line, 8);
            line.addView(Ui.iconButton(a, Icons.Kind.TRASH, a.t.dangerBg, a.t.danger, 0, "删除 " + word,
                () -> Ui.showDialog(a, Ui.dialogBuilder(a).setTitle("删除「" + word + "」？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除", (d, k) -> { r.remove(word); save(r); }), false)));
        }
    }
}
