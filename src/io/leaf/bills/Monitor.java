package io.leaf.bills;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.*;

final class Monitor {
    final Main a;
    Trace.Journal journal=new Trace.Journal();
    long window;
    static long counter;
    boolean fetching,unreadable;
    int filter,limit=12;
    AlertDialog detail;
    final String[] tabs={"全部","微信","支付宝","银行","监听","模拟"};
    Monitor(Main activity){a=activity;}
    void resume(){
        Diagnostics.observer=new WeakReference<>(this);
        visit();
    }
    void pause(){
        if(Diagnostics.observer.get()==this)Diagnostics.observer.clear();
        forgetPreviews();
    }
    void forgetPreviews(){
        if(detail!=null){detail.dismiss();detail=null;}
        for(Trace.Entry e:journal.entries)e.foreground="";
        window=0;journal=new Trace.Journal();
    }
    void visit(){
        forgetPreviews();fetching=false;unreadable=false;
        if(a.page!=4||Diagnostics.observer.get()!=this||!Diagnostics.enabled(a.app))return;
        final long id=window=++counter;fetching=true;
        Vault.IO.execute(()->{
            Trace.Journal loaded=null;
            try{loaded=Diagnostics.read(a.app);}catch(Exception ignored){}
            Trace.Journal j=loaded;
            a.runOnUiThread(()->{
                if(id!=window||!a.alive())return;
                fetching=false;unreadable=j==null;
                if(j!=null)journal=j;
                a.render(true);
            });
        });
    }
    void arrived(Trace.Entry e){
        if(window==0||a.page!=4||!a.alive())return;
        if(e.window!=window)e.foreground="";
        journal.append(e);
        a.render(true);
    }
    void stateChanged(){
        if(a.alive()&&a.page!=0&&a.page!=2)a.render(true);
    }
    String listener(){
        return !a.allowed()?"未授权通知访问":Capture.connected?"监听已连接":"已授权，等待系统连接";
    }
    void settings(){
        a.title("设置","青叶账本 1.7   /   本机");
        a.rules.settings();
        boolean on=Diagnostics.enabled(a.app);
        LinearLayout p=a.panel(a.white),line=a.box(true);a.fill(p,line);
        a.weight(line,a.label("通知诊断",19,a.ink,true));
        Switch toggle=new Switch(a);toggle.setChecked(on);toggle.setContentDescription("通知诊断");
        line.addView(toggle);toggle.setOnClickListener(v->{toggle.setChecked(on);confirm(!on,false);});
        a.hint(p,on?"诊断已开启 · 仅此手机":"默认关闭。开启后可查看通知详情、过滤原因和监听记录，或在本机模拟测试。");
        a.hint(p,"最近 100 条诊断记录在本机加密保存，不加入账本导出、坚果云或其他 WebDAV 同步。关闭诊断会清除日志。");
        if(on){
            a.action(p,"打开通知诊断中心",()->{filter=0;limit=12;a.go(4);});
            a.gap(p,8);a.fill(p,a.button("清空诊断日志",a.bg,a.amber,()->confirm(true,true)));
        }
        p=a.panel(a.white);
        a.txt(p,"通知使用权",17,a.ink,true);
        a.hint(p,listener()+"  ·  "+(a.prefs.getBoolean("capture",true)?"自动记账开启":"自动记账暂停"));
        a.action(p,"管理系统通知权限",a::permission);
        a.hint(p,"模拟测试不要求通知使用权。关闭诊断不会改变正常记账或 WebDAV 设置。");
    }
    void confirm(boolean enable,boolean clear){
        String title=clear?"清空本机诊断日志？":enable?"开启通知诊断？":"关闭诊断并清空日志？";
        String note=clear?"清除所有诊断事件与时间记录，之后继续监控。不会删除任何流水。":enable?
            "只诊断微信、支付宝和已选银行。即使暂停自动记账，诊断仍会接收通知。支付相关标题和正文会脱敏后加密保存，可能含商户、人名、时间和金额。\n\n普通消息仅在诊断页打开时可临时查看，验证码等敏感消息隐藏。模拟测试不会入账。关闭时清除本机日志。":
            "本机诊断记录会被清除，正常记账、付款通知访问权限和同步设置保持不变。";
        new AlertDialog.Builder(a).setTitle(title).setMessage(note).setNegativeButton("取消",null)
            .setPositiveButton(clear?"清空":enable?"开启":"关闭并清空",(d,i)->{
                a.run(Vault.IO,"更新本机诊断设置",()->{
                    Diagnostics.configure(a.app,enable,clear);
                    a.runOnUiThread(()->{
                        if(a.alive()){
                            filter=0;limit=12;
                            if(!clear)a.go(enable?4:3);else a.go(a.page);
                        }
                    });
                    return clear?"诊断日志已清空":enable?"本机诊断已开启":"诊断已关闭，日志已清空";
                });
            }).show();
    }
    void center(){
        if(!Diagnostics.enabled(a.app)){
            a.title("通知诊断已关闭","开启后才能查看日志和模拟测试。");a.action(a.content,"返回设置",()->a.go(3));return;
        }
        LinearLayout head=a.box(true);a.fill(a.content,head);
        a.weight(head,a.label("通知诊断",25,a.ink,true));
        head.addView(a.button("诊断设置",a.mint,a.green,()->a.go(3)));a.gap(a.content,14);
        LinearLayout p=a.panel(a.green);
        a.txt(p,listener(),19,a.white,true);
        a.gap(p,8);
        a.txt(p,"最近连接   "+Trace.time(journal.connected)+"\n最近断开   "+Trace.time(journal.disconnected),13,0xffd0ebda,false);
        boolean active=a.prefs.getBoolean("capture",true);
        a.gap(p,7);a.txt(p,active?"自动记账已开启":"自动记账已暂停 · 仅诊断",13,0xffe0f5ae,true);
        if(!a.allowed()||!Capture.connected){
            a.gap(p,10);a.fill(p,a.button("检查系统通知权限",a.mint,a.green,a::permission));
        }
        a.gap(p,12);a.fill(p,a.button("模拟支付通知",a.white,a.green,this::simulate));
        if(unreadable||a.prefs.getBoolean(Diagnostics.ERROR,false)){
            p=a.panel(a.white);
            a.txt(p,"本机诊断日志读写失败",16,a.amber,true);
            a.hint(p,"请检查存储空间。近期事件可能只在当前页面可见。可尝试清空日志重新开始。");
        }
        int received=0,parsed=0,partial=0,repeated=0;
        List<Trace.Entry> rows=new ArrayList<>();
        for(Trace.Entry e:journal.entries){
            if(e.kind==Trace.LIVE){
                received++;if(e.recognized)parsed++;if(!e.complete)partial++;if(e.duplicate)repeated++;
            }
            if(filter==0||filter==1&&e.kind==Trace.LIVE&&Book.WX.equals(e.platform)||
                filter==2&&e.kind==Trace.LIVE&&Book.ALI.equals(e.platform)||
                filter==3&&e.kind==Trace.LIVE&&Rules.BANKS.containsValue(e.platform)||
                filter==4&&e.kind==Trace.LINK||filter==5&&e.kind==Trace.SAMPLE)rows.add(e);
        }
        p=a.panel(a.white);
        a.txt(p,"实收 "+received+" 条    识别 "+parsed+" 条    重复 "+repeated+" 条",16,a.ink,true);
        a.hint(p,"未识别或跳过 "+(received-parsed)+" 条，字段不全或隐藏 "+partial+" 条。统计最近 100 条事件中的实际通知，含普通消息，不含模拟。");
        a.hint(p,"仅显示系统交给本应用的通知。点开记录核对标题、正文、金额、商户和时间。");
        LinearLayout tabsRow=a.box(true);a.fill(a.content,tabsRow);
        for(int i=0;i<tabs.length;i++){
            final int index=i;
            if(i>0)a.gap(tabsRow,2);
            TextView tab=a.button(tabs[i],filter==i?a.white:a.bg,filter==i?a.green:a.sub,()->{filter=index;limit=12;a.render(true);});
            tab.setTextSize(12);a.pad(tab,0,0,0,0);a.weight(tabsRow,tab);
        }
        a.gap(a.content,10);
        if(fetching)a.txt(a.content,"正在读取本机记录…",14,a.sub,false);
        else if(rows.isEmpty()){
            p=a.panel(a.white);a.txt(p,"暂无匹配记录",17,a.ink,true);
            a.hint(p,"可先模拟一条通知。实测时请在收到微信、支付宝或已选银行通知后打开此页。");
        }else{
            p=a.panel(a.white);a.pad(p,14,5,14,5);
            for(int i=0;i<Math.min(limit,rows.size());i++){
                Trace.Entry e=rows.get(i);LinearLayout row=a.box(false);
                a.pad(row,0,12,0,12);a.fill(p,row);
                a.txt(row,e.summary()+"   ›",16,e.kind==Trace.SAMPLE?a.blue:e.problem()?a.amber:a.green,true);
                a.gap(row,3);
                String meta=(Trace.validTime(e.at)?Trace.time(e.at).substring(5):"时间异常")+(e.amount.startsWith("¥")?"    "+e.amount:"");
                a.txt(row,meta,13,a.sub,false);a.gap(row,4);
                a.txt(row,e.reason,14,a.ink,false);
                row.setOnClickListener(v->show(e));row.setFocusable(true);
                if(i+1<Math.min(limit,rows.size())){View rule=new View(a);rule.setBackgroundColor(a.muted);p.addView(rule,new LinearLayout.LayoutParams(-1,a.d(1)));}
            }
            if(rows.size()>limit)a.fill(a.content,a.button("更多记录 · 余 "+(rows.size()-limit)+" 条",a.white,a.green,()->{limit+=20;a.render(true);}));
        }
        a.gap(a.content,10);a.fill(a.content,a.button("清空本机诊断日志",a.white,a.amber,()->confirm(true,true)));
    }
    void show(Trace.Entry e){
        detail=new AlertDialog.Builder(a).setTitle(e.kind==Trace.SAMPLE?"模拟解析结果":e.kind==Trace.LINK?"监听记录":"通知详情")
            .setMessage(e.detail()).setPositiveButton("关闭",null).create();
        detail.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);detail.show();
    }
    void simulate(){
        if(!Diagnostics.enabled(a.app))return;
        LinearLayout p=a.box(false);a.pad(p,20,4,20,15);ScrollView wrap=new ScrollView(a);wrap.addView(p);
        a.hint(p,"仅在本机运行同一套识别规则，不发送通知、不记账。测试结果会标为模拟。请用虚构数据。");
        a.hint(p,"模拟银行消息无需开启银行监听，不会更改你的设置。");
        List<String> packages=new ArrayList<>(Arrays.asList(Book.WECHAT,Book.ALIPAY));
        packages.addAll(Rules.BANKS.keySet());
        List<String> labels=new ArrayList<>();
        for(String pkg:packages)labels.add(Rules.source(pkg));
        Spinner source=new Spinner(a);source.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,labels));a.fill(p,source);
        EditText title=a.input(p,"通知标题",false),body=a.input(p,"通知正文",false);
        body.setSingleLine(false);body.setMinLines(2);body.setMaxLines(5);body.setGravity(Gravity.TOP|Gravity.START);
        title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        body.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1200)});
        String[][] presets={{"微信付款","微信支付","支付成功 ￥12.50，商户：星河超市"},
            {"支付宝付款","支付宝","你已成功付款 28.60 元，商户：青叶书店"},
            {"退款到账","支付宝","退款到账 8.80 元，商户：花园餐厅"},
            {"金额缺失","微信支付","付款成功，商户：青叶书店"},
            {"多个金额","支付宝","支出 20.00 元，另有交易 3.00 元"},
            {"转账通知","微信支付","已向小林转账 25.00 元"},
            {"招商银行","招商银行","您尾号1234的账户消费人民币18.50元，余额210.80元"},
            {"农业银行","农业银行","借记卡转入 200.00 元，可用余额 420.00 元"},
            {"建设银行","建设银行","账户支出人民币 39.90 元，商户：星河超市"},
            {"工商银行","工商银行","工资收入人民币 3500.00 元，余额 4200.00 元"},
            {"中国银行","中国银行","账户转出 200.00 元，余额 350.00 元"},
            {"交通银行","交通银行","信用卡消费 80.00 元，可用额度 5200.00 元"}};
        title.setText(presets[0][1]);body.setText(presets[0][2]);
        a.hint(p,"选择示例后可修改标题与正文");
        for(int i=0;i<presets.length;i+=2){
            LinearLayout pair=a.box(true);a.gap(p,6);a.fill(p,pair);
            for(int k=i;k<i+2;k++){
                String[] sample=presets[k];if(k>i)a.gap(pair,6);
                a.weight(pair,a.button(sample[0],a.mint,a.green,()->{
                    source.setSelection(sample[1].equals("微信支付")?0:labels.indexOf(sample[1]));
                    title.setText(sample[1]);body.setText(sample[2]);
                }));
            }
        }
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("模拟支付通知").setView(wrap).setNegativeButton("取消",null)
            .setPositiveButton("测试解析",(d,i)->{
                String token=Diagnostics.session(a.app);if(token.isEmpty())return;
                String pkg=packages.get(source.getSelectedItemPosition());
                Rules.Config config=RuleSettings.get(a.prefs);
                if(Rules.BANKS.containsKey(pkg))config.banks.add(pkg);
                Trace.Entry e=Trace.simulate(pkg,title.getText().toString(),body.getText().toString(),System.currentTimeMillis(),config);
                filter=0;limit=12;
                Vault.IO.execute(()->Diagnostics.append(a.app,token,e));
                show(e);
            }).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
}
