package com.gotti23b.qbitbrowser;

import android.net.Uri;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Convierte lo que se escribe en la barra en una dirección o en una búsqueda. */
public final class Urls {
    private Urls() { }

    public static final String ASSET_HOST = "appassets.androidplatform.net";
    public static final String HOME = "https://" + ASSET_HOST + "/assets/home.html";

    private static final Pattern SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*", Pattern.DOTALL);
    private static final Pattern HOST_LIKE = Pattern.compile("^(localhost|\\d{1,3}(\\.\\d{1,3}){3}|\\[[0-9a-fA-F:]+\\]|([\\p{L}\\p{N}-]+\\.)+[\\p{L}\\p{N}-]{2,})(:\\d{1,5})?([/?#].*)?$");
    private static final Pattern LOCAL = Pattern.compile("^(localhost|127\\.|10\\.|192\\.168\\.|172\\.(1[6-9]|2\\d|3[01])\\.).*");

    public static final Map<String, String[]> ENGINES = new LinkedHashMap<>();
    static {
        ENGINES.put("google", new String[] { "Google", "https://www.google.com/search?q=" });
        ENGINES.put("duckduckgo", new String[] { "DuckDuckGo", "https://duckduckgo.com/?q=" });
        ENGINES.put("bing", new String[] { "Bing", "https://www.bing.com/search?q=" });
    }

    public static String searchUrl(String engine, String query) {
        String[] e = ENGINES.containsKey(engine) ? ENGINES.get(engine) : ENGINES.get("google");
        // encode(String, Charset) solo existe desde Android 13: se usa la versión con nombre.
        try { return e[1] + URLEncoder.encode(query, StandardCharsets.UTF_8.name()); }
        catch (java.io.UnsupportedEncodingException impossible) { return e[1] + Uri.encode(query); }
    }

    /** Dirección para cargar a partir de lo escrito: con esquema, con forma de sitio, o búsqueda. */
    public static String resolve(String input, String engine) {
        String text = input == null ? "" : input.trim();
        if (text.isEmpty()) return HOME;
        if (SCHEME.matcher(text).matches() && !text.contains(" ")) {
            String scheme = Uri.parse(text).getScheme();
            String s = scheme == null ? "" : scheme.toLowerCase();
            if (s.equals("http") || s.equals("https") || s.equals("about") || s.equals("data") || s.equals("file") || s.equals("content")) return text;
            if (!HOST_LIKE.matcher(text).matches()) return text; // otros esquemas (tel:, mailto:…) los maneja el navegador
        }
        if (!text.contains(" ") && HOST_LIKE.matcher(text).matches()) return (LOCAL.matcher(text).matches() ? "http://" : "https://") + text;
        return searchUrl(engine, text);
    }

    /** Texto para la barra: la página de inicio se muestra vacía. */
    public static String display(String url) {
        if (url == null || url.startsWith(HOME) || url.equals("about:blank")) return "";
        return url;
    }

    public static boolean isHome(String url) { return url != null && url.startsWith(HOME); }

    public static String host(String url) {
        try { String h = Uri.parse(url).getHost(); return h == null ? "" : h; } catch (Exception e) { return ""; }
    }
}
