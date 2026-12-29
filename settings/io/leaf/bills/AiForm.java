package io.leaf.bills;

import android.app.AlertDialog;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.IOException;
import static io.leaf.bills.AiClient.*;

/** The dialog owns the draft so a ledger refresh cannot replace the fields. */
final class AiForm {
    private final Main a;
    private final AiAssist ai;

    AiForm(Main a,AiAssist ai){this.a=a;this.ai=ai;}

    void show(Config saved){
        LinearLayout p=a.box(false),fields=a.box(false);
        a.pad(p,20,10,20,4);
        p.setFocusableInTouchMode(true);
        ScrollView wrap=new ScrollView(a);wrap.addView(p);
        TextView note=a.label("每次调用前都会预览发送内容，确认后才发送。测试连接只用虚构样例。",13,a.green,true);
        note.setBackground(a.shape(a.mint,12));a.pad(note,12,10,12,10);
        a.fill(p,note);a.gap(p,14);a.fill(p,fields);
        CheckBox onlyUnknown=new CheckBox(a);
        onlyUnknown.setText("仅在本地未匹配时推荐");
        onlyUnknown.setTextColor(a.ink);onlyUnknown.setChecked(saved==null||saved.onlyUnknown);
        a.fill(p,onlyUnknown);

        class Draft {
            int provider=-1;
            EditText base,model,key;

            void choose(int next){
                if(provider==next)return;
                p.requestFocus();
                if(p.getWindowToken()!=null)
                    a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(p.getWindowToken(),0);
                if(key!=null)key.setText("");
                key=null;
                fields.removeAllViews();
                provider=next;
                LinearLayout tabs=a.box(true);a.fill(fields,tabs);
                String[] names={"DeepSeek","自定义 API","本地模型"};
                for(int id=0;id<names.length;id++){
                    final int index=id;
                    boolean active=id==provider;
                    if(id>0)a.gap(tabs,5);
                    TextView tab=a.button(names[id],active?a.green:a.bg,active?a.white:a.green,()->choose(index));
                    tab.setSelected(active);tab.setTextSize(13);a.pad(tab,2,8,2,8);a.weight(tabs,tab);
                }
                boolean same=saved!=null&&saved.provider==provider;
                boolean deep=provider==DEEPSEEK,local=provider==LOCAL;
                if(local)a.hint(fields,"请先启动 Ollama 等本地服务，并填写已安装的模型名称。无需 API Key。");
                if(provider==CUSTOM)a.hint(fields,"填写兼容 OpenAI 的 HTTPS 基址（含 /v1）或以 /chat/completions 结尾的完整地址。");
                base=a.input(fields,deep?"API 地址（固定）":"API 地址",false);
                base.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                base.setText(deep?DEEP_BASE:same?saved.base:local?ai.localBase():"");
                base.setEnabled(!deep);base.setHint(local?ai.localBase():"https://example.com/v1");
                model=a.input(fields,"模型名称",false);
                model.setText(same?saved.model:deep?DEEP_MODEL:local?LOCAL_MODEL:"");
                model.setHint(local?"填写已安装的模型名称":"填写服务商提供的模型名称");
                if(local)return;
                key=a.input(fields,"API Key",true);
                updateHint();
                if(deep)return;
                base.addTextChangedListener(new TextWatcher(){
                    public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                    public void onTextChanged(CharSequence s,int start,int before,int count){}
                    public void afterTextChanged(Editable s){
                        if(s==base.getText()){key.setText("");updateHint();}
                    }
                });
            }

            boolean reuse(){
                return provider!=LOCAL&&saved!=null&&provider==saved.provider&&!saved.key.isEmpty()
                    &&saved.base.contentEquals(base.getText());
            }

            void updateHint(){
                key.setHint(reuse()?"已保存，留空沿用":provider==DEEPSEEK?"请输入 DeepSeek API Key":"可选，无需密钥时留空");
            }

            void submit(AlertDialog dialog,boolean test){
                if(a.busy){a.toast("请等待上一项操作完成");return;}
                String token=key==null?"":key.getText().toString();
                if(token.isEmpty()&&reuse())token=saved.key;
                Config draft=new Config(provider,base.getText().toString().trim(),model.getText().toString().trim(),
                    token,true,onlyUnknown.isChecked());
                try{ai.validate(draft);}catch(IOException e){a.toast(e.getMessage());return;}
                if(test)ai.test(draft);
                else{dialog.dismiss();ai.save(draft);}
            }
        }
        Draft draft=new Draft();
        draft.choose(saved==null?DEEPSEEK:saved.provider);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("AI 连接设置").setView(wrap)
            .setNeutralButton("测试连接",null).setNegativeButton("取消",null).setPositiveButton("保存并启用",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->draft.submit(dialog,true));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->draft.submit(dialog,false));
    }
}
