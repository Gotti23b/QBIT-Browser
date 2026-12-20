package com.gotti23b.qbitbrowser;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * IA de QBIT dentro de QBIT Browser para Android. Es el mismo código que usa la extensión QBIT en
 * la PC (ai-provider.js, de Gotti23b/QBIT): abre la página de la IA elegida en una WebView propia
 * (con la sesión que la persona inició en el navegador), escribe la pregunta y lee la respuesta.
 * Todo corre en el hilo principal.
 */
public final class AiEngine {
    public interface Callback { void done(boolean ok, String answer, String provider, String error); }

    public static final class Provider {
        public final String key, name, url;
        final String[] origins;
        Provider(String key, String name, String url, String... origins) { this.key = key; this.name = name; this.url = url; this.origins = origins; }
        public boolean matches(String pageUrl) {
            if (pageUrl == null) return false;
            String origin = originOf(pageUrl);
            for (String o : origins) if (o.equals(origin)) return true;
            return false;
        }
    }

    public static final Map<String, Provider> PROVIDERS = new LinkedHashMap<>();
    static {
        add(new Provider("chatgpt", "ChatGPT", "https://chatgpt.com/", "https://chatgpt.com", "https://chat.openai.com"));
        add(new Provider("gemini", "Gemini", "https://gemini.google.com/app", "https://gemini.google.com"));
        add(new Provider("claude", "Claude", "https://claude.ai/new", "https://claude.ai"));
        add(new Provider("deepseek", "DeepSeek", "https://chat.deepseek.com/", "https://chat.deepseek.com"));
        add(new Provider("qwen", "Qwen", "https://chat.qwen.ai/", "https://chat.qwen.ai"));
        add(new Provider("meta", "Meta AI", "https://www.meta.ai/", "https://www.meta.ai", "https://meta.ai"));
        add(new Provider("arena", "Arena.ai", "https://arena.ai/", "https://arena.ai"));
    }
    private static void add(Provider p) { PROVIDERS.put(p.key, p); }
    public static Provider provider(String key) {
        Provider p = key == null ? null : PROVIDERS.get(key.toLowerCase());
        return p != null ? p : PROVIDERS.get("chatgpt");
    }

    /** Solo para pruebas: responde pedidos de la WebView de la IA (páginas simuladas). */
    public interface Interceptor { WebResourceResponse intercept(Uri url); }
    static volatile Interceptor testInterceptor;

    private static final long PAGE_TIMEOUT_MS = 60_000;
    private static final long ASK_TIMEOUT_MS = 10 * 60_000;
    private static final long IDLE_RELEASE_MS = 15 * 60_000;
    private static AiEngine instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Callback> pending = new HashMap<>();
    /** Pedidos que esperan a que cargue la página de la IA. */
    private static final class Waiting { final Runnable send; final Callback callback; Waiting(Runnable s, Callback c) { send = s; callback = c; } }
    private final ArrayDeque<Waiting> waitingForPage = new ArrayDeque<>();
    private WebView web;
    private Provider loaded;
    private boolean pageReady;
    private String bridgeJs, providerJs;
    private final Runnable release = this::releaseWebView;

    private AiEngine(Context context) { app = context.getApplicationContext(); }

    public static synchronized AiEngine get(Context context) {
        if (instance == null) instance = new AiEngine(context);
        return instance;
    }

    /** Pregunta a la IA. providerKey null = la elegida en Configuración. */
    public void ask(String message, String providerKey, Callback callback) {
        main.post(() -> {
            if (message == null || message.trim().isEmpty()) { callback.done(false, null, null, "La pregunta está vacía."); return; }
            Provider p = provider(providerKey != null && !providerKey.isEmpty() ? providerKey : Store.aiProvider(app));
            main.removeCallbacks(release);
            ensurePage(p);
            Runnable send = () -> sendPrompt(p, message.length() > 12000 ? message.substring(0, 12000) : message, callback);
            if (pageReady) send.run(); else waitingForPage.add(new Waiting(send, callback));
        });
    }

    public boolean isBusy() { return !pending.isEmpty(); }

