package io.leaf.bills;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.math.BigDecimal;
import java.util.regex.*;

/** Official and imported records are recorded separately from pending notifications. */
final class Book {
    static final String WX="微信", ALI="支付宝", OTHER="未标注", HISTORY="本地账本";
    static final int V1=0x4c424b31,V2=0x4c424b32;
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss",Locale.ROOT);
    static final int MAX=50000;
    static String stamp(long t) {return Instant.ofEpochSecond(t).atZone(ZONE).format(DATE);}
    static long now(){return System.currentTimeMillis()/1000;}
    static String money(long amount){return BigDecimal.valueOf(amount,2).toPlainString();}
    static String hash(String raw){
        try{
            byte[] b=MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        }catch(Exception ex){throw new IllegalStateException(ex);}
    }
    static String clean(String v,int n){
        if(v==null)return "";
        String s=v.replaceAll("[\\p{Cc}\\u200b-\\u200f\\u202a-\\u202e\\ufeff]"," ").trim();
        return s.length()>n?s.substring(0,n):s;
    }
    static final class Row {
        String id,platform,party,detail,category,state,order;
        long time,fen,edit;
        boolean refund,notice,hidden;
        String localId="";
        long createdMs;
        boolean income;
        boolean local(){return !localId.isEmpty();}
        // A platform order has a stable opaque UUID in the partner's seven-column ledger.
        String externalId(){
            if(local())return localId;
            byte[] b=Base64.getUrlDecoder().decode(id);
            b[6]=(byte)((b[6]&15)|128);b[8]=(byte)((b[8]&63)|128);
            java.nio.ByteBuffer buf=java.nio.ByteBuffer.wrap(b);
            return new UUID(buf.getLong(),buf.getLong()).toString();
        }
        String direction(){return refund?"退款":income?"收入":"支出";}
        String source(){return local()?HISTORY:notice?"通知待核对":"正式账单";}
        String displayTime(){return local()?stamp(time).substring(0,10):stamp(time);}
        String creationTime(){return createdMs>0?stamp(createdMs/1000)+String.format(Locale.ROOT,".%03d",createdMs%1000):"";}
        Row(String id,String platform,long time,long fen,boolean refund,boolean notice,
            String party,String detail,String category,String state,String order,long edit){
            this.id=id; this.platform=platform; this.time=time; this.fen=fen;
            this.notice=notice; this.refund=refund; this.edit=edit;
            this.party=clean(party,128);this.detail=clean(detail,240);this.category=clean(category,50);
            this.state=clean(state,80);this.order=clean(order,128);
        }
        String group(){return platform+"|"+fen+"|"+refund;}
        String title(){return !party.isEmpty()&&!party.equals("/")?party:
            (!detail.isEmpty()&&!detail.equals("/")?detail:local()?category+" · "+direction():platform+(refund?"退款":"付款"));}
        boolean same(Row b){
            return time==b.time&&fen==b.fen&&refund==b.refund&&notice==b.notice&&hidden==b.hidden&&
                platform.equals(b.platform)&&party.equals(b.party)&&detail.equals(b.detail)&&
                category.equals(b.category)&&order.equals(b.order)&&state.equals(b.state)&&income==b.income&&
                localId.equals(b.localId)&&createdMs/1000==b.createdMs/1000;
        }
        void write(DataOutputStream d)throws IOException{
            d.writeUTF(id); d.writeUTF(platform); d.writeLong(time); d.writeLong(fen);
            d.writeBoolean(refund); d.writeBoolean(notice); d.writeUTF(party); d.writeUTF(detail);
            d.writeUTF(category); d.writeUTF(state); d.writeUTF(order); d.writeLong(edit); d.writeBoolean(hidden);
        }
        void extras(DataOutputStream d)throws IOException{
            d.writeUTF(localId);d.writeLong(createdMs);d.writeBoolean(income);
        }
        static Row read(DataInputStream d,boolean v2)throws IOException{
            Row r=new Row(d.readUTF(),d.readUTF(),d.readLong(),d.readLong(),d.readBoolean(),d.readBoolean(),
                d.readUTF(),d.readUTF(),d.readUTF(),d.readUTF(),d.readUTF(),d.readLong());
            r.hidden=d.readBoolean();
            if(v2){r.localId=d.readUTF();r.createdMs=d.readLong();r.income=d.readBoolean();}
            if(r.local()&&(r.localId.length()>128||!hash("history|"+r.localId).equals(r.id)||r.notice||
                r.createdMs<0||r.createdMs>4102444800999L||r.income&&r.refund))throw new IOException("本地流水格式异常");
            if(!r.local()&&(r.income||r.createdMs!=0))throw new IOException("流水来源异常");
            if(!(WX.equals(r.platform)||ALI.equals(r.platform)||r.local()&&OTHER.equals(r.platform))||r.id.length()!=43||r.fen<=0||r.fen>100000000000L||
                r.time<0||r.time>4102444800L||r.edit<0||r.edit>4102444800000L) throw new IOException("账本记录格式无效");
            return r;
        }
    }
    final TreeMap<String,Row> rows=new TreeMap<>();
    // A confirmed payment is an editable local row. Its UUID links it to the original
    // notice even after changing a memo, syncing JSON or reopening a V1/V2 book.
    final Map<String,Row> confirmedNotices=new HashMap<>(), matchedOrders=new HashMap<>();
    final Set<String> covered=new HashSet<>();

