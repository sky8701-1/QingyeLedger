package io.leaf.bills;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ExecutorService;

public final class Main extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    final int bg=0xfff4f6f1,ink=0xff17392f,sub=0xff526961,green=0xff125748,mint=0xffdceee4,
      white=0xffffffff,muted=0xffe6ebe6,amber=0xff975011,blue=0xff246394;
    LinearLayout content,nav;
    ScrollView scroll;
    Context app;
    SharedPreferences prefs;
    Book book=new Book();
    List<Book.Row> visible=new ArrayList<>();
    YearMonth month=YearMonth.now(Book.ZONE);
    Page page=Page.HOME;
    int filter=0,limit=35,request=0;
    boolean loading=true,busy=false;
    String error="";
    Dav.Settings cfg;
    final SettingsPage settings=new SettingsPage(this);
    final ReviewPanel reviewPanel=new ReviewPanel(this);
    String[] filters={"全部","支出","收入","退款","待核对"};
    public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        app=getApplicationContext();prefs=Vault.info(app);
        LinearLayout root=box(false);
        root.setBackgroundColor(bg);
        if(Build.VERSION.SDK_INT>=35){
            root.setOnApplyWindowInsetsListener((v,in)->{
                v.setPadding(in.getSystemWindowInsetLeft(),in.getSystemWindowInsetTop(),in.getSystemWindowInsetRight(),in.getSystemWindowInsetBottom());return in;
            });
        }
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
        content=box(false);pad(content,19,22,19,24);
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        nav=box(true);nav.setBackgroundColor(white);pad(nav,10,8,10,8);root.addView(nav,new LinearLayout.LayoutParams(-1,-2));
        setContentView(root);render(false);
    }
    public void onResume(){super.onResume();prefs.registerOnSharedPreferenceChangeListener(this);settings.monitor.resume();refresh(true);}
    public void onPause(){settings.monitor.pause();prefs.unregisterOnSharedPreferenceChangeListener(this);super.onPause();}
    public void onBackPressed(){if(page.parent!=null)go(page.parent);else super.onBackPressed();}
    public void onSharedPreferenceChanged(SharedPreferences p,String k){
        if("updated".equals(k)||"reviews".equals(k)||"last".equals(k)||"sync".equals(k)||"error".equals(k))refresh(true);
    }
    boolean alive(){return !isFinishing()&&!isDestroyed();}
    void refresh(boolean keep){
        int n=++request;
        Vault.IO.execute(()->{
            try{
                Book b=Vault.load(app);List<Book.Row> rows=b.visible();Dav.Settings c=Vault.settings(app);
                Inbox inbox;
                try{inbox=Vault.inbox(app);}catch(Exception problem){inbox=null;}
                final Inbox q=inbox;
                runOnUiThread(()->{if(alive()&&n==request){
                    reviewPanel.box=q==null?new Inbox():q;reviewPanel.error=q==null;
                    book=b;visible=rows;cfg=c;loading=false;error="";render(keep);
                }});
            }catch(Exception ex){runOnUiThread(()->{if(alive()&&n==request){loading=false;error=Vault.message(ex);render(keep);}});}
        });
    }
    int d(int px){return Math.round(getResources().getDisplayMetrics().density*px);}
    void pad(View v,int l,int t,int r,int b){v.setPadding(d(l),d(t),d(r),d(b));}
    LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(this);l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(row)l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    void fill(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    void weight(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    void gap(LinearLayout l,int n){l.addView(new Space(this),new LinearLayout.LayoutParams(d(n),d(n)));}
    GradientDrawable shape(int col,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(col);g.setCornerRadius(d(radius));return g;
    }
    TextView label(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        t.setIncludeFontPadding(false);t.setLineSpacing(d(3),1f);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    void txt(LinearLayout l,String s,int size,int color,boolean bold){fill(l,label(s,size,color,bold));}
    void hint(LinearLayout l,String s){gap(l,7);txt(l,s,13,sub,false);}
    TextView button(String s,int bgc,int tc,Runnable click){
        TextView t=label(s,14,tc,true);t.setGravity(Gravity.CENTER);t.setMinHeight(d(46));
        t.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x19000000),shape(bgc,14),null));
        pad(t,6,8,6,8);t.setOnClickListener(v->click.run());t.setFocusable(true);return t;
    }
    void action(LinearLayout l,String s,Runnable r){gap(l,14);fill(l,button(s,green,white,r));}
    LinearLayout panel(int color){
        LinearLayout p=box(false);p.setBackground(shape(color,21));pad(p,17,17,17,17);fill(content,p);gap(content,14);return p;
    }
    void title(String title,String note){
        txt(content,title,27,ink,true);hint(content,note);gap(content,20);
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    void dialog(String h,String s){new AlertDialog.Builder(this).setTitle(h).setMessage(s).setPositiveButton("知道了",null).show();}
    void go(Page next){
        page=next;limit=35;reviewPanel.limit=10;
        settings.monitor.visit();
        render(false);
    }
    void showMonth(YearMonth dest){
        if(!alive())return;
        month=dest;filter=0;
        go(Page.HOME);
    }
    void render(boolean keep){
        int y=keep?scroll.getScrollY():0;
        content.removeAllViews();nav.removeAllViews();
        for(Page tab:Page.values()){
            if(tab.parent!=null)continue;
            if(nav.getChildCount()>0)gap(nav,4);
            boolean selected=page.tab()==tab;
            weight(nav,button(tab.title,selected?mint:white,selected?green:sub,()->go(tab)));
        }
        if(loading){title("青叶账本","正在打开本机加密账本…");return;}
        if(!error.isEmpty()&&page.needsLedger()){
            title("暂时无法读取",error);
            action(content,"重试",()->refresh(false));
            if(page.parent!=null)action(content,"返回设置",()->go(page.parent));
        }else switch(page.tab()){
            case HOME: home();break;
            case CAPTURE: capture();break;
            case CLOUD: cloud();break;
            case SETTINGS: settings.show();break;
        }
        scroll.post(()->scroll.scrollTo(0,y));
    }
    void step(int n){month=month.plusMonths(n);limit=35;render(false);}
    void selectMonth(){
        TreeSet<String> options=new TreeSet<>(Collections.reverseOrder());
        for(Book.Row r:visible)options.add(Book.stamp(r.time).substring(0,7));
        for(Inbox.Item item:reviewPanel.box.list(book,false))options.add(item.stamp().substring(0,7));
        options.add(YearMonth.now(Book.ZONE).toString());
        String[] list=options.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("选择有记录的月份").setItems(list,(a,i)->{
            month=YearMonth.parse(list[i]);limit=35;render(false);
        }).show();
    }
    void home(){
        LinearLayout head=box(true);fill(content,head);
        weight(head,label("青叶账本",25,ink,true));
        head.addView(button("记一笔",green,white,()->edit(null)));gap(head,6);
        head.addView(button("导入账单",mint,green,this::pick));gap(content,16);
        List<Book.Row> monthRows=new ArrayList<>();long spend=0,refund=0,pending=0,income=0;int wait=0,verified=0;
        long start=month.atDay(1).atStartOfDay(Book.ZONE).toEpochSecond();
        long end=month.plusMonths(1).atDay(1).atStartOfDay(Book.ZONE).toEpochSecond();
        List<Inbox.Item> reviews=reviewPanel.month(start,end);
        wait+=reviews.size();
        for(Book.Row r:visible){
            if(r.time<start||r.time>=end)continue;
            if(r.notice){wait++;if(!r.refund)pending+=r.fen;}
            else if(r.refund)refund+=r.fen;else if(r.income)income+=r.fen;else{spend+=r.fen;verified++;}
            if(filter==0||filter==1&&!r.notice&&!r.refund&&!r.income||filter==2&&r.income||filter==3&&r.refund&&!r.notice||filter==4&&r.notice)monthRows.add(r);
        }
        LinearLayout card=panel(green),date=box(true);fill(card,date);
        date.addView(button("  ‹  ",green,white,()->step(-1)));
        weight(date,button(month.getYear()+" 年 "+month.getMonthValue()+" 月  ▾",green,white,this::selectMonth));
        date.addView(button("  ›  ",green,white,()->step(1)));
        gap(card,9);txt(card,"账单支出原额  ·  "+verified+" 笔",13,0xffd0ebda,false);gap(card,5);
        txt(card,"¥ "+Book.money(spend),31,white,true);gap(card,18);
        LinearLayout pair=box(true),a=box(false),b=box(false);fill(card,pair);weight(pair,a);weight(pair,b);
        txt(a,"收入（不含退款）",12,0xffd0ebda,false);gap(a,4);txt(a,"¥ "+Book.money(income),17,white,true);
        txt(b,"退款",12,0xffd0ebda,false);gap(b,4);txt(b,"¥ "+Book.money(refund),17,0xffe0f5ae,true);
        gap(card,12);txt(card,"待核对 "+wait+" 笔  ·  暂记支出 ¥ "+Book.money(pending),12,0xffc1ddcf,false);
        if(!settings.allowed()||!settings.captureEnabled()){
            fill(content,button("支付通知记账未开启   ›   去设置",mint,green,()->go(Page.SETTINGS)));gap(content,13);
        }
        LinearLayout tabs=box(true);fill(content,tabs);
        for(int i=0;i<filters.length;i++){if(i>0)gap(tabs,2);int f=i;
            weight(tabs,button(filters[i],i==filter?white:bg,i==filter?green:sub,()->{filter=f;limit=35;render(true);}));}
        gap(content,10);
        reviewPanel.show(reviews);
        if(monthRows.isEmpty()&&(filter==0||filter==4)&&!reviews.isEmpty())return;
        if(monthRows.isEmpty()){
            LinearLayout p=panel(white);
            txt(p,visible.isEmpty()?"从第一笔消费开始":"本月没有符合条件的流水",18,ink,true);
            hint(p,visible.isEmpty()?"开启通知访问，记录新消费。已有历史账单可点上方「导入账单」。":"点击月份切换到其他月份，或选择「全部」查看。");
            if(visible.isEmpty())action(p,"设置自动记账",()->go(Page.SETTINGS));
        }else{
            String day="";LinearLayout list=null;
            int i=0;
            for(Book.Row r:monthRows){
                if(++i>limit)break;
                String stamp=Book.stamp(r.time);
                if(!day.equals(stamp.substring(0,10))){
                    day=stamp.substring(0,10);txt(content,day.substring(5).replace("-"," 月 ")+" 日",13,sub,true);
                    gap(content,7);list=panel(white);pad(list,13,4,13,4);
                }
                LinearLayout row=box(true);pad(row,0,12,0,12);fill(list,row);
                boolean wx=r.platform.equals(Book.WX);
                TextView logo=label(wx?"微":r.platform.equals(Book.ALI)?"支":"账",14,wx?green:blue,true);logo.setGravity(Gravity.CENTER);
                logo.setBackground(shape(wx?mint:0xffe3efff,11));row.addView(logo,new LinearLayout.LayoutParams(d(35),d(35)));gap(row,10);
                LinearLayout desc=box(false);weight(row,desc);
                TextView main=label(r.title(),15,ink,true);main.setMaxLines(1);main.setEllipsize(android.text.TextUtils.TruncateAt.END);fill(desc,main);
                gap(desc,4);txt(desc,r.local()?"本地 · "+r.category+" · "+r.direction():stamp.substring(11,16)+"  "+(r.notice?"待核对":r.refund?"正式退款":"正式账单"),12,r.notice?amber:sub,false);
                gap(row,6);row.addView(label((r.refund||r.income?"+":"−")+Book.money(r.fen),16,r.refund||r.income?green:ink,true));
                row.setOnClickListener(v->detail(r));
            }
            if(monthRows.size()>limit)fill(content,button("继续查看  ·  还有 "+(monthRows.size()-limit)+" 笔",mint,green,()->{limit+=35;render(true);}));
        }
        fill(content,button("导出全部月份 CSV",white,green,this::exportPrompt));
    }
    void detail(Book.Row r){
        String s=r.platform+"  ·  "+r.source()+"\n"+r.displayTime()+
            "\n"+r.direction()+"  ¥ "+Book.money(r.fen)+"\n"+r.state+
            (r.local()?"\n原始 ID  "+r.localId+(r.createdMs>0?"\n创建于  "+r.creationTime():""):"")+
            (r.category.isEmpty()?"":"\n"+r.category)+(r.detail.isEmpty()?"":"\n"+r.detail)+(r.order.isEmpty()?"":"\n交易单号  "+r.order);
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(r.local()?"本地流水详情":r.title()).setMessage(s).setPositiveButton("关闭",null);
        if(r.notice)b.setNegativeButton("忽略这条通知",(a,i)->hide(r,false));
        else if(r.local())b.setNegativeButton("编辑",(a,i)->edit(r));
        b.show();
    }
    void edit(Book.Row prev){edit(prev,null);}
    void edit(Book.Row prev,Inbox.Item candidate){
        LinearLayout p=box(false);pad(p,20,6,20,14);
        ScrollView wrap=new ScrollView(this);wrap.addView(p);
        Spinner kind=new Spinner(this);
        ArrayAdapter<String> options=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
            candidate==null?new String[]{"支出","收入","退款"}:new String[]{"支出","收入","退款","请选择收支方向"});
        kind.setAdapter(options);kind.setSelection(prev==null?0:prev.refund?2:prev.income?1:0);
        if(candidate!=null)kind.setSelection("支出".equals(candidate.direction)?0:"收入".equals(candidate.direction)?1:"退款".equals(candidate.direction)?2:3);
        fill(p,kind);
        EditText amount=input(p,"金额（元）",false);
        amount.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText date=input(p,"日期（年-月-日）",false);
        date.setText(prev==null?LocalDate.now(Book.ZONE).toString():prev.displayTime());
        EditText category=input(p,"分类",false),note=input(p,"备注",false);
        if(prev!=null){amount.setText(Book.money(prev.fen));category.setText(prev.category);note.setText(prev.detail);}
        if(candidate!=null){
            if(candidate.fen>0)amount.setText(Book.money(candidate.fen));
            date.setText(candidate.stamp().substring(0,10));note.setText(candidate.memo());
            hint(p,candidate.reason+"\n请核对收支方向、日期和金额。保存后作为正式流水参与同步。");
        }
        hint(p,"普通收支可自定分类，退款单列。备注开头的 [微信] 或 [支付宝] 会标记平台。");
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(candidate!=null?"核对入账":prev==null?"记一笔":"编辑流水").setView(wrap)
            .setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dlg.show();
        dlg.getButton(-1).setOnClickListener(v->{
            try{
                int index=kind.getSelectedItemPosition();
                if(index<0||index>2){toast("请先选择收支方向");return;}
                String cat=category.getText().toString().trim(),memo=note.getText().toString().trim();
                if(index==2)cat="退款";
                else if(index==1&&(cat.equals("退款")||cat.equals("退费"))){toast("退款请选择「退款」，普通收入请用其他分类");return;}
                if(cat.isEmpty())cat="其他";
                if(cat.length()>50||memo.length()>240){toast("分类最多 50 个字符，备注最多 240 个字符");return;}
                String when=date.getText().toString().trim();
                Bills parsed=new Bills();
                String id=candidate!=null?candidate.localId():prev==null?UUID.randomUUID().toString():prev.localId;
                long created=candidate!=null?candidate.time:prev==null||prev.createdMs<=0?System.currentTimeMillis():prev.createdMs;
                parsed.local(id,when,index==0?"expense":"income",cat,memo,amount.getText().toString().trim(),Long.toString(created));
                if(parsed.lines.size()!=1){toast("请填写有效的年月日和正数金额，最多两位小数");return;}
                Book.Row next=parsed.lines.get(0);
                YearMonth dest=YearMonth.from(LocalDate.parse(when));
                String warning=candidate==null?"":reviewPanel.warning(candidate,next.fen);
                Runnable commit=()->{
                    dlg.dismiss();
                    run(Vault.IO,"保存流水",()->{
                        if(candidate==null)Vault.edit(app,prev,next);else Vault.approve(app,candidate,next,!warning.isEmpty());
                        runOnUiThread(()->showMonth(dest));
                        return "已保存。可在「云端同步」立即同步。";
                    });
                };
                if(warning.isEmpty())commit.run();
                else new AlertDialog.Builder(this).setTitle("可能重复入账").setMessage(warning)
                    .setNegativeButton("返回核对",null).setNeutralButton("忽略此条",(d,i)->{dlg.dismiss();reviewPanel.hide(candidate,true);})
                    .setPositiveButton("仍然入账",(d,i)->commit.run()).show();
            }catch(Exception ex){toast("请检查金额、类别和日期");}
        });
    }
    void hide(Book.Row r,boolean restore){run(Vault.IO,"更新通知",()->{Vault.hide(app,r.id,!restore);return null;});}
    void undo(){
        ArrayList<Book.Row> list=new ArrayList<>();
        for(Book.Row r:book.rows.values())if(r.hidden&&(r.notice||r.local()||!book.rows.containsKey(Book.hash("history|"+r.externalId()))))list.add(r);
        if(list.isEmpty()){toast("没有可恢复的记录");return;}
        list.sort((a,b)->Long.compare(b.time,a.time));String[] s=new String[list.size()];
        for(int i=0;i<s.length;i++){Book.Row r=list.get(i);s[i]=Book.stamp(r.time)+"\n"+r.title()+"   ¥ "+Book.money(r.fen);}
        new AlertDialog.Builder(this).setTitle("选择要恢复的记录").setItems(s,(a,i)->hide(list.get(i),true)).show();
    }

    void capture(){
        title("自动记账","接收支付和动账通知，月末以官方账单核对。");
        LinearLayout p=panel(white);
        txt(p,settings.captureStatus(),18,green,true);
        hint(p,"微信、支付宝和已选银行 App 推送。系统未送达的通知可能漏记。通知诊断默认关闭。");
        long last=prefs.getLong("last",0);
        if(last>0)hint(p,"最近识别  "+Book.stamp(last));
        if(prefs.contains("error"))hint(p,prefs.getString("error",""));
        settings.captureControls(p);
        gap(p,8);fill(p,button("识别规则、银行通知与诊断设置",mint,green,()->go(Page.SETTINGS)));
        if(Diagnostics.enabled(app)){
            gap(p,8);fill(p,button("打开通知诊断中心",mint,green,()->go(Page.DIAGNOSTICS)));
        }
        gap(p,8);fill(p,button("恢复已隐藏的通知或流水",bg,sub,this::undo));
        if(!reviewPanel.box.list(book,true).isEmpty()){
            gap(p,8);fill(p,button("恢复已忽略的人工核对通知",bg,sub,reviewPanel::restore));
        }
        p=panel(white);
        txt(p,"导入历史账本或月度账单",18,ink,true);
        hint(p,"原账本可直接选择 JSON 或 CSV，推荐保留毫秒时间的 JSON。相同 ID 只记一次，收支按记账日期统计。");
        hint(p,"支付宝   我的 → 账单 → 右上角菜单 → 开具交易流水证明");
        hint(p,"微信   我 → 服务 → 钱包 → 账单 → 右上角菜单 → 下载账单或开具交易流水证明");
        hint(p,"选择「用于个人对账」和全部交易，保存邮箱中的 ZIP。一次选择一个平台的文件。解压码可在支付宝服务消息或微信支付中查看。");
        action(p,"选择 JSON、CSV、XLSX 或 ZIP",this::pick);
        String report=prefs.getString("import","");
        if(!report.isEmpty())hint(p,report);
        p=panel(white);txt(p,"如何核对",17,ink,true);
        hint(p,"微信、支付宝官方账单导入支出和退款。相同平台、方向、金额且相差不超过 3 分钟时，每条正式流水最多匹配一条通知。未匹配的通知保留待核对，可点开忽略。");
        hint(p,"历史账本保留收入，退款单列。原账本没有支付订单号，不能和官方账单按 ID 去重。请避开已导入的相同交易。");
    }

    void cloud(){
        title("WebDAV 同步","使用坚果云或自己的 HTTPS 服务器");
        LinearLayout p=settings.sync.connectionPanel();
        if(cfg!=null){
            hint(p,prefs.getString("sync",cfg.direct()?"首次请手动预览。确认前不会修改文件。":"尚未同步"));
            if(cfg.direct())action(p,"预览并同步",()->jsonNow(null));
            else action(p,"同步旧版加密账本",()->syncNow(""));
            gap(p,8);fill(p,button("同步设置",mint,green,()->go(Page.SYNC_SETTINGS)));
        }
        if(cfg!=null&&cfg.direct()&&Vault.file(app,"jsonbefore").getBaseFile().exists()){
            p=panel(white);txt(p,"同步前备份",17,ink,true);
            hint(p,"本机加密保存最近一次变动前的 JSON 和手机流水。导出后均为明文，请保存在私有位置。");
            gap(p,10);fill(p,button("另存同步前明文 · JSON",mint,green,()->backup(12)));
            gap(p,7);fill(p,button("另存手机原流水 · CSV",mint,green,()->backup(13)));
        }
        p=panel(white);txt(p,"同步范围",17,ink,true);
        if(cfg!=null&&cfg.encrypted())hint(p,"只更新 .json.enc。原 JSON 与它独立，原系统无法直接读取密文。请妥善保管独立口令。");
        else if(cfg==null||cfg.direct())hint(p,"不加密时直接同步明文 JSON，使用私有目录。两种模式都通过 HTTPS 传输，保留预算与扩展字段。");
        hint(p,"正式流水双向同步。删除不自动传播，未核对通知留在手机。遇到冲突或疑似重复时，自动任务会暂停写入，请手动预览。");
        if(cfg!=null&&cfg.direct())hint(p,"更新已有文件需要服务器提供有效版本号并支持条件写入。遇到冲突副本，请先暂停同步并核对各版本。");
    }
    void jsonNow(Direct.Decision decision){
        final Dav.Settings selected=cfg;
        if(selected==null||!selected.direct()){toast("请先连接 WebDAV JSON");return;}
        run(Vault.NET,decision==null?"读取并比对原 JSON":"复核并同步",()->{
            try{Vault.direct(app,selected,false,decision);return "同步完成，详情见云端同步页";}
            catch(Direct.Review review){throw review;}
            catch(Exception ex){Vault.report(app,Vault.message(ex));throw ex;}
        });
    }
    void review(Direct.Review r,Direct.Decision d,int i){
        if(!alive())return;
        AlertDialog.Builder b=new AlertDialog.Builder(this).setNegativeButton("取消",null);
        if(i==r.issues.size()){
            if(i>0){d.previewOnly=true;jsonNow(d);return;}
            b.setTitle("确认双向同步？").setMessage((cfg==null?"":cfg.base+"\n"+cfg.filename())+"\n\n"+r.summary+
                (d.choosePhone.isEmpty()?"":"\n\n已逐笔核对 "+d.choosePhone.size()+" 项。")+
                "\n\n文件若有变化会重新核对。只更新上述文件和本机账本。")
                .setPositiveButton("确认同步",(a,n)->jsonNow(d));
        }else{
            Direct.Issue issue=r.issues.get(i);
            b.setTitle((issue.possible?"疑似重复":"同一笔有不同修改")+"  "+(i+1)+"/"+r.issues.size())
                .setMessage("手机\n"+issue.left+"\n\n云端\n"+issue.right+"\n\n"+
                    (issue.possible?"核对是否是同一笔。选择同一笔时，保留原 JSON 记录，手机原单隐藏，不重复统计。":"请选择冲突字段以哪一边为准，其他不冲突的修改将合并。"))
                .setPositiveButton(issue.possible?"两笔都留":"以手机为准",(a,n)->{d.choosePhone.put(issue.key,true);review(r,d,i+1);})
                .setNeutralButton(issue.possible?"同一笔":"以云端为准",(a,n)->{d.choosePhone.put(issue.key,false);review(r,d,i+1);});
        }
        AlertDialog dlg=b.create();dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dlg.show();
    }
    void backup(int request){
        Intent out=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(request==12?"application/json":"text/csv").putExtra(Intent.EXTRA_TITLE,
                "青叶同步前-"+System.currentTimeMillis()+(request==12?".json":".csv"));
        try{startActivityForResult(out,request);}catch(Exception e){toast("未找到系统文件选择器");}
    }

    void syncNow(String choice){
        run(Vault.NET,"正在合并加密账本",()->{
            try{Vault.sync(app,false,choice);return prefs.getString("sync","已同步");}
            catch(Exception e){Vault.report(app,Vault.message(e));throw e;}
        });
    }
    EditText input(LinearLayout l,String name,boolean secret){
        gap(l,9);txt(l,name,13,sub,false);
        EditText e=new EditText(this);e.setSingleLine(true);e.setTextSize(15);e.setTextColor(ink);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);e.setSaveEnabled(false);
        e.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        fill(l,e);return e;
    }
    interface Task {String work()throws Exception;}
    void run(ExecutorService executor,String title,Task task){
        if(busy){toast("请等待上一项操作完成");return;}
        busy=true;ProgressBar spinner=new ProgressBar(this);pad(spinner,20,18,20,18);
        AlertDialog wait=new AlertDialog.Builder(this).setTitle(title).setView(spinner).setCancelable(false).show();
        executor.execute(()->{
            try{
                String msg=task.work();
                runOnUiThread(()->{busy=false;if(!alive())return;wait.dismiss();refresh(true);if(msg!=null)toast(msg);});
            }catch(Exception ex){runOnUiThread(()->{
                busy=false;if(!alive())return;wait.dismiss();refresh(true);
                if(ex instanceof Direct.Review){
                    Direct.Review r=(Direct.Review)ex;
                    review(r,r.pending,0);
                }else if(ex instanceof Dav.Conflict){
                    String token=((Dav.Conflict)ex).signature;
                    new AlertDialog.Builder(this).setTitle("同一笔流水有不同修改")
                        .setMessage(ex.getMessage()+"\n本次选择仅用于当前冲突项。未核对时请取消，先导出本机和云端副本。")
                        .setPositiveButton("保留手机",(a,i)->syncNow("phone/"+token))
                        .setNegativeButton("保留云端",(a,i)->syncNow("cloud/"+token))
                        .setNeutralButton("取消",null).show();
                }else dialog("操作未完成",Vault.message(ex));
            });}
        });
    }

    void pick(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(intent,10);}catch(Exception ex){toast("未找到系统文件选择器");}
    }
    void exportPrompt(){
        if(visible.isEmpty()){toast("暂无可导出的流水");return;}
        new AlertDialog.Builder(this).setTitle("导出明文 CSV？").setMessage("包含商户、金额、订单号及待核对通知，共 "+visible.size()+" 条。请仅保存到可信位置。")
            .setNegativeButton("取消",null).setPositiveButton("选择位置",(a,i)->{
                Intent out=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv");
                out.putExtra(Intent.EXTRA_TITLE,"青叶流水-"+LocalDate.now(Book.ZONE)+".csv");
                try{startActivityForResult(out,11);}catch(Exception ex){toast("未找到系统文件选择器");}
            }).show();
    }
    public void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){toast("请选择系统文件管理器中的文件");return;}
        if(req==12||req==13){
            run(Vault.IO,"正在另存备份",()->{
                byte[] raw=Vault.read(app,req==12?"jsonbefore":"bookbefore");
                if(raw==null)throw new IOException("暂无同步前备份");
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("无法写入指定位置");
                    if(req==12)out.write(raw);else Book.decode(raw).export(out);
                }
                return "备份已导出，请妥善保管明文文件";
            });return;
        }
        if(req==11){
            run(Vault.IO,"正在导出",()->{
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("无法写入指定位置");
                    Vault.load(app).export(out);
                }
                return "已导出 CSV";
            });return;
        }
        if(req!=10)return;
        LinearLayout p=box(false);pad(p,22,6,22,10);
        EditText pw=input(p,"仅加密 ZIP 需要解压码，其他格式留空",true);
        hint(p,"仅在本机临时使用，不保存解压码。请勿填写支付密码。");
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("读取个人账单").setView(p).setNegativeButton("取消",null)
            .setPositiveButton("预览",(a,i)->read(uri,pw.getText().toString().toCharArray())).create();
        dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dlg.show();
    }
    void read(Uri uri,char[] secret){
        run(Vault.IO,"正在识别账单",()->{
            File tmp=File.createTempFile("statement-",".tmp",getCacheDir());
            try{
                try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){
                    if(in==null)throw new IOException("无法打开文件");
                    byte[] buf=new byte[16384];int n,sum=0;
                    while((n=in.read(buf))!=-1){sum+=n;if(sum>16*Bills.MB)throw new IOException("单个文件请控制在 16 MB 以内");out.write(buf,0,n);}
                }
                Bills bill=Bills.read(tmp,secret);
                Book test=Vault.load(app);int overlap=bill.overlaps(test);int[] counts=test.add(bill.lines);
                runOnUiThread(()->{if(alive())preview(bill,counts,overlap);});return null;
            }finally{Arrays.fill(secret,'\0');if(!tmp.delete())tmp.deleteOnExit();}
        });
    }
    void preview(Bills b,int[] counts,int overlap){
        long min=Long.MAX_VALUE,max=0;int refunds=0,incomes=0;
        for(Book.Row row:b.lines){min=Math.min(min,row.time);max=Math.max(max,row.time);if(row.refund)refunds++;if(row.income)incomes++;}
        final YearMonth dest=YearMonth.parse(Book.stamp(max).substring(0,7));
        String msg=Book.stamp(min).substring(0,10)+" 至 "+Book.stamp(max).substring(0,10)+
            "\n\n支出 "+(b.lines.size()-refunds-incomes)+" 笔"+(b.history?"   收入 "+incomes+" 笔":"")+"   退款 "+refunds+" 笔\n预计新增 "+counts[0]+"    更新 "+counts[1]+"    重复 "+counts[2]+
            (b.history?"\n\n按原 ID 去重。分类为退款的收入单列。":"\n\n其他收支 "+b.other+" 笔，已关闭或未完成 "+b.closed+" 笔")+
            "\n格式异常 "+b.bad+" 笔"+(b.bad>0?"，建议先核对原文件。":"")+
            (b.budgets?"\n只导入流水，预算设置不导入。":"")+
            (b.history?"\n原账本无订单号，请核对同期官方流水。通用 WebDAV 同步请使用 1.5 或更高版本。":"\n将与待核对通知自动匹配。")+
            (overlap>0?"\n\n注意：有 "+overlap+" 笔与另一来源的日期、平台和金额相同。继续导入将分别计入，请先核对。":"");
        new AlertDialog.Builder(this).setTitle(b.platform+"账单预览").setMessage(msg).setNegativeButton("取消",null)
            .setPositiveButton(overlap>0?"仍然导入":"确认导入",(a,i)->run(Vault.IO,"正在合并",()->{
                int[] v=Vault.add(app,b.lines);
                String note=b.platform+" · 新增 "+v[0]+"，更新 "+v[1]+"，重复 "+v[2]+"，异常 "+b.bad;
                prefs.edit().putString("import",Book.stamp(Book.now()).substring(0,16)+"\n"+note).apply();
                runOnUiThread(()->showMonth(dest));
                return note;
            })).show();
    }
}

