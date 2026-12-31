package io.leaf.bills;

import android.Manifest;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

final class CaptureSettings {
    private static final int FOREGROUND_PERMISSION = 43;
    private final Main a;
    private boolean showDetails;

    CaptureSettings(Main owner) { a = owner; }

    boolean allowed() { return CaptureHealth.allowed(a); }

    void permission() {
        try {
            a.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            CaptureHealth.reviewingAccess(a);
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
        if (!Capture.connected) return "已授权，等待系统连接";
        return CaptureForeground.active() ? "正在前台监听支付通知" : "正在接收支付通知";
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
            if (!enabled() && allowed()) a.hint(p, "识别已暂停。通知诊断仍会按诊断设置接收通知。");
        }
        background();
        p = Ui.card(a, a.content);
        if (!a.error.isEmpty()) {
            a.hint(p, "暂时无法读取账本，请重新读取后再恢复记录或导入。");
            a.action(p, "重新读取", () -> a.refresh(true));
            return;
        }
        a.txt(p, "恢复记录", 17, a.t.ink, true);
        a.gap(p, 10);
        a.fill(p, Ui.btnOutline(a, "恢复已隐藏的通知或流水", a.t.sub, a::undo));
        if (!a.reviewPanel.box.list(a.book, true).isEmpty()) {
            a.gap(p, 8);
            a.fill(p, Ui.btnOutline(a, "恢复已忽略的人工核对通知", a.t.sub, a.reviewPanel::restore));
        }
        importGuide();
    }

    private void controls(LinearLayout p) {
        boolean granted = allowed(), active = enabled();
        if (granted && active && !Capture.connected) {
            a.gap(p, 8);
            a.txt(p, "先点「立即检查」。若仍未连接，可在「管理系统通知权限」中关闭再开启青叶账本的通知使用权。", 13, a.t.warn, false);
        }
        a.action(p, granted ? "管理系统通知权限" : "打开系统通知权限", this::permission);
        if (granted) {
            a.gap(p, 8);
            a.fill(p, Ui.btnTonal(a, active ? "暂停识别" : "继续识别", () -> {
                CaptureHealth.setEnabled(a, !active);
                a.render(true);
            }));
        }
    }

    private void background() {
        boolean granted = allowed(), ready = granted && enabled(), foreground = CaptureForeground.active();
        LinearLayout p = Ui.card(a, a.content);
        LinearLayout head = a.box(true);
        a.weight(head, a.label("后台运行", 17, a.t.ink, true));
        head.addView(Ui.btnCompact(a, "立即检查", Icons.Kind.REFRESH, a.t.tint, a.t.tintInk, 0, this::check));
        a.fill(p, head);

        LinearLayout row = a.box(true);
        a.weight(row, a.label("前台监听", 15, a.t.ink, true));
        Switch toggle = Ui.toggle(a, foreground, "前台监听");
        toggle.setMinHeight(a.d(44));
        toggle.setEnabled(ready || foreground);
        toggle.setOnCheckedChangeListener((v, on) -> {
            if (on) requestForeground();
            else CaptureForeground.stop(a);
        });
        row.addView(toggle);
        a.fill(p, row);
        String note = !granted ? "请先授予青叶账本通知使用权。" : !enabled() ? "继续识别后可开启前台监听。"
            : foreground ? "一键清理后先别打开账本。收到微信、支付宝或已选银行的通知时，下拉通知栏核对实时接收数和时间。实时保存只计新增暂记和待核对记录，补查不计入。"
            : "本次运行期间用静默通知显示实时接收和保存情况，可能增加耗电。进程结束后需手动再开。";
        a.txt(p, note, 13, a.t.sub, false);
        a.gap(p, 10);
        TextView recover = Ui.btnTonal(a, "补查当前通知", this::recover);
        recover.setEnabled(ready && Capture.connected && a.error.isEmpty());
        if (!recover.isEnabled()) recover.setAlpha(.55f);
        a.fill(p, recover);
        a.hint(p, !a.error.isEmpty() ? "请先重新读取账本。" : !ready || !Capture.connected
            ? "开启识别并连接系统后才能补查。"
            : "仅按记账规则补查本轮仍留在通知栏的未处理通知，范围限微信、支付宝和已选银行。不会保存全部通知。");
        a.gap(p, 10);
        a.fill(p, Ui.btnOutline(a, showDetails ? "收起运行详情" : "运行详情与省电设置", a.t.primary, () -> {
            showDetails = !showDetails;
            a.render(true);
        }));
        if (showDetails) details(p);
    }

