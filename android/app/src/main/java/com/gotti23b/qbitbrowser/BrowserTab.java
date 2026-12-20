package com.gotti23b.qbitbrowser;

import android.graphics.Bitmap;
import android.webkit.WebView;

/** Una pestaña: su WebView y lo que se muestra de ella. */
public final class BrowserTab {
    private static int nextId = 1;
    public final int id = nextId++;
    public final WebView web;
    public final boolean incognito;
    public String title = "";
    public String url = "";
    public Bitmap icon;
    public boolean desktop;
    public int progress = 100;

    BrowserTab(WebView web, boolean incognito) { this.web = web; this.incognito = incognito; }

    public String label() {
        if (Urls.isHome(url) || url.isEmpty()) return incognito ? "Incógnito" : "Nueva pestaña";
        return title == null || title.isEmpty() ? url : title;
    }
}
