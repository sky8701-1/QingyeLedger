package io.leaf.bills;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import java.io.IOException;

final class SyncSettings {
    private final Main a;

    SyncSettings(Main owner){a=owner;}

    void section(){
        LinearLayout p=a.panel(a.white);
        a.txt(p,"云端同步",19,a.ink,true);
        if(!a.error.isEmpty()){
            a.hint(p,"暂时无法读取账本或连接设置。");
            a.action(p,"重新读取",()->a.refresh(true));
            return;
        }
        if(a.cfg==null){
            a.hint(p,"可连接坚果云、自定义 WebDAV 或旧版加密账本。");
        }else{
            String interval=a.prefs.getBoolean("frequent",false)?"约每 15 分钟":"约每 6 小时";
            a.hint(p,mode()+"  ·  "+(a.cfg.auto?interval:"手动同步"));
        }
        a.action(p,Page.SYNC_SETTINGS.title,()->a.go(Page.SYNC_SETTINGS));
    }

    private String mode(){
        if(!a.cfg.direct())return "旧版加密账本";
        return a.cfg.encrypted()?"加密 JSON 双向同步":"原 JSON 双向同步";
    }

    LinearLayout connectionPanel(){
        Dav.Settings cfg=a.cfg;
        LinearLayout p=a.panel(a.white);
        if(cfg==null){
            a.txt(p,"连接 JSON 账本",19,a.ink,true);
            a.hint(p,"默认使用坚果云，也可指定 WebDAV 目录。要让原记账系统直接读取，请选「不加密」。");
            a.action(p,"配置 WebDAV",this::jsonSetup);
            a.gap(p,8);
            a.fill(p,a.button("打开旧版 .bin 账本",a.bg,a.sub,this::openLegacy));
            return p;
        }
        a.txt(p,mode(),19,a.ink,true);
        a.hint(p,(cfg.nutstore()?"坚果云":"自定义 WebDAV")+"  ·  "+cfg.base+"\n"+cfg.filename());
        return p;
    }

    void show(){
        LinearLayout p=connectionPanel();
        Dav.Settings cfg=a.cfg;
        if(cfg==null)return;
        if(cfg.direct()){
            a.action(p,"修改连接设置",this::jsonSetup);
        }else{
            a.action(p,"旧版设置",()->setup(cfg.nutstore()));
            a.gap(p,8);
            a.fill(p,a.button("切换到 WebDAV JSON",a.mint,a.green,this::jsonSetup));
            a.hint(p,"旧版文件和本机流水都会保留。若旧文件有更新，请先到「云端同步」同步一次。");
        }
        a.gap(p,8);
        a.fill(p,a.button("断开连接",a.bg,a.amber,this::disconnect));

        p=a.panel(a.white);
        a.txt(p,"定时同步",17,a.ink,true);
        if(!cfg.auto){
            a.hint(p,cfg.direct()?"当前为手动同步，可在「修改连接设置」中开启定时同步。":"当前为手动同步，可在「旧版设置」中开启自动同步。");
            return;
        }
        CheckBox faster=new CheckBox(a);
        faster.setText("约每 15 分钟同步（会增加流量）");
        faster.setChecked(a.prefs.getBoolean("frequent",false));
        faster.setOnCheckedChangeListener((button,on)->{
            a.prefs.edit().putBoolean("frequent",on).apply();
            SyncJob.schedule(a.app,true);
        });
        a.fill(p,faster);
        a.hint(p,"未开启高频时约每 6 小时同步一次。省电策略可能推迟后台任务。");
    }

    private void openLegacy(){
        new AlertDialog.Builder(a).setTitle("旧版 qingye-v1.bin")
            .setItems(new String[]{"坚果云","自定义 WebDAV"},(dialog,i)->setup(i==0)).show();
    }

    private void disconnect(){
        new AlertDialog.Builder(a).setTitle("断开连接？")
            .setMessage("本机账本和云端文件都会保留。本机凭据、同步历史与上次同步前的快照将清除，请先导出所需备份。")
            .setNegativeButton("取消",null)
            .setPositiveButton("断开",(dialog,i)->a.run(Vault.NET,"正在断开",()->{
                Vault.config(a.app,null);
                return null;
            })).show();
    }

