package io.leaf.bills;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.*;
import android.widget.*;
import java.util.*;

final class RuleSettings {
    final Main a;
    RuleSettings(Main owner){a=owner;}
    static Rules.Config get(SharedPreferences p){
        Rules.Config r=new Rules.Config();
        r.loose=p.getBoolean("loose",true);r.useWords=p.getBoolean("wordSwitch",true);
        r.words.clear();r.words.addAll(p.getStringSet("filterWords",Rules.DEFAULTS));
        r.disabled.addAll(p.getStringSet("inactiveWords",Collections.emptySet()));
        r.banks.addAll(p.getStringSet("enabledBanks",Collections.emptySet()));
        return r;
    }
    void save(Rules.Config r){
        a.prefs.edit().putBoolean("loose",r.loose).putBoolean("wordSwitch",r.useWords)
            .putStringSet("filterWords",new HashSet<>(r.words)).putStringSet("inactiveWords",new HashSet<>(r.disabled))
            .putStringSet("enabledBanks",new HashSet<>(r.banks)).apply();
        a.render(true);
    }
    interface Change {void set(boolean on);}
    void toggle(LinearLayout p,String title,boolean on,Change action){
        LinearLayout row=a.box(true);a.fill(p,row);a.weight(row,a.label(title,16,a.ink,true));
        Switch sw=new Switch(a);sw.setChecked(on);sw.setContentDescription(title);
        sw.setOnCheckedChangeListener((v,x)->action.set(x));row.addView(sw);
    }
    void settings(){
        Rules.Config r=get(a.prefs);
        LinearLayout p=a.panel(a.white);
        toggle(p,"宽松识别",r.loose,on->{r.loose=on;save(r);});
        a.hint(p,r.loose?"不确定的付款、转账和命中过滤词的支付候选会留在本机待核对，确认前不计入收支。":"严格模式会跳过不确定的付款及命中过滤词的消息。银行动账仍需手动确认。");
        a.action(p,"管理过滤词   ·   "+(r.useWords?(r.words.size()-r.disabled.size())+" 个已启用":"已暂停"),()->a.go(5));
        a.gap(p,8);a.fill(p,a.button("银行通知   ·   已启用 "+r.banks.size()+" 家",a.mint,a.green,()->a.go(6)));
        a.hint(p,"验证码、密码等敏感内容始终隐藏。修改设置仅影响后续通知。");
    }
    void heading(String title){
        LinearLayout row=a.box(true);a.fill(a.content,row);
        a.weight(row,a.label(title,24,a.ink,true));row.addView(a.button("返回设置",a.mint,a.green,()->a.go(3)));a.gap(a.content,14);
    }
    void banks(){
        heading("银行通知");Rules.Config r=get(a.prefs);
        LinearLayout p=a.panel(a.white);
        a.txt(p,"选择手机银行 App",18,a.ink,true);
        a.hint(p,"默认关闭。仅处理下方已开启的银行 App 通知，无需读取短信。请在银行 App 中开启动账提醒，并允许系统通知。");
        a.hint(p,"银行与微信、支付宝可能同时提醒。银行通知先进入「月度账本 → 待核对」。同额且时间相近的已有流水会在确认前提示。");
        if(!a.allowed())a.action(p,"打开通知使用权",a::permission);
        p=a.panel(a.white);
        for(Map.Entry<String,String> entry:Rules.BANKS.entrySet()){
            String pkg=entry.getKey();String name=entry.getValue();
            toggle(p,name,r.banks.contains(pkg),v->{if(v)r.banks.add(pkg);else r.banks.remove(pkg);save(r);});
            a.gap(p,13);
        }
        a.fill(p,a.button("全部开启",a.mint,a.green,()->{r.banks.addAll(Rules.BANKS.keySet());save(r);}));
        a.gap(p,7);a.fill(p,a.button("全部关闭",a.bg,a.sub,()->{r.banks.clear();save(r);}));
        a.hint(p,"仅按应用包名区分来源。请以银行官方账单核对交易。关闭不会删除已有待核对记录。");
    }
    void words(){
        heading("通知过滤词");Rules.Config r=get(a.prefs);
        LinearLayout p=a.panel(a.white);
        toggle(p,"启用过滤词",r.useWords,b->{r.useWords=b;save(r);});
        a.hint(p,"按通知标题和正文中的文字匹配，英文不区分大小写。关闭总开关保留各词状态。验证码和密码保护不能关闭。");
        a.hint(p,"宽松模式将命中词的支付消息送待核对。明确付款成功时，系统会区分红包抵扣、链接等附加提示。严格模式直接跳过命中的通知。");
        a.action(p,"添加过滤词",()->{
            LinearLayout form=a.box(false);a.pad(form,22,6,22,12);
            EditText word=a.input(form,"输入关键词，不要输入真实验证码或密码",false);
            AlertDialog d=new AlertDialog.Builder(a).setTitle("添加过滤词").setView(form).setNegativeButton("取消",null).setPositiveButton("添加",null).create();
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
            d.getButton(-1).setOnClickListener(v->{
                try{r.add(word.getText().toString());d.dismiss();save(r);}
                catch(IllegalArgumentException e){word.setError(e.getMessage());}
            });
        });
        a.gap(p,8);a.fill(p,a.button("恢复默认词表",a.bg,a.sub,()->new AlertDialog.Builder(a).setTitle("恢复默认过滤词？")
            .setMessage("移除自定义词，恢复所有默认词的启用状态。").setNegativeButton("取消",null)
            .setPositiveButton("恢复",(d,i)->{r.words.clear();r.words.addAll(Rules.DEFAULTS);r.disabled.clear();r.useWords=true;save(r);}).show()));
        p=a.panel(a.white);
        a.txt(p,"过滤词  ·  "+r.words.size(),17,a.ink,true);
        List<String> words=new ArrayList<>(r.words);
        words.sort(Comparator.comparingInt(w->Rules.DEFAULTS.contains(w)?1:0));
        if(words.isEmpty())a.hint(p,"尚未设置过滤词。");
        for(String word:words){
            LinearLayout line=a.box(true);a.gap(p,7);a.fill(p,line);
            a.weight(line,a.label(word,15,r.disabled.contains(word)||!r.useWords?a.sub:a.ink,true));
            Switch sw=new Switch(a);sw.setChecked(!r.disabled.contains(word));sw.setEnabled(r.useWords);
            sw.setContentDescription("启用 "+word);
            sw.setOnCheckedChangeListener((button,on)->{if(on)r.disabled.remove(word);else r.disabled.add(word);save(r);});
            line.addView(sw);a.gap(line,10);
            line.addView(a.button("删除",a.bg,a.amber,()->new AlertDialog.Builder(a).setTitle("删除「"+word+"」？")
                .setNegativeButton("取消",null).setPositiveButton("删除",(d,i)->{r.remove(word);save(r);}).show()));
        }
    }
}
