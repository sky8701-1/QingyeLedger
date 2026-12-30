package io.leaf.bills;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

final class CaptureSettings {
    private final Main a;

    CaptureSettings(Main owner) { a = owner; }

    boolean allowed() {
        return a.getSystemService(NotificationManager.class)
            .isNotificationListenerAccessGranted(new ComponentName(a, Capture.class));
    }

    void permission() {
        try {
            a.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception e) {
            a.dialog("通知使用权", "请在系统设置里搜索「通知使用权」或「通知访问权限」，选择青叶账本。");
        }
    }

    boolean enabled() { return NotificationPreferences.captureEnabled(a.prefs); }

    String listener() {
        return !allowed() ? "未授权通知访问" : Capture.connected ? "监听已连接" : "已授权，等待系统连接";
    }

    String status() {
        if (!allowed()) return "未授权通知访问";
        if (!enabled()) return "识别已暂停";
        return Capture.connected ? "正在接收支付通知" : "已授权，等待系统连接";
    }

    void show() {
        boolean ok = allowed() && enabled() && Capture.connected;
        LinearLayout p = Ui.card(a, a.content);
        LinearLayout head = a.box(true);
        a.fill(p, head);
        a.weight(head, a.label(status(), 18, ok ? a.t.primary : a.t.ink, true));
        head.addView(Ui.badge(a, ok ? "运行中" : !allowed() ? "需授权" : !enabled() ? "已暂停" : "待连接",
            ok ? a.t.tint : a.t.warnBg, ok ? a.t.tintInk : a.t.warn));
        a.hint(p, "接收微信、支付宝和已选银行的通知。系统未送达的通知可能漏记，请定期用官方账单核对。");
        long last = a.prefs.getLong("last", 0);
        if (last > 0) a.hint(p, "最近识别  " + Book.stamp(last));
        if (a.prefs.contains("error")) {
            a.gap(p, 8);
            a.txt(p, a.prefs.getString("error", ""), 13, a.t.warn, false);
        }
        controls(p);
        if (Diagnostics.enabled(a.app)) {
            a.gap(p, 8);
            a.fill(p, Ui.btnTonal(a, "打开通知诊断中心", () -> a.go(Page.DIAGNOSTICS)));
        }
        if (!a.error.isEmpty()) {
            a.hint(p, "暂时无法读取账本，请重新读取后再恢复记录或导入。");
            a.action(p, "重新读取", () -> a.refresh(true));
            return;
        }
        a.gap(p, 8);
        a.fill(p, Ui.btnOutline(a, "恢复已隐藏的通知或流水", a.t.sub, a::undo));
        if (!a.reviewPanel.box.list(a.book, true).isEmpty()) {
            a.gap(p, 8);
            a.fill(p, Ui.btnOutline(a, "恢复已忽略的人工核对通知", a.t.sub, a.reviewPanel::restore));
        }
        importGuide();
    }

    private void controls(LinearLayout p) {
        boolean granted = allowed(), active = enabled();
        a.action(p, granted ? "管理系统通知权限" : "打开系统通知权限", this::permission);
        if (granted) {
            a.gap(p, 8);
            a.fill(p, Ui.btnTonal(a, active ? "暂停识别" : "继续识别", () -> {
                NotificationPreferences.setCaptureEnabled(a.prefs, !active);
                a.render(true);
            }));
        }
    }

    private void stepRow(LinearLayout p, String num, String title, String desc) {
        LinearLayout row = a.box(true);
        row.setGravity(Gravity.TOP);
        a.pad(row, 0, 8, 0, 4);
        TextView dot = a.label(num, 12, a.t.tintInk, true);
        dot.setGravity(Gravity.CENTER);
        dot.setBackground(Ui.round(a, a.t.tint, 11));
        row.addView(dot, new LinearLayout.LayoutParams(a.d(22), a.d(22)));
        a.gap(row, 10);
        LinearLayout text = a.box(false);
        a.weight(row, text);
        a.txt(text, title, 14, a.t.ink, true);
        a.gap(text, 2);
        a.txt(text, desc, 12, a.t.sub, false);
        a.fill(p, row);
    }

    private void importGuide() {
        LinearLayout p = Ui.card(a, a.content);
        a.txt(p, "导入历史账本或月度账单", 17, a.t.ink, true);
        a.hint(p, "原账本可直接选择 JSON 或 CSV（推荐保留毫秒时间的 JSON）。相同 ID 只记一次。");
        a.gap(p, 6);
        stepRow(p, "1", "支付宝", "我的 → 账单 → 右上角菜单 → 开具交易流水证明");
        stepRow(p, "2", "微信", "我 → 服务 → 钱包 → 账单 → 右上角菜单 → 下载账单或开具交易流水证明");
        a.hint(p, "选择「用于个人对账」和全部交易，保存邮箱中的 ZIP。一次选择一个平台的文件，解压码可在服务消息中查看。");
        a.action(p, "选择 JSON、CSV、XLSX 或 ZIP", a::pick);
        String report = a.prefs.getString("import", "");
        if (!report.isEmpty()) {
            a.gap(p, 10);
            TextView r = a.label(report, 12, a.t.tintInk, false);
            r.setBackground(Ui.round(a, a.t.tint, 12));
            a.pad(r, 12, 9, 12, 9);
            a.fill(p, r);
        }

        LinearLayout guide = Ui.card(a, a.content);
        a.txt(guide, "如何核对", 17, a.t.ink, true);
        a.hint(guide, "到「账本 → 待核对」，点开微信、支付宝的暂记付款或退款，点「确认入账」即可计入收支。重复提醒可点「忽略这条通知」。");
        a.hint(guide, "导入官方账单时，平台、方向、金额相同且相差不超过 3 分钟的记录自动一对一匹配。已手动确认的流水只算一次，保留分类和备注。");
        a.hint(guide, "历史账本保留收入，退款单列。原账本没有支付订单号，不能和官方账单按 ID 去重。请避开已导入的相同交易。");
    }
}
