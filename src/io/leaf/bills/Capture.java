package io.leaf.bills;

import android.service.notification.*;
import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Collections;

public final class Capture extends NotificationListenerService {
    static volatile boolean connected;
    static volatile long since;
    private static Capture listener;
    private static CapturePolicy.Recent recent; // Vault.IO only
    private static final String RECEIPTS = "capture_receipts";

    public void onListenerConnected(){
        super.onListenerConnected();
        if(listener==this)return;
        listener=this;
        since=System.currentTimeMillis();connected=true;
        CaptureHealth.record(this,"connected",since);
        CaptureHealth.resume(this);
        Diagnostics.link(getApplicationContext(),true,"系统已连接通知监听服务。");
        if(CaptureHealth.enabled(this))recover();
    }
    void disconnected(String reason){
        if(listener!=this)return;
        listener=null;
        connected=false;since=0;
        CaptureHealth.record(this,"disconnected",System.currentTimeMillis());
        CaptureHealth.check(this);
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
        if(listener!=this||sbn==null||Rules.source(sbn.getPackageName())==null)return;
        receive(sbn,false,NotificationPreferences.rules(Vault.info(this)));
    }

    /** Only the connected listener can inspect notifications. Never request an all-app snapshot for storage. */
    static int recover(){
        Capture service=listener;
        if(service==null||!CaptureHealth.enabled(service))return -1;
        try{
            StatusBarNotification[] active=service.getActiveNotifications();
            if(active==null)return -1;
            Arrays.sort(active,Comparator.nullsLast(Comparator.comparingLong(StatusBarNotification::getPostTime)));
            Rules.Config config=NotificationPreferences.rules(Vault.info(service));
            int count=0;
            for(StatusBarNotification item:active){
                if(item!=null&&service.receive(item,true,config))count++;
            }
            return count;
        }catch(RuntimeException unavailable){return -1;}
    }

    private boolean receive(StatusBarNotification sbn,boolean recovered,Rules.Config config){
        String pkg=sbn.getPackageName();
        if(!config.accepts(pkg))return false;
        Context c=getApplicationContext();
        SharedPreferences prefs=Vault.info(c);
        long epoch=NotificationPreferences.captureEnabled(prefs)?CaptureHealth.window(c):0;
        long bankSince=prefs.getLong("bank_since_"+pkg,0);
        if(bankSince>sbn.getPostTime())return false;
        long boundary=Math.max(bankSince,prefs.getLong("filters_since",0));
        if(recovered&&!CapturePolicy.recoverable(config,pkg,epoch,boundary,
                sbn.getPostTime(),System.currentTimeMillis()))return false;
        String token=Diagnostics.session(c);
        if(epoch==0&&token.isEmpty())return false;
        Rules.Input collected;
        try{collected=collect(sbn);}
        catch(RuntimeException err){
            collected=new Rules.Input(sbn.getPackageName(),"",sbn.getPostTime(),System.currentTimeMillis(),"","","","",false);
        }
        final Rules.Input in=collected;
        CapturePolicy.Session session=CaptureForeground.session();
        if(!recovered&&epoch>0){
            CaptureHealth.record(c,"live",in.received);
            if(session!=null){
                session.received(in.received);
                CaptureForeground.refresh();
            }
            CaptureHealth.changed();
        }
        Monitor view=Diagnostics.observer.get();
        final long window=view==null?0:view.window;
        Vault.IO.execute(()->process(c,in,config,epoch,bankSince,token,window,recovered,session));
        return true;
    }

    private static CapturePolicy.Recent receipts(Context c){
        if(recent==null){
            try{recent=new CapturePolicy.Recent(Vault.read(c,RECEIPTS));}
            catch(Exception unavailable){return null;}
        }
        return recent;
    }

    private static void process(Context c,Rules.Input in,Rules.Config config,long epoch,long bankSince,String token,long window,
                                boolean recovered,CapturePolicy.Session session){
        SharedPreferences prefs=Vault.info(c);
        if(!NotificationPreferences.rules(prefs).accepts(in.pkg)||!CaptureHealth.allowed(c))return;
        boolean enabled=NotificationPreferences.captureEnabled(prefs)&&CapturePolicy.current(epoch,CaptureHealth.window(c));
        if(!CapturePolicy.sourceCurrent(bankSince,prefs.getLong("bank_since_"+in.pkg,0),in.posted))return;
        if(recovered&&(!enabled||in.posted<prefs.getLong("filters_since",0)))return;
        if(!enabled&&token.isEmpty())return;
        Book.Probe p;
        try{p=Rules.analyze(in,config);}
        catch(RuntimeException ex){p=new Book.Probe().reject("通知格式异常，解析失败");}
        String skip=enabled?"":"自动记账已暂停，仅诊断";
        if(in.group&&!p.pending)skip="系统分组摘要，不重复记账";
        if(!in.privateText&&in.title.isEmpty()&&in.body().isEmpty())skip="未收到可读取的通知字段";
        String outcome="";
        if(skip.isEmpty()&&!in.privateText&&(p.row!=null||p.pending)){
            String identity=CapturePolicy.identity(in.key,in.posted);
            CapturePolicy.Recent history=receipts(c);
            boolean seen=history!=null&&history.contains(identity);
            if(seen&&recovered)return;
            if(!CapturePolicy.current(epoch,CaptureHealth.window(c)))return;
            try{
                boolean saved=!seen&&(p.pending?Vault.enqueue(c,Inbox.candidate(in,p)):
                    Vault.add(c,Collections.singleton(p.row))[2]==0);
                outcome=!saved?"重复已略过":p.pending?"待人工核对":"已记待核对";
                long committed=System.currentTimeMillis();
                if(saved){
                    CaptureHealth.record(c,recovered?"recovered":"saved",committed);
                    Diagnostics.UI.post(()->{
                        CapturePolicy.Session active=CaptureForeground.session();
                        if(active!=null){
                            active.committed(session,recovered,committed);
                            CaptureForeground.refresh();
                        }
                        CaptureHealth.changed();
                    });
                }
                if(history!=null&&history.add(identity)){
                    try{Vault.save(c,RECEIPTS,history.encode());}
                    catch(Exception ignored){/* Book and Inbox still enforce durable identifiers. */}
                }
                prefs.edit().putLong("last",in.received/1000).remove("error").apply();
            }catch(Exception err){
                outcome="保存失败";
                Vault.info(c).edit().putString("error","保存失败，请检查待核对数量、本机存储及密钥").apply();
            }
        }
        if(!token.isEmpty()&&token.equals(Diagnostics.session(c))){
            // Do not expose a replay as a live message, or surface older chat previews in diagnostics.
            if(recovered){
                if(!outcome.isEmpty()&&!outcome.equals("重复已略过"))
                    Diagnostics.append(c,token,Trace.link(System.currentTimeMillis(),"通知补采",outcome));
                return;
            }
            Trace.Entry entry=Trace.event(false,in.received,in.posted,in.pkg,in.title,in.text,in.big,in.extra,p,skip,outcome,window!=0);
            entry.window=window;
            Diagnostics.append(c,token,entry);
        }
    }

}
