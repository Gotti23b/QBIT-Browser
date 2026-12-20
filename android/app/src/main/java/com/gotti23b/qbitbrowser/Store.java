package com.gotti23b.qbitbrowser;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Datos del navegador: configuración, favoritos, historial, sesión y descargas (en el teléfono). */
public final class Store {
    public static final class Entry {
        public final String title, url; public final long at;
        Entry(String title, String url, long at) { this.title = title; this.url = url; this.at = at; }
    }

    private static final int HISTORY_LIMIT = 1500;
    private static SharedPreferences prefs;

    static void init(Context context) {
        if (prefs == null) prefs = context.getApplicationContext().getSharedPreferences("qbit-browser", Context.MODE_PRIVATE);
    }
    static SharedPreferences prefs(Context context) { init(context); return prefs; }

    // ── Configuración ──────────────────────────────────────────────────
    public static String searchEngine(Context c) { return prefs(c).getString("search", "google"); }
    public static void setSearchEngine(Context c, String v) { prefs(c).edit().putString("search", v).apply(); }
    public static String homePage(Context c) { return prefs(c).getString("home", ""); }
    public static void setHomePage(Context c, String v) { prefs(c).edit().putString("home", v == null ? "" : v.trim()).apply(); }
    public static boolean javaScript(Context c) { return prefs(c).getBoolean("js", true); }
    public static void setJavaScript(Context c, boolean v) { prefs(c).edit().putBoolean("js", v).apply(); }
    public static boolean desktopByDefault(Context c) { return prefs(c).getBoolean("desktop", false); }
    public static void setDesktopByDefault(Context c, boolean v) { prefs(c).edit().putBoolean("desktop", v).apply(); }
    public static String aiProvider(Context c) { return prefs(c).getString("ai", "chatgpt"); }
    public static void setAiProvider(Context c, String v) { prefs(c).edit().putString("ai", v).apply(); }
    public static long lastUpdateCheck(Context c) { return prefs(c).getLong("updateCheck", 0); }
    public static void setLastUpdateCheck(Context c, long v) { prefs(c).edit().putLong("updateCheck", v).apply(); }

    // ── Listas (favoritos e historial) ─────────────────────────────────
    private static List<Entry> readList(Context c, String key) {
        List<Entry> list = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs(c).getString(key, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                list.add(new Entry(o.optString("t"), o.optString("u"), o.optLong("at")));
            }
        } catch (JSONException ignored) { }
        return list;
    }
    private static void writeList(Context c, String key, List<Entry> list) {
        JSONArray array = new JSONArray();
        try {
            for (Entry e : list) array.put(new JSONObject().put("t", e.title).put("u", e.url).put("at", e.at));
        } catch (JSONException ignored) { }
        prefs(c).edit().putString(key, array.toString()).apply();
    }

    public static List<Entry> bookmarks(Context c) { return readList(c, "bookmarks"); }
    public static boolean isBookmarked(Context c, String url) {
        for (Entry e : bookmarks(c)) if (e.url.equals(url)) return true;
        return false;
    }
    /** Agrega o quita el favorito. Devuelve true si quedó guardado. */
    public static boolean toggleBookmark(Context c, String title, String url) {
        List<Entry> list = bookmarks(c);
        for (int i = 0; i < list.size(); i++) if (list.get(i).url.equals(url)) { list.remove(i); writeList(c, "bookmarks", list); return false; }
        list.add(0, new Entry(title == null || title.isEmpty() ? url : title, url, System.currentTimeMillis()));
        writeList(c, "bookmarks", list);
        return true;
    }
    public static void removeBookmark(Context c, String url) {
        List<Entry> list = bookmarks(c);
        list.removeIf(e -> e.url.equals(url));
        writeList(c, "bookmarks", list);
    }

    public static List<Entry> history(Context c) { return readList(c, "history"); }
    public static void addHistory(Context c, String title, String url) {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return;
        List<Entry> list = history(c);
        if (!list.isEmpty() && list.get(0).url.equals(url)) list.remove(0);
        list.add(0, new Entry(title == null || title.isEmpty() ? url : title, url, System.currentTimeMillis()));
        while (list.size() > HISTORY_LIMIT) list.remove(list.size() - 1);
        writeList(c, "history", list);
    }
    public static void updateHistoryTitle(Context c, String url, String title) {
        if (title == null || title.isEmpty()) return;
        List<Entry> list = history(c);
        if (!list.isEmpty() && list.get(0).url.equals(url) && !list.get(0).title.equals(title)) {
            list.set(0, new Entry(title, url, list.get(0).at));
            writeList(c, "history", list);
        }
    }
    public static void removeHistory(Context c, String url, long at) {
        List<Entry> list = history(c);
        list.removeIf(e -> e.url.equals(url) && e.at == at);
        writeList(c, "history", list);
    }
    public static void clearHistory(Context c) { prefs(c).edit().putString("history", "[]").apply(); }

    // ── Sesión (pestañas abiertas) ─────────────────────────────────────
    public static void saveSession(Context c, List<String> urls, int active) {
        JSONArray array = new JSONArray();
        for (String u : urls) array.put(u);
        prefs(c).edit().putString("session", array.toString()).putInt("sessionActive", active).apply();
    }
    public static List<String> sessionUrls(Context c) {
        List<String> urls = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs(c).getString("session", "[]"));
            for (int i = 0; i < array.length(); i++) urls.add(array.getString(i));
        } catch (JSONException ignored) { }
        return urls;
    }
    public static int sessionActive(Context c) { return prefs(c).getInt("sessionActive", 0); }

    // ── Descargas (ids del administrador de descargas de Android) ──────
    public static List<Long> downloads(Context c) {
        List<Long> ids = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs(c).getString("downloads", "[]"));
            for (int i = 0; i < array.length(); i++) ids.add(array.getLong(i));
        } catch (JSONException ignored) { }
        return ids;
    }
    public static void addDownload(Context c, long id) {
        List<Long> ids = downloads(c);
        ids.add(0, id);
        while (ids.size() > 300) ids.remove(ids.size() - 1);
        saveDownloads(c, ids);
    }
    public static void removeDownload(Context c, long id) {
        List<Long> ids = downloads(c);
        ids.remove(Long.valueOf(id));
        saveDownloads(c, ids);
    }
    private static void saveDownloads(Context c, List<Long> ids) {
        JSONArray array = new JSONArray();
        for (Long id : ids) array.put(id);
        prefs(c).edit().putString("downloads", array.toString()).apply();
    }

    static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }
}
