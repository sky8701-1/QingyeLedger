package io.leaf.bills;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.UUID;

/** Only Vault.IO touches the encrypted journal. A new token invalidates work queued before clear/disable. */
final class Diagnostics {
    static final String FILE="local_diagnostic",SESSION="diag_session",ERROR="diag_unavailable";
    static final Handler UI=new Handler(Looper.getMainLooper());
    static WeakReference<Monitor> observer=new WeakReference<>(null);
    static String session(Context c){return Vault.info(c).getString(SESSION,"");}
    static boolean enabled(Context c){return !session(c).isEmpty();}
    static Trace.Journal read(Context c)throws Exception{
        return enabled(c)?Trace.Journal.decode(Vault.read(c,FILE)):new Trace.Journal();
    }
    static void configure(Context c,boolean enable,boolean clear)throws Exception{
        SharedPreferences settings=Vault.info(c);
        if(!settings.edit().remove(SESSION).remove(ERROR).remove("link").commit())throw new IOException("未能保存诊断开关，请检查手机存储");
        AtomicFile file=Vault.file(c,FILE);file.delete();
        if(file.getBaseFile().exists()||new java.io.File(file.getBaseFile()+".bak").exists())
            throw new IOException("诊断已停用，清理本机日志失败，请重试");
        if(!enable)return;
        Trace.Journal journal=new Trace.Journal();
        if(!clear){
            journal.connected=Capture.connected?Capture.since:0;
            journal.append(Trace.link(System.currentTimeMillis(),"诊断已开启",
                Capture.connected?"开启时监听已连接。":"开启时尚未连接，请检查系统通知使用权。"));
        }
        Vault.save(c,FILE,journal.encode());
        if(!settings.edit().putString(SESSION,UUID.randomUUID().toString()).commit()){
            settings.edit().remove(SESSION).apply();file.delete();throw new IOException("启用失败，请检查手机存储");
        }
    }
    static void append(Context c,String token,Trace.Entry e){
        if(token.isEmpty()||!token.equals(session(c)))return;
        try{
            Trace.Journal j=read(c);j.append(e);
            Vault.save(c,FILE,j.encode());
            Vault.info(c).edit().remove(ERROR).apply();
        }catch(Exception ex){
            Vault.info(c).edit().putBoolean(ERROR,true).apply();
        }
        UI.post(()->{
            Monitor view=observer.get();
            if(view!=null&&token.equals(session(c)))view.arrived(e);
        });
    }
    static void link(Context c,boolean connected,String reason){
        long now=System.currentTimeMillis();
        String token=session(c);
        if(!token.isEmpty()){
            Trace.Entry e=Trace.link(now,connected?"监听已连接":"监听已断开",reason);
            Vault.IO.execute(()->append(c,token,e));
        }
        Monitor view=observer.get();
        if(view!=null)view.stateChanged();
    }
}
