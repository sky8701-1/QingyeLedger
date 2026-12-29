package io.leaf.bills;

import android.service.notification.*;
import android.app.Notification;
import android.content.Context;
import android.os.Bundle;
import java.util.Collections;

public final class Capture extends NotificationListenerService {
    static volatile boolean connected;
    static volatile long since;
    public void onListenerConnected(){
        super.onListenerConnected();
        if(connected)return;
        since=System.currentTimeMillis();connected=true;
        Diagnostics.link(getApplicationContext(),true,"系统已连接通知监听服务。");
    }
    void disconnected(String reason){
        if(!connected)return;
        connected=false;since=0;
        Diagnostics.link(getApplicationContext(),false,reason);
    }
    public void onListenerDisconnected(){
        disconnected("系统通知监听连接已断开。");super.onListenerDisconnected();
    }
    public void onDestroy(){
        disconnected("通知监听服务已结束。");super.onDestroy();
    }
    static String field(Bundle b,String name){
        CharSequence v=b.getCharSequence(name);
        return v==null?"":v.subSequence(0,Math.min(v.length(),1600)).toString();
    }
    static String lines(Bundle b){
        try{
            StringBuilder out=new StringBuilder();
            for(String name:new String[]{Notification.EXTRA_TITLE_BIG,Notification.EXTRA_SUB_TEXT,Notification.EXTRA_SUMMARY_TEXT}){
                String field=field(b,name);
                if(!field.isEmpty()){
                    if(out.length()>0)out.append("  /  ");
                    out.append(field,0,Math.min(400,field.length()));
                }
            }
            CharSequence[] values=b.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if(values!=null)for(CharSequence line:values){
                if(line==null)continue;
                if(out.length()>0)out.append("  /  ");
                out.append(line,0,Math.min(400,line.length()));
                if(out.length()>=1200)break;
            }
            return out.toString();
        }catch(RuntimeException ex){return "";}
    }
    static String latest(Bundle extras){
        if(android.os.Build.VERSION.SDK_INT<30)return "";
        try{
            android.os.Parcelable[] array=extras.getParcelableArray(Notification.EXTRA_MESSAGES);
            if(array==null||array.length==0)return "";
            java.util.List<Notification.MessagingStyle.Message> messages=Notification.MessagingStyle.Message.getMessagesFromBundleArray(array);
            if(messages.isEmpty())return "";
            CharSequence value=messages.get(messages.size()-1).getText();
            return value==null?"":value.subSequence(0,Math.min(value.length(),1600)).toString();
        }catch(RuntimeException e){return "";}
    }
    static Rules.Input collect(StatusBarNotification sbn){
        Notification n=sbn.getNotification();long now=System.currentTimeMillis();
        String h="",text="",expanded="",extra="";
        boolean group=n!=null&&(n.flags&Notification.FLAG_GROUP_SUMMARY)!=0;
        if(n!=null&&n.extras!=null){
            h=field(n.extras,Notification.EXTRA_TITLE);
            text=field(n.extras,Notification.EXTRA_TEXT);
            expanded=field(n.extras,Notification.EXTRA_BIG_TEXT);
            extra=lines(n.extras);
            String last=latest(n.extras);
            if(!last.isEmpty()&&!expanded.contains(last)&&!text.contains(last))extra=(last+" "+extra).trim();
        }
        return new Rules.Input(sbn.getPackageName(),sbn.getKey(),sbn.getPostTime(),now,h,text,expanded,extra,group);
    }
    public void onNotificationPosted(StatusBarNotification sbn){
        if(sbn==null||Rules.source(sbn.getPackageName())==null)return;
        Context c=getApplicationContext();
        Rules.Config config=NotificationPreferences.rules(Vault.info(c));
        if(!config.accepts(sbn.getPackageName()))return;
        String token=Diagnostics.session(c);
        boolean enabled=NotificationPreferences.captureEnabled(Vault.info(c));
        if(!enabled&&token.isEmpty())return;
        Rules.Input collected;
        try{collected=collect(sbn);}
        catch(RuntimeException err){
            collected=new Rules.Input(sbn.getPackageName(),"",sbn.getPostTime(),System.currentTimeMillis(),"","","","",false);
        }
        final Rules.Input in=collected;
        Monitor view=Diagnostics.observer.get();
        final long window=view==null?0:view.window;
        Vault.IO.execute(()->process(c,in,config,enabled,token,window));
    }
    static void process(Context c,Rules.Input in,Rules.Config config,boolean enabled,String token,long window){
        if(!NotificationPreferences.rules(Vault.info(c)).accepts(in.pkg))return;
        Book.Probe p;
        try{p=Rules.analyze(in,config);}
        catch(RuntimeException ex){p=new Book.Probe().reject("通知格式异常，解析失败");}
        String skip=!enabled||!NotificationPreferences.captureEnabled(Vault.info(c))?"自动记账已暂停，仅诊断":"";
        if(in.group&&!p.pending)skip="系统分组摘要，不重复记账";
        if(!in.privateText&&in.title.isEmpty()&&in.body().isEmpty())skip="未收到可读取的通知字段";
        String outcome="";
        if(skip.isEmpty()&&!in.privateText&&(p.row!=null||p.pending)){
            try{
                if(p.pending)outcome=Vault.enqueue(c,Inbox.candidate(in,p))?"待人工核对":"重复已略过";
                else{
                    int[] counts=Vault.add(c,Collections.singleton(p.row));
                    outcome=counts[2]>0?"重复已略过":"已记待核对";
                }
                Vault.info(c).edit().putLong("last",in.received/1000).remove("error").apply();
            }catch(Exception err){
                outcome="保存失败";
                Vault.info(c).edit().putString("error","保存失败，请检查待核对数量、本机存储及密钥").apply();
            }
        }
        if(!token.isEmpty()&&token.equals(Diagnostics.session(c))){
            Trace.Entry entry=Trace.event(false,in.received,in.posted,in.pkg,in.title,in.text,in.big,in.extra,p,skip,outcome,window!=0);
            entry.window=window;
            Diagnostics.append(c,token,entry);
        }
    }

}
