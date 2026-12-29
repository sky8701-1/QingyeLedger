package io.leaf.bills;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class Direct {
    static final int MAX=16*1024*1024, COUNT=20000;
    static final String[] FIELDS={"date","type","category","note","amount","createdAt"};
    static byte[] utf(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static String digest(byte[] data){
        try{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(data));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    static JsonElement read(JsonReader reader,int depth)throws IOException{
        if(depth>20)throw new IOException("JSON 嵌套过深");
        switch(reader.peek()){
            case BEGIN_OBJECT:{
                JsonObject o=new JsonObject();reader.beginObject();
                while(reader.hasNext()){
                    String k=reader.nextName();
                    if(o.has(k))throw new IOException("JSON 有重复字段，已停止写入");
                    o.add(k,read(reader,depth+1));
                }
                reader.endObject();return o;
            }
            case BEGIN_ARRAY:{
                JsonArray a=new JsonArray();reader.beginArray();
                while(reader.hasNext()){
                    if(a.size()>=COUNT)throw new IOException("单个数组超过 2 万条，已停止写入");
                    a.add(read(reader,depth+1));
                }
                reader.endArray();return a;
            }
            case NULL:reader.nextNull();return JsonNull.INSTANCE;
            case BOOLEAN:return new JsonPrimitive(reader.nextBoolean());
            case STRING:return new JsonPrimitive(reader.nextString());
            case NUMBER:{
                String num=reader.nextString();if(num.length()>80)throw new IOException("JSON 数字过长");
                BigDecimal n=new BigDecimal(num);if(n.scale()<-100||n.scale()>100)throw new IOException("JSON 数值超限");
                return new JsonPrimitive(n);
            }
            default:throw new IOException("无效 JSON 内容");
        }
    }
    static JsonObject parse(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length==0||bytes.length>MAX)throw new IOException("文件为空或超过 16 MiB，已停止同步");
        try(JsonReader r=new JsonReader(new InputStreamReader(new ByteArrayInputStream(bytes),StandardCharsets.UTF_8.newDecoder()))){
            r.setStrictness(Strictness.STRICT);r.setNestingLimit(24);
            JsonObject root=read(r,0).getAsJsonObject();
            if(r.peek()!=JsonToken.END_DOCUMENT)throw new IOException("JSON 尾部存在其他内容");
            return root;
        }catch(RuntimeException|com.google.gson.stream.MalformedJsonException ex){
            throw new IOException("无法读取完整 JSON，未修改账本");
        }
    }
    static JsonObject project(Book.Row r){
        String note=r.detail,cat=r.category;
        if(!r.local()){
            String who=r.party.equals("/")?"":r.party;
            String item=note.equals("/")||note.equals(who)?"":note;
            note=Book.clean("["+r.platform+"] "+who+(!item.isEmpty()&&!who.isEmpty()?" · ":"")+item,240);
            if(r.refund)cat="退款";
            if(cat.equals("/")||cat.isEmpty())cat="其他";
        }
        JsonObject o=new JsonObject();
        o.addProperty("id",r.externalId());o.addProperty("date",Book.stamp(r.time).substring(0,10));
        o.addProperty("type",r.income||r.refund?"income":"expense");
        o.addProperty("category",cat);o.addProperty("note",note);
        o.addProperty("amount",BigDecimal.valueOf(r.fen,2));
        o.addProperty("createdAt",r.local()&&r.createdMs>0?r.createdMs:r.time*1000);
        return o;
    }
    static boolean equal(String name,JsonElement a,JsonElement b){
        if("amount".equals(name))return a.getAsBigDecimal().compareTo(b.getAsBigDecimal())==0;
        if("createdAt".equals(name)){
            long x=a.getAsLong(),y=b.getAsLong();
            return x==y||x/1000==y/1000&&(x%1000==0||y%1000==0);
        }
        return a.equals(b);
    }
    static boolean same(JsonObject a,JsonObject b){
        if(!a.get("id").equals(b.get("id")))return false;
        for(String k:FIELDS)if(!equal(k,a.get(k),b.get(k)))return false;
        return true;
    }
    static Book.Row toRow(JsonObject o)throws IOException{
        try{
            for(String k:Bills.KEYS){
                JsonPrimitive v=o.getAsJsonPrimitive(k);
                if(v==null||((k.equals("amount")||k.equals("createdAt"))?!v.isNumber():!v.isString()))
                    throw new IllegalArgumentException();
            }
            Bills b=new Bills();
            b.local(o.get("id").getAsString(),o.get("date").getAsString(),o.get("type").getAsString(),
                o.get("category").getAsString(),o.get("note").getAsString(),o.get("amount").getAsBigDecimal().stripTrailingZeros().toPlainString(),
                o.get("createdAt").getAsBigDecimal().toBigIntegerExact().toString());
            if(b.lines.size()!=1||!same(o,project(b.lines.get(0))))throw new IllegalArgumentException();
            return b.lines.get(0);
        }catch(RuntimeException ex){throw new IOException("流水字段异常或无法完整保留，未写入");}
    }
    static final class Document {
        JsonObject root;
        final LinkedHashMap<String,JsonObject> items=new LinkedHashMap<>();
        final LinkedHashMap<String,Book.Row> rows=new LinkedHashMap<>();
        int dup;
        Document(byte[] raw)throws IOException{
            root=parse(raw);
            if(!root.has("entries")||!root.get("entries").isJsonArray())throw new IOException("选中的 JSON 不含 entries 流水数组");
            int index=0;
            for(JsonElement item:root.getAsJsonArray("entries")){
                index++;
                if(!item.isJsonObject())throw new IOException("流水格式错误，请检查第 "+index+" 条");
                JsonObject o=item.getAsJsonObject();Book.Row r;
                try{r=toRow(o);}catch(IOException ex){throw new IOException("无法完整读取第 "+index+" 条流水，已停止同步");}
                JsonObject old=items.get(r.localId);
                if(old!=null){
                    if(!equivalent(old,o))throw new IOException("云端同一 ID 有不同内容，请先核查第 "+index+" 条");
                    dup++;continue;
                }
                items.put(r.localId,o);rows.put(r.localId,r);
            }
        }
        static boolean equivalent(JsonElement a,JsonElement b){
            if(a.isJsonObject()&&b.isJsonObject()){
                JsonObject x=a.getAsJsonObject(),y=b.getAsJsonObject();
                if(!x.keySet().equals(y.keySet()))return false;
                for(String k:x.keySet())if(!equivalent(x.get(k),y.get(k)))return false;
                return true;
            }
            if(a.isJsonArray()&&b.isJsonArray()){
                JsonArray x=a.getAsJsonArray(),y=b.getAsJsonArray();if(x.size()!=y.size())return false;
                for(int i=0;i<x.size();i++)if(!equivalent(x.get(i),y.get(i)))return false;
                return true;
            }
            if(a.isJsonPrimitive()&&a.getAsJsonPrimitive().isNumber())
                return b.isJsonPrimitive()&&b.getAsJsonPrimitive().isNumber()&&a.getAsBigDecimal().compareTo(b.getAsBigDecimal())==0;
            return a.equals(b);
        }
        byte[] output()throws IOException{
            if(items.size()>COUNT)throw new IOException("合并超过 2 万条，未写入");
            JsonArray a=new JsonArray();for(JsonObject row:items.values())a.add(row);
            root.add("entries",a);
            byte[] bytes=utf(root.toString());
            if(bytes.length>MAX)throw new IOException("合并后文件过大，已停止写入");
            return bytes;
        }
    }
    static final class State {
        final String binding;
        final Map<String,JsonObject> last=new TreeMap<>();
        final Set<String> absent=new TreeSet<>();
        boolean linked;
        State(String binding){this.binding=binding;}
        byte[] encode()throws IOException{
            JsonObject o=new JsonObject();o.addProperty("binding",binding);
            JsonArray a=new JsonArray(),holes=new JsonArray();
            for(JsonObject row:last.values())a.add(row);for(String id:absent)holes.add(id);
            o.add("entries",a);o.add("absent",holes);
            byte[] bytes=utf(o.toString());
            if(bytes.length>MAX||last.size()>COUNT)throw new IOException("同步历史超过上限，请先备份并整理账本");
            return bytes;
        }
        static State load(String binding,byte[] raw)throws IOException{
            State s=new State(binding);
            if(raw==null)return s;
            JsonObject o=parse(raw);
            if(!binding.equals(o.get("binding").getAsString()))return s;
            for(JsonElement e:o.getAsJsonArray("entries")){
                JsonObject v=e.getAsJsonObject();s.last.put(v.get("id").getAsString(),v);
            }
            for(JsonElement e:o.getAsJsonArray("absent"))s.absent.add(e.getAsString());
            s.linked=true;return s;
        }
    }
    static final class Issue {
        final String key,left,right;
        final boolean possible;
        Issue(String key,JsonObject a,JsonObject b,boolean possible){
            this.key=key;this.possible=possible;left=describe(a);right=describe(b);
        }
        static String describe(JsonObject o){
            return o.get("date").getAsString()+"   "+(o.get("type").getAsString().equals("income")?"+":"−")+"¥ "+
                o.get("amount").getAsBigDecimal().toPlainString()+"   "+o.get("category").getAsString()+"\n"+o.get("note").getAsString()+
                "\n创建时间 "+Book.stamp(o.get("createdAt").getAsLong()/1000)+String.format(Locale.ROOT,".%03d",o.get("createdAt").getAsLong()%1000);
        }
    }
    static final class Decision {
        final String token;
        final Map<String,Boolean> choosePhone=new HashMap<>();
        boolean previewOnly;
        Decision(String token){this.token=token;}
    }
    static final class Review extends IOException {
        final String token,summary;
        final List<Issue> issues;
        final Decision pending;
        Review(String token,String summary,List<Issue> issues){
            super("需核对本次同步，请在云端同步页手动预览。");
            this.token=token;this.summary=summary;this.issues=issues;pending=new Decision(token);
        }
    }
    static final class Plan {
        final Book book;
        State next;
        byte[] output,encoded,baseline;
        final List<Issue> issues=new ArrayList<>();
        int incoming,outgoing,missing,dup,notices,cloudCount,linked;
        boolean changed,newMissing;
        Plan(Book b,State old){
            book=b;next=new State(old.binding);next.linked=true;next.last.putAll(old.last);
        }
        String summary(){
            return "云端 "+cloudCount+" 笔  ·  下载或更新 "+incoming+" 笔  ·  写回 "+outgoing+" 笔"+
                (dup==0?"":"\n完全重复 ID 合并 "+dup+" 笔")+(linked==0?"":"\n已匹配 "+linked+" 笔")+
                (missing==0?"":"\n云端缺失 "+missing+" 笔，保留在手机，不自动补写")+
                (notices==0?"":"\n待核对通知 "+notices+" 笔，仅保存在手机");
        }
    }
    static boolean choose(Plan p,Decision d,Issue issue){
        if(d!=null&&d.choosePhone.containsKey(issue.key))return d.choosePhone.get(issue.key);
        p.issues.add(issue);return false;
    }
    static String matchKey(Book.Row r){
        if(r.income||Book.OTHER.equals(r.platform)){
            if(r.detail.isEmpty()||r.detail.equals("/"))return null;
            return Book.hash("memo|"+r.direction()+"|"+r.fen+"|"+Book.stamp(r.time).substring(0,10)+"|"+r.detail);
        }
        String memo=project(r).get("note").getAsString().replaceFirst("^\\[(微信|微信支付|支付宝)\\]\\s*","").trim();
        if(memo.isEmpty()||memo.equals("/"))return null;
        String who=memo.split("\\s*·\\s*",2)[0].trim();
        if(who.isEmpty())return null;
        return Book.hash(r.group()+"|"+Book.stamp(r.time).substring(0,10)+"|"+who);
    }

    static JsonObject combine(Plan p,JsonObject a,JsonObject b,JsonObject base,Decision decision){
        JsonObject result=b.deepCopy();
        List<String> clash=new ArrayList<>();
        for(String name:FIELDS){
            JsonElement l=a.get(name),r=b.get(name);
            if(equal(name,l,r)){
                if(name.equals("createdAt")&&r.getAsLong()%1000==0&&l.getAsLong()%1000!=0)result.add(name,l);
                continue;
            }
            if(base!=null&&equal(name,l,base.get(name)))continue;
            if(base!=null&&equal(name,r,base.get(name)))result.add(name,l);
            else clash.add(name);
        }
        // Type and category together determine whether a record is a refund.
        if(base!=null&&(!equal("type",a.get("type"),b.get("type")))&&!a.get("category").equals(b.get("category"))){
            boolean l=a.get("type").equals(base.get("type"))&&a.get("category").equals(base.get("category"));
            boolean r=b.get("type").equals(base.get("type"))&&b.get("category").equals(base.get("category"));
            if(!l&&!r){clash.add("type");clash.add("category");}
        }
        if(!clash.isEmpty()){
            boolean phone=choose(p,decision,new Issue("edit/"+a.get("id").getAsString(),a,b,false));
            for(String name:clash)result.add(name,(phone?a:b).get(name));
        }
        return result;
    }
    static Plan plan(Book copy,byte[] raw,State previous,Decision decision)throws IOException{
        Document doc=new Document(raw);Plan p=new Plan(copy,previous);
        p.cloudCount=doc.items.size();p.dup=doc.dup;p.changed=doc.dup>0;
        Map<String,Book.Row> phone=new LinkedHashMap<>();
        for(Book.Row r:copy.visible()){
            if(r.notice){p.notices++;continue;}
            if(phone.put(r.externalId(),r)!=null)throw new IOException("手机存在不同来源的重复 ID，请先核对");
        }
        ArrayList<Book.Row> add=new ArrayList<>();
        Map<String,ArrayDeque<JsonObject>> matches=new HashMap<>();
        for(Map.Entry<String,JsonObject> e:doc.items.entrySet()){
            String id=e.getKey();Book.Row a=phone.remove(id);JsonObject remote=e.getValue(),result=remote;
            if(a==null){add.add(doc.rows.get(id));p.incoming++;}
            else{
                JsonObject local=project(a);
                result=combine(p,local,remote,previous.last.get(id),decision);
                if(!same(result,local)||a.local()&&a.createdMs%1000==0&&result.get("createdAt").getAsLong()%1000!=0){
                    add.add(toRow(result));p.incoming++;
                }
                if(!same(result,remote)){
                    e.setValue(result);p.changed=true;p.outgoing++;
                }
            }
            Book.Row merged=result==remote?doc.rows.get(id):toRow(result);
            JsonObject entry=project(merged);
            p.next.last.put(id,entry);
            String k=matchKey(merged);
            if(k!=null)matches.computeIfAbsent(k,x->new ArrayDeque<>()).add(entry);
        }
        for(Map.Entry<String,Book.Row> e:phone.entrySet()){
            String id=e.getKey();Book.Row a=e.getValue();
            if(previous.last.containsKey(id)){
                p.next.absent.add(id);p.missing++;
                if(!previous.absent.contains(id))p.newMissing=true;
                continue;
            }
            JsonObject o=project(a);
            ArrayDeque<JsonObject> candidates=matches.get(matchKey(a));
            if(candidates!=null&&!candidates.isEmpty()){
                JsonObject candidate=candidates.removeFirst();
                String pair="pair/"+id+"/"+candidate.get("id").getAsString();
                if(!choose(p,decision,new Issue(pair,o,candidate,true))){
                    a.hidden=true;p.linked++;continue;
                }
            }
            toRow(o);doc.items.put(id,o);p.next.last.put(id,o);p.changed=true;p.outgoing++;
        }
        copy.add(add);
        p.encoded=copy.encode();p.baseline=p.next.encode();
        p.output=p.changed?doc.output():raw;
        return p;
    }
    interface Protection {
        void beforeCommit(byte[] cloud,byte[] phone,boolean saveBackup)throws Exception;
    }
    // Only the wire representation changes. Both modes merge the same JSON document.
    static final class Source {
        final Dav.Get wire;
        final Dav.Settings cfg;
        final Dav.Packet packet;
        final boolean creating,fromPhone;
        final byte[] plain;
        Source(Dav.Transport http,boolean linked)throws Exception{
            cfg=http.settings();
            boolean encrypted=cfg!=null&&cfg.encrypted();
            wire=http.get();
            creating=wire.data==null;
            if(creating){
                if(!encrypted)throw new IOException("未找到原 JSON，请核对 WebDAV 目录和文件路径。不会创建空账本");
                if(linked)throw new IOException("已关联的加密文件已移走或删除，已停止同步，请先恢复文件");
                byte[] seed=http.original().data;
                fromPhone=seed==null;
                plain=fromPhone?utf("{\"entries\":[],\"budgets\":{}}"):seed;
                packet=null;
            }else{
                fromPhone=false;
                packet=encrypted?Dav.Packet.json(wire.data,cfg.passphrase):null;
                plain=encrypted?packet.raw:wire.data;
            }
        }
        String identity(){
            return creating?(fromPhone?"new-from-phone":"new-from-json/"+digest(plain)):"existing/"+digest(wire.data);
        }
        String creationNotice(){
            if(!creating)return "";
            return (fromPhone?"未找到同名明文，确认后从手机流水新建加密文件。":"确认后用原 JSON 和手机流水建立加密副本。原明文仍保留。")+
                "\n以后只同步 .json.enc，原程序不能直接读取密文。\n\n";
        }
        byte[] encode(byte[] json)throws Exception{
            if(creating)return Dav.Packet.json(null,cfg.passphrase).sealJson(json);
            return packet==null?json:packet.sealJson(json);
        }
        boolean unchanged(Dav.Transport http,String tag)throws Exception{
            if(creating){
                byte[] seed=http.original().data;
                if(!Arrays.equals(seed,fromPhone?null:plain))return false;
                return http.get().data==null;
            }
            Dav.Get current=http.get();
            if(current.data==null)throw new IOException("云端文件已被移动或删除，未写入");
            return Arrays.equals(wire.data,current.data)&&tag.equals(Dav.version(current.etag,http.nutstore()));
        }
    }
    static String inspect(Dav.Transport http,boolean linked)throws Exception{
        Source s=new Source(http,linked);
        int n=new Document(s.plain).items.size();
        if(s.creating)return (s.fromPhone?"未找到原 JSON 或加密文件。请核对目录，首次同步可从手机正式流水建立加密文件。":
            "已读取原 JSON，共 "+n+" 笔。首次确认后将创建加密副本。")+"\n没有写入文件。";
        try{Dav.version(s.wire.etag,http.nutstore());}
        catch(IOException e){return "已读到 "+n+" 笔。服务器缺少有效版本号，只可读取，无法安全写回。";}
        return "文件读取成功，共 "+n+" 笔。已取得版本号。本次测试未尝试写入。";
    }
    static Plan sync(Book book,State state,Dav.Transport http,Decision approval,boolean preview,Protection protection)throws Exception{
        Dav.Settings cfg=http.settings();
        if(cfg!=null&&(!cfg.direct()||!state.binding.equals(cfg.binding())))throw new IOException("连接与同步历史不匹配，请重新预览");
        byte[] original=book.encode();String localDigest=digest(original),baseDigest=digest(state.encode());
        boolean stale=false;
        for(int attempt=0;attempt<3;attempt++){
            Source source=new Source(http,state.linked);
            String token=Book.hash(state.binding+"|"+baseDigest+"|"+localDigest+"|"+source.identity());
            boolean agreed=approval!=null&&token.equals(approval.token);
            Plan p=plan(Book.decode(original),source.plain,state,agreed?approval:null);
            if(source.fromPhone&&p.outgoing==0)throw new IOException("未找到可用文件，手机也没有正式流水。请核对路径，不会创建空文件");
            if(source.creating)p.changed=true;
            if(!p.issues.isEmpty()||agreed&&approval.previewOnly||!agreed&&(preview||!state.linked||approval!=null||p.newMissing||p.dup!=0)){
                String summary=(stale||approval!=null&&!agreed?"文件已变化，需重新确认。\n":"")+source.creationNotice()+p.summary();
                Review review=new Review(token,summary,p.issues);
                if(agreed)review.pending.choosePhone.putAll(approval.choosePhone);
                throw review;
            }
            if(!p.changed){
                protection.beforeCommit(source.plain,original,!Arrays.equals(p.encoded,original));
                return p;
            }
            String tag=source.creating?null:Dav.version(source.wire.etag,http.nutstore());
            byte[] payload=source.encode(p.output);
            if(!source.unchanged(http,tag)){stale=true;continue;}
            protection.beforeCommit(source.plain,original,true);
            try{
                if(!http.put(payload,tag)){stale=true;continue;}
            }catch(Dav.UncertainWrite uncertain){
                // A lost PUT response is not evidence that the server rejected the upload.
                // Confirm exact bytes, or re-plan after a reset only if the old version is intact.
                Dav.Get observed;
                try{observed=http.get();}catch(IOException ex){uncertain.addSuppressed(ex);throw uncertain;}
                if(Arrays.equals(observed.data,payload))return p;
                if(attempt==0&&uncertain.getCause() instanceof java.net.SocketException
                    &&Arrays.equals(source.wire.data,observed.data)&&
                    (source.creating||tag.equals(Dav.version(observed.etag,http.nutstore())))){
                    stale=true;continue;
                }
                throw uncertain;
            }
            Dav.Get verify=http.get();
            if(!Arrays.equals(verify.data,payload))throw new IOException("写后校验不一致，未标记成功。请检查 WebDAV 文件与冲突副本后重试");
            return p;
        }
        throw new IOException("云端连续变化，已停止覆盖。请等其他设备完成写入后重试");
    }
}
