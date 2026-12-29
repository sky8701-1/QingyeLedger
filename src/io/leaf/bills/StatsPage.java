package io.leaf.bills;

import android.app.AlertDialog;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;

/** Read-only analytics. The sample period and rows never replace the activity's ledger. */
final class StatsPage {
    private static final String[] METRICS={"支出","收入","退款"};
    private static final int[] COLORS={0xff136450,0xff72b6a0,0xffe9ad54,0xff5487b2,0xffce7863,0xff8479b3,0xffa8b8b0};
    private final Main a;
    private boolean yearly,priorYearly;
    private int metric,priorMetric,limit=6;
    private YearMonth sample;
    private List<Book.Row> source;
    private YearMonth period;
    private boolean annual;
    private Stats data;
    private int generation;

    StatsPage(Main owner){a=owner;}

    void leave(){
        if(sample!=null){yearly=priorYearly;metric=priorMetric;sample=null;}
        invalidate();
    }

    boolean exitSample(){
        if(sample==null)return false;
        leave();a.render(false);
        return true;
    }

    private void invalidate(){
        source=null;data=null;limit=6;generation++;
    }

    private YearMonth current(){return sample==null?a.month:sample;}

    private void move(YearMonth target){
        if(sample==null){a.month=target;a.limit=35;}
        else sample=target;
        a.render(false);
    }

    private void choose(){
        if(!yearly&&sample==null){a.selectMonth();return;}
        TreeSet<String> options=new TreeSet<>(Collections.reverseOrder());
        if(sample!=null){
            for(int i=0;i<12;i++)options.add(yearly?String.valueOf(sample.getYear()+1-i):sample.withMonth(i+1).toString());
        }else{
            for(Book.Row r:a.visible)if(!r.notice)options.add(Book.stamp(r.time).substring(0,4));
            options.add(String.valueOf(YearMonth.now(Book.ZONE).getYear()));
            options.add(String.valueOf(a.month.getYear()));
        }
        String[] list=options.toArray(new String[0]);
        new AlertDialog.Builder(a).setTitle(yearly?"选择年份":"选择月份").setItems(list,(dlg,i)->
            move(yearly?current().withYear(Integer.parseInt(list[i])):YearMonth.parse(list[i]))).show();
    }

    private TextView tab(String name,boolean on,Runnable action){
        TextView v=a.button(name,on?a.mint:a.bg,on?a.green:a.sub,action);
        v.setSelected(on);
        v.setMinHeight(a.d(40));
        a.pad(v,12,7,12,7);
        return v;
    }

    void show(){
        LinearLayout h=a.box(true);a.fill(a.content,h);
        a.weight(h,a.label("统计分析",25,a.ink,true));
        h.addView(tab("月度",!yearly,()->{yearly=false;a.render(false);}));
        h.addView(tab("年度",yearly,()->{yearly=true;a.render(false);}));
        a.gap(a.content,10);
        if(sample!=null){
            LinearLayout banner=a.box(true);a.fill(a.content,banner);
            banner.setBackground(a.shape(0xffffeed4,14));a.pad(banner,12,0,0,0);
            a.weight(banner,a.label("示例数据  ·  不计入账本",14,a.amber,true));
            banner.addView(a.button("退出示例",0xffffeed4,a.amber,this::exitSample));
            a.gap(a.content,8);
        }
        YearMonth date=current();
        if(source!=a.visible||!date.equals(period)||annual!=yearly){
            invalidate();
            period=date;annual=yearly;source=a.visible;
            if(sample!=null){
                data=Stats.calculate(StatsDemo.rows(date),date,yearly,new Categories(Collections.emptyMap())::resolve);
            }else{
                List<Book.Row> snapshot=source;
                Function<Book.Row,String> resolve=a.settings.categories.resolver();
                boolean year=annual;
                if(snapshot.size()<500)data=Stats.calculate(snapshot,date,year,resolve);
                else{
                    int request=generation;
                    Vault.IO.execute(()->{
                        Stats result=Stats.calculate(snapshot,date,year,resolve);
                        a.runOnUiThread(()->{
                            if(a.alive()&&generation==request&&a.page==Page.STATS){
                                data=result;a.render(true);
                            }
                        });
                    });
                }
            }
        }
        if(data==null){a.hint(a.content,"正在汇总流水…");return;}
        overview(date);
        if(data.count==0){
            LinearLayout empty=a.panel(a.white);
            a.txt(empty,(yearly?"本年":"本月")+"暂无正式流水",18,a.ink,true);
            a.hint(empty,"可以切换日期，或用示例查看趋势和分类。待核对记录确认后才计入统计。");
            a.action(empty,"查看示例",()->{
                priorYearly=yearly;priorMetric=metric;metric=0;
                sample=a.month;invalidate();a.render(false);
            });
            a.gap(empty,8);a.fill(empty,a.button("回到账本记一笔",a.mint,a.green,()->{a.go(Page.HOME);a.edit(null);}));
            return;
        }
        trend();
        if(metric==2){
            if(!data.refundRows.isEmpty())a.fill(a.content,a.button("查看退款明细  ·  "+data.refundRows.size()+" 笔   ›",
                a.white,a.green,()->details("退款",data.refundRows)));
        }else{
            List<Stats.Group> groups=metric==0?data.expenseGroups:data.incomeGroups;
            if(!groups.isEmpty()){
                breakdown(groups,metric==0?data.expense:data.income);
                ranking(metric==0?data.topExpenses:data.topIncomes);
            }
        }
        a.hint(a.content,"按北京时间汇总正式流水。支出按原额统计，结余 = 收入 + 退款 − 支出。待核对记录不计入。");
    }

