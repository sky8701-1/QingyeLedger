package io.leaf.bills;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Local suggestions only. Resolving a row must not change its import or sync identity. */
final class Categories {
    private final Map<String,String> learned;
    private static final Set<String> GENERIC=new HashSet<>(Arrays.asList(
        "","/","-","--","—","其他","其它","未分类","未归类","未标注","未知","通知识别","商户消费",
        "消费","付款","收款","收入","支出","扫码支付","扫码付款","扫二维码付款","二维码收付款",
        "二维码收款","二维码付款","付款码支付","收款码付款","快捷支付","微信支付","微信","支付宝",
        "线上消费","线下消费","其他消费","其他支出","其他收入","商家收款","转账","转账收款"));
    private static final Pattern FORMAT=Pattern.compile("\\p{Cf}+");
    private static final Pattern SPACES=Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern PRIVATE=Pattern.compile(
        "\\d(?:[ -]?\\d){5}|\\*{2,}|尾号|尾数|末四位|卡号|账号|(?:账户|卡|余额)[: ]*\\d{3,}"+
        "|链接或邮箱|\\[号码\\]|已隐藏|https?://|www\\.|@");
    private static final Pattern LETTER=Pattern.compile("\\p{L}");

    // A specific service takes precedence over the storefront, e.g. 美团单车 vs 美团.
    private static final String[][] EXPENSE={
        {"医疗","医院","医疗","药房","药店","买药","医药","诊所","挂号费","体检","门诊","牙科","医保"},
        {"交通","滴滴","打车","出租车","网约车","公交","地铁","乘车码","高铁","铁路","火车票","12306","机票",
            "单车","停车费","停车场","加油站","加油费","充电费","中国石化","中国石油","过路费","高速费","通行费"},
        {"住房","房租","租房","房贷","物业费","水费","电费","自来水","燃气费","取暖费","国家电网","南方电网"},
        {"通讯","话费","宽带","流量包","中国移动","中国电信","中国联通","通信费"},
        {"旅行","酒店","宾馆","民宿","住宿","景区","旅行社","携程","飞猪"},
        {"教育","书店","图书","教材","学费","学杂费","培训费","文具","教育","课程费","幼儿园"},
        {"娱乐","电影","影院","演唱会","游乐园","游戏","健身","爱奇艺","腾讯视频","优酷","网易云音乐","ktv"},
        {"日用","超市","便利店","商超","日用","生鲜","买菜","菜市场","盒马","沃尔玛","美团优选","朴朴"},
        {"餐饮","外卖","饿了么","餐饮","餐厅","餐馆","饭店","面馆","食堂","早餐","早饭","午餐","午饭","晚餐","晚饭",
            "夜宵","奶茶","咖啡","火锅","烧烤","小吃","蛋糕","面包店","麦当劳","肯德基","星巴克","瑞幸","蜜雪冰城","海底捞"},
        {"购物","淘宝","天猫","京东","拼多多","唯品会","网购","商场","购物","服装","服饰","优衣库"},
        {"餐饮","美团"}
    };
    private static final String[][] INCOME={
        {"奖金","年终奖","奖金"},{"工资","工资","薪资","薪酬","薪水","发薪"},
        {"兼职","兼职","稿费","劳务费"},{"报销","报销"},{"理财","利息","分红","理财收益","基金收益"},
        {"红包","红包","压岁钱"},{"租金","房租","租金"}
    };

    Categories(Map<String,String> learned){
        this.learned=new HashMap<>(learned);
    }

    static boolean generic(String category){
        return category==null||GENERIC.contains(category.trim());
    }

    private static String normalize(String value){
        if(value==null||value.isEmpty())return "";
        String text=Normalizer.normalize(value,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        text=FORMAT.matcher(text).replaceAll("");
        return SPACES.matcher(text).replaceAll(" ").trim();
    }

    // Inbox.Item.memo and Direct.project encode the platform and merchant into a single note.
    private static String identity(String party,String note,boolean income){
        String name=generic(party)?note:party;
        if(name.startsWith("[")){
            int end=name.indexOf(']');
            if(end>1){
                String source=name.substring(1,end);
                if(source.equals(Book.WX)||source.equals("微信支付")||source.equals(Book.ALI)||
                    source.equals(Book.OTHER)||Rules.BANKS.containsValue(source)){
                    name=name.substring(end+1).trim();
                    int split=name.indexOf(" · ");
                    if(split>0)name=name.substring(0,split);
                }
            }
        }
        if(generic(name)||name.length()>128||!LETTER.matcher(name).find()||PRIVATE.matcher(name).find())return "";
        return (income?"收入|":"支出|")+name;
    }

    static String key(String party,String note,boolean income){
        String who=normalize(party),what=normalize(note);
        if(Book.SECRET.matcher(who).find()||Book.SECRET.matcher(what).find())return "";
        return identity(who,what,income);
    }

    String suggest(String party,String note,boolean income){
        String who=normalize(party),what=normalize(note);
        if(Book.SECRET.matcher(who).find()||Book.SECRET.matcher(what).find())return "";
        if(!learned.isEmpty()){
            String key=identity(who,what,income);
            String match=key.isEmpty()?null:learned.get(key);
            if(match!=null&&!match.isEmpty()&&!match.equals("退款")&&!match.equals("退费"))return match;
        }
        for(String[] rule:income?INCOME:EXPENSE){
            for(int i=1;i<rule.length;i++)
                if(who.contains(rule[i])||what.contains(rule[i]))return rule[0];
        }
        return "";
    }

    // Explicit categories and learned preferences always win, even in second-opinion mode.
    boolean allowAi(String original,String party,String note,boolean income,boolean onlyUnknown){
        if(!generic(original)||Rules.sensitive(party)||Rules.sensitive(note))return false;
        if(normalize(party).isEmpty()&&normalize(note).isEmpty())return false;
        if(learned.containsKey(key(party,note,income)))return false;
        return !onlyUnknown||suggest(party,note,income).isEmpty();
    }

    boolean allowAi(Book.Row row,boolean onlyUnknown){
        return !row.refund&&!row.hidden&&!row.notice&&
            allowAi(row.category,row.party,row.detail,row.income,onlyUnknown);
    }

    String resolve(Book.Row row){
        if(row.refund)return "退款";
        if(!generic(row.category))return row.category;
        String result=suggest(row.party,row.detail,row.income);
        return result.isEmpty()?"其他":result;
    }
}