    private static long dayStart(long time){
        return Instant.ofEpochSecond(time).atZone(ZONE).toLocalDate().atStartOfDay(ZONE).toEpochSecond();
    }
    Row confirmation(Row shown,String category)throws IOException{
        Row n=rows.get(shown.id);
        if(n==null||!n.notice||!n.same(shown)||!visible().contains(n))
            throw new IOException("这条通知已处理或已匹配账单，请刷新后查看");
        String uuid=n.externalId();
        String memo="["+n.platform+"] "+n.party;
        String cat=n.refund?"退款":category.isEmpty()||category.equals("通知识别")?"其他":category;
        Row r=new Row(hash("history|"+uuid),n.platform,dayStart(n.time),n.fen,n.refund,false,"",memo,cat,"手动确认","",System.currentTimeMillis());
        r.localId=uuid;
        r.createdMs=n.edit/1000==n.time?n.edit:n.time*1000;
        return r;
    }

    // Pool by platform, direction and exact cents. Consume a specific order, not just
    // a timestamp, so simultaneous purchases with different order numbers stay separate.
    private static final int WINDOW_SECONDS=180;
    private static final class Orders {
        final Map<String,TreeMap<Long,Deque<Row>>> groups=new HashMap<>();
        void add(Row order){
            groups.computeIfAbsent(order.group(),k->new TreeMap<>())
                .computeIfAbsent(order.time,k->new ArrayDeque<>()).add(order);
        }
        Row take(Row n,boolean chronological){
            TreeMap<Long,Deque<Row>> times=groups.get(n.group());
            if(times==null||times.isEmpty())return null;
            Long t;
            if(chronological){
                // Earliest feasible order leaves later orders for overlapping windows.
                t=times.ceilingKey(n.time-WINDOW_SECONDS);
            }else{
                Long lo=times.floorKey(n.time),hi=times.ceilingKey(n.time);
                t=lo==null?hi:hi==null||n.time-lo<=hi-n.time?lo:hi;
            }
            if(t==null||Math.abs(t-n.time)>WINDOW_SECONDS)return null;
            Deque<Row> bucket=times.get(t);
            Row order=bucket.removeFirst();
            if(bucket.isEmpty())times.remove(t);
            return order;
        }
    }