    private TextView money(long fen,int size){
        TextView t=a.label("¥ "+Book.money(fen),size,a.white,true);
        t.setMaxLines(1);
        t.setAutoSizeTextTypeUniformWithConfiguration(10,size,1,TypedValue.COMPLEX_UNIT_SP);
        return t;
    }

    private void overview(YearMonth date){
        LinearLayout p=a.panel(a.green),line=a.box(true);a.fill(p,line);
        a.pad(p,17,8,17,14);
        int step=yearly?12:1;
        line.addView(a.button("  ‹  ",a.green,a.white,()->move(date.minusMonths(step))));
        String caption=date.getYear()+" 年"+(yearly?"":" "+date.getMonthValue()+" 月");
        a.weight(line,a.button(caption+"  ▾",a.green,a.white,this::choose));
        line.addView(a.button("  ›  ",a.green,a.white,()->move(date.plusMonths(step))));
        a.gap(p,4);
        a.txt(p,"结余  ·  "+data.count+" 笔",13,0xffd0ebda,false);
        a.gap(p,3);a.fill(p,money(data.balance(),30));a.gap(p,12);
        LinearLayout totals=a.box(true);a.fill(p,totals);
        long[] sums={data.expense,data.income,data.refund};
        for(int i=0;i<sums.length;i++){
            if(i>0)a.gap(totals,6);
            LinearLayout col=a.box(false);a.weight(totals,col);
            a.txt(col,METRICS[i],12,0xffd0ebda,false);a.gap(col,4);
            a.fill(col,money(sums[i],16));
        }
    }

    private String comparison(long value,long previous){
        String prior=yearly?"上年":"上月";
        if(data.previousCount==0)return prior+"暂无正式流水";
        String base=prior+" ¥ "+Book.money(previous);
        if(value==previous)return base+"  ·  持平";
        if(previous==0)return base+"  ·  本期新增";
        return base+String.format(Locale.ROOT,"  ·  %s %.1f%%",value>previous?"增加":"减少",
            Math.abs(value-previous)*100.0/previous);
    }

    private void trend(){
        LinearLayout p=a.panel(a.white),tabs=a.box(true);a.fill(p,tabs);
        for(int i=0;i<METRICS.length;i++){
            final int choice=i;
            if(i>0)a.gap(tabs,4);
            a.weight(tabs,tab(METRICS[i],metric==i,()->{metric=choice;limit=6;a.render(true);}));
        }
        long[] values=metric==0?data.expenses:metric==1?data.incomes:data.refunds;
        long total=metric==0?data.expense:metric==1?data.income:data.refund;
        long old=metric==0?data.previousExpense:metric==1?data.previousIncome:data.previousRefund;
        a.gap(p,12);a.txt(p,METRICS[metric]+"趋势   ¥ "+Book.money(total),18,a.ink,true);
        a.hint(p,comparison(total,old));
        if(total==0){a.hint(p,"本期暂无"+METRICS[metric]+"。");return;}
        int peak=0;
        for(int i=1;i<values.length;i++)if(values[i]>values[peak])peak=i;
        a.gap(p,14);
        TextView selected=a.label("最高  ·  "+point(peak,values[peak]),13,a.green,true);
        View chart=StatsCharts.trend(a,values,yearly,peak,i->selected.setText(point(i,values[i])));
        p.addView(chart,new LinearLayout.LayoutParams(-1,a.d(145)));
        a.gap(p,12);
        LinearLayout legend=a.box(true);a.fill(p,legend);
        a.weight(legend,selected);legend.addView(a.label("点按或滑动查看",12,a.sub,false));
    }

