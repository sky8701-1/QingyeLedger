package io.leaf.bills;
import java.util.*;
import static io.leaf.bills.Check.ok;
import static io.leaf.bills.Check.failure;

final class RuleCheck {
    static final long T=1798100000123L;
    static Rules.Input input(String pkg,String title,String body){
        return new Rules.Input(pkg,"synthetic",T,T,title,body,"","",false);
    }
    static Book.Probe wx(Rules.Config c,String body){return Rules.analyze(input(Book.WECHAT,"微信支付",body),c);}
    static void run()throws Exception{
        Rules.Config c=new Rules.Config();
        ok(c.loose&&c.useWords&&c.banks.isEmpty()&&!c.words.contains("验证码"),"defaults and immutable protection");
        ok(!c.accepts("unlisted.app")&&!c.accepts("cmb.pb")&&c.accepts(Book.WECHAT)&&c.accepts(Book.ALIPAY),"opt-in by package");
        String pay="支付成功 12.50 元，商户：星河超市";
        for(String tail:new String[]{"，商家已收款","，已使用红包","，可申请退款","，点击链接"}){
            Book.Probe p=wx(c,pay+tail);
            ok(p.row!=null&&p.fen==1250&&p.row.notice&&!p.refund,"successful payment with extra prompt "+tail);
        }
        ok(Rules.analyze(input(Book.WECHAT,"微信支付服务通知",pay),c).row!=null,"extended payment title");
        ok(wx(c,"支出 20元，优惠3元").fen==2000&&wx(c,"支付成功，订单20元，实付18元，优惠2元").fen==1800,"discounts and priorities");
        ok(wx(c,"付款成功，商户：星河超市").pending&&wx(c,"付款成功，余额52元").fen==0,"missing amount and only balance");
        ok(wx(c,"支付成功 18元，其他交易2元").pending&&wx(c,"支付成功 18元，其他交易2元").fen==0,"ambiguous amounts");
        ok(wx(c,"付款成功 2美元").pending&&wx(c,"付款成功 2美元").fen==0,"do not treat dollars as yuan");
        ok(wx(c,"已向小林转账 25.00 元").pending&&wx(c,"收款成功 25.00 元").pending,"transfer and income need review");
        ok(wx(c,"支付失败，订单25元").pending&&wx(c,"即将扣款 25元").pending&&wx(c,"请支付 25元").pending,"failed and future payments do not post");
        ok(wx(c,"退款到账 8.80 元").row.refund,"refund");
        Rules.Input chat=input(Book.WECHAT,"小李","你已支付 40 元，商户：私聊测试");
        Book.Probe chatProbe=Rules.analyze(chat,c);
        ok(chatProbe.pending&&!Inbox.candidate(chat,chatProbe).message().contains("私聊测试"),"untrusted WX title is private");
        ok(!Rules.analyze(input(Book.WECHAT,"小李","晚安"),c).pending,"chat excluded");
        ok(Rules.analyze(new Rules.Input(Book.WECHAT,"1",T,T,"微信支付","","",pay,false),c).row!=null,"extra fields included");
        ok(Rules.analyze(new Rules.Input(Book.ALIPAY,"1",T,T,"支付宝",pay,"","",true),c).pending,"group summary never auto posts");
        c.add("星河");ok(wx(c,pay).pending&&wx(c,pay).reason.contains("星河"),"custom keyword sends to review");
        c.disabled.add("星河");ok(wx(c,pay).row!=null,"individual off");
        c.disabled.clear();c.useWords=false;ok(wx(c,pay).row!=null,"master off");
        c.useWords=true;c.remove("星河");ok(wx(c,pay).row!=null,"delete custom");
        c.add("a.b");ok(wx(c,pay+" A.B").pending&&wx(c,pay+" axb").row!=null,"literal case insensitive");
        c.loose=false;
        ok(wx(c,pay+"，链接").row==null&&!wx(c,pay+"，链接").pending,"strict keyword skip");
        c.disabled.add("链接");ok(wx(c,pay+"，链接").row!=null,"no uneditable keyword fallback");
        c.disabled.clear();c.remove("链接");ok(wx(c,pay+"，链接").row!=null,"delete default");
        ok(!wx(c,"付款成功").pending&&wx(c,"付款成功").row==null,"strict missing amount");
        c.loose=true;c.useWords=false;c.banks.addAll(Rules.BANKS.keySet());
        for(String word:new String[]{"验\u200b证码","密 码","OTP","password","PIN","动态码"}){
            Rules.Input secret=new Rules.Input("cmb.pb","key",T,T,"招商银行",pay,"","请保管"+word+"345678",false);
            Book.Probe p=Rules.analyze(secret,c);
            ok(secret.privateText&&secret.body().isEmpty()&&secret.title.isEmpty()&&!p.pending&&p.row==null&&p.protectedText,"protected across fields "+word);
        }
        Trace.Entry hidden=Trace.simulate(Book.ALIPAY,"支付宝",pay+"，验证码345678",T,c);
        ok(hidden.content.equals(Trace.HIDDEN)&&!hidden.detail().contains("345678")&&!hidden.recognized,"secret not in previews");
        String[] texts={"您尾号1234的账户消费人民币18.50元，余额210.80元","借记卡转入 200.00 元，可用余额 420.00 元","账户支出人民币 39.90 元，商户：星河超市","工资收入人民币 3,500.00 元，余额 4200.00 元","账户转出 200.00 元，余额 350.00 元","信用卡消费 80.00 元，可用额度 5200.00 元"};
        long[] amounts={1850,20000,3990,350000,20000,8000};int ix=0;
        for(String pkg:Rules.BANKS.keySet()){
            Book.Probe p=Rules.analyze(input(pkg,Rules.source(pkg),texts[ix]),c);
            ok(p.pending&&p.row==null&&p.fen==amounts[ix]&&p.direction.equals(ix==1||ix==3?"收入":"支出"),"bank amount and direction "+pkg);
            ix++;
        }
        Book.Probe quick=Rules.analyze(input("cmb.pb","招商银行","账户*1234快捷支付人民币18.50，可用余额CNY 920.13"),c);
        ok(quick.pending&&quick.fen==1850&&quick.direction.equals("支出"),"quick pay with balance");
        ok(!Trace.mask("账户*1234快捷支付人民币18.50，可用余额CNY 920.13").matches(".*(1234|920.13).*"),"short account and CNY masked");
        Book.Probe salary=Rules.analyze(input("com.icbc","工商银行","代发工资人民币3,580.76，余额人民币8,888.00"),c);
        ok(salary.pending&&salary.fen==358076&&salary.direction.equals("收入"),"bank salary and balance");
        ok(!Rules.analyze(input("com.icbc","工商银行","您有新的借记卡活动，欢迎体验"),c).pending,"bank card marketing without transaction");
        ok(wx(c,"支付成功 18元，已退款18元").pending&&wx(c,"交易失败，扣款18元").direction.equals("待确认"),"contradictory outcomes require direction");
        Rules.Input bank=input("cmb.pb","招商银行",texts[0]);
        Inbox.Item item=Inbox.candidate(bank,Rules.analyze(bank,c));
        ok(!item.message().contains("1234")&&!item.message().contains("210.80"),"card and balance masked");
        Book ledger=new Book();byte[] before=ledger.encode();Inbox q=new Inbox();
        ok(q.add(item,ledger)&&!q.add(item,ledger)&&Arrays.equals(before,ledger.encode()),"review stays separate, repeat suppressed");
        q=Inbox.decode(q.encode());
        ok(q.list(ledger,false).size()==1&&q.list(ledger,false).get(0).message().equals(item.message()),"inbox roundtrip");
        q.items.get(item.id).hidden=true;
        ok(q.list(ledger,false).isEmpty()&&q.list(ledger,true).size()==1,"ignored recoverable");
        q.items.get(item.id).hidden=false;
        Rules.Input cross=input("com.icbc","工商银行","支出 18.50 元");
        Inbox.Item other=Inbox.candidate(cross,Rules.analyze(cross,c));
        ok(q.other(other,ledger,1850)&&!q.other(other,ledger,1851),"duplicate across banks");
        ledger.add(Collections.singleton(wx(c,"支付成功18.50元").row));
        ok(!Inbox.near(item,ledger,1850).isEmpty()&&Inbox.near(item,ledger,1849).isEmpty(),"cross wallet duplicate check");
        Bills parsed=new Bills();parsed.local(item.localId(),item.stamp().substring(0,10),"expense","其他",item.memo(),"18.50",Long.toString(T));
        ledger.add(parsed.lines);
        ok(ledger.rows.containsKey(item.rowId())&&q.list(ledger,false).isEmpty()&&!new Inbox().add(item,ledger),"committed ID suppresses replay after restart");
        ok(!Inbox.near(other,ledger,1850).isEmpty()&&!item.matches(1850,T/1000+181),"three minute review window");
        ok(Trace.simulate("cmb.pb","招商银行",texts[0],T,c).status.equals("将送待核对"),"simulation uses production rules");
    }
}
