package io.leaf.bills;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.provider.Settings;
import android.widget.LinearLayout;

final class CaptureSettings {
    private final Main a;

    CaptureSettings(Main owner){a=owner;}

    boolean allowed(){
        return a.getSystemService(NotificationManager.class)
            .isNotificationListenerAccessGranted(new ComponentName(a,Capture.class));
    }

    void permission(){
        try{
            a.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }catch(Exception e){
            a.dialog("通知使用权","请在系统设置里搜索「通知使用权」或「通知访问权限」，选择青叶账本。");
        }
    }

    boolean enabled(){return NotificationPreferences.captureEnabled(a.prefs);}

    String listener(){
        return !allowed()?"未授权通知访问":Capture.connected?"监听已连接":"已授权，等待系统连接";
    }

    String status(){
        if(!allowed())return "未授权通知访问";
        if(!enabled())return "识别已暂停";
        return Capture.connected?"正在接收支付通知":"已授权，等待系统连接";
    }

    void show(){
        LinearLayout p=a.panel(a.white);
        a.txt(p,status(),18,a.green,true);
        a.hint(p,"接收微信、支付宝和已选银行的通知。系统未送达的通知可能漏记，请定期用官方账单核对。");
        long last=a.prefs.getLong("last",0);
        if(last>0)a.hint(p,"最近识别  "+Book.stamp(last));
        if(a.prefs.contains("error"))a.hint(p,a.prefs.getString("error",""));
        controls(p);
        if(Diagnostics.enabled(a.app)){
            a.gap(p,8);
            a.fill(p,a.button("打开通知诊断中心",a.mint,a.green,()->a.go(Page.DIAGNOSTICS)));
        }
        if(!a.error.isEmpty()){
            a.hint(p,"暂时无法读取账本，请重新读取后再恢复记录或导入。");
            a.action(p,"重新读取",()->a.refresh(true));
            return;
        }
        a.gap(p,8);
        a.fill(p,a.button("恢复已隐藏的通知或流水",a.bg,a.sub,a::undo));
        if(!a.reviewPanel.box.list(a.book,true).isEmpty()){
            a.gap(p,8);
            a.fill(p,a.button("恢复已忽略的人工核对通知",a.bg,a.sub,a.reviewPanel::restore));
        }
        importGuide();
    }

    private void controls(LinearLayout p){
        boolean granted=allowed(),active=enabled();
        a.action(p,granted?"管理系统通知权限":"打开系统通知权限",this::permission);
        if(granted){
            a.gap(p,7);
            a.fill(p,a.button(active?"暂停识别":"继续识别",a.mint,a.green,()->{
                NotificationPreferences.setCaptureEnabled(a.prefs,!active);
                a.render(true);
            }));
        }
    }

    private void importGuide(){
        LinearLayout p=a.panel(a.white);
        a.txt(p,"导入历史账本或月度账单",18,a.ink,true);
        a.hint(p,"原账本可直接选择 JSON 或 CSV，推荐保留毫秒时间的 JSON。相同 ID 只记一次，收支按记账日期统计。");
        a.hint(p,"支付宝   我的 → 账单 → 右上角菜单 → 开具交易流水证明");
        a.hint(p,"微信   我 → 服务 → 钱包 → 账单 → 右上角菜单 → 下载账单或开具交易流水证明");
        a.hint(p,"选择「用于个人对账」和全部交易，保存邮箱中的 ZIP。一次选择一个平台的文件。解压码可在支付宝服务消息或微信支付中查看。");
        a.action(p,"选择 JSON、CSV、XLSX 或 ZIP",a::pick);
        String report=a.prefs.getString("import","");
        if(!report.isEmpty())a.hint(p,report);
        p=a.panel(a.white);a.txt(p,"如何核对",17,a.ink,true);
        a.hint(p,"微信、支付宝官方账单导入支出和退款。相同平台、方向、金额且相差不超过 3 分钟时，每条正式流水最多匹配一条通知。未匹配的通知保留待核对，可点开忽略。");
        a.hint(p,"历史账本保留收入，退款单列。原账本没有支付订单号，不能和官方账单按 ID 去重。请避开已导入的相同交易。");
    }
}
