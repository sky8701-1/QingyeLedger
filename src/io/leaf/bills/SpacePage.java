package io.leaf.bills;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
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
    private ScrollView failure;
    private LinearLayout topBar;
    private View topDivider;
    private TextView barTitle, barOrigin;
    private ImageView backBtn, refreshBtn, configBtn;
    private ProgressBar progressBar;
    private EditText draftAddress, draftPort;
    private String lastFailureMessage;
    private boolean editing, clearing;

    SpacePage(Main owner, ViewGroup root) {
        a = owner;
        prefs = a.getSharedPreferences("space", Context.MODE_PRIVATE);
        pane = a.box(false);
        pane.setBackgroundColor(a.t.bg);
        pane.setVisibility(View.GONE);
        root.addView(pane, new ViewGroup.LayoutParams(-1, -1));
    }

    void onThemeChanged() {
        pane.setBackgroundColor(a.t.bg);
        if (pane.getChildCount() == 0) return;
        if (web != null) {
            styleTopBar();
            if (failure != null && lastFailureMessage != null) {
                pane.removeView(failure);
                failure = null;
                problem(lastFailureMessage);
            }
            return;
        }
        if (editing) {
            String savedAddr = draftAddress != null ? draftAddress.getText().toString() : null;
            String savedPort = draftPort != null ? draftPort.getText().toString() : null;
            configure(savedAddr, savedPort);
        } else if (failure != null && lastFailureMessage != null) {
            pane.removeView(failure);
            failure = null;
            styleTopBar();
            problem(lastFailureMessage);
        }
    }

    void setVisible(boolean visible) {
        if (visible == (pane.getVisibility() == View.VISIBLE)) return;
        pane.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) { hideKeyboard(); pause(); return; }
        // Ledger reloads must not rebuild an open page or discard a partially edited address.
        if (pane.getChildCount() != 0) { resume(); return; }
        String saved = prefs.getString("url", "");
        if (!saved.isEmpty()) {
            try { site = SpaceAddress.parse(saved, ""); }
            catch (IllegalArgumentException ex) { a.toast("请重新填写空间网址"); }
        }
        if (site == null) configure(null, null); else open();
    }

    void pause() { if (web != null) web.onPause(); }
    void resume() { if (web != null && failure == null && pane.getVisibility() == View.VISIBLE) web.onResume(); }

    private void hideKeyboard() {
        a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(pane.getWindowToken(), 0);
    }

    void destroy() {
        if (web == null) return;
        WebView old = web;
        web = null;
        pane.removeView(old);
        old.destroy();
    }

    boolean back() {
        if (clearing) return true;
        if (editing && site != null) { open(); return true; }
        if (web != null && web.canGoBack()) { reveal(); web.goBack(); updateBackState(); return true; }
        return false;
    }

    private void configure() { configure(null, null); }

    private void configure(String keepAddr, String keepPort) {
        hideKeyboard();
        if (web != null) web.clearCache(true);
        destroy();
        pane.removeAllViews();
        topBar = null; topDivider = null; barTitle = null; barOrigin = null;
        backBtn = null; refreshBtn = null; configBtn = null; progressBar = null;
        failure = null; lastFailureMessage = null;
        editing = true;

        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = a.box(false);
        body.setFocusableInTouchMode(true);
        a.pad(body, 18, 18, 18, 28);
        scroll.addView(body);
        pane.addView(scroll, new LinearLayout.LayoutParams(-1, -1));

        a.txt(body, "空间", 25, a.t.ink, true);
        a.hint(body, "在这里打开自己的网页。青叶不会向网页提供账单、通知或同步信息。");
        a.gap(body, 18);

        LinearLayout card = Ui.card(a, body);
        a.txt(card, "连接网页", 17, a.t.ink, true);
        EditText address = Ui.input(a, card, "网页地址", false);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setHint("http://192.0.2.10/board/");
        EditText port = Ui.input(a, card, "端口", false);
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        port.setHint("可选，例如 8080");
        if (keepAddr != null) {
            address.setText(keepAddr);
            if (keepPort != null) port.setText(keepPort);
        } else if (site != null) {
            address.setText(site.address);
            port.setText(site.port);
        }
        draftAddress = address;
        draftPort = port;

        a.hint(card, "可以粘贴带端口的完整网址，端口栏留空。省略协议时使用 HTTPS。");
        a.action(card, "保存并打开", () -> {
            SpaceAddress next;
            try { next = SpaceAddress.parse(address.getText().toString(), port.getText().toString()); }
            catch (IllegalArgumentException ex) { a.toast(ex.getMessage()); return; }
            if (next.cleartext && (site == null || !site.allows(next.url))) {
                Ui.showDialog(a, Ui.dialogBuilder(a).setTitle("使用 HTTP 打开空间？")
                    .setMessage("将连接到 " + next.authority + "。网页内容和输入信息可能被窃听或篡改。仅在可信网络中继续，请勿输入敏感信息。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("继续打开", (d, i) -> save(next)), false);
            } else save(next);
        });
        if (site != null) {
            a.gap(card, 8);
            a.fill(card, Ui.btnOutline(a, "取消修改", a.t.ink, this::open));
            a.fill(body, Ui.btnDanger(a, "清除空间配置", () ->
                Ui.showDialog(a, Ui.dialogBuilder(a).setTitle("清除空间配置？")
                    .setMessage("移除本机保存的网址，并清理网页缓存、登录状态和站点存储。账本不受影响。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("清除", (d, i) -> save(null)), false)));
        }
        a.hint(body, "网址仅保存在本机。请使用可信站点，不要在网址里填写密码或令牌。");
    }

    private void save(SpaceAddress next) {
        if (clearing) return;
        if (site != null && next != null && site.allows(next.url)) { apply(next); return; }
        // Cookie scope ignores ports. Wait for removal before a new site's first request.
        clearing = true;
        try {
            WebStorage.getInstance().deleteAllData();
            CookieManager.getInstance().removeAllCookies(removed -> {
                clearing = false;
                if (a.alive()) apply(next);
            });
        } catch (RuntimeException ex) {
            clearing = false;
            if (next == null) apply(null);
            a.toast("系统 WebView 不可用，无法清理站点数据，请检查或更新后再连接。");
        }
    }

    private void apply(SpaceAddress next) {
        site = next;
        prefs.edit().putString("url", next == null ? null : next.url).apply();
        if (pane.getVisibility() != View.VISIBLE) pane.removeAllViews();
        else if (next == null) configure(null, null); else open();
    }

    private void styleTopBar() {
        if (topBar == null) return;
        topBar.setBackgroundColor(a.t.surface);
        if (topDivider != null) topDivider.setBackgroundColor(a.t.border);
        if (barTitle != null) barTitle.setTextColor(a.t.ink);
        if (barOrigin != null && site != null) barOrigin.setTextColor(site.cleartext ? a.t.warn : a.t.sub);
        if (backBtn != null) {
            backBtn.setImageDrawable(Icons.of(a, Icons.Kind.BACK, 18, a.t.ink));
            backBtn.setBackground(Ui.rippleRound(a, a.t.surfaceAlt, 18));
            updateBackState();
        }
        if (refreshBtn != null) {
            refreshBtn.setImageDrawable(Icons.of(a, Icons.Kind.REFRESH, 18, a.t.ink));
            refreshBtn.setBackground(Ui.rippleRound(a, a.t.surfaceAlt, 18));
        }
        if (configBtn != null) {
            configBtn.setImageDrawable(Icons.of(a, Icons.Kind.SLIDERS, 18, a.t.tintInk));
            configBtn.setBackground(Ui.rippleRound(a, a.t.tint, 18));
        }
        if (progressBar != null) {
            progressBar.setIndeterminateTintList(ColorStateList.valueOf(a.t.primary));
        }
    }

    private void updateBackState() {
        if (backBtn == null) return;
        boolean canBack = web != null && web.canGoBack();
        backBtn.setEnabled(canBack);
        backBtn.setAlpha(canBack ? 1f : 0.35f);
    }

    private void open() {
        if (clearing) return;
        hideKeyboard();
        destroy();
        pane.removeAllViews();
        failure = null; lastFailureMessage = null;
        draftAddress = null; draftPort = null;
        editing = false;

        topBar = a.box(true);
        topBar.setMinimumHeight(a.d(48));
        a.pad(topBar, 14, 6, 10, 6);
        a.fill(pane, topBar);

        LinearLayout name = a.box(false);
        a.weight(topBar, name);
        barTitle = a.label("空间", 16, a.t.ink, true);
        a.fill(name, barTitle);
        barOrigin = a.label((site.cleartext ? "HTTP · " : "HTTPS · ") + site.authority,
            11, site.cleartext ? a.t.warn : a.t.sub, false);
        barOrigin.setSingleLine(true);
        barOrigin.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        a.fill(name, barOrigin);

        a.gap(topBar, 6);
        backBtn = Ui.iconButton(a, Icons.Kind.BACK, a.t.surfaceAlt, a.t.ink, 0, "后退", () -> {
            if (web != null && web.canGoBack()) { reveal(); web.goBack(); updateBackState(); }
        });
        topBar.addView(backBtn, new LinearLayout.LayoutParams(a.d(36), a.d(36)));
        a.gap(topBar, 6);
        refreshBtn = Ui.iconButton(a, Icons.Kind.REFRESH, a.t.surfaceAlt, a.t.ink, 0, "刷新", this::refresh);
        topBar.addView(refreshBtn, new LinearLayout.LayoutParams(a.d(36), a.d(36)));
        a.gap(topBar, 6);
        configBtn = Ui.iconButton(a, Icons.Kind.SLIDERS, a.t.tint, a.t.tintInk, 0, "配置", this::configure);
        topBar.addView(configBtn, new LinearLayout.LayoutParams(a.d(36), a.d(36)));

        topDivider = new View(a);
        pane.addView(topDivider, new LinearLayout.LayoutParams(-1, Math.max(1, a.d(1))));

        progressBar = new ProgressBar(a.themed, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        pane.addView(progressBar, new LinearLayout.LayoutParams(-1, a.d(3)));
        styleTopBar();

        try {
            web = new WebView(a);
        } catch (RuntimeException ex) {
            progressBar.setVisibility(View.GONE);
            problem("无法启动网页组件，请检查或更新 Android 系统 WebView。");
            return;
        }
        web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        web.setSaveEnabled(false);
        WebSettings settings = web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setGeolocationEnabled(false);
        settings.setDomStorageEnabled(true);
        settings.setJavaScriptEnabled(true);
        settings.setSupportMultipleWindows(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setWebViewClient(new Client(site, progressBar));
        pane.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        web.loadUrl(site.url);
    }

    private void reveal() {
        if (failure == null) return;
        pane.removeView(failure);
        failure = null; lastFailureMessage = null;
        web.setVisibility(View.VISIBLE);
        resume();
    }

    private void refresh() {
        if (web == null) { open(); return; }
        reveal();
        web.reload();
    }

    private void problem(String message) {
        if (failure != null) return;
        lastFailureMessage = message;
        if (web != null) { pause(); web.setVisibility(View.GONE); }
        failure = new ScrollView(a);
        failure.setFillViewport(true);
        failure.setVerticalScrollBarEnabled(false);
        LinearLayout body = a.box(false);
        a.pad(body, 18, 24, 18, 24);
        LinearLayout card = Ui.emptyCard(a, body, "网页暂时无法打开", message);
        a.action(card, "重新连接", this::refresh);
        a.gap(card, 8);
        a.fill(card, Ui.btnOutline(a, "修改配置", a.t.ink, this::configure));
        failure.addView(body, new ScrollView.LayoutParams(-1, -2));
        pane.addView(failure, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private final class Client extends WebViewClient {
        private final SpaceAddress allowed;
        private final ProgressBar progress;

        Client(SpaceAddress allowed, ProgressBar progress) {
            this.allowed = allowed;
            this.progress = progress;
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            if (v != web) return true;
            if (allowed.allows(r.getUrl().toString())) return false;
            if (r.isForMainFrame()) a.toast("空间只允许打开已配置的站点和端口");
            return true;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            // Runs off the UI thread. Also check POSTs, which skip shouldOverrideUrlLoading.
            String scheme = r.getUrl().getScheme();
            if (!r.isForMainFrame() && ("https".equals(scheme) || "data".equals(scheme))) return null;
            if (allowed.allows(r.getUrl().toString())) return null;
            return new WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", null, new ByteArrayInputStream(new byte[0]));
        }

        @Override public void onPageStarted(WebView v, String url, Bitmap icon) {
            if (v != web) return;
            if (!allowed.allows(url)) { v.stopLoading(); fail(v, "跳转地址超出空间范围，请配置最终网页地址。"); return; }
            progress.setVisibility(View.VISIBLE);
            updateBackState();
        }

        @Override public void onPageFinished(WebView v, String url) {
            if (v == web) {
                progress.setVisibility(View.GONE);
                updateBackState();
            }
        }

        @Override public void doUpdateVisitedHistory(WebView v, String url, boolean isReload) {
            if (v == web) updateBackState();
        }

        @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (r.isForMainFrame()) fail(v, e.getErrorCode() == ERROR_FAILED_SSL_HANDSHAKE
                ? "HTTPS 连接失败，请检查站点证书。" : "请检查网址、端口、网络和网页服务是否正常。");
        }

        @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse response) {
            if (r.isForMainFrame()) fail(v, "服务器返回 HTTP " + response.getStatusCode() + "，请检查网页地址和访问权限。");
        }

        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
            if (v == web) {
                destroy();
                progress.setVisibility(View.GONE);
                problem("网页进程已退出，请重新连接。");
            }
            return true;
        }

        private void fail(WebView v, String message) {
            if (v != web) return;
            progress.setVisibility(View.GONE);
            problem(message);
        }
    }
}
