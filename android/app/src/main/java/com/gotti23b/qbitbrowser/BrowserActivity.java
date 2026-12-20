package com.gotti23b.qbitbrowser;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.HttpAuthHandler;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.ProfileStore;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** QBIT Browser: pestañas, barra de direcciones, menú y todo lo que pasa dentro de cada página. */
public class BrowserActivity extends Activity {
    static final String INCOGNITO_PROFILE = "qbit-incognito";
    private static final int REQ_FILE = 11, REQ_ENTRY = 12, REQ_PERMS = 13, REQ_DOWNLOAD_PERM = 14, REQ_ROLE = 15;
    private static final String DESKTOP_UA_TEMPLATE = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/%s Safari/537.36";

    final List<BrowserTab> tabs = new ArrayList<>();
    BrowserTab current;

    private FrameLayout content, fullscreen;
    private EditText address, findInput;
    private TextView tabsButton, findCount;
    private ProgressBar progress;
    private View chrome, findBar;
    private WebViewAssetLoader assets;
    private String mobileUserAgent, desktopUserAgent;

    private ValueCallback<Uri[]> fileCallback;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private Runnable afterPermissions;
    private PermissionRequest pendingWebPermission;
    private Runnable pendingDownload;

    /** Pantalla visible ahora (la usan las pruebas). */
    static volatile BrowserActivity visible;