    private RadioGroup options(LinearLayout p,String first,String second,boolean useSecond){
        RadioGroup group=new RadioGroup(a);group.setOrientation(RadioGroup.HORIZONTAL);
        for(String s:new String[]{first,second}){
            RadioButton item=new RadioButton(a);item.setId(View.generateViewId());
            item.setText(s);item.setTextColor(a.ink);item.setTextSize(14);
            group.addView(item,new RadioGroup.LayoutParams(0,-2,1));
        }
        group.check(group.getChildAt(useSecond?1:0).getId());a.fill(p,group);
        return group;
    }

    private void jsonSetup(){
        final Dav.Settings old=a.cfg;
        boolean custom=old!=null&&!Dav.NUT_ROOT.equals(old.base)&&!(old.nutstore()&&!old.direct());
        LinearLayout p=a.box(false);a.pad(p,22,4,22,18);ScrollView wrap=new ScrollView(a);wrap.addView(p);
        a.txt(p,"服务提供商",13,a.sub,false);
        RadioGroup provider=options(p,"坚果云","自定义",custom);
        EditText addr=a.input(p,"WebDAV 目录地址",false);
        addr.setHint("https://example.org/dav/");
        addr.setText(custom?old.base:Dav.NUT_ROOT);addr.setEnabled(custom);
        EditText path=a.input(p,"JSON 文件路径 · 相对于上述目录",false);
        path.setHint("例如 账本/流水.json");
        if(old!=null&&old.direct())path.setText(old.path);
        EditText user=a.input(p,"WebDAV 用户名",false),password=a.input(p,"WebDAV 密码或应用密码",true);
        if(old!=null){
            user.setText(old.user);
            if(old.base.equals(addr.getText().toString()))password.setHint("同一地址及账号可留空沿用");
        }
        TextView providerHelp=a.label("",13,a.sub,false);a.fill(p,providerHelp);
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
        a.gap(p,14);a.txt(p,"云端文件",13,a.sub,false);
        RadioGroup mode=options(p,"不加密","加密",old!=null&&old.encrypted());
        TextView info=a.label("",13,a.sub,false);a.fill(p,info);
        LinearLayout secrets=a.box(false);a.fill(p,secrets);
        EditText key=a.input(secrets,"独立账本口令 · 至少 12 个字符",true),again=a.input(secrets,"再次输入口令",true);
        if(old!=null&&old.encrypted())key.setHint("原账号、地址及路径不变可留空");
        Runnable explain=()->{
            boolean on=mode.getCheckedRadioButtonId()==mode.getChildAt(1).getId();
            secrets.setVisibility(on?View.VISIBLE:View.GONE);
            info.setText(on?"自动追加 .enc。首次可从同名 JSON 建立加密副本，不删除原明文。之后只同步密文，原系统无法直接读取。口令遗失无法恢复。":
                "直接读写已有的明文 JSON，原系统可继续使用。请放在私有目录。两种模式均使用 HTTPS 传输。");
        };
        mode.setOnCheckedChangeListener((g,id)->explain.run());explain.run();
        CheckBox auto=new CheckBox(a);auto.setText("首次确认后开启定时同步");
        auto.setChecked(old!=null&&old.direct()&&old.auto);a.fill(p,auto);
        a.hint(p,"更换账号、目录、文件或加密模式后，需重新预览。测试读取不会保存设置或写入文件。");
        AlertDialog dlg=new AlertDialog.Builder(a).setTitle("WebDAV 连接").setView(wrap)
            .setNegativeButton("取消",null).setNeutralButton("测试读取",null).setPositiveButton("保存",null).create();
        dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dlg.show();
        View.OnClickListener apply=v->{
            try{
                boolean encrypted=mode.getCheckedRadioButtonId()==mode.getChildAt(1).getId();
                Dav.Settings next=Dav.Settings.form(old,addr.getText().toString(),path.getText().toString(),
                    user.getText().toString(),password.getText().toString(),encrypted,key.getText().toString(),
                    again.getText().toString(),auto.isChecked());
                boolean changed=old==null||!old.binding().equals(next.binding());
                if(v==dlg.getButton(AlertDialog.BUTTON_NEUTRAL)){
                    a.run(Vault.NET,"测试 WebDAV 读取",()->{
                        boolean linked=!changed&&Direct.State.load(next.binding(),Vault.read(a.app,"jsonbaseline")).linked;
                        String result=Direct.inspect(new Dav.Http(next),linked);
                        a.runOnUiThread(()->{if(a.alive())a.dialog("读取结果",next.filename()+"\n\n"+result);});
                        return null;
                    });
                    return;
                }
                Runnable save=()->{
                    dlg.dismiss();
                    a.run(Vault.NET,"保存 WebDAV 连接",()->{
                        Vault.config(a.app,next);
                        return "已保存，请到「云端同步」点「预览并同步」。";
                    });
                };
                if(!changed){save.run();return;}
                new AlertDialog.Builder(a).setTitle(encrypted?"连接加密副本？":"连接明文 JSON？")
                    .setMessage(next.base+"\n"+next.filename()+"\n\n"+
                        (encrypted?"密文与原 JSON 独立。已有明文仍会保留。":"同步会将手机流水写入明文文件，请确认目录仅供自己使用。")+
                        (old!=null&&old.direct()?"\n\n更换连接会清除本机同步历史与同步前快照。请先导出需要的备份。本机流水保留。":"")+
                        "\n\n首次预览确认前不会写入云端。")
                    .setNegativeButton("返回",null).setPositiveButton("保存",(dialog,i)->save.run()).show();
            }catch(Exception ex){a.toast(Vault.message(ex));}
        };
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(apply);
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(apply);
    }

