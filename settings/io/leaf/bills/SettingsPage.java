package io.leaf.bills;

import android.text.TextUtils;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Settings overview and shared navigation for its detail pages. */
final class SettingsPage {
    private final Main a;
    private final RuleSettings rules;
    private final SyncSettings sync;
    final CaptureSettings capture;
    final CategorySettings categories;
    final Monitor monitor;
    final AppUpdates updates;

    SettingsPage(Main owner) {
        a = owner;
        capture = new CaptureSettings(a);
        categories = new CategorySettings(a);
        rules = new RuleSettings(a);
        monitor = new Monitor(a);
        sync = new SyncSettings(a);
        updates = new AppUpdates(a);
    }

    void show() {
        if (a.page == Page.SETTINGS) {
            overview();
            return;
        }
        LinearLayout head = a.box(true);
        a.fill(a.content, head);
        head.addView(Ui.iconButton(a, Icons.Kind.BACK, a.t.surface, a.t.ink, a.t.border,
            "返回" + a.page.parent.title, () -> a.go(a.page.parent)));
        a.gap(head, 12);
        TextView title = a.label(a.page.title, 22, a.t.ink, true);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        a.weight(head, title);
        a.gap(a.content, 16);

        switch (a.page) {
            case CAPTURE: capture.show(); break;
            case CLOUD: sync.show(); break;
            case CATEGORIES: categories.show(); break;
            case AI: categories.ai.show(); break;
            case WORDS: rules.words(); break;
            case BANKS: rules.banks(); break;
            case DIAGNOSTICS: monitor.center(); break;
        }
    }

    private void overview() {
        a.txt(a.content, Page.SETTINGS.title, 25, a.t.ink, true);
        a.gap(a.content, 14);

        a.fill(a.content, Ui.sectionHeader(a, "记账与同步"));
        LinearLayout core = Ui.listCard(a, a.content);
        entry(core, Icons.Kind.BELL, a.t.tint, a.t.tintInk, Page.CAPTURE, capture.status());
        entry(core, Icons.Kind.CLOUD, a.t.alipayBg, a.t.alipay, Page.CLOUD, sync.status());
        entry(core, Icons.Kind.TAG, a.t.localBg, a.t.local, Page.CATEGORIES, categories.status());

        a.fill(a.content, Ui.sectionHeader(a, "识别与通知"));
        LinearLayout notify = Ui.listCard(a, a.content);
        rules.addSettingsRows(notify);
        monitor.addSettingsRow(notify);

        a.fill(a.content, Ui.sectionHeader(a, "外观"));
        LinearLayout appear = Ui.card(a, a.content);
        LinearLayout top = a.box(true);
        a.fill(appear, top);
        top.addView(Ui.iconBox(a, a.t.dark ? Icons.Kind.MOON : Icons.Kind.SUN, a.t.tint, a.t.tintInk, 36, 18));
        a.gap(top, 12);
        LinearLayout meta = a.box(false);
        a.weight(top, meta);
        a.txt(meta, "外观主题", 16, a.t.ink, true);
        a.gap(meta, 2);
        a.txt(meta, "当前：" + Theme.MODE_LABELS[a.themeMode] + (a.t.dark ? "（深林暗色）" : "（青叶浅色）"), 12, a.t.sub, false);
        a.gap(appear, 12);
        Ui.Segmented seg = Ui.segmented(a, Theme.MODE_LABELS, a.themeMode, false, a::setThemeMode);
        a.fill(appear, seg.view);

        String version = updates.installed();
        a.fill(a.content, Ui.sectionHeader(a, "应用更新"));
        navRow(a, Ui.listCard(a, a.content), Icons.Kind.REFRESH, a.t.tint, a.t.tintInk,
            "检查更新", "当前版本 " + version + "  ·  点击检查 GitHub 新版", updates::check);

        LinearLayout footer = a.box(false);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        a.pad(footer, 12, 8, 12, 10);
        ImageView logo = new ImageView(a);
        logo.setImageDrawable(Icons.leaf(a, 28));
        footer.addView(logo, new LinearLayout.LayoutParams(a.d(28), a.d(28)));
        a.gap(footer, 8);
        TextView ver = a.label("青叶账本  " + version, 14, a.t.ink, true);
        ver.setGravity(Gravity.CENTER);
        footer.addView(ver);
        a.gap(footer, 4);
        TextView license = a.label("使用 Zip4j 2.12.0 和 Gson 2.14.0，遵循 Apache 2.0 许可。", 12, a.t.sub, false);
        license.setGravity(Gravity.CENTER);
        footer.addView(license);
        a.fill(a.content, footer);
    }

    static void navRow(Main a, LinearLayout card, Icons.Kind icon, int iconBg, int iconFg,
                       String title, String summary, Runnable click) {
        if (card.getChildCount() > 0) card.addView(Ui.divider(a, 48));
        LinearLayout row = a.box(true);
        row.setBackground(Ui.rippleRound(a, 0x00000000, 12));
        a.pad(row, 4, 12, 4, 12);
        row.addView(Ui.iconBox(a, icon, iconBg, iconFg, 36, 18));
        a.gap(row, 12);
        LinearLayout details = a.box(false);
        a.weight(row, details);
        a.txt(details, title, 16, a.t.ink, true);
        a.gap(details, 3);
        TextView sub = a.label(summary, 12, a.t.sub, false);
        sub.setMaxLines(2);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        a.fill(details, sub);
        a.gap(row, 8);
        row.addView(Ui.iconView(a, Icons.Kind.CHEVRON_RIGHT, 16, a.t.sub));
        row.setContentDescription(title + "，" + summary);
        row.setFocusable(true);
        row.setOnClickListener(v -> click.run());
        a.fill(card, row);
    }

    private void entry(LinearLayout panel, Icons.Kind icon, int iconBg, int iconFg, Page page, String summary) {
        navRow(a, panel, icon, iconBg, iconFg, page.title, summary, () -> a.go(page));
    }
}