    // ── Ciclo de vida ──────────────────────────────────────────────────
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_browser);
        content = findViewById(R.id.content);
        fullscreen = findViewById(R.id.fullscreen);
        chrome = findViewById(R.id.chrome);
        address = findViewById(R.id.address);
        tabsButton = findViewById(R.id.btnTabs);
        progress = findViewById(R.id.progress);
        findBar = findViewById(R.id.findBar);
        findInput = findViewById(R.id.findInput);
        findCount = findViewById(R.id.findCount);
        assets = new WebViewAssetLoader.Builder().setDomain(Urls.ASSET_HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this)).build();
        mobileUserAgent = cleanUserAgent(WebSettings.getDefaultUserAgent(this));
        desktopUserAgent = String.format(DESKTOP_UA_TEMPLATE, chromeVersion(mobileUserAgent));
        tabsButton.setBackgroundResource(R.drawable.tabs_bg);
        tabsButton.setTextColor(getColor(R.color.text));
        tabsButton.setTextSize(13);
        tabsButton.setTypeface(tabsButton.getTypeface(), android.graphics.Typeface.BOLD);
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) tabsButton.getLayoutParams();
        lp.width = dp(26); lp.height = dp(26); lp.setMarginStart(dp(10)); lp.setMarginEnd(dp(6));
        tabsButton.setLayoutParams(lp);

        bindToolbar();
        bindFindBar();
        List<String> saved = Store.sessionUrls(this);
        if (!handleIntent(getIntent())) {
            if (saved.isEmpty()) newTab(homeUrl(), false, true);
            else {
                for (String u : saved) newTab(u, false, false);
                selectTab(tabs.get(Math.min(Math.max(Store.sessionActive(this), 0), tabs.size() - 1)));
            }
        } else if (!saved.isEmpty() && tabs.size() == 1) {
            // Abrió con un vínculo: se recuperan también las pestañas anteriores (detrás de la nueva).
            BrowserTab opened = tabs.get(0);
            for (String u : saved) newTab(u, false, false);
            selectTab(opened);
        }
        Updater.checkAutomatically(this);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = this;
        for (BrowserTab t : tabs) t.web.onResume();
    }

    @Override protected void onPause() {
        saveSession();
        CookieManager.getInstance().flush();
        if (visible == this) visible = null;
        // Solo la pestaña visible se pausa: el resto ya no reproduce; los temporizadores siguen
        // (QBIT puede estar esperando una respuesta de la IA en segundo plano).
        if (current != null && customView == null) current.web.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        for (BrowserTab t : tabs) { content.removeView(t.web); t.web.destroy(); }
        tabs.clear();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (customView != null) { hideCustomView(); return; }
        if (findBar.getVisibility() == View.VISIBLE) { closeFind(); return; }
        if (current != null && current.web.canGoBack()) { current.web.goBack(); return; }
        if (current != null && tabs.size() > 1) { closeTab(current); return; }
        moveTaskToBack(true);
    }

    // ── Vínculos que llegan desde otras apps ────────────────────────────
    private boolean handleIntent(Intent intent) {
        if (intent == null) return false;
        String action = intent.getAction();
        String target = null;
        if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null) target = intent.getDataString();
        else if (Intent.ACTION_WEB_SEARCH.equals(action)) {
            String q = intent.getStringExtra("query");
            if (q != null) target = Urls.resolve(q, Store.searchEngine(this));
        } else if (Intent.ACTION_SEND.equals(action)) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (text != null) target = Urls.resolve(text, Store.searchEngine(this));
        }
        if (target == null) return false;
        String scheme = Uri.parse(target).getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) return false;
        intent.setAction(Intent.ACTION_MAIN); // que una recreación no la vuelva a abrir
        newTab(target, false, true);
        return true;
    }

    // ── Pestañas ───────────────────────────────────────────────────────
    BrowserTab newTab(String url, boolean incognito, boolean select) {
        WebView web = createWebView(incognito);
        BrowserTab tab = new BrowserTab(web, incognito);
        tab.desktop = Store.desktopByDefault(this);
        configure(tab);
        tabs.add(tab);
        web.setVisibility(View.GONE);
        content.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (url != null) { tab.url = url; web.loadUrl(url); }
        if (select || current == null) selectTab(tab);
        updateTabCount();
        return tab;
    }

    void selectTab(BrowserTab tab) {
        if (current != null && current != tab) { current.web.setVisibility(View.GONE); current.web.onPause(); }
        current = tab;
        tab.web.setVisibility(View.VISIBLE);
        tab.web.onResume();
        tab.web.requestFocus();
        closeFind();
        refreshChrome();
    }

    void closeTab(BrowserTab tab) {
        int index = tabs.indexOf(tab);
        if (index < 0) return;
        tabs.remove(index);
        content.removeView(tab.web);
        tab.web.stopLoading();
        tab.web.destroy();
        if (tab.incognito && !hasIncognito()) clearIncognitoData();
        if (tabs.isEmpty()) { current = null; newTab(homeUrl(), false, true); return; }
        if (tab == current) { current = null; selectTab(tabs.get(Math.max(0, index - 1))); }
        updateTabCount();
        saveSession();
    }

    private boolean hasIncognito() {
        for (BrowserTab t : tabs) if (t.incognito) return true;
        return false;
    }

    static boolean incognitoSupported() { return WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE); }

    private void clearIncognitoData() {
        if (!incognitoSupported()) return;
        try {
            androidx.webkit.Profile p = ProfileStore.getInstance().getOrCreateProfile(INCOGNITO_PROFILE);
            p.getCookieManager().removeAllCookies(null);
            p.getWebStorage().deleteAllData();
        } catch (Exception ignored) { }
    }

    private void updateTabCount() {
        int n = tabs.size();
        tabsButton.setText(n > 99 ? ":D" : String.valueOf(n));
    }

    private void saveSession() {
        List<String> urls = new ArrayList<>();
        int active = 0;
        for (BrowserTab t : tabs) {
            if (t.incognito) continue;
            String u = t.web.getUrl() != null ? t.web.getUrl() : t.url;
            if (u == null || u.isEmpty() || u.startsWith("data:")) u = homeUrl();
            if (t == current) active = urls.size();
            urls.add(u);
        }
        Store.saveSession(this, urls, active);
    }

    String homeUrl() {
        String custom = Store.homePage(this);
        if (!custom.isEmpty()) return Urls.resolve(custom, Store.searchEngine(this));
        return homePageWithShortcuts();
    }

    /** Página de inicio de QBIT con el buscador elegido y los favoritos como accesos. */
    String homePageWithShortcuts() {
        try {
            JSONArray shortcuts = new JSONArray();
            List<Store.Entry> marks = Store.bookmarks(this);
            for (int i = 0; i < Math.min(8, marks.size()); i++) shortcuts.put(new JSONObject().put("t", marks.get(i).title).put("u", marks.get(i).url));
            return Urls.HOME + "?engine=" + Store.searchEngine(this) + "&s=" + URLEncoder.encode(shortcuts.toString(), StandardCharsets.UTF_8.name());
        } catch (Exception e) { return Urls.HOME; }
    }

    // ── WebView ────────────────────────────────────────────────────────
    @SuppressLint("SetJavaScriptEnabled")
    private WebView createWebView(boolean incognito) {
        WebView web = new WebView(this);
        if (incognito && incognitoSupported()) WebViewCompat.setProfile(web, INCOGNITO_PROFILE);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(Store.javaScript(this));
        s.setDomStorageEnabled(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, true);
        // Navegador común: sin el encabezado X-Requested-With con el nombre de la app.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, Collections.emptySet());
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setBackgroundColor(getColor(R.color.bg));
        return web;
    }

    private void configure(BrowserTab tab) {
        WebView web = tab.web;
        web.getSettings().setUserAgentString(tab.desktop ? desktopUserAgent : mobileUserAgent);
        web.setWebViewClient(new TabClient(tab));
        web.setWebChromeClient(new TabChrome(tab));
        web.setDownloadListener((url, userAgent, disposition, mime, length) -> startDownload(tab, url, userAgent, disposition, mime));
        web.setFindListener((active, total, done) -> {
            if (tab == current) findCount.setText(total == 0 ? "0/0" : (active + 1) + "/" + total);
        });
    }

    /** Agente de usuario de Chrome para Android, sin las marcas de WebView ("wv", "Version/4.0"). */
    static String cleanUserAgent(String ua) {
        return ua.replace("; wv)", ")").replaceAll(" Version/\\d+(\\.\\d+)*", "");
    }
    static String chromeVersion(String ua) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/([\\d.]+)").matcher(ua);
        return m.find() ? m.group(1) : "131.0.0.0";
    }

    private final class TabClient extends WebViewClient {
        private final BrowserTab tab;
        TabClient(BrowserTab tab) { this.tab = tab; }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            return assets.shouldInterceptRequest(request.getUrl());
        }

        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (scheme.equals("http") || scheme.equals("https") || scheme.equals("about") || scheme.equals("data") || scheme.equals("blob") || scheme.equals("javascript")) return false;
            // Otros esquemas abren apps (teléfono, mail, mapas, Play Store…), solo si la persona tocó algo.
            if (request.isForMainFrame() && (request.hasGesture() || request.isRedirect())) openExternal(view, uri.toString());
            return true;
        }

        @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
            tab.url = url;
            tab.icon = favicon;
            tab.progress = 5;
            if (tab == current) refreshChrome();
        }

        @Override public void onPageFinished(WebView view, String url) {
            tab.url = url;
            tab.progress = 100;
            if (!tab.incognito) Store.updateHistoryTitle(BrowserActivity.this, url, view.getTitle());
            if (tab == current) refreshChrome();
        }

        // Cada navegación (también atrás/adelante, que Android puede traer de memoria sin recargar) va al historial.
        @Override public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            tab.url = url;
            if (!isReload && !tab.incognito && !Urls.isHome(url) && !url.startsWith("data:")) Store.addHistory(BrowserActivity.this, view.getTitle(), url);
            if (tab == current) refreshChrome();
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (!request.isForMainFrame()) return;
            String failing = request.getUrl().toString();
            showErrorPage(view, failing, describeError(error.getErrorCode(), String.valueOf(error.getDescription())));
        }

        @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            new AlertDialog.Builder(BrowserActivity.this)
                    .setTitle("La conexión no es privada")
                    .setMessage("El certificado de " + Urls.host(error.getUrl()) + " no es válido. Alguien podría estar intentando robar tus datos. ¿Querés continuar igual?")
                    .setPositiveButton("Volver (recomendado)", (d, w) -> handler.cancel())
                    .setNegativeButton("Continuar", (d, w) -> handler.proceed())
                    .setOnCancelListener(d -> handler.cancel())
                    .show();
        }

        @Override public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler, String host, String realm) {
            LinearLayout box = new LinearLayout(BrowserActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(20), dp(8), dp(20), 0);
            EditText user = new EditText(BrowserActivity.this); user.setHint("Usuario");
            EditText pass = new EditText(BrowserActivity.this); pass.setHint("Contraseña");
            pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            box.addView(user); box.addView(pass);
            new AlertDialog.Builder(BrowserActivity.this).setTitle("Iniciar sesión en " + host).setView(box)
                    .setPositiveButton("Entrar", (d, w) -> handler.proceed(user.getText().toString(), pass.getText().toString()))
                    .setNegativeButton("Cancelar", (d, w) -> handler.cancel())
                    .setOnCancelListener(d -> handler.cancel()).show();
        }

        @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            // La página se cerró sola: se reemplaza la WebView de esa pestaña por una nueva.
            int index = tabs.indexOf(tab);
            String url = tab.url;
            boolean wasCurrent = tab == current;
            content.removeView(view);
            view.destroy();
            if (index < 0) return true;
            tabs.remove(index);
            BrowserTab fresh = newTab(null, tab.incognito, false);
            tabs.remove(fresh);
            tabs.add(index, fresh);
            showErrorPage(fresh.web, url, "La página dejó de funcionar. Tocá Reintentar para volver a cargarla.");
            if (wasCurrent) { current = null; selectTab(fresh); }
            return true;
        }
    }

    private final class TabChrome extends WebChromeClient {
        private final BrowserTab tab;
        TabChrome(BrowserTab tab) { this.tab = tab; }

        @Override public void onProgressChanged(WebView view, int newProgress) {
            tab.progress = newProgress;
            if (tab == current) refreshProgress();
        }
        @Override public void onReceivedTitle(WebView view, String title) {
            tab.title = title;
            if (!tab.incognito) Store.updateHistoryTitle(BrowserActivity.this, view.getUrl(), title);
        }
        @Override public void onReceivedIcon(WebView view, Bitmap icon) { tab.icon = icon; }

        @Override public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
            if (!isUserGesture) { Toast.makeText(BrowserActivity.this, "Se bloqueó una ventana emergente", Toast.LENGTH_SHORT).show(); return false; }
            BrowserTab child = newTab(null, tab.incognito, true);
            WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
            transport.setWebView(child.web);
            resultMsg.sendToTarget();
            return true;
        }
        @Override public void onCloseWindow(WebView window) {
            for (BrowserTab t : new ArrayList<>(tabs)) if (t.web == window) closeTab(t);
        }

        @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            try {
                Intent intent = params.createIntent();
                if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(Intent.createChooser(intent, "Elegir archivo"), REQ_FILE);
                return true;
            } catch (ActivityNotFoundException e) {
                fileCallback = null;
                Toast.makeText(BrowserActivity.this, "No hay una app para elegir archivos", Toast.LENGTH_SHORT).show();
                return false;
            }
        }

        @Override public void onPermissionRequest(PermissionRequest request) {
            List<String> needed = new ArrayList<>();
            List<String> granted = new ArrayList<>();
            StringBuilder what = new StringBuilder();
            for (String r : request.getResources()) {
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) { needed.add(Manifest.permission.CAMERA); granted.add(r); what.append(what.length() > 0 ? " y " : "").append("la cámara"); }
                else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) { needed.add(Manifest.permission.RECORD_AUDIO); granted.add(r); what.append(what.length() > 0 ? " y " : "").append("el micrófono"); }
                else if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(r)) granted.add(r);
            }
            if (needed.isEmpty()) { if (granted.isEmpty()) request.deny(); else request.grant(granted.toArray(new String[0])); return; }
            new AlertDialog.Builder(BrowserActivity.this)
                    .setTitle(Urls.host(request.getOrigin().toString()))
                    .setMessage("Quiere usar " + what + ".")
                    .setPositiveButton("Permitir", (d, w) -> withPermissions(needed.toArray(new String[0]), () -> request.grant(granted.toArray(new String[0])), request::deny))
                    .setNegativeButton("Bloquear", (d, w) -> request.deny())
                    .setOnCancelListener(d -> request.deny())
                    .show();
        }

        @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
            new AlertDialog.Builder(BrowserActivity.this)
                    .setTitle(Urls.host(origin))
                    .setMessage("Quiere saber tu ubicación.")
                    .setPositiveButton("Permitir", (d, w) -> withPermissions(new String[] { Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION },
                            () -> callback.invoke(origin, true, false), () -> callback.invoke(origin, false, false)))
                    .setNegativeButton("Bloquear", (d, w) -> callback.invoke(origin, false, false))
                    .setOnCancelListener(d -> callback.invoke(origin, false, false))
                    .show();
        }

        @Override public void onShowCustomView(View view, CustomViewCallback callback) {
            if (customView != null) { callback.onCustomViewHidden(); return; }
            customView = view;
            customViewCallback = callback;
            fullscreen.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
            fullscreen.setVisibility(View.VISIBLE);
            chrome.setVisibility(View.GONE);
            setSystemBarsHidden(true);
        }
        @Override public void onHideCustomView() { hideCustomView(); }
    }

    private void hideCustomView() {
        if (customView == null) return;
        fullscreen.removeView(customView);
        fullscreen.setVisibility(View.GONE);
        chrome.setVisibility(View.VISIBLE);
        setSystemBarsHidden(false);
        customView = null;
        if (customViewCallback != null) customViewCallback.onCustomViewHidden();
        customViewCallback = null;
    }

    private void setSystemBarsHidden(boolean hidden) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            if (hidden) { c.hide(WindowInsets.Type.systemBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
            else c.show(WindowInsets.Type.systemBars());
        } else {
            getWindow().getDecorView().setSystemUiVisibility(hidden ? (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY) : 0);
        }
    }

    private void showErrorPage(WebView web, String failing, String reason) {
        String safeUrl = escape(failing), safeReason = escape(reason);
        String html = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><style>body{font-family:sans-serif;background:#07111f;color:#e6f1f8;padding:48px 24px;}"
                + "h1{font-size:22px}p{color:#8ca3b5;line-height:1.5;word-break:break-all}button{margin-top:18px;background:#22d3ee;color:#07111f;border:0;border-radius:20px;padding:12px 22px;font-size:15px;font-weight:bold}</style>"
                + "<h1>No se puede abrir la página</h1><p>" + safeReason + "</p><p>" + safeUrl + "</p><button onclick='location.replace(" + jsString(failing).replace("'", "\\u0027") + ")'>Reintentar</button>";
        web.loadDataWithBaseURL(failing, html, "text/html", "utf-8", failing);
    }

    private static String describeError(int code, String fallback) {
        switch (code) {
            case WebViewClient.ERROR_HOST_LOOKUP: return "No se encontró el sitio. Revisá la dirección o tu conexión a internet.";
            case WebViewClient.ERROR_CONNECT: return "No se pudo conectar con el sitio.";
            case WebViewClient.ERROR_TIMEOUT: return "El sitio tardó demasiado en responder.";
            case WebViewClient.ERROR_UNSUPPORTED_SCHEME: return "Esta dirección no se puede abrir en el navegador.";
            case WebViewClient.ERROR_FAILED_SSL_HANDSHAKE: return "No se pudo establecer una conexión segura.";
            default: return fallback;
        }
    }

    private void openExternal(WebView view, String url) {
        try {
            Intent intent;
            if (url.startsWith("intent:")) {
                intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                intent.setComponent(null);
                intent.setSelector(null);
                String fallback = intent.getStringExtra("browser_fallback_url");
                if (getPackageManager().resolveActivity(intent, 0) == null && fallback != null && URLUtil.isNetworkUrl(fallback)) { view.loadUrl(fallback); return; }
            } else intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "No hay una app para abrir este vínculo", Toast.LENGTH_SHORT).show();
        }
    }

    // ── Barra de direcciones y menú ────────────────────────────────────
    private void bindToolbar() {
        address.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_GO || enter) { navigate(address.getText().toString()); return true; }
            return false;
        });
        address.setOnFocusChangeListener((v, hasFocus) -> { if (!hasFocus) refreshChrome(); });
        findViewById(R.id.btnHome).setOnClickListener(v -> { if (current != null) current.web.loadUrl(homeUrl()); });
        tabsButton.setOnClickListener(v -> showTabs());
        findViewById(R.id.btnMenu).setOnClickListener(this::showMenu);
    }

    void navigate(String input) {
        String url = Urls.resolve(input, Store.searchEngine(this));
        hideKeyboard();
        address.clearFocus();
        if (current == null) { newTab(url, false, true); return; }
        String scheme = Uri.parse(url).getScheme();
        if (scheme != null && !scheme.matches("(?i)https?|about|data|file|content")) { openExternal(current.web, url); return; }
        current.url = url;
        current.web.loadUrl(url);
        current.web.requestFocus();
        refreshChrome();
    }

    private void refreshChrome() {
        if (current == null) return;
        if (!address.hasFocus()) address.setText(Urls.display(current.web.getUrl() != null ? current.web.getUrl() : current.url));
        address.setHint(current.incognito ? "Incógnito · " + getString(R.string.address_hint) : getString(R.string.address_hint));
        findViewById(R.id.toolbar).setBackgroundColor(current.incognito ? 0xFF1B1230 : getColor(R.color.bar));
        refreshProgress();
        updateTabCount();
    }

    private void refreshProgress() {
        if (current == null) return;
        int p = current.progress;
        progress.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
        progress.setProgress(p);
    }

    private void showMenu(View anchor) {
        if (current == null) return;
        PopupMenu popup = new PopupMenu(this, anchor);
        Menu m = popup.getMenu();
        String url = current.web.getUrl() == null ? "" : current.web.getUrl();
        boolean web = url.startsWith("http");
        m.add(0, 1, 0, "Nueva pestaña");
        if (incognitoSupported()) m.add(0, 2, 0, "Nueva pestaña de incógnito");
        m.add(0, 3, 0, "Atrás").setEnabled(current.web.canGoBack());
        m.add(0, 4, 0, "Adelante").setEnabled(current.web.canGoForward());
        m.add(0, 5, 0, current.progress < 100 ? "Detener" : "Recargar");
        m.add(0, 6, 0, Store.isBookmarked(this, url) ? "Quitar de favoritos" : "Agregar a favoritos").setEnabled(web);
        m.add(0, 7, 0, "Favoritos");
        m.add(0, 8, 0, "Historial");
        m.add(0, 9, 0, "Descargas");
        m.add(0, 10, 0, "Compartir").setEnabled(web);
        m.add(0, 11, 0, "Buscar en la página").setEnabled(web);
        m.add(0, 12, 0, "Sitio de escritorio").setCheckable(true).setChecked(current.desktop);
        m.add(0, 13, 0, "Abrir en otra app").setEnabled(web);
        m.add(0, 14, 0, "IA de QBIT");
        m.add(0, 15, 0, "Configuración");
        popup.setOnMenuItemClickListener(item -> { onMenu(item.getItemId()); return true; });
        popup.show();
    }

    void onMenu(int id) {
        if (current == null) return;
        String url = current.web.getUrl() == null ? "" : current.web.getUrl();
        switch (id) {
            case 1: newTab(homeUrl(), false, true); break;
            case 2: newTab(homeUrl(), true, true); break;
            case 3: if (current.web.canGoBack()) current.web.goBack(); break;
            case 4: if (current.web.canGoForward()) current.web.goForward(); break;
            case 5: if (current.progress < 100) current.web.stopLoading(); else current.web.reload(); break;
            case 6: {
                boolean saved = Store.toggleBookmark(this, current.web.getTitle(), url);
                Toast.makeText(this, saved ? "Guardado en favoritos" : "Quitado de favoritos", Toast.LENGTH_SHORT).show();
                break;
            }
            case 7: startActivityForResult(new Intent(this, EntriesActivity.class).putExtra("mode", "bookmarks"), REQ_ENTRY); break;
            case 8: startActivityForResult(new Intent(this, EntriesActivity.class).putExtra("mode", "history"), REQ_ENTRY); break;
            case 9: startActivity(new Intent(this, DownloadsActivity.class)); break;
            case 10: {
                Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_SUBJECT, current.web.getTitle());
                startActivity(Intent.createChooser(send, "Compartir"));
                break;
            }
            case 11: openFind(); break;
            case 12: {
                current.desktop = !current.desktop;
                current.web.getSettings().setUserAgentString(current.desktop ? desktopUserAgent : mobileUserAgent);
                current.web.reload();
                break;
            }
            case 13: {
                Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                startActivity(Intent.createChooser(view, "Abrir con"));
                break;
            }
            case 14: openAiProvider(); break;
            case 15: startActivity(new Intent(this, SettingsActivity.class)); break;
            default: break;
        }
    }

    /** Abre la IA elegida para iniciar sesión: la misma sesión la usa QBIT Android. */
    void openAiProvider() {
        AiEngine.Provider p = AiEngine.provider(Store.aiProvider(this));
        for (BrowserTab t : tabs) if (!t.incognito && p.matches(t.web.getUrl())) { selectTab(t); return; }
        newTab(p.url, false, true);
        Toast.makeText(this, "Iniciá sesión en " + p.name + ": QBIT Android va a usar esta sesión", Toast.LENGTH_LONG).show();
    }

    private void showTabs() {
        final List<BrowserTab> list = new ArrayList<>(tabs);
        ListView listView = new ListView(this);
        AlertDialog[] dialog = new AlertDialog[1];
        ArrayAdapter<BrowserTab> adapter = new ArrayAdapter<BrowserTab>(this, R.layout.item_row, list) {
            @Override public View getView(int position, View view, ViewGroup parent) {
                View row = view != null ? view : getLayoutInflater().inflate(R.layout.item_row, parent, false);
                BrowserTab t = list.get(position);
                ((TextView) row.findViewById(R.id.title)).setText((t == current ? "● " : "") + (t.incognito ? "🕶 " : "") + t.label());
                ((TextView) row.findViewById(R.id.subtitle)).setText(Urls.display(t.url));
                row.findViewById(R.id.action).setOnClickListener(v -> {
                    closeTab(t);
                    list.remove(t);
                    notifyDataSetChanged();
                    if (list.isEmpty() && dialog[0] != null) dialog[0].dismiss();
                });
                return row;
            }
        };
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, v, position, rowId) -> { selectTab(list.get(position)); dialog[0].dismiss(); });
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(tabs.size() + " pestañas").setView(listView)
                .setPositiveButton("Nueva pestaña", (d, w) -> newTab(homeUrl(), false, true))
                .setNeutralButton("Cerrar todas", (d, w) -> {
                    for (BrowserTab t : new ArrayList<>(tabs)) closeTab(t);
                });
        if (incognitoSupported()) b.setNegativeButton("Incógnito", (d, w) -> newTab(homeUrl(), true, true));
        dialog[0] = b.show();
    }

    // ── Buscar en la página ────────────────────────────────────────────
    private void bindFindBar() {
        findInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { if (current != null) current.web.findAllAsync(s.toString()); }
            @Override public void afterTextChanged(Editable s) { }
        });
        findInput.setOnEditorActionListener((v, a, e) -> { if (current != null) current.web.findNext(true); return true; });
        findViewById(R.id.findNext).setOnClickListener(v -> { if (current != null) current.web.findNext(true); });
        findViewById(R.id.findPrev).setOnClickListener(v -> { if (current != null) current.web.findNext(false); });
        findViewById(R.id.findClose).setOnClickListener(v -> closeFind());
    }
    void openFind() {
        findBar.setVisibility(View.VISIBLE);
        findInput.requestFocus();
        ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(findInput, 0);
    }
    void closeFind() {
        if (findBar.getVisibility() != View.VISIBLE) return;
        findBar.setVisibility(View.GONE);
        findInput.setText("");
        findCount.setText("");
        if (current != null) current.web.clearMatches();
        hideKeyboard();
    }

    // ── Descargas ──────────────────────────────────────────────────────
    private void startDownload(BrowserTab tab, String url, String userAgent, String disposition, String mime) {
        if (url.startsWith("blob:")) {
            Toast.makeText(this, "Este archivo lo genera la página y no se puede descargar desde acá.", Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDownload = () -> startDownload(tab, url, userAgent, disposition, mime);
            requestPermissions(new String[] { Manifest.permission.WRITE_EXTERNAL_STORAGE }, REQ_DOWNLOAD_PERM);
            return;
        }
        if (url.startsWith("data:")) { saveDataUrl(url, URLUtil.guessFileName(url, disposition, mime)); return; }
        String name = URLUtil.guessFileName(url, disposition, mime);
        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            String cookies = tab.incognito && incognitoSupported()
                    ? ProfileStore.getInstance().getOrCreateProfile(INCOGNITO_PROFILE).getCookieManager().getCookie(url)
                    : CookieManager.getInstance().getCookie(url);
            if (cookies != null) request.addRequestHeader("Cookie", cookies);
            request.addRequestHeader("User-Agent", userAgent);
            if (tab.web.getUrl() != null) request.addRequestHeader("Referer", tab.web.getUrl());
            request.setTitle(name);
            request.setDescription("QBIT Browser");
            if (mime != null && !mime.isEmpty()) request.setMimeType(mime);
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            long id = ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(request);
            Store.addDownload(this, id);
            Toast.makeText(this, "Descargando " + name, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo descargar: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Archivos "data:" (los arma la página): se guardan directo en Descargas. */
    private void saveDataUrl(String url, String name) {
        try {
            int comma = url.indexOf(',');
            String meta = url.substring(5, comma);
            String payload = url.substring(comma + 1);
            byte[] bytes = meta.endsWith(";base64") ? Base64.decode(payload, Base64.DEFAULT) : Uri.decode(payload).getBytes(StandardCharsets.UTF_8);
            String mime = meta.replace(";base64", "");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                android.content.ContentValues values = new android.content.ContentValues();
                values.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                if (!mime.isEmpty()) values.put(android.provider.MediaStore.Downloads.MIME_TYPE, mime);
                Uri item = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                try (OutputStream out = getContentResolver().openOutputStream(item)) { out.write(bytes); }
            } else {
                File file = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name);
                try (FileOutputStream out = new FileOutputStream(file)) { out.write(bytes); }
            }
            Toast.makeText(this, "Guardado en Descargas: " + name, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo guardar el archivo", Toast.LENGTH_SHORT).show();
        }
    }

    // ── Permisos y resultados ──────────────────────────────────────────
    private Runnable deniedPermissions;
    private void withPermissions(String[] permissions, Runnable granted, Runnable denied) {
        List<String> missing = new ArrayList<>();
        for (String p : permissions) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        if (missing.isEmpty()) { granted.run(); return; }
        afterPermissions = granted;
        deniedPermissions = denied;
        requestPermissions(missing.toArray(new String[0]), REQ_PERMS);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        boolean any = false;
        for (int r : results) if (r == PackageManager.PERMISSION_GRANTED) { any = true; break; }
        if (requestCode == REQ_PERMS) {
            Runnable next = any ? afterPermissions : deniedPermissions;
            afterPermissions = null; deniedPermissions = null;
            if (next != null) next.run();
        } else if (requestCode == REQ_DOWNLOAD_PERM) {
            Runnable next = pendingDownload;
            pendingDownload = null;
            if (any && next != null) next.run();
            else Toast.makeText(this, "Sin permiso no se puede guardar en Descargas", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE) {
            if (fileCallback != null) fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCallback = null;
        } else if (requestCode == REQ_ENTRY && resultCode == RESULT_OK && data != null) {
            String url = data.getStringExtra("url");
            if (url != null) { if (data.getBooleanExtra("newTab", false)) newTab(url, false, true); else navigate(url); }
        }
    }

    /** Pide a Android ser el navegador predeterminado (Android 10 o más nuevo), o abre los ajustes. */
    static void requestDefaultBrowser(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roles = activity.getSystemService(RoleManager.class);
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_BROWSER) && !roles.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER), REQ_ROLE);
                return;
            }
        }
        activity.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
    }
    static boolean isDefaultBrowser(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roles = context.getSystemService(RoleManager.class);
            return roles != null && roles.isRoleHeld(RoleManager.ROLE_BROWSER);
        }
        android.content.pm.ResolveInfo info = context.getPackageManager().resolveActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY);
        return info != null && context.getPackageName().equals(info.activityInfo.packageName);
    }

    // ── Utilidades ─────────────────────────────────────────────────────
    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus != null) ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(), 0);
    }
    int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
    static String jsString(String s) { return JSONObject.quote(s == null ? "" : s); }
}
