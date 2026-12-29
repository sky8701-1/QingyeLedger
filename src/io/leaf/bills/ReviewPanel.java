package io.leaf.bills;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import java.util.*;

final class ReviewPanel {
    final Main a;
    Inbox box=new Inbox();
    boolean error;
    int limit=10;
    ReviewPanel(Main owner){a=owner;}
    List<Inbox.Item> month(long start,long end){
        List<Inbox.Item> list=box.list(a.book,false);
        list.removeIf(i->i.time/1000<start||i.time/1000>=end);return list;
    }
    void show(List<Inbox.Item> list){
        if(error){
            LinearLayout panel=a.panel(a.white);
            a.txt(panel,"本机待核对列表读取失败，请勿清除应用数据。",15,a.amber,true);
            a.action(panel,"重新读取",()->a.refresh(true));return;
        }
        if(list.isEmpty())return;
        if(a.filter==0){
            a.fill(a.content,a.button("有 "+list.size()+" 条通知需人工核对  ›",a.mint,a.green,()->{a.filter=4;limit=10;a.render(true);}));
            a.gap(a.content,10);return;
        }
        if(a.filter!=4)return;
        LinearLayout panel=a.panel(a.white);a.txt(panel,"人工核对  ·  "+list.size()+" 条",17,a.ink,true);
        a.hint(panel,"未计入收支，不同步。点开可补充金额、核对方向并入账，或忽略重复及本人账户间划转。");
        for(int index=0;index<Math.min(limit,list.size());index++){
            Inbox.Item item=list.get(index);
            LinearLayout row=a.box(false);a.fill(panel,row);a.pad(row,0,14,0,9);
            a.txt(row,item.platform+" · "+item.direction+"    "+item.amount()+"  ›",16,a.amber,true);
            a.gap(row,4);a.txt(row,item.stamp().substring(5)+"  "+item.party,13,a.sub,false);
            a.gap(row,4);a.txt(row,item.reason,14,a.ink,false);
            row.setFocusable(true);row.setOnClickListener(v->inspect(item));
            View line=new View(a);line.setBackgroundColor(a.muted);panel.addView(line,new LinearLayout.LayoutParams(-1,a.d(1)));
        }
        if(limit<list.size())a.fill(panel,a.button("查看更多待核对通知",a.bg,a.green,()->{limit+=15;a.render(true);}));
    }
    String warning(Inbox.Item item,long amount){
        String other=Inbox.near(item,a.book,amount);
        if(!other.isEmpty())return "3 分钟内已有同额流水\n"+other+"\n请检查是否为同一笔，重复时请选择忽略。";
        if(box.other(item,a.book,amount))return "3 分钟内还有其他同额通知，请核查是否来自同一笔交易。";
        return "";
    }
    void inspect(Inbox.Item item){
        String duplicate=warning(item,item.fen);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("待核对通知")
            .setMessage(item.message()+(duplicate.isEmpty()?"":"\n\n"+duplicate)+"\n\n通知时间可能不同于交易时间。请核对官方记录后入账。")
            .setNegativeButton("关闭",null).setNeutralButton("忽略",(b,i)->hide(item,true))
            .setPositiveButton("核对入账",(b,i)->a.edit(null,item)).create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
    }
    void hide(Inbox.Item item,boolean hidden){
        a.run(Vault.IO,"更新待核对通知",()->{
            Vault.dismiss(a.app,item.id,hidden);
            return hidden?"已忽略，可在「设置 → 自动记账」恢复":"已恢复到待核对";
        });
    }
    void restore(){
        List<Inbox.Item> list=box.list(a.book,true);
        if(list.isEmpty()){a.toast("没有被忽略的人工核对通知");return;}
        String[] lines=new String[list.size()];
        for(int i=0;i<lines.length;i++){Inbox.Item item=list.get(i);lines[i]=item.stamp()+"\n"+item.platform+"  "+item.direction+"  "+item.amount();}
        new AlertDialog.Builder(a).setTitle("恢复待核对通知").setItems(lines,(b,i)->hide(list.get(i),false)).show();
    }
}
