package io.leaf.bills;

import java.util.*;
import static io.leaf.bills.Check.ok;

final class CategoryCheck {
    static void run()throws Exception{
        Categories defaults=new Categories(Collections.emptyMap());
        String[][] examples={
            {"美团外卖","","餐饮"},{"美团","午餐","餐饮"},{"美团","","餐饮"},
            {"美团","共享单车","交通"},{"美团","酒店预订","旅行"},{"美团买药","","医疗"},
            {"滴滴出行","","交通"},{"","地铁乘车码","交通"},{"","青叶咖啡","餐饮"},
            {"京东商城","","购物"},{"星河超市","饮料","日用"},{"","房租","住房"},
            {"","电费","住房"},{"","话费充值","通讯"},{"","电影票","娱乐"},
            {"","青叶书店","教育"},{"","上海",""},{"","已付款",""}
        };
        for(String[] e:examples)ok(defaults.suggest(e[0],e[1],false).equals(e[2]),"expense suggestion "+e[0]+"/"+e[1]);
        ok(defaults.suggest("","工资代发",true).equals("工资")&&defaults.suggest("","工资代发",false).isEmpty()
            &&defaults.suggest("滴滴","",true).isEmpty(),"income and expense use different rules");

        String key=Categories.key("青叶咖啡","冰拿铁",false);
        ok(!key.isEmpty()&&key.equals(Categories.key("","[微信支付] 青叶咖啡",false))
            &&key.equals(Categories.key("/","[支付宝] 青叶咖啡 · 冰拿铁",false))
            &&key.equals(Categories.key("","[未标注] 青叶咖啡 · 冰拿铁",false))
            &&key.equals(Categories.key("","[招商银行] 青叶咖啡",false)),"notification, bank review and projected order share the merchant key");
        ok(Categories.key("","[微信] Ｃａｆｅ　Ａ",false).equals(Categories.key("Cafe A","",false)),
            "normalize full-width text, case and spacing");
        ok(Categories.key("","[微信] ",false).isEmpty()&&Categories.key(null,"/",false).isEmpty()
            &&Categories.key("","123456789",false).isEmpty()&&Categories.key("","[号码]",false).isEmpty(),
            "no common key for empty, numeric or masked identities");
        ok(Categories.key("青叶咖啡","验\u200b证码123456",false).isEmpty()
            &&Categories.key("青叶咖啡 1234-5678","",false).isEmpty()
            &&Categories.key("","[招商银行] 银行卡尾数 1234",false).isEmpty()
            &&defaults.suggest("青叶咖啡","密码提示",false).isEmpty(),"sensitive text and account numbers cannot be learned");

        Map<String,String> learned=new HashMap<>();
        learned.put(key,"会客");
        learned.put(Categories.key("","青叶咖啡",true),"兼职");
        Categories personal=new Categories(learned);
        learned.clear();
        ok(personal.suggest("青叶咖啡","下午茶",false).equals("会客")&&personal.suggest("","[微信] 青叶咖啡",true).equals("兼职"),
            "defensive memory snapshot, exact match before keywords, split by direction");
        ok(personal.suggest("青叶咖啡二店","",false).equals("餐饮"),"merchant memory never matches a substring");

        Bills input=new Bills();
        input.local("a","2026-12-29","expense","其他","[微信] 青叶咖啡","12.50","1798100000123");
        input.local("b","2026-12-29","expense","差旅","青叶咖啡","12.50","1798100000123");
        input.local("c","2026-12-29","income","退费","青叶咖啡","12.50","1798100000123");
        input.local("d","2026-12-29","income","未分类","代发工资","5000","1798100000123");
        input.local("e","2026-12-29","expense","","无明确备注","1","1798100000123");
        Book ledger=new Book();ledger.add(input.lines);
        byte[] before=ledger.encode();
        String[] expected={"会客","差旅","退款","工资","其他"};
        for(int i=0;i<expected.length;i++)ok(personal.resolve(input.lines.get(i)).equals(expected[i]),"display category "+expected[i]);
        ok(Arrays.equals(before,ledger.encode()),"resolution never rewrites the ledger or its IDs");
        Book.Row pending=Book.notification(Book.WECHAT,"微信支付","付款成功 5元，商户：青叶咖啡","sample",1798100000123L);
        ok(pending!=null&&personal.resolve(pending).equals("会客")&&pending.notice&&pending.category.equals("通知识别"),
            "classified notice stays provisional");
        ok(Categories.generic("商户消费")&&Categories.generic("扫二维码付款")&&!Categories.generic("餐饮美食"),
            "generic transaction types can be refined, explicit labels remain");
        ok(personal.allowAi(input.lines.get(4),true)&&!personal.allowAi(input.lines.get(3),true)
            &&personal.allowAi(input.lines.get(3),false),"AI fallback consults keywords unless second opinions enabled");
        ok(!personal.allowAi(input.lines.get(0),false)&&!personal.allowAi(input.lines.get(1),false)
            &&!personal.allowAi(input.lines.get(2),false)&&!defaults.allowAi(pending,false),
            "AI never supersedes memory, explicit classifications, refunds or pending notices");
        input.lines.get(4).hidden=true;
        ok(!personal.allowAi(input.lines.get(4),false)&&!personal.allowAi("","","验证码123456",false,false)
            &&!personal.allowAi("","","  ",false,false),"exclude hidden, sensitive and blank descriptions from AI");
    }
}
