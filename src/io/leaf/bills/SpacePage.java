package io.leaf.bills;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;
import java.io.ByteArrayInputStream;

/** A separate, lazy web surface. Never bind ledger objects or credentials to this view. */
final class SpacePage {
    private final Main a;
    private final LinearLayout pane;
    private final SharedPreferences prefs;
    private SpaceAddress site;
    private WebView web;
    private LinearLayout failure;
    private boolean editing,clearing;

    SpacePage(Main owner,LinearLayout root){
        a=owner;
        prefs=a.getSharedPreferences("space",Context.MODE_PRIVATE);
        pane=a.box(false);
        pane.setVisibility(View.GONE);
        root.addView(pane,new LinearLayout.LayoutParams(-1,0,1));
    }

    void setVisible(boolean visible){
        if(visible==(pane.getVisibility()==View.VISIBLE))return;
        pane.setVisibility(visible?View.VISIBLE:View.GONE);
        if(!visible){hideKeyboard();pause();return;}
        // Ledger reloads must not rebuild an open page or discard a partially edited address.
        if(pane.getChildCount()!=0){resume();return;}
        String saved=prefs.getString("url","");
        if(!saved.isEmpty()){
            try{site=SpaceAddress.parse(saved,"");}
            catch(IllegalArgumentException ex){a.toast("请重新填写空间网址");}
        }
        if(site==null)configure();else open();
    }

    void pause(){if(web!=null)web.onPause();}
    void resume(){if(web!=null&&failure==null&&pane.getVisibility()==View.VISIBLE)web.onResume();}
    private void hideKeyboard(){
        a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(pane.getWindowToken(),0);
    }
    void destroy(){
        if(web==null)return;
        WebView old=web;web=null;
        pane.removeView(old);
        old.destroy();
    }
    boolean back(){
        if(clearing)return true;
        if(editing&&site!=null){open();return true;}
        if(web!=null&&web.canGoBack()){reveal();web.goBack();return true;}
        return false;
    }

    private void configure(){
        hideKeyboard();
        if(web!=null)web.clearCache(true);
        destroy();
        pane.removeAllViews();
        failure=null;
        editing=true;
        ScrollView scroll=new ScrollView(a);
        LinearLayout body=a.box(false);
        body.setFocusableInTouchMode(true);
        a.pad(body,19,22,19,24);
        scroll.addView(body);
        pane.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        a.txt(body,"空间",27,a.ink,true);
        a.hint(body,"在这里打开自己的网页。青叶不会向网页提供账单、通知或同步信息。");
        a.gap(body,20);
        LinearLayout card=a.box(false);
        card.setBackground(a.shape(a.white,21));a.pad(card,17,17,17,17);a.fill(body,card);
        a.txt(card,"连接网页",18,a.ink,true);
        EditText address=a.input(card,"网页地址",false);
        address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setHint("http://192.0.2.10/board/");
        EditText port=a.input(card,"端口",false);
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        port.setHint("可选，例如 8080");
        if(site!=null){address.setText(site.address);port.setText(site.port);}
        a.hint(card,"可以粘贴带端口的完整网址，端口栏留空。省略协议时使用 HTTPS。");
        a.action(card,"保存并打开",()->{
            SpaceAddress next;
            try{next=SpaceAddress.parse(address.getText().toString(),port.getText().toString());}
            catch(IllegalArgumentException ex){a.toast(ex.getMessage());return;}
            if(next.cleartext&&(site==null||!site.allows(next.url))){
                new AlertDialog.Builder(a).setTitle("使用 HTTP 打开空间？")
                    .setMessage("将连接到 "+next.authority+"。网页内容和输入信息可能被窃听或篡改。仅在可信网络中继续，请勿输入敏感信息。")
                    .setNegativeButton("取消",null).setPositiveButton("继续打开",(d,i)->save(next)).show();
            }else save(next);
        });
        if(site!=null){
            a.gap(card,8);
            a.fill(card,a.button("取消修改",a.bg,a.green,this::open));
            a.gap(body,12);
            a.fill(body,a.button("清除空间配置",a.white,a.amber,()->
                new AlertDialog.Builder(a).setTitle("清除空间配置？")
                    .setMessage("移除本机保存的网址，并清理网页缓存、登录状态和站点存储。账本不受影响。")
                    .setNegativeButton("取消",null).setPositiveButton("清除",(d,i)->save(null)).show()));
        }
        a.hint(body,"网址仅保存在本机。请使用可信站点，不要在网址里填写密码或令牌。");
    }

