package io.leaf.bills;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Local-only review data. No fabricated zero-value or unknown-direction ledger rows. */
final class Inbox {
    static final int MAGIC=0x51524931;
    static final class Item {
        String id,platform,direction,party,reason,summary;
        long time,fen;
        boolean hidden;
        String localId(){return UUID.nameUUIDFromBytes(("review|"+id).getBytes(StandardCharsets.UTF_8)).toString();}
        String rowId(){return Book.hash("history|"+localId());}
        String amount(){return fen>0?"¥ "+Book.money(fen):"金额待填";}
        String stamp(){return Book.stamp(time/1000);}
        String memo(){return "["+platform+"] "+party;}
        String message(){
            return stamp()+"  ·  "+platform+"\n"+direction+"   "+amount()+
                (party.isEmpty()?"":"\n商户　"+party)+"\n\n"+reason+"\n\n"+summary;
        }
        boolean matches(long amount,long seconds){
            return amount>0&&amount==fen&&Math.abs(time/1000-seconds)<=180;
        }
        void write(DataOutputStream d)throws IOException{
            d.writeUTF(id);d.writeUTF(platform);d.writeLong(time);d.writeLong(fen);
            d.writeUTF(direction);d.writeUTF(party);d.writeUTF(reason);d.writeUTF(summary);d.writeBoolean(hidden);
        }
        static Item read(DataInputStream d)throws IOException{
            Item a=new Item();a.id=d.readUTF();a.platform=d.readUTF();a.time=d.readLong();a.fen=d.readLong();
            a.direction=d.readUTF();a.party=d.readUTF();a.reason=d.readUTF();a.summary=d.readUTF();a.hidden=d.readBoolean();
            if(a.id.length()!=43||!Trace.validTime(a.time)||a.fen<0||a.fen>100000000000L)throw new IOException("待核对记录异常");
            return a;
        }
    }
    static Item candidate(Rules.Input in,Book.Probe p){
        if(!p.pending||in.privateText||p.protectedText||p.row!=null)throw new IllegalArgumentException("not a review candidate");
        Item item=new Item();
        item.time=Trace.validTime(in.posted)?in.posted:in.received;
        item.id=Book.hash("review|"+in.pkg+"|"+in.key+"|"+item.time);
        item.platform=p.source;item.fen=p.fen;item.direction=p.direction;
        boolean personal=Book.WECHAT.equals(in.pkg)&&!Trace.WX_SERVICE.matcher(in.title).matches()&&!Book.WX_PAY.matcher(in.title).matches();
        item.party=personal?"":Trace.mask(p.party);
        item.reason=Book.clean(p.reason,230);
        item.summary=personal?"非支付服务标题，聊天正文不保留。请回微信核实。":Book.clean(Trace.mask(in.body()),290);
        if(item.summary.isEmpty()&&!personal)item.summary=Book.clean(Trace.mask(in.title),120);
        return item;
    }
    final LinkedHashMap<String,Item> items=new LinkedHashMap<>();
    boolean add(Item item,Book b){
        if(b.rows.containsKey(item.rowId())||items.containsKey(item.id))return false;
        items.put(item.id,item);return true;
    }
    List<Item> list(Book b,boolean hidden){
        List<Item> result=new ArrayList<>();
        for(Item item:items.values())if(item.hidden==hidden&&!b.rows.containsKey(item.rowId()))result.add(item);
        result.sort((a,c)->Long.compare(c.time,a.time));return result;
    }
    static String near(Item item,Book b,long amount){
        if(amount<=0)return "";
        for(Book.Row r:b.visible()){
            if(r.fen!=amount)continue;
            long t=r.local()&&r.createdMs>0?r.createdMs/1000:r.time;
            if(Math.abs(t-item.time/1000)<=180)return r.platform+" · "+r.source()+" · "+r.title();
        }
        return "";
    }
    boolean other(Item item,Book b,long amount){
        if(amount<=0)return false;
        for(Item a:items.values())if(!a.id.equals(item.id)&&!a.hidden&&a.matches(amount,item.time/1000)&&!b.rows.containsKey(a.rowId()))return true;
        return false;
    }
    byte[] encode()throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream d=new DataOutputStream(bytes);d.writeInt(MAGIC);d.writeInt(items.size());
        for(Item item:items.values())item.write(d);
        d.flush();
        if(items.size()>20000||bytes.size()>16*1024*1024)throw new IOException("待核对列表已满，请先处理未确认的通知");
        return bytes.toByteArray();
    }
    static Inbox decode(byte[] bytes)throws IOException{
        Inbox inbox=new Inbox();if(bytes==null)return inbox;
        try(DataInputStream d=new DataInputStream(new ByteArrayInputStream(bytes))){
            if(d.readInt()!=MAGIC)throw new IOException("待核对版本异常");
            int n=d.readInt();if(n<0||n>20000)throw new IOException("待核对数量异常");
            for(int i=0;i<n;i++){Item a=Item.read(d);inbox.items.put(a.id,a);}
            if(d.read()!=-1||inbox.items.size()!=n)throw new IOException("待核对内容异常");
        }
        return inbox;
    }
}
