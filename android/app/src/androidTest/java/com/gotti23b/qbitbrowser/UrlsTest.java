package com.gotti23b.qbitbrowser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Barra de direcciones: qué se carga según lo que se escribe. */
@RunWith(AndroidJUnit4.class)
public class UrlsTest {
    @Test public void direccionesYBusquedas() {
        assertEquals("https://example.com", Urls.resolve("example.com", "google"));
        assertEquals("https://example.com/a?b=1", Urls.resolve("example.com/a?b=1", "google"));
        assertEquals("http://localhost:8080", Urls.resolve("localhost:8080", "google"));
        assertEquals("http://192.168.0.10/x", Urls.resolve("192.168.0.10/x", "google"));
        assertEquals("https://a.b/", Urls.resolve("https://a.b/", "google"));
        assertEquals("https://www.google.com/search?q=como+hacer+pan", Urls.resolve("como hacer pan", "google"));
        assertTrue(Urls.resolve("clima", "duckduckgo").startsWith("https://duckduckgo.com/?q=clima"));
        assertEquals("https://ñandú.com.ar", Urls.resolve("ñandú.com.ar", "google"));
        assertEquals(Urls.HOME, Urls.resolve("  ", "google"));
        assertEquals("", Urls.display(Urls.HOME + "?engine=google"));
    }

    @Test public void agenteDeUsuarioSinMarcasDeWebView() {
        String ua = "Mozilla/5.0 (Linux; Android 14; Pixel; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36";
        assertEquals("Mozilla/5.0 (Linux; Android 14; Pixel) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36", BrowserActivity.cleanUserAgent(ua));
        assertEquals("131.0.6778.135", BrowserActivity.chromeVersion(ua));
    }

    @Test public void versiones() {
        assertTrue(Updater.compare("1.2.0", "1.1.9") > 0);
        assertTrue(Updater.compare("1.10.0", "1.9.0") > 0);
        assertEquals(0, Updater.compare("1.1.0", "1.1.0"));
        assertTrue(Updater.compare("1.0.9", "1.1.0") < 0);
    }
}
