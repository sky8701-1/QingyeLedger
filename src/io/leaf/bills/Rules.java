package io.leaf.bills;

import java.util.*;
import java.util.regex.*;
import java.math.BigDecimal;

/** Routes a captured notification to no action, a normal provisional row, or the local review inbox. */
final class Rules {
    static final Map<String,String> BANKS;
    static {
        Map<String,String> b=new LinkedHashMap<>();
        b.put("cmb.pb","招商银行");b.put("com.android.bankabc","农业银行");
        b.put("com.chinamworld.main","建设银行");b.put("com.icbc","工商银行");
        b.put("com.chinamworld.bocmbci","中国银行");b.put("com.bankcomm.Bankcomm","交通银行");
        BANKS=Collections.unmodifiableMap(b);
    }
    static String source(String pkg){
        return Book.WECHAT.equals(pkg)?Book.WX:Book.ALIPAY.equals(pkg)?Book.ALI:BANKS.get(pkg);
    }
    static final Set<String> DEFAULTS;
    static final Set<String> SUPPLEMENT=new HashSet<>(Arrays.asList("链接","http","红包","申请退款","已收款","即将"));
    static {
        Set<String> words=new LinkedHashSet<>(Arrays.asList(Book.NO.pattern().split("\\|")));
        words.remove("验证码");DEFAULTS=Collections.unmodifiableSet(words);
    }
    static final class Config {
        boolean loose=true,useWords=true;
        final Set<String> words=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        final Set<String> disabled=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        final Set<String> banks=new HashSet<>();
        Config(){words.addAll(DEFAULTS);}
        boolean accepts(String pkg){return Book.supported(pkg)||BANKS.containsKey(pkg)&&banks.contains(pkg);}
        void add(String word){
            String w=word.trim();
            if(w.isEmpty()||w.length()>40||!w.equals(Book.clean(w,40)))throw new IllegalArgumentException("请输入 1 至 40 个字符的单行关键词");
            if(sensitive(w))throw new IllegalArgumentException("敏感信息保护始终开启，无需添加");
            if(words.size()>=150)throw new IllegalArgumentException("最多 150 个过滤词");
            if(!words.add(w))throw new IllegalArgumentException("已有这个过滤词");
            disabled.remove(w);
        }
        void remove(String w){words.remove(w);disabled.remove(w);}
        String hit(String all){
            if(!useWords)return "";
            String text=all.toLowerCase(Locale.ROOT),found="";
            for(String w:words)if(!disabled.contains(w)&&text.contains(w.toLowerCase(Locale.ROOT))){
                if(!DEFAULTS.contains(w))return w;
                if(found.isEmpty()||SUPPLEMENT.contains(found)&&!SUPPLEMENT.contains(w))found=w;
            }
            return found;
        }
    }
    // Capture retains fields separately. The full selected content is checked for secrets
    // before either the parser or the diagnostic preview is allowed to consume it.
    static final class Input {
        final String pkg,key,title,text,big,extra;
        final long posted,received;
        final boolean group,privateText;
        Input(String pkg,String key,long posted,long now,String title,String text,String big,String extra,boolean group){
            this.pkg=pkg;this.key=key;this.posted=posted;this.received=now;this.group=group;
            privateText=sensitive(title)||sensitive(text)||sensitive(big)||sensitive(extra)||sensitive(title+text+big+extra);
            this.title=privateText?"":Book.clean(title,1600);
            this.text=privateText?"":Book.clean(text,1600);
            this.big=privateText?"":Book.clean(big,1600);
            this.extra=privateText?"":Book.clean(extra,1600);
        }
        String body(){
            String main=big.isEmpty()?text:big;
            if(!text.isEmpty()&&!main.contains(text))main+=" "+text;
            if(!extra.isEmpty()&&!main.contains(extra))main+=" "+extra;
            return main.trim();
        }
    }
    static boolean sensitive(String s){
        return s!=null&&Book.SECRET.matcher(java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFKC)
            .replaceAll("[\\p{Cf}\\u200b-\\u200f]","")).find();
    }
    static final Pattern DEAL=Pattern.compile("支付成功|支付提醒|支付凭证|支付失败|支付通知|付款|成功支付|已支付|交易|扣款|扣费|代扣|支出|支取|取现|消费|转账|转出|转入|汇入|汇出|到账|入账|存入|收入|收款|退款|退回|还款|充值|提现|汇款|支付金额|实付|动账|资金变动|账户变动|余额变动|借记(?!卡)|贷记(?!卡)|红包|刷卡|快捷支付|网上支付|代发|代收|取款|转存|转支|收支变动|资金变更");
    static final Pattern MIXED=Pattern.compile("转账|转入|转出|存入|汇入|汇出|提现|还款|充值|取现|汇款|收钱到账|向[你您]付款|收款成功|收款到账|收到.*红包|收到.*款|发出红包");
    static final Pattern IN=Pattern.compile("收入|转入|存入|入账|到账|汇入|贷记(?!卡)|收款成功|向[您你]付款|已收款|收到.{0,12}(?:转账|红包|款项)|代发工资|工资代发|转存");
    static final Pattern OUT=Pattern.compile("支出|支取|取现|扣款|扣费|代扣|消费|转出|汇出|提现|还款|已付款|支付成功|付款成功|已支付|成功支付|实付|借记(?!卡)|付款给|快捷支付|网上支付|刷卡|取款|转支");
    static final Pattern UNSURE=Pattern.compile("未支付|未付款|未扣款|待支付|待付款|待确认|失败|已撤销|已取消|已关闭|未成功|不成功|即将扣|将于|预计扣|预约扣|付款请求|处理中|退款中|申请退款中|等待付款|待收款|拒绝交易|未完成|支付提醒.{0,10}请|请.{0,6}(?:支付|付款)|待扣款");
    static final Pattern STRONG=Pattern.compile("支付成功|付款成功|成功支付|成功付款|已支付|已付款|已扣款|扣款成功|消费成功|实付|实际支付|实扣|已支出");
    static final Pattern NEGATIVE=Pattern.compile("(?i)(?:余额|可用额度|剩余额度|剩余|可用资金|可用余额|账户余款|积分|优惠|红包抵扣|抵扣|立减|减免|节省|返现|折扣|减免金额|本月累计|减免优惠|优惠券|满减|手续费|交易后余额|可用|额度|原价|红包)[^，。；;、\\d]{0,12}$");
    static final Pattern PRIORITY=Pattern.compile("(?:实付|实际支付|实扣|实际扣款|实收|实际到账)[^，。；;、\\d]{0,9}$");
    static final Pattern AMT=Pattern.compile("(?i)(?<![\\d.])(?:[¥￥]|人民币|CNY|RMB)\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)(?![\\d.])|(?<![\\d.])([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*(?:元|圆|CNY|RMB)");
    static final Pattern FX=Pattern.compile("(?i)美元|美金|欧元|港币|港元|日元|英镑|USD|EUR|HKD|JPY|GBP|\\$");
    static final Pattern MERCHANT=Pattern.compile("(?:商户名称|商家名称|商户|商家|收款方|收款商户|交易对方|对方户名|交易商户|交易地点|付款给)[：: ]+([^，,。；;|【】￥¥]{1,36})");
    static String amount(String s,Book.Probe p){
        p.fen=0;
        if(FX.matcher(s).find())return "含外币，请核对实际人民币金额";
        Set<Long> regular=new LinkedHashSet<>(),actual=new LinkedHashSet<>();
        boolean ancillary=false;
        Matcher m=AMT.matcher(s);
        while(m.find()){
            String prefix=s.substring(Math.max(0,m.start()-24),m.start());
            if(NEGATIVE.matcher(prefix).find()){ancillary=true;continue;}
            String value=m.group(1)==null?m.group(2):m.group(1);
            if(!value.matches("(?:\\d+|\\d{1,3}(?:,\\d{3})+)(?:\\.\\d{1,2})?"))return "金额格式无效";
            long n;
            try{n=new BigDecimal(value.replace(",","")).movePointRight(2).longValueExact();}
            catch(Exception ex){return "金额格式无效";}
            if(n<=0||n>100000000000L)return "金额为零或超出范围";
            if(PRIORITY.matcher(prefix).find())actual.add(n);
            regular.add(n);
        }
        Set<Long> selected=actual.isEmpty()?regular:actual;
        if(selected.isEmpty())return ancillary?"仅有余额、优惠或其他辅助金额":"未找到明确的人民币金额";
        if(selected.size()!=1)return "出现多个不同金额，无法确定实付金额";
        p.fen=selected.iterator().next();return "";
    }
    static boolean paymentHint(String s){return DEAL.matcher(s).find()||Book.PAY.matcher(s).find()||Book.RETURNED.matcher(s).find();}
    static Book.Probe analyze(Input in,Config config){
        Book.Probe p=new Book.Probe();
        if(!config.accepts(in.pkg))return p.reject("未启用该通知来源");
        p.source=source(in.pkg);
        if(in.privateText){p.protectedText=true;return p.reject("含验证码或敏感口令，已隐藏内容");}
        boolean bank=BANKS.containsKey(in.pkg);
        String body=in.body(),s=in.title+" "+body;
        if(s.trim().isEmpty())return p.reject("标题和正文均为空，可能只有自定义通知视图");
        boolean wx=Book.WECHAT.equals(in.pkg),wxTitle=Book.WX_PAY.matcher(in.title).matches();
        boolean walletTitle=wxTitle||"微信支付服务通知".equals(in.title)||"微信支付交易通知".equals(in.title);
        boolean trusted=!wx||walletTitle;
        boolean valid=in.posted>0&&in.posted<=4102444800000L;
        boolean strong=STRONG.matcher(s).find();
        boolean refunded=Book.RETURNED.matcher(s).find();
        boolean incoming=IN.matcher(s).find();
        boolean outgoing=OUT.matcher(s).find()||Book.PAY.matcher(s).find();
        boolean moving=MIXED.matcher(s).find();
        boolean uncertain=UNSURE.matcher(s).find();
        String hit=config.hit(s);
        p.amountIssue=amount(s,p);
        boolean hint=walletTitle||paymentHint(s)||((bank||Book.ALIPAY.equals(in.pkg))&&p.fen>0);
        if(!hint)return p.reject(wx&&!wxTitle?"微信标题未匹配支付服务，跳过聊天或其他通知":"未发现支付或动账线索");
        if(wx&&!trusted&&!Trace.WX_SERVICE.matcher(in.title).matches()){
            if(!strong&&!refunded&&!moving&&p.fen==0)return p.reject("普通微信消息，未发现支付凭证");
        }
        Matcher merchant=MERCHANT.matcher(s);
        if(merchant.find())p.party=merchant.group(1).trim();
        else{
            Matcher shop=Book.SHOP.matcher(s);
            if(shop.find())p.party=(shop.group(1)!=null?shop.group(1):shop.group(2)).trim();
        }
        p.party=Book.clean(p.party.replaceFirst("\\s*(?:人民币|[¥￥]|\\d+[.]?\\d*\\s*元).*",""),48);
        if(p.party.matches(".*\\d{5,}.*")||p.party.contains("http"))p.party="";
        p.refund=refunded;
        if(strong&&s.contains("商家已收款"))incoming=IN.matcher(s.replace("商家已收款","")).find();
        p.direction=refunded?"退款":incoming==outgoing?"待确认":incoming?"收入":"支出";
        if(uncertain||in.group||!trusted)p.direction="待确认";
        String mismatch="";
        if(in.group)mismatch="系统分组摘要，请核对单笔通知";
        else if(!valid)mismatch="通知发布时间缺失或异常";
        else if(!trusted)mismatch="微信标题未匹配支付服务";
        else if(uncertain)mismatch="付款状态待确认";
        else if(!p.amountIssue.isEmpty())mismatch=p.amountIssue;
        else if(refunded&&outgoing)mismatch="同时包含付款和退款线索，请核对收支方向";
        else if(!refunded&&moving)mismatch="转账、收款或资金划转，请核对方向";
        else if(!refunded&&incoming)mismatch="可能是收入或有多个收支方向";
        else if(!refunded&&!outgoing)mismatch="没有识别到付款成功或退款到账信息";
        else if(!refunded&&s.contains("退款")&&!strong)mismatch="未确认退款已成功";
        else if(!bank&&!refunded&&!strong&&!Book.PAY.matcher(s).find())mismatch="尚无明确扣款结果";
        boolean optionalHit=!hit.isEmpty()&&DEFAULTS.contains(hit)&&strong&&SUPPLEMENT.contains(hit);
        if(!hit.isEmpty()&&(!config.loose||!optionalHit))
            mismatch="命中过滤词「"+hit+"」"+(mismatch.isEmpty()?"":"，"+mismatch);
        if(!config.loose){
            if(in.group||!hit.isEmpty()||!valid||!trusted||!p.amountIssue.isEmpty()||uncertain)return p.reject(mismatch);
            if(!bank){
                Book.Probe strict=Book.inspect(in.pkg,in.title,in.big.isEmpty()?in.text:in.big,in.key,in.posted,false);
                strict.source=p.source;
                if(!mismatch.isEmpty()||strict.row!=null&&strict.fen!=p.fen)return p.reject(mismatch.isEmpty()?"金额需核对":mismatch);
                return strict;
            }
            if(p.direction.equals("待确认"))return p.reject("银行动账方向待确认");
        }
        if(bank||!mismatch.isEmpty()){
            if(refunded&&outgoing)p.direction="待确认";
            p.pending=true;
            return p.reject((bank?"银行动账，需核对重复和收支方向":"")+(bank&&!mismatch.isEmpty()?"。":"")+mismatch);
        }
        String id=Book.hash("N|"+p.source+"|"+in.key+"|"+in.posted+"|"+p.fen+"|"+refunded);
        p.row=new Book.Row(id,p.source,in.posted/1000,p.fen,refunded,true,p.party,"","通知识别","待核对","",in.posted);
        p.reason=(refunded?"识别为退款":"识别为支出")+(p.party.isEmpty()?"，未提取到商户":"")+(optionalHit?"。已识别成功状态，保留附加提示":"");
        return p;
    }
}