    @SuppressLint({"SetJavaScriptEnabled"})
    private void ensurePage(Provider p) {
        if (web == null) {
            web = new WebView(app);
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setUserAgentString(BrowserActivity.cleanUserAgent(WebSettings.getDefaultUserAgent(app)));
            s.setMediaPlaybackRequiresUserGesture(true);
            s.setAllowFileAccess(false);
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, Collections.emptySet());
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
            // Sin ventana: se le da el tamaño de la pantalla para que la página se acomode igual que en el teléfono.
            DisplayMetrics m = app.getResources().getDisplayMetrics();
            web.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY));
            web.layout(0, 0, m.widthPixels, m.heightPixels);
            web.onResume();
            web.resumeTimers();
            installBridge();
            web.setWebViewClient(new WebViewClient() {
                @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    Interceptor i = testInterceptor;
                    return i != null ? i.intercept(request.getUrl()) : null;
                }
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    String scheme = request.getUrl().getScheme();
                    return scheme == null || !(scheme.equals("http") || scheme.equals("https"));
                }
                @Override public void onPageFinished(WebView view, String url) {
                    if (loaded == null || !loaded.matches(url)) return; // redirección intermedia (p. ej. login)
                    inject();
                    // Margen para que la app de la página termine de armar el cuadro de mensaje.
                    main.postDelayed(() -> { pageReady = true; flushWaiting(); }, 800);
                }
            });
        }
        if (loaded != p) {
            loaded = p;
            pageReady = false;
            web.loadUrl(p.url);
            final Provider expected = p;
            main.postDelayed(() -> {
                if (loaded == expected && !pageReady) {
                    String where = web.getUrl() == null ? "" : web.getUrl();
                    String why = expected.matches(where) ? "La página de " + expected.name + " tardó demasiado en cargar."
                            : "No se pudo abrir " + expected.name + " (terminó en " + Urls.host(where) + "). Abrí QBIT Browser e iniciá sesión en " + expected.name + ".";
                    failWaiting(why);
                    loaded = null;
                }
            }, PAGE_TIMEOUT_MS);
        }
    }

    /** Canal de respuesta: solo lo pueden usar las páginas de los proveedores de IA. */
    private void installBridge() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return;
        Set<String> origins = new LinkedHashSet<>();
        for (Provider p : PROVIDERS.values()) Collections.addAll(origins, p.origins);
        WebViewCompat.addWebMessageListener(web, "qbitAndroid", origins, (view, message, sourceOrigin, isMainFrame, replyProxy) -> {
            if (!isMainFrame || message.getData() == null) return;
            onResult(message.getData());
        });
    }

    private void inject() {
        if (bridgeJs == null) bridgeJs = readAsset("ai/bridge.js");
        if (providerJs == null) providerJs = readAsset("ai/ai-provider.js");
        if (bridgeJs == null || providerJs == null) return;
        web.evaluateJavascript(bridgeJs + "\n;if(!window.__QBIT_AI_PROVIDER_READY__){" + providerJs + "\n}", null);
    }

    private void sendPrompt(Provider p, String message, Callback callback) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            callback.done(false, null, p.name, "Actualizá \"Android System WebView\" desde Play Store para usar la IA.");
            return;
        }
        String id = UUID.randomUUID().toString();
        pending.put(id, callback);
        inject(); // por si la página navegó (por ejemplo, a una conversación nueva) sin recargar el script
        web.evaluateJavascript("window.__qbitAndroidAsk(" + JSONObject.quote(message) + "," + JSONObject.quote(id) + ")", null);
        main.postDelayed(() -> {
            Callback cb = pending.remove(id);
            if (cb != null) { cb.done(false, null, p.name, p.name + " no respondió a tiempo."); scheduleRelease(); }
        }, ASK_TIMEOUT_MS);
    }

    private void onResult(String json) {
        try {
            JSONObject o = new JSONObject(json);
            Callback cb = pending.remove(o.optString("id"));
            if (cb == null) return;
            if (o.optBoolean("ok")) cb.done(true, o.optString("answer"), o.optString("provider"), null);
            else cb.done(false, null, o.optString("provider"), friendlyError(o.optString("error")));
            scheduleRelease();
        } catch (Exception ignored) { }
    }

    private String friendlyError(String error) {
        if (error != null && error.startsWith("No encuentro el cuadro de mensaje")) {
            String name = loaded != null ? loaded.name : "la IA";
            return "No encontré dónde escribirle a " + name + ". Abrí QBIT Browser, entrá a " + name + " e iniciá sesión. (" + error + ")";
        }
        return error == null || error.isEmpty() ? "La IA no pudo responder." : error;
    }

    private void flushWaiting() { while (!waitingForPage.isEmpty()) waitingForPage.poll().send.run(); }
    private void failWaiting(String error) {
        while (!waitingForPage.isEmpty()) waitingForPage.poll().callback.done(false, null, null, error);
        scheduleRelease();
    }

    private void scheduleRelease() {
        main.removeCallbacks(release);
        if (pending.isEmpty()) main.postDelayed(release, IDLE_RELEASE_MS);
    }

    /** Libera la WebView de la IA después de un rato sin uso (memoria del teléfono). */
    void releaseWebView() {
        if (!pending.isEmpty() || web == null) return;
        web.destroy();
        web = null;
        loaded = null;
        pageReady = false;
    }

    private String readAsset(String path) {
        try (InputStream in = app.getAssets().open(path); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (Exception e) { return null; }
    }

    static String originOf(String url) {
        try {
            Uri u = Uri.parse(url);
            if (u.getScheme() == null || u.getHost() == null) return "";
            int port = u.getPort();
            return u.getScheme() + "://" + u.getHost() + (port > 0 ? ":" + port : "");
        } catch (Exception e) { return ""; }
    }
}