    private void setup(boolean nut){
        LinearLayout p=a.box(false);a.pad(p,22,4,22,16);ScrollView wrap=new ScrollView(a);wrap.addView(p);
        if(nut)a.hint(p,"请使用坚果云「第三方应用管理」显示的账号和应用密码。首次同步建议只用这台手机。");
        EditText addr=a.input(p,nut?"坚果云目录（已预填）":"已存在的 HTTPS 文件夹地址",false);
        EditText user=a.input(p,nut?"坚果云账号":"WebDAV 用户名",false);
        EditText pass=a.input(p,nut?"坚果云应用密码":"网盘应用密码",true);
        EditText key=a.input(p,"独立账本口令 · 至少 12 个字符",true),again=a.input(p,"再次输入账本口令",true);
        addr.setHint("https://example.org/dav/ledger/");
        if(nut){addr.setText(Dav.NUTSTORE);addr.setFocusable(false);addr.setCursorVisible(false);addr.setKeyListener(null);}
        CheckBox auto=new CheckBox(a);auto.setText("开启自动同步（默认每 6 小时）");a.fill(p,auto);
        if(a.cfg!=null){
            addr.setText(a.cfg.base);user.setText(a.cfg.user);
            pass.setHint("留空沿用原应用密码");key.setHint("留空沿用原口令");
            auto.setChecked(a.cfg.auto);
        }
        a.hint(p,"初次设置请保管好账本口令。修改口令不能直接解密旧文件。如换网盘，请先断开旧连接。");
        AlertDialog dlg=new AlertDialog.Builder(a).setTitle(nut?"连接坚果云":"连接 WebDAV").setView(wrap)
            .setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                String password=pass.getText().toString(),secret=key.getText().toString();
                if(!secret.equals(again.getText().toString()))throw new IOException("两次账本口令不一致");
                if(a.cfg!=null){
                    if(!addr.getText().toString().trim().equals(a.cfg.base)||!user.getText().toString().trim().equals(a.cfg.user))
                        throw new IOException("更换地址或账号前，请先断开旧连接");
                    if(secret.isEmpty())secret=a.cfg.passphrase;
                    if(password.isEmpty())password=a.cfg.password;
                }
                Dav.Settings s=new Dav.Settings(addr.getText().toString(),user.getText().toString(),password,secret,auto.isChecked());
                if(nut&&!s.nutstore())throw new IOException("坚果云地址不正确，已停止保存");
                dlg.dismiss();
                a.run(Vault.NET,"正在保存",()->{
                    Vault.config(a.app,s);
                    return "配置已加密保存，请到「云端同步」点「同步旧版加密账本」验证。";
                });
            }catch(Exception ex){a.toast(Vault.message(ex));}
        });
    }
}
