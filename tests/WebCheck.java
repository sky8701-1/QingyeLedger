package io.leaf.bills;
import java.io.*;
import java.util.*;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpsServer;
import static io.leaf.bills.Check.ok;
import static io.leaf.bills.Check.failure;
import static io.leaf.bills.Direct.*;
import static io.leaf.bills.DirectCheck.*;

final class WebCheck {
    static final String FILE="测试/账单 一.json", KEY="test-only-json-key";
    static final class Store {
        volatile byte[] text,locked;
        volatile int version,readsPlain,writePlain,writeLocked;
        volatile boolean weak;
        String tag(){return (weak?"W/":"")+"\"v-"+version+"\"";}
        Dav.Get read(boolean enc){
            if(!enc)readsPlain++;
            return new Dav.Get(enc?locked:text,tag());
        }
        boolean write(boolean enc,byte[] data,String match,String none){
            boolean creating=(enc?locked:text)==null;
            if(creating?(!enc||!"*".equals(none)||match!=null):(!tag().equals(match)||none!=null))return false;
            if(enc){locked=data;writeLocked++;}else{text=data;writePlain++;}
            version++;return true;
        }
        void serve(HttpsServer server){
            server.createContext("/personal/dav/",x->{
                try{
                    String p=x.getRequestURI().getPath();
                    boolean enc=p.endsWith(".enc");
                    if(!p.equals("/personal/dav/"+FILE+(enc?".enc":""))){x.sendResponseHeaders(400,-1);return;}
                    if(!"Basic dXNlcjpwYXNz".equals(x.getRequestHeaders().getFirst("Authorization"))){x.sendResponseHeaders(401,-1);return;}
                    if("GET".equals(x.getRequestMethod())){
                        Dav.Get g=read(enc);
                        if(g.data==null){x.sendResponseHeaders(404,-1);return;}
                        x.getResponseHeaders().set("ETag",g.etag);
                        x.sendResponseHeaders(200,g.data.length);x.getResponseBody().write(g.data);
                    }else if("PUT".equals(x.getRequestMethod())){
                        String type=x.getRequestHeaders().getFirst("Content-Type");
                        if(!type.startsWith(enc?"application/octet-stream":"application/json")){x.sendResponseHeaders(415,-1);return;}
                        boolean wrote=write(enc,Bills.bytes(x.getRequestBody(),Dav.LIMIT),x.getRequestHeaders().getFirst("If-Match"),x.getRequestHeaders().getFirst("If-None-Match"));
                        x.sendResponseHeaders(wrote?204:412,-1);
                    }else x.sendResponseHeaders(405,-1);
                }catch(IOException|RuntimeException e){e.printStackTrace();throw e;}finally{x.close();}
            });
        }
        Dav.Transport transport(Dav.Settings cfg,boolean net){
            if(net)return new Dav.Http(cfg);
            return new Dav.Transport(){
                public Dav.Settings settings(){return cfg;}
                public boolean nutstore(){return cfg.nutstore();}
                public Dav.Get get(){return read(cfg.encrypted());}
                public Dav.Get original(){return read(false);}
                public boolean put(byte[] data,String tag){return write(cfg.encrypted(),data,tag,tag==null?"*":null);}
            };
        }
    }
    static void run(HttpsServer server,String url)throws Exception{
        boolean net=server!=null;
        Store store=new Store();
        if(net)store.serve(server);
        String endpoint=net?url+"/dav":"https://example.org:8443/personal/dav";
        Dav.Settings plain=Dav.Settings.json(endpoint,"/"+FILE,"user","pass","",false);
        Dav.Settings enc=Dav.Settings.json(endpoint,FILE,"user","pass",KEY,true);
        ok(!plain.nutstore()&&plain.target().startsWith(endpoint+"/%")&&plain.target().contains("%20")&&
           enc.target().equals(plain.target()+".enc")&&!plain.binding().equals(enc.binding()),"custom WebDAV port / directory / UTF-8 paths, modes isolated");
        Dav.Settings restored=Dav.Settings.decode(enc.encode());
        ok(restored.auto&&restored.encrypted()&&KEY.equals(restored.passphrase)&&restored.target().equals(enc.target()),"custom encrypted settings persist");
        ByteArrayOutputStream legacy=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(legacy);
        out.writeUTF(Dav.NUT_ROOT);out.writeUTF("user");out.writeUTF("pass");out.writeUTF("");out.writeBoolean(true);out.writeUTF(FILE);
        Dav.Settings old=Dav.Settings.decode(legacy.toByteArray());
        ok(old.nutstore()&&!old.encrypted()&&old.auto&&old.binding().equals(Book.hash(Dav.NUT_ROOT+"\nuser\n"+FILE)),"1.4 Nutstore binding unchanged");
        ok(Dav.Settings.form(enc,endpoint,FILE,"user","",true,"","",false).passphrase.equals(KEY),"retain same endpoint credentials");
        failure(()->Dav.Settings.form(old,endpoint,FILE,"user","",false,"","",false),"never transfer saved password to another server");
        failure(()->Dav.Settings.form(enc,endpoint,FILE,"other","",false,"","",false),"never transfer saved password to another username");
        failure(()->Dav.Settings.form(enc,endpoint,"other.json","user","",true,"","",true),"no silent reuse of key on new encrypted target");
        failure(()->Dav.Settings.form(null,endpoint,FILE,"user","pass",true,"","",false),"encryption selection requires key");
        failure(()->Dav.Settings.form(null,endpoint,FILE,"user","pass",true,KEY,"typo",false),"confirm key");
        failure(()->Dav.Settings.json("http://example.org",FILE,"user","pass",KEY,false),"HTTPS required even for encrypted payloads");
        failure(()->Dav.Settings.json("https://example.org/d/%2e%2e/",FILE,"user","pass",KEY,false),"encoded parent in server directory refused");
        failure(()->Dav.Settings.json(endpoint,"https://other.org/a.json","user","pass",KEY,false),"absolute file URL rejected");
        failure(()->Dav.Settings.json(endpoint,"a/%2e%2e/file.json","user","pass",KEY,false),"encoded traversal rejected");
        failure(()->Dav.Settings.json(endpoint,FILE,"user",KEY,KEY,false),"independent cloud password and key");
        Dav.Transport web=store.transport(plain,net),safe=store.transport(enc,net);
        State fresh=new State(plain.binding()),newLock=new State(enc.binding());
        JsonObject one=project(row("a","模拟合并"));one.addProperty("unknown",true);store.text=data(one);
        ok(inspect(web,false).contains("1 笔")&&store.writePlain==0,"read-only probe");
        Book phone=new Book();phone.add(Collections.singleton(row("b","手机新建")));
        Review first=review(phone,fresh,web,null);
        Plan a=sync(phone,fresh,web,first.pending,true,protect);
        ok(a.incoming==1&&a.outgoing==1&&new Document(store.text).items.size()==2&&store.writePlain==1,"custom server plain JSON bidirectional quoted If-Match");
        if(net)ok(Reader.readWeb(plain).visible().size()==2&&store.writePlain==1,"desktop custom HTTPS read-only");
        store.weak=true;
        ok(inspect(web,false).contains("只可读取"),"read-only warning on weak validator");
        store.weak=false;
        failure(()->sync(phone,fresh,safe,null,false,protect),"cross-mode state rejected");
        byte[] original=store.text;
        ok(inspect(safe,false).contains("加密副本")&&store.locked==null,"encrypted setup is read-only before confirmation");
        Book empty=new Book();
        Review init=review(empty,newLock,safe,null);
        ok(init.summary.contains("原明文仍保留")&&store.locked==null,"explicit initial encryption prompt");
        Plan b=sync(empty,newLock,safe,init.pending,true,protect);
        byte[] saved=store.locked;
        ok(b.incoming==2&&store.writeLocked==1&&store.writePlain==1&&Arrays.equals(store.text,original)&&
            Arrays.equals(Dav.Packet.json(saved,KEY).raw,original)&&!new String(saved,"UTF-8").contains("手机新建"),"conditional encrypted creation preserves all fields and original bytes");
        int reads=store.readsPlain;
        ok(Reader.open(saved,KEY).visible().size()==2,"desktop local encrypted JSON read");
        if(net)ok(Reader.readWeb(enc).visible().size()==2&&store.writeLocked==1,"desktop remote encrypted JSON read only");
        Plan repeat=sync(b.book,b.next,safe,null,false,protect);
        ok(!repeat.changed&&store.writeLocked==1&&store.readsPlain==reads,"encrypted no-op does not refresh ciphertext or read plaintext");
        Dav.Transport wrong=store.transport(Dav.Settings.json(endpoint,FILE,"user","pass","wrong-secret-000",false),net);
        failure(()->sync(b.book,b.next,wrong,null,false,protect),"wrong key stops encrypted sync");
        store.locked=saved.clone();store.locked[saved.length-1]^=1;
        failure(()->sync(b.book,b.next,safe,null,false,protect),"authenticated encrypted JSON rejects damaged bytes");
        store.locked=null;
        failure(()->sync(b.book,b.next,safe,null,false,protect),"missing linked encrypted file never falls back to plaintext");
        ok(store.writeLocked==1&&store.readsPlain==reads,"no writes or downgrade on failed decryption or missing encrypted file");
        store.locked=saved;
        Book device=Book.decode(b.encoded);device.rows.get(Book.hash("history|a")).category="交通";
        Book other=Book.decode(b.encoded);other.rows.get(Book.hash("history|a")).detail="另一台设备";
        sync(other,b.next,safe,null,false,protect);
        Plan both=sync(device,b.next,safe,null,false,protect);
        Document doc=new Document(Dav.Packet.json(store.locked,KEY).raw);
        ok(both.incoming==1&&both.outgoing==1&&doc.rows.get("a").detail.equals("另一台设备")&&doc.rows.get("a").category.equals("交通")&&doc.items.get("a").has("unknown")&&doc.root.has("budgets"),"two encrypted clients merge independent edits");
        Book collision=Book.decode(b.encoded);collision.rows.get(Book.hash("history|a")).detail="手机备注";
        Review r=review(collision,b.next,safe,null);
        ok(r.issues.size()==1&&!r.issues.get(0).possible&&store.writeLocked==3,"encrypted edit conflict blocks automatic overwrite");
        Plan settled=sync(collision,b.next,safe,decide(r,true),true,protect);
        ok(settled.book.rows.get(Book.hash("history|a")).detail.equals("手机备注")&&store.writeLocked==4&&Arrays.equals(store.text,original),"encrypted conflict resolution separate from plaintext");
        store.locked=null;store.text=null;
        failure(()->sync(empty,newLock,safe,null,false,protect),"no empty encrypted target");
        Review fromLocal=review(phone,newLock,safe,null);
        store.locked=saved;
        Review again=review(phone,newLock,safe,fromLocal.pending);
        ok(!again.token.equals(fromLocal.token)&&store.writeLocked==4,"newly appeared encrypted file requires fresh preview");
        store.locked=null;
        Plan created=sync(phone,newLock,safe,fromLocal.pending,true,protect);
        ok(created.outgoing==1&&store.text==null&&new Document(Dav.Packet.json(store.locked,KEY).raw).items.size()==1,"private initialization from phone without plaintext upload");
        if(net){
            store.locked=null;
            char[] bulk=new char[1100000];Arrays.fill(bulk,'x');
            JsonObject large=project(row("bulk","大文件"));
            large.addProperty("extra",new String(bulk));store.text=data(large);
            Review seed=review(empty,newLock,safe,null);
            sync(empty,newLock,safe,seed.pending,true,protect);
            ok(Arrays.equals(store.text,Dav.Packet.json(store.locked,KEY).raw),"large encrypted upload after pooled 404 retains entire JSON");
        }
        Store reset=new Store();reset.text=data(one);
        int[] tries={0};
        Dav.Transport stale=new Dav.Transport(){
            public boolean nutstore(){return false;}
            public Dav.Settings settings(){return plain;}
            public Dav.Get get(){return reset.read(false);}
            public boolean put(byte[] bytes,String tag)throws IOException{
                if(++tries[0]==1)throw new Dav.UncertainWrite(new java.net.SocketException("reset"));
                return reset.write(false,bytes,tag,null);
            }
        };
        Review beforeReset=review(phone,fresh,stale,null);
        sync(phone,fresh,stale,beforeReset.pending,true,protect);
        ok(tries[0]==2&&reset.writePlain==1,"reset with unchanged server re-plans once and commits one write");
        for(boolean accepted:new boolean[]{false,true}){
            Store interrupted=new Store();
            interrupted.text=data(one);
            int[] attempts={0};
            Dav.Transport lostReply=new Dav.Transport(){
                public boolean nutstore(){return false;}
                public Dav.Settings settings(){return plain;}
                public Dav.Get get(){return interrupted.read(false);}
                public boolean put(byte[] bytes,String etag)throws IOException{
                    attempts[0]++;
                    if(accepted)interrupted.write(false,bytes,etag,null);
                    throw new Dav.UncertainWrite(new IOException("lost response"));
                }
            };
            Review ready=review(phone,fresh,lostReply,null);
            if(accepted)ok(sync(phone,fresh,lostReply,ready.pending,true,protect).outgoing==1,"exact readback confirms interrupted PUT");
            else failure(()->sync(phone,fresh,lostReply,ready.pending,true,protect),"interrupted PUT with different readback stops");
            ok(attempts[0]==1,"no replay on uncertain upload");
        }
    }
}