    private String point(int index,long fen){
        return (index+1)+(yearly?" 月":" 日")+"   ¥ "+Book.money(fen);
    }

    private String share(long part,long total){
        if(total<=0)return "0%";
        double ratio=part*100.0/total;
        return ratio>0&&ratio<0.1?"<0.1%":String.format(Locale.ROOT,"%.1f%%",ratio);
    }

    private TextView single(String name,int size){
        TextView t=a.label(name,size,a.ink,true);
        t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);return t;
    }

    private void breakdown(List<Stats.Group> groups,long total){
        LinearLayout p=a.panel(a.white);
        a.txt(p,"分类占比",18,a.ink,true);a.gap(p,14);
        long[] slices=new long[Math.min(groups.size(),COLORS.length)];
        for(int i=0;i<groups.size();i++)slices[Math.min(i,slices.length-1)]+=groups.get(i).fen;
        LinearLayout overview=a.box(true);a.fill(p,overview);
        View ring=StatsCharts.donut(a,slices,COLORS,METRICS[metric]+"分类",groups.size()+" 类");
        overview.addView(ring,new LinearLayout.LayoutParams(a.d(124),a.d(124)));
        a.gap(overview,18);
        LinearLayout summary=a.box(false);a.weight(overview,summary);
        Stats.Group top=groups.get(0);
        a.txt(summary,"占比最高",12,a.sub,false);a.gap(summary,4);
        a.fill(summary,single(top.name,17));a.gap(summary,3);
        a.txt(summary,share(top.fen,total),22,a.green,true);
        a.hint(p,"点击分类查看流水"+(groups.size()>6?"，第七类起合并为灰色。":"。"));
        int n=Math.min(groups.size(),limit);
        for(int i=0;i<n;i++){
            Stats.Group group=groups.get(i);
            LinearLayout row=a.box(true);a.fill(p,row);a.pad(row,0,11,0,11);
            View dot=new View(a);dot.setBackground(a.shape(COLORS[Math.min(i,COLORS.length-1)],5));
            row.addView(dot,new LinearLayout.LayoutParams(a.d(10),a.d(10)));a.gap(row,9);
            a.weight(row,single(group.name,15));a.gap(row,5);
            row.addView(a.label(share(group.fen,total),13,a.sub,false));a.gap(row,12);
            row.addView(a.label("¥ "+Book.money(group.fen)+"  ›",15,a.green,true));
            row.setOnClickListener(v->details(group.name,group.rows));
        }
        if(n<groups.size())a.fill(p,a.button("更多分类  ·  还有 "+(groups.size()-n)+" 类",a.mint,a.green,
            ()->{limit+=20;a.render(true);}));
    }

    private void ranking(List<Book.Row> top){
        LinearLayout p=a.panel(a.white);
        a.txt(p,"大额"+METRICS[metric]+"  ·  前 "+top.size()+" 笔",18,a.ink,true);a.gap(p,6);
        for(Book.Row r:top){
            LinearLayout line=a.box(true);a.fill(p,line);a.pad(line,0,11,0,11);
            line.addView(a.label(Book.stamp(r.time).substring(5,10),13,a.sub,false));a.gap(line,9);
            a.weight(line,single(r.title(),15));a.gap(line,5);
            line.addView(a.label("¥ "+Book.money(r.fen)+"  ›",15,a.green,true));
            line.setOnClickListener(v->open(r));
        }
    }

    private void details(String name,List<Book.Row> rows){
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return rows.size();}
            public Book.Row getItem(int position){return rows.get(position);}
            public long getItemId(int position){return position;}
            public View getView(int i,View reuse,ViewGroup parent){
                Book.Row r=getItem(i);
                TextView line=reuse==null?a.label("",15,a.ink,false):(TextView)reuse;
                a.pad(line,22,10,22,10);
                line.setText(Book.stamp(r.time).substring(0,10)+"    ¥ "+Book.money(r.fen)+"\n"+r.title());
                return line;
            }
        };
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle((sample==null?"":"示例  ·  ")+name+"  ·  "+rows.size()+" 笔")
            .setAdapter(adapter,(d,i)->open(rows.get(i))).setPositiveButton("关闭",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private void open(Book.Row row){
        if(sample==null)a.detail(row);
        else a.dialog("示例数据  ·  "+row.title(),row.displayTime()+"\n"+row.direction()+"  ¥ "+Book.money(row.fen)+"\n该示例仅供查看，不计入账本。");
    }
}
