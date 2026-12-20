package com.gotti23b.qbitbrowser;

import android.app.Application;
import android.webkit.WebView;

/** Arranque de la app: guarda una referencia a la configuración y prepara WebView. */
public final class QbitApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Store.init(this);
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true);
    }
}
