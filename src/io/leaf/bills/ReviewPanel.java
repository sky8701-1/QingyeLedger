package io.leaf.bills;

import android.text.TextUtils;
import android.widget.*;
import java.util.*;

final class ReviewPanel {
    final Main a;
    Inbox box = new Inbox();
    boolean error;
    int limit = 10;

    ReviewPanel(Main owner) { a = owner; }

    List<Inbox.Item> month(long start, long end) {
        List<Inbox.Item> list = box.list(a.book, false);
        list.removeIf(i -> i.time / 1000 < start || i.time / 1000 >= end);
        return list;
    }

    void show(List<Inbox.Item> list) {
        if (error) {
            LinearLayout panel = Ui.card(a, a.content);
            a.txt(panel, "本机待核对列表读取失败，请勿清除应用数据。", 15, a.t.warn, true);
            a.action(panel, "重新读取", () -> a.refresh(true));
            return;
        }
        if (list.isEmpty()) return;
        if (a.filter == 0) {
            a.fill(a.content, Ui.banner(a, Icons.Kind.INFO, "有 " + list.size() + " 条通知需人工核对",
                a.t.warnBg, a.t.warn, () -> { a.filter = 4; limit = 10; a.render(true); }));
            a.gap(a.content, 10);
            return;
        }
        if (a.filter != 4) return;
        LinearLayout panel = Ui.card(a, a.content);
        LinearLayout head = a.box(true);
        a.fill(panel, head);
        a.weight(head, a.label("人工核对", 17, a.t.ink, true));
        head.addView(Ui.badge(a, list.size() + " 条", a.t.warnBg, a.t.warn));
        a.hint(panel, "未计入收支，不同步。点开可补充金额、核对方向并入账，或忽略重复及本人账户间划转。");
        a.gap(panel, 6);

        int count = Math.min(limit, list.size());
        for (int index = 0; index < count; index++) {
            Inbox.Item item = list.get(index);
            if (index > 0) panel.addView(Ui.divider(a, 0));
            LinearLayout row = a.box(false);
            row.setBackground(Ui.rippleRound(a, 0x00000000, 12));
            a.pad(row, 4, 12, 4, 12);
            a.fill(panel, row);

            LinearLayout top = a.box(true);
            a.fill(row, top);
            TextView title = a.label(item.platform + " · " + item.direction, 15, a.t.warn, true);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            a.weight(top, title);
            a.gap(top, 8);
            TextView amount = a.label(item.amount(), 15, a.t.warn, true);
            amount.setFontFeatureSettings("tnum");
            top.addView(amount);
            a.gap(top, 4);
            top.addView(Ui.iconView(a, Icons.Kind.CHEVRON_RIGHT, 15, a.t.warn));

            a.gap(row, 4);
            a.txt(row, item.stamp().substring(5) + "  " + item.party, 12, a.t.sub, false);
            a.gap(row, 3);
            a.txt(row, item.reason, 13, a.t.ink, false);
            row.setFocusable(true);
            row.setOnClickListener(v -> inspect(item));
        }
        if (limit < list.size()) {
            a.gap(panel, 8);
            a.fill(panel, Ui.btnTonal(a, "查看更多待核对通知", () -> { limit += 15; a.render(true); }));
        }
    }

    String warning(Inbox.Item item, long amount) {
        String other = Inbox.near(item, a.book, amount);
        if (!other.isEmpty()) return "3 分钟内已有同额流水\n" + other + "\n请检查是否为同一笔，重复时请选择忽略。";
        if (box.other(item, a.book, amount)) return "3 分钟内还有其他同额通知，请核查是否来自同一笔交易。";
        return "";
    }

    void inspect(Inbox.Item item) {
        String duplicate = warning(item, item.fen);
        Ui.showDialog(a, Ui.dialogBuilder(a).setTitle("待核对通知")
            .setMessage(item.message() + (duplicate.isEmpty() ? "" : "\n\n" + duplicate)
                + "\n\n通知时间可能不同于交易时间。请核对官方记录后入账。")
            .setNegativeButton("关闭", null)
            .setNeutralButton("忽略", (b, i) -> hide(item, true))
            .setPositiveButton("核对入账", (b, i) -> a.edit(null, item)), true);
    }

    void hide(Inbox.Item item, boolean hidden) {
        a.run(Vault.IO, "更新待核对通知", () -> {
            Vault.dismiss(a.app, item.id, hidden);
            return hidden ? "已忽略，可在「设置 → 自动记账」恢复" : "已恢复到待核对";
        });
    }

    void restore() {
        List<Inbox.Item> list = box.list(a.book, true);
        if (list.isEmpty()) { a.toast("没有被忽略的人工核对通知"); return; }
        String[] lines = new String[list.size()];
        for (int i = 0; i < lines.length; i++) {
            Inbox.Item item = list.get(i);
            lines[i] = item.stamp() + "\n" + item.platform + "  " + item.direction + "  " + item.amount();
        }
        Ui.showDialog(a, Ui.dialogBuilder(a).setTitle("恢复待核对通知")
            .setItems(lines, (b, i) -> hide(list.get(i), false)), true);
    }
}