    private void check() {
        CaptureHealth.check(a);
        a.render(true);
        if (!allowed()) a.toast("请先授予青叶账本通知使用权");
        else if (!enabled()) a.toast("识别已暂停，请先继续识别");
        else if (Capture.connected) a.toast("监听已连接");
        else if (CaptureHealth.last(a, "rejected") > CaptureHealth.last(a, "requested"))
            a.toast("上次重连申请失败，请关闭再开启青叶账本的通知使用权");
        else a.toast("等待系统连接。30 秒内的重复重连请求会合并。");
    }

    private void recover() {
        if (!allowed() || !enabled() || !Capture.connected || !a.error.isEmpty()) {
            a.render(true);
            return;
        }
        int count = Capture.recover();
        a.toast(count < 0 ? "暂时无法读取通知，请检查监听连接" : count == 0 ? "没有可补查的通知"
            : "已提交 " + count + " 条通知检查，重复记录会跳过");
    }

    private void requestForeground() {
        if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            a.render(true);
            a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, FOREGROUND_PERMISSION);
        } else startForeground();
    }

    void permissionResult(int request, int[] grants) {
        if (request != FOREGROUND_PERMISSION || !a.alive() || a.page != Page.CAPTURE) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) startForeground();
        else notificationSettings();
    }

    private void startForeground() {
        if (!allowed() || !enabled()) {
            a.toast("请先授权并开启识别");
        } else if (!CaptureForeground.available(a)) {
            notificationSettings();
        } else if (CaptureForeground.start(a)) {
            return;
        } else a.toast("前台监听未启动，请检查系统后台运行限制");
        a.render(true);
    }

    private void notificationSettings() {
        Ui.showDialog(a, Ui.dialogBuilder(a).setTitle("前台监听需要显示通知")
            .setMessage("请允许青叶账本发送通知，并检查通知类别是否已开启。返回后再打开前台监听。普通识别可以继续使用。")
            .setNegativeButton("暂不开启", null)
            .setPositiveButton("通知设置", (d, i) -> open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName()), "应用通知")));
    }

    private void open(Intent intent, String name) {
        try { a.startActivity(intent); }
        catch (RuntimeException e) { a.toast("请在系统设置里搜索「" + name + "」"); }
    }

    private void time(LinearLayout list, String label, String key) {
        long when = CaptureHealth.last(a, key);
        Ui.kvRow(a, list, label, when > 0 ? Book.stamp(when / 1000) : "暂无记录", when > 0 ? a.t.ink : a.t.sub, false);
    }

    private void details(LinearLayout p) {
        LinearLayout list = a.box(false);
        time(list, "实时接收", "live");
        time(list, "实时保存", "saved");
        time(list, "最近补采", "recovered");
        time(list, "最近连接", "connected");
        time(list, "最近断开", "disconnected");
        time(list, "申请重连", "requested");
        if (CaptureHealth.last(a, "rejected") > 0) time(list, "申请失败", "rejected");
        time(list, "定时执行", "periodic");
        a.fill(p, list);
        a.hint(p, CaptureHealth.scheduled(a) ? "已申请每 15 分钟检查连接，系统可能延后执行。" : "定时检查未安排。");

        String restriction = "未知", battery = "未知";
        try { restriction = a.getSystemService(ActivityManager.class).isBackgroundRestricted() ? "已开启" : "未开启"; }
        catch (RuntimeException ignored) {}
        try { battery = a.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(a.getPackageName()) ? "已豁免" : "未豁免"; }
        catch (RuntimeException ignored) {}
        a.hint(p, "后台限制  " + restriction + "　电池优化  " + battery);
        a.gap(p, 10);
        LinearLayout row = a.box(true);
        a.weight(row, Ui.btnTonal(a, "应用详情", () -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:" + a.getPackageName())), "青叶账本")));
        a.gap(row, 8);
        a.weight(row, Ui.btnTonal(a, "电池优化", () -> open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), "电池优化")));
        a.fill(p, row);
        a.hint(p, "vivo".equalsIgnoreCase(Build.MANUFACTURER)
            ? "vivo 一键清理前，在最近任务里锁定青叶账本，确认卡片有小锁。按需在系统设置中搜索「后台耗电管理」和「自启动」，仅对青叶账本放宽限制。"
            : "若清理后常漏记，可尝试锁定最近任务中的青叶账本，并允许后台运行和自启动。放宽限制可能增加耗电。");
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
