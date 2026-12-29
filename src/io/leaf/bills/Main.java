package io.leaf.bills;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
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
    int page=0,filter=0,limit=35,request=0;
    boolean loading=true,busy=false;
    String error="";
    Dav.Settings cfg;
    final Monitor monitor=new Monitor(this);
    final RuleSettings rules=new RuleSettings(this);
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
    public void onResume(){super.onResume();prefs.registerOnSharedPreferenceChangeListener(this);monitor.resume();refresh(true);}
    public void onPause(){monitor.pause();prefs.unregisterOnSharedPreferenceChangeListener(this);super.onPause();}
    public void onBackPressed(){if(page>=4)go(3);else super.onBackPressed();}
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
    void go(int index){page=index;limit=35;reviewPanel.limit=10;monitor.visit();render(false);}
    void render(boolean keep){
        int y=keep?scroll.getScrollY():0;
        content.removeAllViews();nav.removeAllViews();
        String[] names={"月度账本","自动记账","云端同步","设置"};
        for(int i=0;i<names.length;i++){
            final int n=i;if(i>0)gap(nav,4);
            boolean selected=page==i||page>=4&&i==3;
            weight(nav,button(names[i],selected?mint:white,selected?green:sub,()->go(n)));
        }
        if(loading){title("青叶账本","正在打开本机加密账本…");return;}
        if(!error.isEmpty()&&page<3){title("暂时无法读取",error);action(content,"重试",()->refresh(false));return;}
        if(page==0)home();else if(page==1)capture();else if(page==2)cloud();else if(page==3)monitor.settings();
        else if(page==4)monitor.center();else if(page==5)rules.words();else rules.banks();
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
        if(!allowed()||!prefs.getBoolean("capture",true)){
            fill(content,button("支付通知记账未开启   ›   去设置",mint,green,()->go(1)));gap(content,13);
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
            hint(p,visible.isEmpty()?"开启通知访问，记录新消费。已有历史账单可以直接从手机导入。":"点击月份切换到其他月份，或选择「全部」查看。");
            if(visible.isEmpty())action(p,"设置自动记账",()->go(1));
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
                        runOnUiThread(()->{if(alive()){month=dest;page=0;limit=35;filter=0;scroll.scrollTo(0,0);}});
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

    boolean allowed(){
        return getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(this,Capture.class));
    }
    void permission(){
        try{
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }catch(Exception e){dialog("通知使用权","请在系统设置里搜索「通知使用权」或「通知访问权限」，选择青叶账本。");}
    }
    void capture(){
        title("自动记账","接收支付和动账通知，月末以官方账单核对。");
        boolean enabled=prefs.getBoolean("capture",true);
        LinearLayout p=panel(white);
        txt(p,!allowed()?"未授权通知访问":!enabled?"已暂停识别":Capture.connected?"正在接收支付通知":"已授权，等待系统连接",18,green,true);
        hint(p,"微信、支付宝和已选银行 App 推送。系统未送达的通知可能漏记。通知诊断默认关闭。");
        fill(p,button("识别模式、过滤词与银行设置",mint,green,()->go(3)));
        long last=prefs.getLong("last",0);
        if(last>0)hint(p,"最近识别  "+Book.stamp(last));
        if(prefs.contains("error"))hint(p,prefs.getString("error",""));
        action(p,allowed()?"管理系统通知权限":"打开系统通知权限",this::permission);
        if(allowed()){
            gap(p,7);fill(p,button(enabled?"暂停识别":"继续识别",mint,green,()->{prefs.edit().putBoolean("capture",!enabled).apply();render(true);}));
        }
        gap(p,8);fill(p,button("恢复已隐藏的通知或流水",bg,sub,this::undo));
        if(!reviewPanel.box.list(book,true).isEmpty()){
            gap(p,8);fill(p,button("恢复已忽略的人工核对通知",bg,sub,reviewPanel::restore));
        }
        boolean diagnostics=Diagnostics.enabled(app);
        gap(p,8);fill(p,button(diagnostics?"打开通知诊断中心":"通知诊断已关闭  ·  去设置",mint,green,()->go(diagnostics?4:3)));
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
        LinearLayout p=panel(white);
        if(cfg==null){
            txt(p,"连接 JSON 账本",19,ink,true);
            hint(p,"默认使用坚果云，也可指定 WebDAV 目录。要让原记账系统直接读取，请选「不加密」。");
            action(p,"配置 WebDAV",this::jsonSetup);
            gap(p,8);fill(p,button("打开旧版 .bin 账本",bg,sub,()->new AlertDialog.Builder(this)
                .setTitle("旧版 qingye-v1.bin").setItems(new String[]{"坚果云","自定义 WebDAV"},(a,i)->setup(i==0)).show()));
        }else{
            txt(p,cfg.direct()?(cfg.encrypted()?"加密 JSON 双向同步":"原 JSON 双向同步"):"旧版加密账本",19,ink,true);
            hint(p,(cfg.nutstore()?"坚果云":"自定义 WebDAV")+"  ·  "+cfg.base+"\n"+cfg.filename());
            hint(p,prefs.getString("sync",cfg.direct()?"首次请手动预览。确认前不会修改文件。":"尚未同步"));
            if(cfg.direct()){
                action(p,"预览并同步",()->jsonNow(null));
                gap(p,8);fill(p,button("修改连接设置",mint,green,this::jsonSetup));
            }else{
                action(p,"切换到 WebDAV JSON",this::jsonSetup);
                hint(p,"旧版文件和本机流水都会保留。若旧文件有更新，请先同步一次。");
                gap(p,8);fill(p,button("同步旧版加密账本",mint,green,()->syncNow("")));
                gap(p,8);fill(p,button("旧版设置",bg,sub,()->setup(cfg!=null&&cfg.nutstore())));
            }
            gap(p,8);fill(p,button("断开连接",bg,sub,()->new AlertDialog.Builder(this).setTitle("断开连接？")
                .setMessage("本机账本和云端文件都会保留。本机凭据、同步历史与上次同步前的快照将清除，请先导出所需备份。")
                .setNegativeButton("取消",null).setPositiveButton("断开",(a,i)->run(Vault.NET,"正在断开",()->{Vault.config(app,null);return null;})).show()));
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
        if(cfg!=null&&cfg.auto){
            CheckBox faster=new CheckBox(this);
            faster.setText("约每 15 分钟同步（会增加流量）");
            faster.setChecked(prefs.getBoolean("frequent",false));
            faster.setOnCheckedChangeListener((b,on)->{prefs.edit().putBoolean("frequent",on).apply();SyncJob.schedule(app,true);});
            fill(p,faster);
            hint(p,"未开启高频时约每 6 小时同步一次。省电策略可能推迟后台任务。");
        }else if(cfg!=null)hint(p,"当前为手动同步，自动同步可在连接设置中开启。");
        if(cfg!=null&&cfg.direct())hint(p,"更新已有文件需要服务器提供有效版本号并支持条件写入。遇到冲突副本，请先暂停同步并核对各版本。");
        p=panel(white);txt(p,"青叶账本   1.7",16,ink,true);hint(p,"使用 Zip4j 2.12.0 和 Gson 2.14.0，遵循 Apache 2.0 许可。");
    }
    RadioGroup options(LinearLayout p,String first,String second,boolean useSecond){
        RadioGroup group=new RadioGroup(this);group.setOrientation(RadioGroup.HORIZONTAL);
        for(String s:new String[]{first,second}){
            RadioButton item=new RadioButton(this);item.setId(View.generateViewId());
            item.setText(s);item.setTextColor(ink);item.setTextSize(14);
            group.addView(item,new RadioGroup.LayoutParams(0,-2,1));
        }
        group.check(group.getChildAt(useSecond?1:0).getId());fill(p,group);
        return group;
    }
    void jsonSetup(){
        final Dav.Settings old=cfg;
        boolean custom=old!=null&&!Dav.NUT_ROOT.equals(old.base)&&!(old.nutstore()&&!old.direct());
        LinearLayout p=box(false);pad(p,22,4,22,18);ScrollView wrap=new ScrollView(this);wrap.addView(p);
        txt(p,"服务提供商",13,sub,false);
        RadioGroup provider=options(p,"坚果云","自定义",custom);
        EditText addr=input(p,"WebDAV 目录地址",false);
        addr.setHint("https://example.org/dav/");
        addr.setText(custom?old.base:Dav.NUT_ROOT);addr.setEnabled(custom);
        EditText path=input(p,"JSON 文件路径 · 相对于上述目录",false);
        path.setHint("例如 账本/流水.json");
        if(old!=null&&old.direct())path.setText(old.path);
        EditText user=input(p,"WebDAV 用户名",false),password=input(p,"WebDAV 密码或应用密码",true);
        if(old!=null){
            user.setText(old.user);
            if(old.base.equals(addr.getText().toString()))password.setHint("同一地址及账号可留空沿用");
        }
        TextView providerHelp=label("",13,sub,false);fill(p,providerHelp);
        String[] customAddress={custom?old.base:""};
        Runnable providerNote=()->providerHelp.setText(addr.isEnabled()?
            "请填写实际 HTTPS 目录，使用服务器认可的账号与密码。":"请填写坚果云账号和第三方应用密码。");
        providerNote.run();
        provider.setOnCheckedChangeListener((g,id)->{
            boolean other=id==g.getChildAt(1).getId();
            if(!other)customAddress[0]=addr.getText().toString();
            password.setText("");password.setHint("");user.setText("");
            addr.setText(other?customAddress[0]:Dav.NUT_ROOT);addr.setEnabled(other);providerNote.run();
            if(old!=null&&old.base.equals(addr.getText().toString())){user.setText(old.user);password.setHint("同一地址及账号可留空沿用");}
        });
        gap(p,14);txt(p,"云端文件",13,sub,false);
        RadioGroup mode=options(p,"不加密","加密",old!=null&&old.encrypted());
        TextView info=label("",13,sub,false);fill(p,info);
        LinearLayout secrets=box(false);fill(p,secrets);
        EditText key=input(secrets,"独立账本口令 · 至少 12 个字符",true),again=input(secrets,"再次输入口令",true);
        if(old!=null&&old.encrypted())key.setHint("原账号、地址及路径不变可留空");
        Runnable explain=()->{
            boolean on=mode.getCheckedRadioButtonId()==mode.getChildAt(1).getId();
            secrets.setVisibility(on?View.VISIBLE:View.GONE);
            info.setText(on?"自动追加 .enc。首次可从同名 JSON 建立加密副本，不删除原明文。之后只同步密文，原系统无法直接读取。口令遗失无法恢复。":
                "直接读写已有的明文 JSON，原系统可继续使用。请放在私有目录。两种模式均使用 HTTPS 传输。");
        };
        mode.setOnCheckedChangeListener((g,id)->explain.run());explain.run();
        CheckBox auto=new CheckBox(this);auto.setText("首次确认后开启定时同步");
        auto.setChecked(old!=null&&old.direct()&&old.auto);fill(p,auto);
        hint(p,"更换账号、目录、文件或加密模式后，需重新预览。测试读取不会保存设置或写入文件。");
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("WebDAV 连接").setView(wrap)
            .setNegativeButton("取消",null).setNeutralButton("测试读取",null).setPositiveButton("保存",null).create();
        dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dlg.show();
        View.OnClickListener apply=v->{
            try{
                boolean encrypted=mode.getCheckedRadioButtonId()==mode.getChildAt(1).getId();
                Dav.Settings next=Dav.Settings.form(old,addr.getText().toString(),path.getText().toString(),
                    user.getText().toString(),password.getText().toString(),encrypted,key.getText().toString(),
                    again.getText().toString(),auto.isChecked());
                boolean changed=old==null||!old.binding().equals(next.binding());
                if(v==dlg.getButton(-3)){
                    run(Vault.NET,"测试 WebDAV 读取",()->{
                        boolean linked=!changed&&Direct.State.load(next.binding(),Vault.read(app,"jsonbaseline")).linked;
                        String result=Direct.inspect(new Dav.Http(next),linked);
                        runOnUiThread(()->{if(alive())dialog("读取结果",next.filename()+"\n\n"+result);});
                        return null;
                    });
                    return;
                }
                Runnable save=()->{
                    dlg.dismiss();run(Vault.NET,"保存 WebDAV 连接",()->{
                        Vault.config(app,next);return "已保存，请点「预览并同步」。";
                    });
                };
                if(!changed){save.run();return;}
                new AlertDialog.Builder(this).setTitle(encrypted?"连接加密副本？":"连接明文 JSON？")
                    .setMessage(next.base+"\n"+next.filename()+"\n\n"+
                        (encrypted?"密文与原 JSON 独立。已有明文仍会保留。":"同步会将手机流水写入明文文件，请确认目录仅供自己使用。")+
                        (old!=null&&old.direct()?"\n\n更换连接会清除本机同步历史与同步前快照。请先导出需要的备份。本机流水保留。":"")+
                        "\n\n首次预览确认前不会写入云端。")
                    .setNegativeButton("返回",null).setPositiveButton("保存",(a,i)->save.run()).show();
            }catch(Exception ex){toast(Vault.message(ex));}
        };
        dlg.getButton(-1).setOnClickListener(apply);dlg.getButton(-3).setOnClickListener(apply);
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
    void setup(boolean nut){
        LinearLayout p=box(false);pad(p,22,4,22,16);ScrollView wrap=new ScrollView(this);wrap.addView(p);
        if(nut)hint(p,"请使用坚果云「第三方应用管理」显示的账号和应用密码。首次同步建议只用这台手机。");
        EditText addr=input(p,nut?"坚果云目录（已预填）":"已存在的 HTTPS 文件夹地址",false),user=input(p,nut?"坚果云账号":"WebDAV 用户名",false),
            pass=input(p,nut?"坚果云应用密码":"网盘应用密码",true),key=input(p,"独立账本口令 · 至少 12 个字符",true),again=input(p,"再次输入账本口令",true);
        addr.setHint("https://example.org/dav/ledger/");
        if(nut){addr.setText(Dav.NUTSTORE);addr.setFocusable(false);addr.setCursorVisible(false);addr.setKeyListener(null);}
        CheckBox auto=new CheckBox(this);auto.setText("开启自动同步（默认每 6 小时）");fill(p,auto);
        if(cfg!=null){
            addr.setText(cfg.base);user.setText(cfg.user);pass.setHint("留空沿用原应用密码");key.setHint("留空沿用原口令");auto.setChecked(cfg.auto);
        }
        hint(p,"初次设置请保管好账本口令。修改口令不能直接解密旧文件。如换网盘，请先断开旧连接。");
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(nut?"连接坚果云":"连接 WebDAV").setView(wrap).setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dlg.show();dlg.getButton(-1).setOnClickListener(v->{
            try{
                String password=pass.getText().toString(),secret=key.getText().toString();
                if(!secret.equals(again.getText().toString()))throw new IOException("两次账本口令不一致");
                if(cfg!=null){
                    if(!addr.getText().toString().trim().equals(cfg.base)||!user.getText().toString().trim().equals(cfg.user))
                        throw new IOException("更换地址或账号前，请先断开旧连接");
                    if(secret.isEmpty())secret=cfg.passphrase;if(password.isEmpty())password=cfg.password;
                }
                Dav.Settings s=new Dav.Settings(addr.getText().toString(),user.getText().toString(),password,secret,auto.isChecked());
                if(nut&&!s.nutstore())throw new IOException("坚果云地址不正确，已停止保存");
                dlg.dismiss();
                run(Vault.NET,"正在保存",()->{Vault.config(app,s);return "配置已加密保存，请点「同步旧版加密账本」验证。";});
            }catch(Exception ex){toast(Vault.message(ex));}
        });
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
                runOnUiThread(()->{if(alive()){month=dest;page=0;limit=35;filter=0;scroll.scrollTo(0,0);}});
                return note;
            })).show();
    }
}

