package io.leaf.bills;

import android.content.*;
import android.util.AtomicFile;
import android.security.keystore.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;

final class Vault {
    static final String ALIAS="qingye-ledger-1",DATA="book",CFG="dav";
    static final ExecutorService IO=Executors.newSingleThreadExecutor();
    static final ExecutorService NET=Executors.newSingleThreadExecutor();
    static SharedPreferences info(Context c){return c.getSharedPreferences("ledger_meta",Context.MODE_PRIVATE);}
    static SecretKey key(boolean creating)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!creating)throw new IOException("找不到本机密钥，请勿覆盖数据");
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    static AtomicFile file(Context c,String name){return new AtomicFile(new File(c.getNoBackupFilesDir(),name+".bin"));}
    static synchronized byte[] read(Context c,String name)throws Exception{
        AtomicFile f=file(c,name);
        if(!f.getBaseFile().exists()&&!new File(f.getBaseFile().getPath()+".bak").exists())return null;
        byte[] raw=f.readFully();
        if(raw.length<28)throw new IOException("本地文件异常，已停止写入");
        Cipher a=Cipher.getInstance("AES/GCM/NoPadding");
        a.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,raw,0,12));
        a.updateAAD(name.getBytes("UTF-8"));
        return a.doFinal(raw,12,raw.length-12);
    }
    static synchronized void save(Context c,String name,byte[] data)throws Exception{
        Cipher a=Cipher.getInstance("AES/GCM/NoPadding");
        a.init(Cipher.ENCRYPT_MODE,key(true));a.updateAAD(name.getBytes("UTF-8"));
        byte[] raw=a.doFinal(data);
        AtomicFile f=file(c,name);FileOutputStream out=f.startWrite();
        try{out.write(a.getIV());out.write(raw);f.finishWrite(out);}
        catch(Exception e){f.failWrite(out);throw e;}
        if(name.equals(DATA))info(c).edit().putLong("updated",System.currentTimeMillis()).apply();
    }
    static synchronized Book load(Context c)throws Exception{
        byte[] data=read(c,DATA);return data==null?new Book():Book.decode(data);
    }
    static synchronized Inbox inbox(Context c)throws Exception{return Inbox.decode(read(c,"review_inbox"));}
    static synchronized void writeInbox(Context c,Inbox queue)throws Exception{
        save(c,"review_inbox",queue.encode());
        SharedPreferences prefs=info(c);
        prefs.edit().putLong("reviews",prefs.getLong("reviews",0)+1).apply();
    }
    static synchronized boolean enqueue(Context c,Inbox.Item item)throws Exception{
        Inbox queue=inbox(c);Book b=load(c);
        if(!queue.add(item,b))return false;
        queue.items.values().removeIf(a->b.rows.containsKey(a.rowId()));
        writeInbox(c,queue);return true;
    }
    static synchronized void dismiss(Context c,String id,boolean hidden)throws Exception{
        Inbox queue=inbox(c);Inbox.Item a=queue.items.get(id);
        if(a==null)throw new IOException("该通知已处理，请刷新");
        a.hidden=hidden;writeInbox(c,queue);
    }
    static synchronized void approve(Context c,Inbox.Item candidate,Book.Row row,boolean approvedDuplicate)throws Exception{
        Book b=load(c);Inbox queue=inbox(c);Inbox.Item item=queue.items.get(candidate.id);
        if(item==null||item.hidden||b.rows.containsKey(candidate.rowId())||!candidate.rowId().equals(row.id))
            throw new IOException("这条通知已处理，请刷新。不会重复入账");
        if(!approvedDuplicate&&(!Inbox.near(item,b,row.fen).isEmpty()||queue.other(item,b,row.fen)))
            throw new IOException("出现同额相近记录，请刷新后再次核对");
        // The derived ledger ID is the commit marker. On interruption, a committed row
        // always suppresses its review entry, even if the cleanup has not happened yet.
        update(c,b,Collections.singleton(row));
        queue.items.remove(item.id);
        writeInbox(c,queue);
    }
    static SharedPreferences pending(Context c){return c.getSharedPreferences("pending_edits",Context.MODE_PRIVATE);}
    static synchronized int[] add(Context c,Collection<Book.Row> rows)throws Exception{
        Book b=load(c);
        return update(c,b,rows);
    }
    static synchronized void confirmNotice(Context c,Book.Row notice,String category)throws Exception{
        Book b=load(c);
        Book.Row confirmed=b.confirmation(notice,category);
        update(c,b,Collections.singleton(confirmed));
    }
    private static int[] update(Context c,Book b,Collection<Book.Row> rows)throws Exception{
        SharedPreferences p=pending(c);SharedPreferences.Editor delta=p.edit();boolean marked=false;
        for(Book.Row r:rows)if(r.local()&&!p.contains(r.id)){
            Book.Row old=b.rows.get(r.id);
            if(old==null||!old.same(r)){delta.putString(r.id,Dav.fingerprint(old));marked=true;}
        }
        int[] count=b.add(rows);
        if(marked&&!delta.commit())throw new IOException("无法保存本次编辑状态，请检查本机空间");
        if(count[0]+count[1]+count[3]>0||count[2]>0&&rows.stream().anyMatch(Book.Row::local))save(c,DATA,b.encode());
        return count;
    }
    static synchronized void hide(Context c,String id,boolean hidden)throws Exception{
        Book b=load(c);Book.Row r=b.rows.get(id);
        if(r!=null&&(r.notice||r.hidden&&!hidden)){
            r.hidden=hidden;r.edit=Math.max(System.currentTimeMillis(),r.edit+1);b.linkImportedRows();save(c,DATA,b.encode());
        }
    }
    static synchronized void edit(Context c,Book.Row old,Book.Row replacement)throws Exception{
        Book b=load(c);
        Book.Row current=b.rows.get(replacement.id);
        if(old==null?current!=null:current==null||!current.local()||!current.same(old))
            throw new IOException("记录已变化，请重新打开最新内容后编辑");
        update(c,b,Collections.singleton(replacement));
    }
    static synchronized Dav.Settings settings(Context c)throws Exception{
        byte[] saved=read(c,CFG);return saved==null?null:Dav.Settings.decode(saved);
    }
    static synchronized void config(Context c,Dav.Settings s)throws Exception{
        Dav.Settings old=settings(c);
        if(old==null||s==null||!old.binding().equals(s.binding())){
            file(c,"jsonbaseline").delete();file(c,"jsonbefore").delete();file(c,"bookbefore").delete();
        }
        if(s==null){file(c,CFG).delete();info(c).edit().remove("frequent").apply();}else save(c,CFG,s.encode());
        info(c).edit().remove("sync").apply();
        SyncJob.schedule(c,s!=null&&s.auto);
    }
    static void sync(Context c,boolean auto)throws Exception{
        sync(c,auto,"");
    }
    static void sync(Context c,boolean auto,String choice)throws Exception{
        Dav.Settings cfg=settings(c);
        if(cfg==null||auto&&!cfg.auto){if(auto)return;throw new IOException("请先设置 WebDAV");}
        if(cfg.direct()){direct(c,cfg,auto,null);return;}
        Book before;Map<String,String> dirty=new TreeMap<>();
        synchronized(Vault.class){
            before=load(c);
            for(Map.Entry<String,?> e:pending(c).getAll().entrySet())
                if(e.getValue() instanceof String)dirty.put(e.getKey(),(String)e.getValue());
        }
        Book both=Dav.sync(before,new Dav.Http(cfg),cfg.passphrase,dirty,choice);
        synchronized(Vault.class){
            Dav.Settings active=settings(c);
            if(active==null||!Arrays.equals(active.encode(),cfg.encode()))throw new IOException("同步期间设置发生变化，请重试");
            Book current=load(c);
            for(String id:pending(c).getAll().keySet())
                if(!Dav.fingerprint(current.rows.get(id)).equals(Dav.fingerprint(before.rows.get(id))))
                    throw new IOException("同步期间有新的本机编辑，已保留本机数据，请重新同步");
            current.merge(both);
            byte[] data=current.encode();
            if(!Arrays.equals(before.encode(),data))save(c,DATA,data);
            pending(c).edit().clear().commit();
            String note=Arrays.equals(data,both.encode())?"已同步":"已合并，新通知将在下次上传";
            report(c,note);
        }
    }
    static synchronized void unchanged(Context c,Dav.Settings settings,byte[] original)throws Exception{
        Dav.Settings active=settings(c);
        if(active==null||!Arrays.equals(active.encode(),settings.encode()))throw new IOException("同步设置有变化，请重试");
        if(!Arrays.equals(load(c).encode(),original))throw new IOException("手机账本刚刚发生变化，已保留本机内容，请重新同步");
    }
    static void direct(Context c,Dav.Settings cfg,boolean auto,Direct.Decision decision)throws Exception{
        if(!cfg.direct())throw new IOException("请先连接原始 JSON 文件");
        Direct.State state=Direct.State.load(cfg.binding(),read(c,"jsonbaseline"));
        if(!state.linked&&auto){report(c,"首次同步需手动预览并确认");return;}
        Book before=load(c);byte[] original=before.encode();
        Direct.Plan p=Direct.sync(before,state,new Dav.Http(cfg),decision,!auto,(remote,local,backup)->{
            synchronized(Vault.class){
                unchanged(c,cfg,local);
                if(backup){
                    save(c,"jsonbefore",remote);save(c,"bookbefore",local);
                    if(!Arrays.equals(read(c,"jsonbefore"),remote)||!Arrays.equals(read(c,"bookbefore"),local))
                        throw new IOException("同步前备份未通过校验，已停止写入");
                }
            }
        });
        synchronized(Vault.class){
            unchanged(c,cfg,original);
            if(!Arrays.equals(p.encoded,original))save(c,DATA,p.encoded);
            if(!Arrays.equals(p.encoded,load(c).encode()))throw new IOException("本机保存未通过校验，请检查可用空间");
            if(!state.linked||!Arrays.equals(p.baseline,state.encode()))save(c,"jsonbaseline",p.baseline);
            pending(c).edit().clear().commit();report(c,(cfg.encrypted()?"加密 JSON":"明文 JSON")+" 已同步\n"+p.summary());
        }
    }
    static void report(Context c,String s){
        info(c).edit().putString("sync",Book.stamp(Book.now()).substring(5,16)+"  "+s).apply();
    }
    static String message(Exception e){
        if(e instanceof Dav.Conflict||e instanceof Direct.Review)return e.getMessage();
        if(e instanceof javax.net.ssl.SSLException)return "HTTPS 证书或连接异常";
        if(e instanceof java.net.UnknownHostException||e instanceof java.net.ConnectException)return "无法连接 WebDAV，请检查地址和网络";
        if(e instanceof java.net.SocketTimeoutException)return "连接超时，请稍后再试";
        if(e instanceof SecurityException)return "无法访问文件，请重新选择";
        if(e.getClass()==IOException.class&&e.getMessage()!=null&&e.getMessage().matches(".*[\\u4e00-\\u9fff].*"))
            return Book.clean(e.getMessage(),140);
        if(e instanceof GeneralSecurityException)return "本机密钥或加密文件异常，请勿卸载或清除数据";
        return "操作未完成，请检查文件、解压码或网络（"+e.getClass().getSimpleName()+"）";
    }
}
