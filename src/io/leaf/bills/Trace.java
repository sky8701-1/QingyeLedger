package io.leaf.bills;

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** Local diagnostics. No Android dependencies, network, notification keys or ledger serialization. */
final class Trace {
    static final int MAX=100, MAGIC=0x51445431;
    static final int LIVE=1,SAMPLE=2,LINK=3;
    static final String HIDDEN="为保护隐私，已隐藏含验证码或口令的通知";
    static final Pattern PAYMENT=Pattern.compile("支付成功|付款|扣款|退款|收款|商户|转账|支出|到账|消费|红包|已支付|支付金额|交易|余额");
    static final Pattern WX_SERVICE=Pattern.compile("^(?:\\[\\d+条\\] *)?(?:微信|微信支付.{0,12}|微信转账|服务通知|微信收款助手)$");
    static final Pattern LINK_TEXT=Pattern.compile("(?i)(?:https?://|www\\.)\\S+|[\\w.+-]+@[\\w.-]+");
    static final Pattern LONG_ID=Pattern.compile("(?<![0-9])(?:[0-9][ -]?){6,}[0-9]*|[A-Za-z0-9_-]{15,}");
    static String mask(String text){
        String s=Book.clean(text,1200);
        if(Rules.sensitive(s))return "已隐藏";
        s=s.replaceAll("((?:尾号|尾数|末四位|末尾|卡号|账号|账户|卡|[＊*]{2,})[为是：: （(\\[＊*]*)\\d{3,}","$1****")
           .replaceAll("(?i)((?:余[额款]|可用额度|可用资金|剩余额度)[为是：:约人民币￥¥ ]*(?:(?:RMB|CNY)\\s*)?)[0-9,.]+","$1***");
        return LONG_ID.matcher(LINK_TEXT.matcher(s).replaceAll("[链接或邮箱]")).replaceAll("[号码]");
    }
    static boolean validTime(long ms){return ms>0&&ms<=4102444800999L;}
    static String time(long ms){return validTime(ms)?Book.stamp(ms/1000):"未提供";}
    static final class Entry {
        int kind;
        long at,posted;
        String platform="",status="",reason="",amount="",merchant="",content="";
        boolean recognized,complete,duplicate;
        // Only for notifications received while the diagnostic panel is visible. Never serialized.
        transient String foreground="";
        transient long window;
        boolean problem(){return kind!=LINK&&(!recognized||!complete||duplicate||status.equals("保存失败"));}
        String summary(){
            if(kind==LINK)return status;
            return (kind==SAMPLE?"模拟 · ":"")+platform+"  ·  "+status;
        }
        String detail(){
            if(kind==LINK)return time(at)+"\n\n"+status+"\n"+reason;
            String physical=kind==SAMPLE?"模拟时间":"通知发布时间";
            return summary()+"\n"+reason+
                "\n\n金额　"+amount+"\n商户　"+merchant+
                "\n"+physical+"　"+time(posted)+
                (kind==SAMPLE?"\n仅测试解析，未发送通知或写入账本。":"\n接收时间　"+time(at))+
                "\n字段检查　"+(complete?"三个字段均可提取":"有字段缺失、无效或被隐藏")+
                "\n\n"+(foreground.isEmpty()?content:foreground);
        }
        void write(DataOutputStream d)throws IOException{
            d.writeByte(kind);d.writeLong(at);d.writeLong(posted);
            d.writeUTF(platform);d.writeUTF(status);d.writeUTF(reason);d.writeUTF(amount);d.writeUTF(merchant);d.writeUTF(content);
            d.writeBoolean(recognized);d.writeBoolean(complete);d.writeBoolean(duplicate);
        }
        static Entry read(DataInputStream d)throws IOException{
            Entry e=new Entry();e.kind=d.readUnsignedByte();e.at=d.readLong();e.posted=d.readLong();
            if(e.kind<LIVE||e.kind>LINK)throw new IOException("诊断日志类型不符");
            e.platform=d.readUTF();e.status=d.readUTF();e.reason=d.readUTF();
            e.amount=d.readUTF();e.merchant=d.readUTF();e.content=d.readUTF();
            e.recognized=d.readBoolean();e.complete=d.readBoolean();e.duplicate=d.readBoolean();
            return e;
        }
    }
    static Entry link(long at,String status,String reason){
        Entry e=new Entry();e.kind=LINK;e.at=at;e.status=status;e.reason=reason;return e;
    }
    static String line(String s,int limit){
        return s.isEmpty()?"（空）":mask(s)+(s.length()>limit?"（解析截取前 "+limit+" 字）":"");
    }
    static Entry event(boolean simulation,long at,long posted,String pkg,String title,String text,String big,
                       String lines,Book.Probe result,String skip,String outcome,boolean showPrivate){
        if(Rules.source(pkg)==null)throw new IllegalArgumentException("unsupported source");
        Entry e=new Entry();e.kind=simulation?SAMPLE:LIVE;e.at=at;e.posted=posted;
        e.platform=Rules.source(pkg);
        String all=title+"\n"+text+"\n"+big+"\n"+lines;
        boolean secret=result.protectedText||Rules.sensitive(all);
        String header=Book.clean(title,80);
        boolean payment=simulation||(Book.WECHAT.equals(pkg)?Book.WX_PAY.matcher(header).matches()||
            WX_SERVICE.matcher(header).matches()&&PAYMENT.matcher(all).find():
            PAYMENT.matcher(all).find()||result.row!=null||result.pending);
        e.recognized=(result.row!=null||result.pending)&&skip.isEmpty();
        e.duplicate=outcome.equals("重复已略过");
        e.reason=skip.isEmpty()?result.reason:skip+"。"+result.reason;
        e.status=!skip.isEmpty()?"已跳过":!e.recognized?"未识别":simulation?(result.pending?"将送待核对":"模拟通过"):outcome;
        if(result.pending)e.reason="建议方向 · "+result.direction+"。"+e.reason;
        e.amount=result.fen>0?"¥ "+Book.money(result.fen):result.amountIssue.isEmpty()?"未提取":result.amountIssue;
        e.merchant=result.party.isEmpty()?"未提取":mask(result.party);
        e.complete=validTime(posted)&&result.fen>0&&!result.party.isEmpty();
        if(secret){
            e.content=HIDDEN;e.amount="已隐藏";e.merchant="已隐藏";e.complete=false;
            if(!e.recognized&&skip.isEmpty())e.reason="含验证码或敏感口令，已隐藏内容";
            return e;
        }
        String preview="标题　"+line(title,1600)+"\n正文　"+line(text,1600)+
            (big.isEmpty()?"":"\n展开正文　"+line(big,1600))+
            (lines.isEmpty()?"":"\n其他行　"+mask(lines))+
            "\n\n金额与交易线索来自通知字段。";
        if(payment)e.content=preview;
        else{
            if(showPrivate)e.foreground=preview+"\n\n临时字段　"+e.amount+"  ·  "+e.merchant;
            e.content="普通消息仅在诊断页打开期间实时预览，标题和正文不写入日志。";
            e.merchant="未保留";e.amount="未保留";e.complete=false;
        }
        return e;
    }
    static Entry simulate(String pkg,String title,String text,long now){
        Book.Probe p=Book.inspect(pkg,title,text,"local-simulation",now);
        return event(true,now,now,pkg,title,text,"","",p,"","",false);
    }
    static Entry simulate(String pkg,String title,String text,long now,Rules.Config config){
        Rules.Input in=new Rules.Input(pkg,"local-simulation",now,now,title,text,"","",false);
        Book.Probe p=Rules.analyze(in,config);
        return event(true,now,now,pkg,in.title,in.text,in.big,in.extra,p,"","",false);
    }
    static final class Journal {
        long connected,disconnected;
        final List<Entry> entries=new ArrayList<>();
        void append(Entry e){
            if(e.kind==LINK){
                if("监听已连接".equals(e.status))connected=e.at;
                if("监听已断开".equals(e.status))disconnected=e.at;
            }
            entries.add(0,e);
            if(entries.size()>MAX)entries.remove(MAX);
        }
        byte[] encode()throws IOException{
            ByteArrayOutputStream b=new ByteArrayOutputStream();
            DataOutputStream d=new DataOutputStream(b);
            d.writeInt(MAGIC);d.writeLong(connected);d.writeLong(disconnected);d.writeInt(entries.size());
            for(Entry e:entries)e.write(d);
            d.flush();return b.toByteArray();
        }
        static Journal decode(byte[] b)throws IOException{
            Journal j=new Journal();if(b==null)return j;
            try(DataInputStream d=new DataInputStream(new ByteArrayInputStream(b))){
                if(d.readInt()!=MAGIC)throw new IOException("诊断日志格式不符");
                j.connected=d.readLong();j.disconnected=d.readLong();int n=d.readInt();
                if(n<0||n>MAX)throw new IOException("诊断日志数量异常");
                for(int i=0;i<n;i++)j.entries.add(Entry.read(d));
                if(d.available()!=0)throw new IOException("诊断日志尾部异常");
            }
            return j;
        }
    }
}