    // A server edit can add a local representation of an official row. Retain the original for matching.
    void linkImportedRows(){
        confirmedNotices.clear();matchedOrders.clear();covered.clear();
        List<Row> confirmations=new ArrayList<>();
        for(Row r:rows.values()){
            if(r.local())continue;
            Row local=rows.get(hash("history|"+r.externalId()));
            if(r.notice){
                if(local!=null){
                    covered.add(r.id);
                    confirmedNotices.put(local.id,r);
                    // Editing the memo may remove the platform prefix. Only an explicit
                    // switch to a different platform invalidates that part of the match.
                    if(!local.hidden&&!local.income&&local.refund==r.refund&&local.fen==r.fen&&
                        local.time==dayStart(r.time)&&(local.platform.equals(OTHER)||local.platform.equals(r.platform)))
                        confirmations.add(local);
                }
            }else{
                if(local!=null)r.hidden=true;
            }
        }
        if(confirmations.isEmpty())return;
        Orders orders=new Orders();
        for(Row r:rows.values())if(!r.local()&&!r.notice&&!r.hidden)orders.add(r);
        confirmations.sort(Comparator.comparingLong(r->confirmedNotices.get(r.id).time));
        for(Row local:confirmations){
            Row order=orders.take(confirmedNotices.get(local.id),true);
            if(order!=null)matchedOrders.put(local.id,order);
        }
        // Prefer a closer unused order without reducing the number of matched payments.
        Collections.reverse(confirmations);
        for(Row local:confirmations){
            Row previous=matchedOrders.get(local.id);
            if(previous==null)continue;
            orders.add(previous);
            Row nearest=orders.take(confirmedNotices.get(local.id),false);
            matchedOrders.put(local.id,nearest);
            covered.add(nearest.id);
        }
    }
    long ledgerTime(Row r){
        Row n=confirmedNotices.get(r.id);
        return n!=null&&n.time>=r.time&&n.time-r.time<86400?n.time:r.time;
    }
    String displayTime(Row r){
        Row n=confirmedNotices.get(r.id);
        return n!=null&&ledgerTime(r)==n.time?stamp(n.time):r.displayTime();
    }
    String title(Row r){
        Row n=confirmedNotices.get(r.id);
        if(n!=null&&r.detail.equals("["+n.platform+"]"))return matchedOrders.getOrDefault(r.id,n).title();
        return r.title();
    }
    String source(Row r){
        if(matchedOrders.containsKey(r.id))return "手动确认 · 已匹配官方账单";
        return confirmedNotices.containsKey(r.id)?"手动确认":r.source();
    }
    // New, updated, repeated, and newly matched to a manual confirmation.
    int[] add(Collection<Row> list) throws IOException{
        int added=0,changed=0,repeat=0;
        int previousMatches=matchedOrders.size(),newOrders=0;
        for(Row v:list){
            Row old=rows.get(v.id);
            if(old!=null&&!old.notice&&!old.local()&&old.hidden)v.hidden=true;
            if(old==null){
                if(rows.size()>=MAX)throw new IOException("已达 5 万条上限");
                rows.put(v.id,v);added++;
                if(!v.notice&&!v.local())newOrders++;
            }
            else if(v.notice||old.same(v)){
                // CSV stores seconds while JSON preserves milliseconds. Retain the richer timestamp.
                if(old.local()&&old.createdMs!=v.createdMs&&v.createdMs%1000!=0){
                    old.createdMs=v.createdMs;old.edit=Math.max(v.edit,old.edit+1);
                }
                repeat++;
            }
            else {v.edit=Math.max(old.edit+1,v.edit);rows.put(v.id,v);changed++;}
        }
        linkImportedRows();
        int matched=Math.min(newOrders,Math.max(0,matchedOrders.size()-previousMatches));
        return new int[]{added-matched,changed,repeat,matched};
    }
    void merge(Book remote)throws IOException{
        for(Row r:remote.rows.values()){
            Row l=rows.get(r.id);
            if(l!=null&&l.local()&&l.same(r)&&l.createdMs!=r.createdMs){
                if(l.createdMs<r.createdMs)rows.put(r.id,r);
            }else if(l==null||l.edit<r.edit||(l.edit==r.edit&&!l.same(r)&&compare(l,r)<0))rows.put(r.id,r);
        }
        if(rows.size()>MAX)throw new IOException("合并后超过 5 万条上限");
        linkImportedRows();
    }
    private static int compare(Row l,Row r)throws IOException{
        ByteArrayOutputStream a=new ByteArrayOutputStream(),b=new ByteArrayOutputStream();
        l.write(new DataOutputStream(a));r.write(new DataOutputStream(b));
        l.extras(new DataOutputStream(a));r.extras(new DataOutputStream(b));
        return Base64.getEncoder().encodeToString(a.toByteArray()).compareTo(Base64.getEncoder().encodeToString(b.toByteArray()));
    }
    byte[] encode()throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        DataOutputStream d=new DataOutputStream(out);
        boolean v2=false;for(Row r:rows.values())if(r.local()){v2=true;break;}
        d.writeInt(v2?V2:V1);d.writeInt(rows.size());
        for(Row r:rows.values()){r.write(d);if(v2)r.extras(d);}
        d.flush();
        if(out.size()>16*1024*1024)throw new IOException("账本过大，请先导出归档");
        return out.toByteArray();
    }
    static Book decode(byte[] raw)throws IOException{
        DataInputStream d=new DataInputStream(new ByteArrayInputStream(raw));
        int version=d.readInt();if(version!=V1&&version!=V2)throw new IOException("账本版本不兼容");
        int n=d.readInt(); if(n<0||n>MAX)throw new IOException("账本大小异常");
        Book b=new Book();
        for(int i=0;i<n;i++){Row r=Row.read(d,version==V2);b.rows.put(r.id,r);}
        if(b.rows.size()!=n||d.read()!=-1)throw new IOException("账本结构异常");
        b.linkImportedRows();
        return b;
    }
    /** Each official row can consume at most one near-time provisional notice. */
    List<Row> visible(){
        List<Row> all=new ArrayList<>(rows.values()),out=new ArrayList<>();
        all.sort(Comparator.comparingLong(this::ledgerTime).reversed().thenComparing(a->a.id));
        Orders pool=new Orders();
        for(Row a:all)if(!a.notice&&!a.local()&&!covered.contains(a.id))pool.add(a);
        for(Row a:all){
            if(a.hidden||covered.contains(a.id))continue;
            if(a.notice&&pool.take(a,false)!=null)continue;
            out.add(a);
        }
        return out;
    }
    static String csvCell(String v){
        if(v.matches("^[=+@\\-＝＋－＠].*")||v.matches("[0-9]{12,}"))v="'"+v;
        return "\""+v.replace("\"","\"\"")+"\"";
    }
    void export(OutputStream stream)throws IOException{
        Writer w=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8));
        w.write("\ufeff交易时间,平台,方向,金额(元),交易对方,商品,类别,交易状态,交易单号,来源,原始ID,备注,创建时间,原始类型\r\n");
        for(Row r:visible()){
            Row original=matchedOrders.getOrDefault(r.id,r);
            w.write(displayTime(r)+","+r.platform+","+r.direction()+","+money(r.fen)+","+
                csvCell(original.party)+","+csvCell(original.local()?"":original.detail)+","+csvCell(r.category)+","+csvCell(original.state)+","+
                csvCell(original.order)+","+source(r)+","+csvCell(r.localId)+","+csvCell(r.local()?r.detail:"")+","+
                csvCell(r.creationTime())+","+(r.local()?(r.refund||r.income?"收入":"支出"):"")+"\r\n");
        }
        w.flush();
    }

    static final String WECHAT="com.tencent.mm",ALIPAY="com.eg.android.AlipayGphone";
    static final Pattern PAY=Pattern.compile("支付成功|付款成功|成功付款|成功支付|已支付|已付款|已扣款|扣款成功|消费成功|支出|付款给|向.{1,32}(?:付款|支付)|(?:付款|支付)金额[：: ]|(?:微信支付|支付宝)[：: ]*(?:付款|支付|消费)(?=[ ¥￥0-9])");
    static final Pattern MONEY=Pattern.compile("(?<![\\d.])(?:[¥￥]\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)(?![\\d.])|([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元)");
    static final Pattern NO=Pattern.compile("验证码|链接|http|提醒还款|待支付|待付款|收款成功|已收款|到账通知|收入|失败|待确认|申请退款|退款中|即将|红包|向你付款|向您付款|收钱到账|付款请求|收款到账");
    static final Pattern SHOP=Pattern.compile("(?:收款方|收款商户|商户名称|商家名称|商户|付款给|付给)[：: ]*([^，,。；;\\n|【】￥¥]{1,36})|(?:您|你)?(?:已)?向([^，。\\n]{1,28}?)(?:付款|支付)");
    static final Pattern WX_PAY=Pattern.compile("^(?:\\[\\d+条\\] *)?微信支付(?:凭证|通知|助手)?$");
    static final Pattern RETURNED=Pattern.compile("退款成功|退款已到账|退款到账|已退回|已退款|退回成功");
    static final Pattern SECRET=Pattern.compile("验\\s*证\\s*码|校\\s*验\\s*码|验证代码|动态码|安全码|短信码|授权码|取款码|取件码|付款码数字|密\\s*码|口\\s*令|登录码|认证码|一次性代码|passcode|password|(?<![a-z])(?:OTP|PIN)(?![a-z])|verification\\s*code|security\\s*code",Pattern.CASE_INSENSITIVE);
    static final class Probe {
        Row row;
        String reason="",party="",amountIssue="";
        long fen;
        boolean refund;
        boolean pending,protectedText;
        String direction="",source="";
        Probe reject(String why){reason=why;return this;}
    }
    static boolean supported(String pkg){return WECHAT.equals(pkg)||ALIPAY.equals(pkg);}
    static Row notification(String pkg,String title,String text,String key,long whenMs){
        return inspect(pkg,title,text,key,whenMs).row;
    }
    static Probe inspect(String pkg,String title,String text,String key,long whenMs){
        return inspect(pkg,title,text,key,whenMs,true);
    }
    static Probe inspect(String pkg,String title,String text,String key,long whenMs,boolean defaultWords){
        Probe result=new Probe();
        if(!supported(pkg))return result.reject("非微信或支付宝来源");
        String p=WECHAT.equals(pkg)?WX:ALI;
        String h=clean(title,80),body=clean(text,420),s=h+" "+body;
        if(SECRET.matcher(s).find())return result.reject("含验证码或敏感口令，内容已隐藏");
        result.refund=RETURNED.matcher(s).find();
        Matcher m=MONEY.matcher(s);
        while(m.find()){
            String amount=m.group(1)==null?m.group(2):m.group(1);
            long f;
            try{f=new BigDecimal(amount.replace(",","")).movePointRight(2).longValueExact();}
            catch(Exception ex){result.amountIssue="金额格式无效";break;}
            if(f<=0||f>100000000000L){result.amountIssue="金额为零或超出范围";break;}
            if(result.fen!=0&&result.fen!=f){result.amountIssue="出现多个不同金额，无法确定实付金额";break;}
            result.fen=f;
        }
        if(!result.amountIssue.isEmpty())result.fen=0;
        if(result.fen==0&&result.amountIssue.isEmpty())result.amountIssue="未找到带 ¥、￥ 或「元」的金额";
        Matcher shop=SHOP.matcher(s);
        result.party=shop.find()?(shop.group(1)!=null?shop.group(1):shop.group(2)):"";
        if(result.party.matches(".*\\d{6,}.*"))result.party="";
        if(h.isEmpty()&&body.isEmpty())return result.reject("标题和正文均为空，可能只有自定义通知视图");
        if(p.equals(WX)&&!WX_PAY.matcher(h).matches())return result.reject("微信标题未匹配支付服务，跳过聊天或其他通知");
        Matcher no=NO.matcher(s);
        if(defaultWords&&no.find())return result.reject("命中过滤词「"+no.group()+"」");
        if(!result.refund&&s.contains("退款"))return result.reject("未确认退款已成功");
        if(!result.refund&&!PAY.matcher(s).find()){
            if(s.contains("转账"))return result.reject("转账通知未包含可识别的付款结果");
            if(body.isEmpty())return result.reject("通知正文为空，缺少付款结果");
            return result.reject("没有识别到付款成功或退款到账信息");
        }
        if(!result.amountIssue.isEmpty())return result.reject(result.amountIssue);
        if(whenMs<=0||whenMs>4102444800999L)return result.reject("通知发布时间缺失或异常");
        String id=hash("N|"+p+"|"+key+"|"+whenMs+"|"+result.fen+"|"+result.refund);
        result.row=new Row(id,p,whenMs/1000,result.fen,result.refund,true,result.party,"","通知识别","待核对","",whenMs);
        result.reason=(result.refund?"识别为退款":"识别为支出")+(result.party.isEmpty()?"，未提取到商户":"");
        return result;
    }

}
