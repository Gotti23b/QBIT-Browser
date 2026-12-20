package com.gotti23b.qbitbrowser;

import static com.gotti23b.qbitbrowser.TestPages.eval;
import static com.gotti23b.qbitbrowser.TestPages.inst;
import static com.gotti23b.qbitbrowser.TestPages.onMain;
import static com.gotti23b.qbitbrowser.TestPages.waitFor;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

import okhttp3.mockwebserver.MockWebServer;

/** El navegador de punta a punta, con páginas de un servidor local. */
@RunWith(AndroidJUnit4.class)
public class BrowserTest {
    private MockWebServer server;
    private BrowserActivity activity;
    private Context context;

    @Before public void setUp() throws Exception {
        context = inst().getTargetContext();
        Store.prefs(context).edit().clear().commit();
        server = new MockWebServer();
        server.setDispatcher(new TestPages());
        server.start();
    }

    @After public void tearDown() throws Exception {
        finish(activity);
        server.shutdown();
    }

    private String url(String path) { return server.url(path).toString(); }

    /**
     * Abre el navegador como lo hace Android con un vínculo de otra app. (ActivityScenario no se usa:
     * no sigue bien a las pantallas "singleTask" como la del navegador.)
     */
    private BrowserActivity start(Intent intent) throws Exception {
        intent.setClass(context, BrowserActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity = (BrowserActivity) inst().startActivitySync(intent);
        waitFor("pantalla del navegador", 15000, () -> BrowserActivity.visible == activity);
        return activity;
    }

    private static void finish(BrowserActivity a) throws InterruptedException {
        if (a == null) return;
        inst().runOnMainSync(a::finish);
        waitFor("cerrar el navegador", 15000, a::isDestroyed);
    }

    private BrowserActivity open(String path) throws Exception {
        BrowserActivity a = start(new Intent(Intent.ACTION_VIEW, Uri.parse(url(path))));
        waitFor("carga de " + path, 20000, () -> a.current != null && ("Pagina " + path.replaceAll("[^a-zA-Z0-9]", "")).equals(a.current.web.getTitle()));
        return a;
    }

    @Test public void abreVinculosDeOtrasAppsYNavega() throws Exception {
        BrowserActivity a = open("/uno");
        assertEquals(url("/uno"), onMain(() -> a.current.web.getUrl()));
        onMain(() -> { a.navigate(url("/dos").replace("http://", "")); return null; });
        waitFor("navegar escribiendo la dirección", 20000, () -> "Pagina dos".equals(a.current.web.getTitle()));
        onMain(() -> { a.current.web.goBack(); return null; });
        waitFor("atrás", 20000, () -> "Pagina uno".equals(a.current.web.getTitle()));
        onMain(() -> { a.onMenu(4); return null; });
        waitFor("adelante", 20000, () -> "Pagina dos".equals(a.current.web.getTitle()));
        List<Store.Entry> history = Store.history(context);
        assertTrue("historial", history.size() >= 2 && history.get(0).url.endsWith("/dos"));
    }

    @Test public void pestanasNuevasCerrarYCambiar() throws Exception {
        BrowserActivity a = open("/uno");
        BrowserTab first = onMain(() -> a.current);
        onMain(() -> { a.onMenu(1); return null; });
        assertEquals(2, (int) onMain(() -> a.tabs.size()));
        BrowserTab second = onMain(() -> a.current);
        assertTrue(second != first);
        waitFor("página de inicio", 15000, () -> Urls.isHome(second.web.getUrl()) && "Nueva pestaña".equals(second.web.getTitle()));
        onMain(() -> { a.selectTab(first); return null; });
        assertTrue(onMain(() -> a.current == first));
        onMain(() -> { a.closeTab(first); return null; });
        assertEquals(1, (int) onMain(() -> a.tabs.size()));
        assertTrue(onMain(() -> a.current == second));
        onMain(() -> { a.closeTab(second); return null; });
        assertEquals("cerrar la última abre una nueva", 1, (int) onMain(() -> a.tabs.size()));
    }

    @Test public void favoritos() throws Exception {
        BrowserActivity a = open("/uno");
        onMain(() -> { a.onMenu(6); return null; });
        assertTrue(Store.isBookmarked(context, url("/uno")));
        assertEquals("Pagina uno", Store.bookmarks(context).get(0).title);
        onMain(() -> { a.onMenu(6); return null; });
        assertFalse(Store.isBookmarked(context, url("/uno")));
    }

    @Test public void sitioDeEscritorio() throws Exception {
        BrowserActivity a = open("/uno");
        onMain(() -> { a.navigate(url("/ua")); return null; });
        waitFor("agente móvil", 20000, () -> a.current.web.getTitle() != null && a.current.web.getTitle().startsWith("UA "));
        String mobile = onMain(() -> a.current.web.getTitle());
        assertTrue(mobile, mobile.contains("Mobile") && !mobile.contains("; wv") && !mobile.contains("Version/4.0"));
        onMain(() -> { a.onMenu(12); return null; });
        waitFor("agente de escritorio", 20000, () -> a.current.web.getTitle() != null && a.current.web.getTitle().contains("X11"));
    }

    @Test public void buscarEnLaPagina() throws Exception {
        BrowserActivity a = open("/uno");
        onMain(() -> { a.navigate(url("/find")); return null; });
        waitFor("página para buscar", 20000, () -> "Buscar".equals(a.current.web.getTitle()));
        onMain(() -> { a.openFind(); ((android.widget.EditText) a.findViewById(R.id.findInput)).setText("manzana"); return null; });
        waitFor("tres coincidencias", 10000, () -> "1/3".equals(((android.widget.TextView) a.findViewById(R.id.findCount)).getText().toString()));
        onMain(() -> { a.findViewById(R.id.findNext).performClick(); return null; });
        waitFor("siguiente coincidencia", 10000, () -> "2/3".equals(((android.widget.TextView) a.findViewById(R.id.findCount)).getText().toString()));
        onMain(() -> { a.closeFind(); return null; });
    }

    @Test public void paginaDeErrorConReintentar() throws Exception {
        BrowserActivity a = open("/uno");
        onMain(() -> { a.navigate("http://127.0.0.1:1/nada"); return null; });
        waitFor("página de error", 20000, () -> a.current.progress == 100);
        Thread.sleep(800);
        String text = eval(a.current.web, "document.body ? document.body.innerText : ''");
        assertTrue(text, text.contains("No se puede abrir la página"));
    }

    @Test public void descargas() throws Exception {
        BrowserActivity a = open("/uno");
        onMain(() -> { a.current.web.loadUrl(url("/file.txt")); return null; });
        waitFor("descarga iniciada", 15000, () -> !Store.downloads(context).isEmpty());
        long id = Store.downloads(context).get(0);
        DownloadManager dm = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        waitFor("descarga completa", 60000, () -> {
            try (Cursor c = dm.query(new DownloadManager.Query().setFilterById(id))) {
                return c != null && c.moveToFirst() && c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL;
            }
        });
        try (Cursor c = dm.query(new DownloadManager.Query().setFilterById(id))) {
            c.moveToFirst();
            assertTrue(c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)).startsWith("qbit-prueba"));
        }
    }

    @Test public void recuperaLasPestanasAlVolverAAbrir() throws Exception {
        BrowserActivity a = open("/uno");
        onMain(() -> { a.newTab(url("/dos"), false, true); return null; });
        waitFor("segunda pestaña", 20000, () -> "Pagina dos".equals(a.current.web.getTitle()));
        finish(a); // al salir guarda la sesión
        activity = null;
        List<String> saved = Store.sessionUrls(context);
        assertEquals(2, saved.size());
        assertEquals(1, Store.sessionActive(context));
        BrowserActivity again = start(new Intent(Intent.ACTION_MAIN));
        waitFor("pestañas recuperadas", 20000, () -> again.tabs.size() == 2 && again.current != null && "Pagina dos".equals(again.current.web.getTitle()));
    }
}
