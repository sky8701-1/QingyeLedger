package io.leaf.bills;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.*;

/** Shared by manual entry and notification review. Only save can persist a correction. */
final class CategoryEditor implements TextWatcher,AdapterView.OnItemSelectedListener {
    private final CategorySettings settings;
    private final Spinner kind;
    private final EditText note,category;
    private final CheckBox remember;
    private final TextView hint;
    private final TextView ai;
    private final String original;
    private final Book.Row previous;
    private final int linkColor,defaultColor;
    private String draft;
    private boolean writing;

    CategoryEditor(Main a,LinearLayout p,Spinner kind,EditText note,EditText category,Book.Row prev){
        this.settings=a.settings.categories;
        this.kind=kind;
        this.note=note;
        this.category=category;
        linkColor=a.green;defaultColor=a.sub;
        previous=prev;
        original=prev==null||prev.refund?"":prev.category;
        remember=new CheckBox(a);
        remember.setText("记住此分类");
        remember.setTextColor(a.ink);
        remember.setChecked(true);
        a.fill(p,remember);
        hint=a.label("",13,a.sub,false);
        a.fill(p,hint);
        ai=a.button("AI 推荐",a.mint,a.green,this::ask);
        a.fill(p,ai);
        note.addTextChangedListener(this);
        category.addTextChangedListener(this);
        kind.setOnItemSelectedListener(this);
        update();
    }

    public void beforeTextChanged(CharSequence s,int start,int count,int after){}
    public void onTextChanged(CharSequence s,int start,int before,int count){}
    public void afterTextChanged(Editable s){
        if(writing)return;
        // Even an intentionally cleared field is a user choice. Keep it across a refund switch.
        if(s==category.getText())draft=s.toString();
        update();
    }
    public void onItemSelected(AdapterView<?> parent,View view,int position,long id){update();}
    public void onNothingSelected(AdapterView<?> parent){update();}

    private void update(){
        int index=kind.getSelectedItemPosition();
        boolean ordinary=index==0||index==1;
        category.setEnabled(ordinary);
        String value=draft==null?original:draft;
        String tip="";
        hint.setOnClickListener(null);
        hint.setClickable(false);
        if(index==2)value="退款";
        else if(ordinary&&settings.enabled()&&draft==null&&Categories.generic(original)){
            String memo=note.getText().toString().trim();
            String suggestion=memo.length()>240?"":settings.classifier.suggest("",memo,index==1);
            if(!suggestion.isEmpty()){
                if(keepOriginal(index)){
                    tip="推荐「"+suggestion+"」  ·  点此采用";
                    hint.setOnClickListener(v->category.setText(suggestion));
                }else{
                    value=suggestion;
                    tip="已按备注推荐分类，可直接修改。";
                }
            }else if(memo.isEmpty())tip="填写商户或备注即可推荐分类。";
        }
        if(!value.contentEquals(category.getText())){
            writing=true;
            try{category.setText(value);}finally{writing=false;}
        }
        boolean offer=!key().isEmpty();
        remember.setVisibility(offer?View.VISIBLE:View.GONE);
        if(offer)tip="仅在本机用于同名商户或相同备注，收入与支出分开。";
        hint.setText(tip);
        hint.setVisibility(tip.isEmpty()?View.GONE:View.VISIBLE);
        hint.setTextColor(hint.isClickable()?linkColor:defaultColor);
        ai.setVisibility(canAsk(index)?View.VISIBLE:View.GONE);
    }

    private boolean canAsk(int index){
        if(!settings.ai.active()||index<0||index>1||draft!=null&&!draft.trim().isEmpty())return false;
        String memo=note.getText().toString().trim();
        return memo.length()<=240&&settings.classifier.allowAi(original,"",memo,index==1,settings.ai.saved.onlyUnknown);
    }

    private void ask(){
        int index=kind.getSelectedItemPosition();
        if(!canAsk(index))return;
        String memo=note.getText().toString().trim();
        settings.ai.request("",memo,index==1,chosen->{
            if(ai.isShown()&&index==kind.getSelectedItemPosition()&&canAsk(index)
                    &&memo.equals(note.getText().toString().trim()))category.setText(chosen);
        });
    }

    // A display-only recommendation must not change a synced row on an amount/date edit.
    private boolean keepOriginal(int index){
        return previous!=null&&draft==null&&index==(previous.refund?2:previous.income?1:0);
    }

    String value(int index){
        if(keepOriginal(index))return previous.category;
        if(index==2)return "退款";
        String chosen=category.getText().toString().trim();
        return chosen.isEmpty()?"其他":chosen;
    }

    private String key(){
        int index=kind.getSelectedItemPosition();
        if(draft==null||index<0||index>1||!settings.enabled()||settings.failed)return "";
        String chosen=draft.trim(),memo=note.getText().toString().trim();
        if(chosen.equals(original)||!CategoryMemory.valid(chosen)||memo.length()>240)return "";
        String key=Categories.key("",memo,index==1);
        return Rules.sensitive(key)?"":key;
    }

    String memoryKey(){
        return remember.isShown()&&remember.isChecked()?key():"";
    }
}