    private void save(SpaceAddress next){
        if(clearing)return;
        if(site!=null&&next!=null&&site.allows(next.url)){apply(next);return;}
        // Cookie scope ignores ports. Wait for removal before a new site's first request.
        clearing=true;
        try{
            WebStorage.getInstance().deleteAllData();
            CookieManager.getInstance().removeAllCookies(removed->{
                clearing=false;
                if(a.alive())apply(next);
            });
        }catch(RuntimeException ex){
            clearing=false;
            if(next==null)apply(null);
            a.toast("系统 WebView 不可用，无法清理站点数据，请检查或更新后再连接。");
        }
    }

    private void apply(SpaceAddress next){
        site=next;
        prefs.edit().putString("url",next==null?null:next.url).apply();
        if(pane.getVisibility()!=View.VISIBLE)pane.removeAllViews();
        else if(next==null)configure();else open();
    }

    private void open(){
        if(clearing)return;
        hideKeyboard();
        destroy();pane.removeAllViews();
        failure=null;
        editing=false;
        LinearLayout bar=a.box(true),name=a.box(false);
        a.pad(bar,15,6,12,6);a.fill(pane,bar);a.weight(bar,name);
        a.txt(name,"空间",18,a.ink,true);
        TextView origin=a.label((site.cleartext?"HTTP · ":"HTTPS · ")+site.authority,12,site.cleartext?a.amber:a.sub,false);
        origin.setSingleLine(true);origin.setEllipsize(TextUtils.TruncateAt.MIDDLE);a.fill(name,origin);
        a.gap(bar,6);
        bar.addView(a.button(" 刷新 ",a.white,a.green,this::refresh));
        a.gap(bar,6);
        bar.addView(a.button(" 配置 ",a.mint,a.green,this::configure));
        ProgressBar progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        pane.addView(progress,new LinearLayout.LayoutParams(-1,a.d(3)));
        try{
            web=new WebView(a);
        }catch(RuntimeException ex){
            progress.setVisibility(View.GONE);
            problem("无法启动网页组件，请检查或更新 Android 系统 WebView。");
            return;
        }
        web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        web.setSaveEnabled(false);
        WebSettings settings=web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setGeolocationEnabled(false);
        settings.setDomStorageEnabled(true);
        settings.setJavaScriptEnabled(true);
        settings.setSupportMultipleWindows(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new Client(site,progress));
        pane.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        web.loadUrl(site.url);
    }

    private void reveal(){
        if(failure==null)return;
        pane.removeView(failure);failure=null;
        web.setVisibility(View.VISIBLE);resume();
    }

    private void refresh(){
        if(web==null){open();return;}
        reveal();web.reload();
    }

    private void problem(String message){
        if(failure!=null)return;
        if(web!=null){pause();web.setVisibility(View.GONE);}
        failure=a.box(false);a.pad(failure,19,28,19,16);a.fill(pane,failure);
        a.txt(failure,"网页暂时无法打开",20,a.ink,true);
        a.hint(failure,message);
        a.action(failure,"重新连接",this::refresh);
    }

    private final class Client extends WebViewClient {
        private final SpaceAddress allowed;
        private final ProgressBar progress;
        Client(SpaceAddress allowed,ProgressBar progress){this.allowed=allowed;this.progress=progress;}

        @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
            if(v!=web)return true;
            if(allowed.allows(r.getUrl().toString()))return false;
            if(r.isForMainFrame())a.toast("空间只允许打开已配置的站点和端口");
            return true;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
            // Runs off the UI thread. Also check POSTs, which skip shouldOverrideUrlLoading.
            String scheme=r.getUrl().getScheme();
            if(!r.isForMainFrame()&&("https".equals(scheme)||"data".equals(scheme)))return null;
            if(allowed.allows(r.getUrl().toString()))return null;
            return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",null,new ByteArrayInputStream(new byte[0]));
        }

        @Override public void onPageStarted(WebView v,String url,Bitmap icon){
            if(v!=web)return;
            if(!allowed.allows(url)){v.stopLoading();fail(v,"跳转地址超出空间范围，请配置最终网页地址。");return;}
            progress.setVisibility(View.VISIBLE);
        }
        @Override public void onPageFinished(WebView v,String url){
            if(v==web)progress.setVisibility(View.GONE);
        }
        @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
            if(r.isForMainFrame())fail(v,e.getErrorCode()==ERROR_FAILED_SSL_HANDSHAKE?
                "HTTPS 连接失败，请检查站点证书。":"请检查网址、端口、网络和网页服务是否正常。");
        }
        @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse response){
            if(r.isForMainFrame())fail(v,"服务器返回 HTTP "+response.getStatusCode()+"，请检查网页地址和访问权限。");
        }
        @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
            if(v==web){
                destroy();progress.setVisibility(View.GONE);
                problem("网页进程已退出，请重新连接。");
            }
            return true;
        }
        private void fail(WebView v,String message){
            if(v!=web)return;
            progress.setVisibility(View.GONE);
            problem(message);
        }
    }
}
