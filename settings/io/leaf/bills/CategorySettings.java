package io.leaf.bills;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.util.*;
import java.util.function.Function;

/** Classification is an overlay for imported records. Only an explicit save edits a local row. */
final class CategorySettings {
    private final Main a;
    final AiAssist ai;
    private Map<String,String> memory=Collections.emptyMap();
    Categories classifier=new Categories(memory);
    boolean failed;
    private int limit=20;

    CategorySettings(Main owner){a=owner;ai=new AiAssist(a,this);}

    static Map<String,String> read(Context context)throws Exception{
        return CategoryMemory.decode(Vault.read(context,CategoryMemory.FILE));
    }

    // All changes run on the serial Vault.IO executor, including edits from a saved transaction.
    static void change(Context context,String key,String value)throws Exception{
        Map<String,String> current=read(context);
        current.remove(key);
        if(value!=null)current.put(key,value);
        Vault.save(context,CategoryMemory.FILE,CategoryMemory.encode(current));
    }

    void loaded(Map<String,String> values){
        failed=values==null;
        memory=failed?Collections.emptyMap():values;
        classifier=new Categories(memory);
    }

    boolean enabled(){return a.prefs.getBoolean("smartCategories",true);}

    static String original(Book.Row row){
        if(row.refund)return "退款";
        return row.category.isEmpty()||"/".equals(row.category)?"其他":row.category;
    }

    Function<Book.Row,String> resolver(){
        return enabled()?classifier::resolve:CategorySettings::original;
    }

    String status(){
        if(!enabled())return "已关闭";
        if(failed)return "分类记忆读取失败";
        return memory.isEmpty()?"已开启  ·  按商户和备注识别":"已开启  ·  已记住 "+memory.size()+" 项";
    }

    void show(){
        boolean on=enabled();
        LinearLayout p=a.panel(a.white),line=a.box(true);
        a.fill(p,line);
        a.weight(line,a.label("自动推荐分类",18,a.ink,true));
        Switch toggle=new Switch(a);
        toggle.setContentDescription("自动推荐分类");
        toggle.setChecked(on);
        line.addView(toggle);
        toggle.setOnCheckedChangeListener((v,checked)->{
            a.prefs.edit().putBoolean("smartCategories",checked).apply();
            a.render(true);
        });
        a.hint(p,"记账或核对时，填写备注即可推荐分类。比如「美团外卖」归为餐饮，「滴滴出行」归为交通。");
        a.hint(p,"已有明确分类优先。导入账单、通知和历史记录的推荐只用于本机展示与统计，原始文件和同步内容保持不变。");
        ai.entry();
        if(failed){
            a.hint(p,"无法读取本机分类记忆。内置规则仍可使用，重新读取前不会覆盖记忆。");
            a.action(p,"重新读取",()->a.refresh(true));
            return;
        }
        p=a.panel(a.white);
        a.txt(p,"分类记忆  ·  "+memory.size(),18,a.ink,true);
        a.hint(p,"按收支方向和商户或备注全名匹配，优先于关键词。记忆只在本机加密保存，关闭推荐后仍保留。");
        if(on)a.action(p,"添加分类记忆",()->edit("",""));
        if(memory.isEmpty())return;
        List<String> keys=new ArrayList<>(memory.keySet());
        Collections.reverse(keys);
        for(String key:keys.subList(0,Math.min(keys.size(),limit))){
            String category=memory.get(key);
            LinearLayout row=a.box(true);
            a.fill(p,row);a.pad(row,0,12,0,6);
            LinearLayout desc=a.box(false);
            a.weight(row,desc);
            a.txt(desc,key.substring(3),15,a.ink,true);
            a.hint(desc,key.substring(0,2)+"  ·  "+category);
            a.gap(row,8);row.addView(a.button("管理",a.mint,a.green,()->edit(key,category)));
        }
        if(limit<keys.size())a.action(p,"查看更多",()->{limit+=20;a.render(true);});
    }

    void edit(String key,String category){
        boolean add=key.isEmpty();
        LinearLayout p=a.box(false);a.pad(p,22,6,22,12);
        ScrollView wrap=new ScrollView(a);wrap.addView(p);
        Spinner direction=new Spinner(a);
        direction.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,new String[]{"支出","收入"}));
        direction.setSelection(key.startsWith("收入|")?1:0);
        if(add)a.fill(p,direction);
        else a.txt(p,key.substring(0,2)+"  ·  "+key.substring(3),16,a.ink,true);
        EditText name=add?a.input(p,"商户或备注全名",false):null;
        EditText value=a.input(p,"分类",false);
        value.setText(category);
        a.hint(p,"将用于同名且方向相同的未分类记录，不改动已有明确分类。");
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle("分类记忆").setView(wrap)
            .setNegativeButton("取消",null).setPositiveButton("保存",null);
        if(memory.containsKey(key)){
            builder.setNeutralButton("删除",(d,i)->new AlertDialog.Builder(a).setTitle("移除这条分类记忆？")
                .setMessage("相关记录将重新使用内置规则，已保存的流水不变。").setNegativeButton("取消",null)
                .setPositiveButton("移除",(b,j)->save(key,null)).show());
        }
        AlertDialog dialog=builder.create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String target=add?Categories.key("",name.getText().toString(),direction.getSelectedItemPosition()==1):key;
            String chosen=value.getText().toString().trim();
            if(target.isEmpty()){name.setError("请输入有效的商户或备注，不要包含敏感信息");return;}
            if(!CategoryMemory.valid(chosen)){value.setError("请填写 1 至 50 个字符的有效分类，退款单列");return;}
            if(add&&memory.containsKey(target)){name.setError("已有该记忆，请在列表中管理");return;}
            dialog.dismiss();
            save(target,chosen);
        });
    }

    private void save(String key,String category){
        a.run(Vault.IO,"更新分类记忆",()->{
            change(a.app,key,category);
            return category==null?"已移除分类记忆":"已记住分类";
        });
    }
}
