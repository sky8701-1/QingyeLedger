package io.leaf.bills;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.provider.Settings;
import android.widget.LinearLayout;

/** Settings tab and the controls shared with the capture and sync shortcuts. */
final class SettingsPage {
    private final Main a;
    private final RuleSettings rules;
    final Monitor monitor;
    final SyncSettings sync;

    SettingsPage(Main owner){
        a=owner;
        rules=new RuleSettings(a);
        monitor=new Monitor(a);
        sync=new SyncSettings(a);
    }

    void show(){
        if(a.page==Page.SETTINGS){
            overview();
            return;
        }
        LinearLayout head=a.box(true);
        a.fill(a.content,head);
        a.weight(head,a.label(a.page.title,24,a.ink,true));
        head.addView(a.button("返回设置",a.mint,a.green,()->a.go(Page.SETTINGS)));
        a.gap(a.content,14);
        switch(a.page){
            case WORDS: rules.words();break;
            case BANKS: rules.banks();break;
            case DIAGNOSTICS: monitor.center();break;
            case SYNC_SETTINGS: sync.show();break;
        }
    }

    private void overview(){
        a.txt(a.content,Page.SETTINGS.title,27,a.ink,true);
        a.gap(a.content,16);
        LinearLayout p=a.panel(a.white);
        a.txt(p,"自动记账",19,a.ink,true);
        a.hint(p,captureStatus());
        captureControls(p);

        rules.section();
        monitor.section();
        sync.section();

        a.txt(a.content,"关于青叶账本   1.7",16,a.ink,true);
        a.hint(a.content,"使用 Zip4j 2.12.0 和 Gson 2.14.0，遵循 Apache 2.0 许可。");
    }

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

    boolean captureEnabled(){return NotificationPreferences.captureEnabled(a.prefs);}

    String listener(){
        return !allowed()?"未授权通知访问":Capture.connected?"监听已连接":"已授权，等待系统连接";
    }

    String captureStatus(){
        if(!allowed())return "未授权通知访问";
        if(!captureEnabled())return "识别已暂停";
        return Capture.connected?"正在接收支付通知":"已授权，等待系统连接";
    }

    void captureControls(LinearLayout p){
        boolean granted=allowed(),enabled=captureEnabled();
        a.action(p,granted?"管理系统通知权限":"打开系统通知权限",this::permission);
        if(granted){
            a.gap(p,7);
            a.fill(p,a.button(enabled?"暂停识别":"继续识别",a.mint,a.green,()->{
                NotificationPreferences.setCaptureEnabled(a.prefs,!enabled);
                a.render(true);
            }));
        }
    }
}
