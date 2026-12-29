package io.leaf.bills;
import com.google.gson.*;
import com.sun.net.httpserver.HttpsServer;
import java.io.*;
import java.net.*;
import java.util.*;
import static io.leaf.bills.Check.ok;
import static io.leaf.bills.Check.failure;
import static io.leaf.bills.Direct.*;

final class DirectCheck {
    static byte[] cloud;
    static int puts,rev,gets;
    static boolean rejectOnce,drop,weak,alwaysReject;
    static byte[] snapshot;
    static final Protection protect=(data,b,save)->{if(save)snapshot=data;};
    static Book.Row row(String id,String note)throws Exception{
        Bills b=new Bills();
        b.local(id,Book.stamp(1798100000L).substring(0,10),"expense","餐饮",note,"3.40","1798100000123");
        return b.lines.get(0);
    }
    static byte[] data(JsonObject... rows){
        JsonObject o=new JsonObject();JsonArray a=new JsonArray();
        for(JsonObject v:rows)a.add(v);
        o.add("entries",a);o.add("budgets",JsonParser.parseString("{\"餐饮\": 512.38}"));
        o.add("extra",JsonParser.parseString("[null, {\"opaque\":99000000000000001}]"));
        return utf(o.toString());
    }
    static final class Memory implements Dav.Transport {
        public boolean nutstore(){return true;}
        public Dav.Get get(){gets++;return new Dav.Get(cloud,weak?"W/\"test\"":"v-"+rev);}
        public boolean put(byte[] data,String tag)throws IOException{
            if(tag==null)throw new IOException("no revision");
            if(rejectOnce||alwaysReject||!("v-"+rev).equals(tag)){rejectOnce=false;rev++;return false;}
            if(!drop){cloud=data;rev++;puts++;}
            return true;
        }
    }
    static Review review(Book b,State state,Dav.Transport http,Decision d)throws Exception{
        try{sync(b,state,http,d,false,protect);throw new AssertionError("missing review");}
        catch(Review r){return r;}
    }
    static Decision decide(Review r,boolean phone){
        Decision d=new Decision(r.token);for(Issue i:r.issues)d.choosePhone.put(i.key,phone);return d;
    }
    static void run(HttpsServer s,String url)throws Exception{
        Dav.Settings cfg=Dav.Settings.direct("目录/账单 一.json","user","pass",true);
        String key=cfg.binding();
        ok(cfg.nutstore()&&cfg.target().startsWith(Dav.NUT_ROOT+"%")&&cfg.target().contains("%20")&&
            key.equals(Dav.Settings.decode(cfg.encode()).binding()),"direct non-ASCII path and settings roundtrip");
        failure(()->Dav.Settings.direct("../wrong.json","user","pass",true),"traversal rejected");
        failure(()->Dav.Settings.direct("https://example.com/book.json","user","pass",true),"external URL rejected");
        failure(()->Dav.Settings.direct("file.csv","user","pass",true),"non JSON file rejected");
        if(s!=null)s.createContext("/personal/original.json",x->{
            try{
                x.getResponseHeaders().set("Connection","close");
                if(!"Basic dXNlcjpwYXNz".equals(x.getRequestHeaders().getFirst("Authorization"))){x.sendResponseHeaders(401,-1);return;}
                if("GET".equals(x.getRequestMethod())){
                    gets++;
                    if(cloud==null){x.sendResponseHeaders(404,-1);return;}
                    x.getResponseHeaders().set("ETag",weak?"W/\"test\"":"v-"+rev);
                    x.sendResponseHeaders(200,cloud.length);x.getResponseBody().write(cloud);
                }else if("PUT".equals(x.getRequestMethod())){
                    byte[] body=Bills.bytes(x.getRequestBody(),Dav.LIMIT);
                    if(!x.getRequestHeaders().getFirst("Content-Type").startsWith("application/json")){x.sendResponseHeaders(415,-1);return;}
                    if(rejectOnce||alwaysReject||!("v-"+rev).equals(x.getRequestHeaders().getFirst("If-Match"))){
                        rejectOnce=false;rev++;x.sendResponseHeaders(412,-1);return;
                    }
                    if(!drop){cloud=body;rev++;puts++;}
                    x.sendResponseHeaders(204,-1);
                }else x.sendResponseHeaders(405,-1);
            }finally{x.close();}
        });
        Dav.Transport http=s==null?new Memory():new Dav.Http(cfg){URL target()throws IOException{return new URL(url+"/original.json");}};
        State fresh=new State(key);
        failure(()->http.put(data(),null),"blind JSON creation forbidden");
        failure(()->sync(new Book(),fresh,http,null,false,protect),"404 stops initial sync");
        JsonObject first=project(row("one","[微信] 商店 · 小票"));
        first.addProperty("custom","keep");
        cloud=data(first);
        Book empty=new Book();
        Review intro=review(empty,fresh,http,null);
        ok(intro.issues.isEmpty()&&puts==0&&empty.rows.isEmpty()&&snapshot==null,"first preview leaves both sides untouched");
        Plan a=sync(empty,fresh,http,decide(intro,false),true,protect);
        State state=State.load(key,a.baseline);
        ok(state.linked&&!State.load("other",a.baseline).linked&&a.incoming==1&&!a.changed&&puts==0,"download once, binding scoped state");
        Plan b=sync(a.book,state,http,null,false,protect);
        ok(b.incoming+b.outgoing==0&&!b.changed&&Arrays.equals(a.encoded,b.encoded),"repeat is byte stable");
        Book edited=Book.decode(b.encoded);
        edited.rows.firstEntry().getValue().category="购物";
        JsonObject remote=first.deepCopy();remote.addProperty("note","云端备注");
        byte[] pre=data(remote);cloud=pre;
        int old=gets;
        Plan c=sync(edited,state,http,null,false,protect);
        JsonObject merged=new Document(cloud).items.get("one");
        ok(puts==1&&gets-old==3&&Arrays.equals(snapshot,pre)&&c.incoming==1&&c.outgoing==1,"backup, precondition and readback");
        ok(merged.get("category").getAsString().equals("购物")&&merged.get("note").getAsString().equals("云端备注")&&
            merged.get("custom").getAsString().equals("keep")&&parse(cloud).get("budgets").equals(parse(pre).get("budgets"))&&
            parse(cloud).get("extra").toString().equals(parse(pre).get("extra").toString()),"three-way independent edits preserve budget and extensions");
        Book conflict=Book.decode(c.encoded);conflict.rows.firstEntry().getValue().detail="手机修改";
        merged.addProperty("note","冲突 A");cloud=data(merged);
        Review r=review(conflict,c.next,http,null);
        ok(r.issues.size()==1&&!r.issues.get(0).possible&&puts==1,"same field edit blocks background writes");
        merged.addProperty("note","冲突 B");cloud=data(merged);
        Review updated=review(conflict,c.next,http,decide(r,true));
        ok(updated.issues.size()==1&&!updated.token.equals(r.token)&&puts==1,"stale approval cannot overwrite new changes");
        Plan chosen=sync(conflict,c.next,http,decide(updated,false),true,protect);
        ok(chosen.book.rows.firstEntry().getValue().detail.equals("冲突 B")&&puts==1,"cloud choice no rewrite");
        Plan mobile=sync(conflict,c.next,http,decide(updated,true),true,protect);
        ok(new Document(cloud).rows.get("one").detail.equals("手机修改")&&puts==2,"phone choice conditional write");
        cloud=data();
        Review lost=review(mobile.book,mobile.next,http,null);
        Plan keep=sync(mobile.book,mobile.next,http,decide(lost,false),true,protect);
        Plan again=sync(keep.book,State.load(key,keep.baseline),http,null,false,protect);
        ok(again.missing==1&&again.book.visible().size()==1&&puts==2,"missing record never removed or silently recreated");
        cloud=data(first,first.deepCopy());Review repeated=review(a.book,state,http,null);
        Plan clean=sync(a.book,state,http,decide(repeated,false),true,protect);
        ok(clean.dup==1&&new Document(cloud).dup==0&&puts==3,"identical ID de-duplicated with confirmation");
        JsonObject wrong=first.deepCopy();wrong.addProperty("note","不同内容");
        failure(()->new Document(data(first,wrong)),"divergent duplicate ID rejected");
        failure(()->new Document(utf("{\"entries\":[],\"entries\":[]}")),"duplicate keys rejected");
        failure(()->new Document(utf("{\"entries\":[1]}")),"bad records rejected");
        failure(()->new Document(utf("{\"entries\":[]} trailing")),"trailing data rejected");
        failure(()->new Document(utf("{\"entries\":[")),"partial JSON rejected");
        Book extra=Book.decode(a.encoded);
        extra.add(Arrays.asList(row("two","另一家商户"),Book.notification(Book.ALIPAY,"支付宝","已付款 565.23 元","new",System.currentTimeMillis())));
        byte[] prior=cloud;
        weak=true;failure(()->sync(extra,state,http,null,false,protect),"weak ETag blocks upload");weak=false;
        failure(()->sync(extra,state,http,null,false,(x,y,z)->{throw new IOException("snapshot failed");}),"backup failure blocks upload");
        drop=true;failure(()->sync(extra,state,http,null,false,protect),"false success detected by byte comparison");drop=false;
        alwaysReject=true;failure(()->sync(extra,state,http,null,false,protect),"repeated 412 bounded");alwaysReject=false;
        ok(Arrays.equals(prior,cloud)&&puts==3,"unsafe writes avoided");
        rejectOnce=true;Plan union=sync(extra,state,http,null,false,protect);
        ok(puts==4&&union.notices==1&&new Document(cloud).items.size()==2&&union.outgoing==1,"412 retry, distinct same amount retained, pending notice excluded");
        Book order=new Book();Book.Row official=new Book.Row(Book.hash("order"),Book.WX,1798100000L,340,false,false,"商店","小票","商户消费","成功","long-order",1798100000000L);
        order.add(Collections.singleton(official));cloud=data(first);
        Review pair=review(order,fresh,http,null);
        ok(pair.issues.size()==1&&pair.issues.get(0).possible&&!official.hidden,"possible duplicate never silently hidden");
        Plan once=sync(order,fresh,http,decide(pair,false),true,protect);
        once.book.add(Collections.singleton(official));
        Plan repeat=sync(once.book,once.next,http,null,false,protect);
        ok(puts==4&&repeat.book.visible().size()==1&&repeat.book.rows.size()==2,"keep single record across official reimport");
        Book original=new Book();official.hidden=false;original.add(Collections.singleton(official));
        Decision recount=decide(pair,true);recount.previewOnly=true;
        Review preview=review(original,fresh,http,recount);
        ok(preview.issues.isEmpty()&&preview.summary.contains("写回 1 笔")&&puts==4,"final review uses resolved choices before any writes");
        Plan both=sync(original,fresh,http,preview.pending,true,protect);
        Plan next=sync(both.book,both.next,http,null,false,protect);
        ok(puts==5&&next.book.visible().size()==2&&new Document(cloud).items.containsKey(official.externalId()),"keep separate purchases and stable UUID");
        JsonObject changed=new Document(cloud).items.get(official.externalId());changed.addProperty("note","调整官方流水");cloud=data(first,changed);
        Plan aliased=sync(next.book,next.next,http,null,false,protect);
        ok(aliased.book.visible().size()==2&&aliased.book.rows.get(official.id).hidden&&puts==5,"remote official edit counts once");
        cloud=data(first);
        Dav.Transport race=new Dav.Transport(){
            int i;
            public boolean nutstore(){return true;}
            public boolean put(byte[] b,String tag)throws Exception{return http.put(b,tag);}
            public Dav.Get get()throws Exception{
                if(++i==2)cloud=data(first,project(row("new","新加记录")));
                return http.get();
            }
        };
        Plan last=sync(extra,state,race,null,false,protect);
        ok(puts==6&&last.incoming==1&&new Document(cloud).items.size()==3,"pre-write concurrent addition with unchanged ETag retained");
        WebCheck.run(s,url);
    }
}
