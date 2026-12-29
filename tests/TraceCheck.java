package io.leaf.bills;

import java.io.*;
import java.util.*;
import static io.leaf.bills.Check.ok;
import static io.leaf.bills.Check.failure;

final class TraceCheck {
    static final long T=1798100000123L;
    static Trace.Entry wx(String text){
        return Trace.simulate(Book.WECHAT,"微信支付",text,T);
    }
    static Trace.Entry ali(String text){
        return Trace.simulate(Book.ALIPAY,"支付宝",text,T);
    }
    static Trace.Entry real(String title,String body,String expanded,String lines,String skip,String outcome,boolean foreground){
        Book.Probe p=Book.inspect(Book.WECHAT,title,expanded.isEmpty()?body:expanded,"unique-device-key",T);
        return Trace.event(false,T+500,T,Book.WECHAT,title,body,expanded,lines,p,skip,outcome,foreground);
    }
    static void run()throws Exception{
        Book ledger=new Book();byte[] initial=ledger.encode();
        Trace.Entry pay=wx("支付成功 ￥12.50，商户：星河超市");
        ok(pay.kind==Trace.SAMPLE&&pay.recognized&&pay.complete&&pay.amount.equals("¥ 12.50")&&pay.merchant.equals("星河超市"),"simulated WX amount, merchant and time");
        ok(ali("你已成功付款 28.60 元，商户：青叶书店").complete,"Alipay complete example");
        ok(ali("退款到账 8.80 元，商户：花园餐厅").reason.contains("退款"),"refund classification");
        ok(wx("付款成功，商户：青叶书店").reason.contains("金额")&&!wx("付款成功，商户：青叶书店").recognized,"payment missing amount");
        Trace.Entry bare=ali("已付款 20 元");
        ok(bare.recognized&&!bare.complete&&bare.merchant.contains("未提取"),"merchant missing is partial and still recognized");
        ok(ali("支出 20.00 元，优惠 3.00 元").reason.contains("多个不同金额"),"ambiguous amount reason");
        ok(wx("已向小林转账 25.00 元").reason.contains("转账")&&!wx("已向小林转账 25.00 元").recognized,"unsupported transfer explained without changing policy");
        ok(ali("收款成功 12 元").reason.contains("收款成功")&&!ali("收款成功 12 元").recognized,"incoming payment filter reason");
        ok(ali("支出 0 元").reason.contains("零"),"invalid zero payment");
        ok(ali("支出 20 元，退款中").reason.contains("退款中"),"pending refund filter");
        ok(ali("退款 20 元").reason.contains("未确认"),"unconfirmed refund filter");
        ok(ali("付款成功 9 元 9元").recognized,"same repeated amount unambiguous");
        Trace.Entry badTime=Trace.simulate(Book.ALIPAY,"支付宝","支出 9元，商户：面馆",0);
        ok(!badTime.complete&&!badTime.recognized&&badTime.reason.contains("时间"),"invalid notification timestamp");
        ok(Trace.simulate(Book.WECHAT,"","",T).reason.contains("为空"),"empty notification explained");
        ok(!Book.supported("com.tencent.mm.untrusted")&&Book.inspect("other","微信支付","已付款 1元","x",T).row==null,"source package allowlist");
        failure(()->Trace.simulate("other","标题","其他应用",T),"reject unknown app from journal");
        Trace.Entry big=real("微信支付","通知摘要","付款成功 ￥3.00，商户：果园","附加行","","已记待核对",false);
        ok(big.recognized&&big.complete&&big.detail().contains("通知摘要")&&big.detail().contains("果园")&&big.detail().contains("附加行")&&big.detail().contains("展开正文"),"actual notification text and expanded fields are distinct");
        ok(big.kind==Trace.LIVE&&big.posted==T&&big.at==T+500&&big.detail().contains("通知发布时间"),"post and callback timestamps");
        Trace.Entry group=real("微信支付","付款成功 3 元","","","系统分组摘要，不重复记账","",false);
        ok(!group.recognized&&group.status.equals("已跳过")&&group.reason.contains("分组摘要"),"summary skipped");
        Trace.Entry paused=real("微信支付","付款成功 3 元","","","自动记账已暂停，仅诊断","",false);
        ok(!paused.recognized&&paused.reason.contains("已暂停"),"paused capture inspected separately");
        Trace.Entry repeat=real("微信支付","支付成功 1 元","","","","重复已略过",false);
        ok(repeat.recognized&&repeat.duplicate,"duplicate distinguished from parse failure");
        Trace.Entry error=real("微信支付","已支付 1 元","","","","保存失败",false);
        ok(error.problem()&&error.recognized,"save failure distinguished from parse error");
        Trace.Entry chat=real("个人昵称","私人消息甲","","","","",true);
        ok(!chat.recognized&&chat.reason.contains("微信标题")&&chat.detail().contains("私人消息甲"),"unmatched title and opt-in foreground preview");
        ok(!real("个人昵称","私人消息乙","","","","",false).detail().contains("私人消息乙"),"background private content suppressed");
        Trace.Entry unusual=real("微信支付服务通知","已支付 19元，商户：饭馆","","","","",false);
        ok(!unusual.recognized&&unusual.reason.contains("微信标题")&&unusual.detail().contains("饭馆")&&unusual.complete,"unexpected payment title retains diagnostic fields without booking");
        Trace.Entry otp=real("微信支付","支付成功 77 元，验证码 371922","","","","",true);
        ok(!otp.recognized&&!otp.detail().contains("371922")&&otp.reason.contains("验证码"),"sensitive codes excluded");
        Trace.Entry hidden=real("微信支付","短信验证码 473993","支付成功 ￥5.00","","","已记待核对",true);
        ok(!hidden.detail().contains("473993")&&hidden.content.equals(Trace.HIDDEN),"redaction checks non-primary text");
        Trace.Entry masked=ali("支付成功 ￥7.00，订单 123456789012，联系 a@example.org，详情 https://example.org/SECRET");
        ok(!masked.detail().contains("123456")&&!masked.detail().contains("example.org"),"long identifiers, mail and links masked");
        Trace.Journal log=new Trace.Journal();
        log.append(Trace.link(T,"监听已连接","ok"));log.append(Trace.link(T+1000,"监听已断开","off"));
        log.append(big);log.append(pay);log.append(chat);log.append(otp);log.append(masked);log.append(hidden);
        byte[] bytes=log.encode();
        Trace.Journal decoded=Trace.Journal.decode(bytes);
        ok(decoded.entries.size()==8&&decoded.connected==T&&decoded.disconnected==T+1000,"local event history and listener times roundtrip");
        ok(!decoded.entries.get(3).detail().contains("私人消息甲")&&!decoded.entries.get(3).detail().contains("个人昵称"),"ordinary chats never written to journal");
        ok(decoded.entries.get(4).kind==Trace.SAMPLE&&decoded.entries.get(5).detail().contains("果园"),"simulations and real log types preserved");
        failure(()->Trace.Journal.decode(Arrays.copyOf(bytes,bytes.length-5)),"reject truncated history");
        failure(()->Trace.Journal.decode(new byte[24]),"reject invalid history");
        for(int i=0;i<160;i++)log.append(Trace.link(T+i,"测试","ok"));
        decoded=Trace.Journal.decode(log.encode());
        ok(decoded.entries.size()==100&&decoded.entries.get(0).at==T+159&&decoded.entries.get(99).at==T+60,"100 newest events retained");
        ok(decoded.connected==T&&decoded.disconnected==T+1000,"connection times survive event rotation");
        ok(Arrays.equals(initial,ledger.encode())&&ledger.visible().isEmpty(),"simulation has no ledger writes");
        Direct.Plan untouched=Direct.plan(ledger,Direct.utf("{\"entries\":[]}"),new Direct.State("trace-check"),null);
        ok(!untouched.changed&&untouched.outgoing==0,"simulation does not enter WebDAV merge");
        Book.Row parsed=Book.notification(Book.WECHAT,"微信支付","支付成功 ￥12.50，商户：星河超市","a",T);
        ok(parsed!=null&&pay.amount.equals("¥ "+Book.money(parsed.fen))&&parsed.party.equals(pay.merchant),"shared live and simulated rules");
    }
}
