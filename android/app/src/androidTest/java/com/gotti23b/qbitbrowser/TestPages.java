package com.gotti23b.qbitbrowser;

import android.app.Instrumentation;
import android.webkit.WebView;

import androidx.test.platform.app.InstrumentationRegistry;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;

/** Páginas de prueba (servidor local) y utilidades comunes. */
final class TestPages extends Dispatcher {
    @Override public MockResponse dispatch(RecordedRequest request) {
        String path = request.getPath() == null ? "/" : request.getPath();
        if (path.startsWith("/file.txt")) {
            return new MockResponse().setHeader("Content-Type", "text/plain").setHeader("Content-Disposition", "attachment; filename=\"qbit-prueba.txt\"").setBody("archivo de prueba de QBIT");
        }
        if (path.startsWith("/ua")) return html("UA", "<script>document.title='UA '+navigator.userAgent</script>");
        if (path.startsWith("/find")) return html("Buscar", "<p>manzana pera manzana uva manzana</p>");
        String name = path.replaceAll("[^a-zA-Z0-9]", "");
        return html("Pagina " + name, "<p id='p'>" + name + "</p><a id='next' href='/dos'>siguiente</a>");
    }
    private static MockResponse html(String title, String body) {
        return new MockResponse().setHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<!doctype html><meta name=viewport content='width=device-width'><title>" + title + "</title>" + body);
    }

    static Instrumentation inst() { return InstrumentationRegistry.getInstrumentation(); }

    static <T> T onMain(Supplier<T> fn) {
        AtomicReference<T> out = new AtomicReference<>();
        inst().runOnMainSync(() -> out.set(fn.get()));
        return out.get();
    }

    static void waitFor(String what, long timeoutMs, Supplier<Boolean> condition) throws InterruptedException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            Boolean ok = onMain(condition);
            if (ok != null && ok) return;
            Thread.sleep(150);
        }
        throw new AssertionError("Tiempo agotado: " + what);
    }

    static String eval(WebView web, String js) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> out = new AtomicReference<>();
        inst().runOnMainSync(() -> web.evaluateJavascript(js, v -> { out.set(v); latch.countDown(); }));
        if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("JavaScript sin respuesta: " + js);
        String v = out.get();
        return v != null && v.length() >= 2 && v.startsWith("\"") ? v.substring(1, v.length() - 1).replace("\\\"", "\"") : v;
    }
}
