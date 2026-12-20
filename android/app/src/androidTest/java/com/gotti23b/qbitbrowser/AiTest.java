package com.gotti23b.qbitbrowser;

import static com.gotti23b.qbitbrowser.TestPages.inst;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.webkit.WebResourceResponse;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * IA integrada: la WebView de la IA abre "chatgpt.com" (servida por la prueba con una página que
 * imita a ChatGPT), usa ai-provider.js para escribir la pregunta y devuelve la respuesta.
 */
@RunWith(AndroidJUnit4.class)
public class AiTest {
    private Context context;

    @Before public void setUp() throws Exception {
        context = inst().getTargetContext();
        Store.prefs(context).edit().clear().commit();
        byte[] mock;
        try (InputStream in = inst().getContext().getAssets().open("mock-chatgpt.html")) { mock = in.readAllBytes(); }
        final byte[] page = mock;
        AiEngine.testInterceptor = url -> {
            if ("chatgpt.com".equals(url.getHost()) && ("/".equals(url.getPath()) || url.getPath() == null)) {
                return new WebResourceResponse("text/html", "utf-8", new ByteArrayInputStream(page));
            }
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0]));
        };
    }

    @After public void tearDown() {
        AiEngine.testInterceptor = null;
        inst().runOnMainSync(() -> AiEngine.get(context).releaseWebView());
    }

    @Test public void respondeConLaPaginaDeLaIA() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> answer = new AtomicReference<>(), error = new AtomicReference<>(), provider = new AtomicReference<>();
        AiEngine.get(context).ask("hola qbit", "chatgpt", (ok, a, p, e) -> { answer.set(ok ? a : null); error.set(e); provider.set(p); latch.countDown(); });
        assertTrue("sin respuesta a tiempo", latch.await(120, TimeUnit.SECONDS));
        assertNotNull("error: " + error.get(), answer.get());
        assertTrue(answer.get(), answer.get().startsWith("Respuesta de prueba: hola qbit"));
        assertTrue(answer.get(), answer.get().contains("- uno") && answer.get().contains("- dos"));
        assertEquals("ChatGPT", provider.get());

        // Segunda pregunta en la misma página (sin recargar).
        CountDownLatch again = new CountDownLatch(1);
        AtomicReference<String> second = new AtomicReference<>();
        AiEngine.get(context).ask("¿y ahora? \"comillas\" y\nsalto", "chatgpt", (ok, a, p, e) -> { second.set(ok ? a : "ERROR " + e); again.countDown(); });
        assertTrue(again.await(120, TimeUnit.SECONDS));
        assertTrue(second.get(), second.get().startsWith("Respuesta de prueba: ¿y ahora? \"comillas\" y"));
    }

    @Test public void avisaSiNoSePuedeAbrirLaIA() throws Exception {
        AiEngine.testInterceptor = url -> new WebResourceResponse("text/html", "utf-8", new ByteArrayInputStream("<title>vacía</title><p>sin editor</p>".getBytes()));
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> error = new AtomicReference<>();
        AiEngine.get(context).ask("hola", "chatgpt", (ok, a, p, e) -> { error.set(ok ? null : e); latch.countDown(); });
        assertTrue(latch.await(120, TimeUnit.SECONDS));
        assertNotNull(error.get());
        assertTrue(error.get(), error.get().contains("iniciá sesión"));
    }

    /** Lo mismo, como lo pide QBIT Android: servicio vinculado con Messenger. */
    @Test public void servicioParaQbitAndroid() throws Exception {
        HandlerThread thread = new HandlerThread("respuestas");
        thread.start();
        AtomicReference<Message> reply = new AtomicReference<>();
        CountDownLatch[] latch = { new CountDownLatch(1) };
        Messenger replyTo = new Messenger(new Handler(thread.getLooper()) {
            @Override public void handleMessage(Message msg) { Message copy = Message.obtain(); copy.copyFrom(msg); reply.set(copy); latch[0].countDown(); }
        });
        AtomicReference<Messenger> service = new AtomicReference<>();
        CountDownLatch bound = new CountDownLatch(1);
        ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) { service.set(new Messenger(binder)); bound.countDown(); }
            @Override public void onServiceDisconnected(ComponentName name) { }
        };
        Intent intent = new Intent(QbitAiService.ACTION).setPackage(context.getPackageName());
        assertTrue(context.bindService(intent, connection, Context.BIND_AUTO_CREATE));
        try {
            assertTrue("no se conectó al servicio", bound.await(15, TimeUnit.SECONDS));

            Message status = Message.obtain(null, QbitAiService.MSG_STATUS);
            status.replyTo = replyTo;
            service.get().send(status);
            assertTrue(latch[0].await(15, TimeUnit.SECONDS));
            assertEquals(QbitAiService.MSG_STATUS_REPLY, reply.get().what);
            Bundle info = reply.get().getData();
            assertEquals(BuildConfig.VERSION_NAME, info.getString("version"));
            ArrayList<String> providers = info.getStringArrayList("providers");
            assertTrue(providers != null && providers.contains("chatgpt") && providers.contains("gemini"));

            latch[0] = new CountDownLatch(1);
            Message ask = Message.obtain(null, QbitAiService.MSG_ASK);
            Bundle data = new Bundle();
            data.putString("message", "desde QBIT");
            data.putString("provider", "chatgpt");
            data.putString("id", "q1");
            ask.setData(data);
            ask.replyTo = replyTo;
            service.get().send(ask);
            assertTrue("sin respuesta del servicio", latch[0].await(120, TimeUnit.SECONDS));
            Bundle answer = reply.get().getData();
            assertEquals(QbitAiService.MSG_ANSWER, reply.get().what);
            assertEquals("q1", answer.getString("id"));
            assertTrue("error: " + answer.getString("error"), answer.getBoolean("ok"));
            assertTrue(answer.getString("answer"), answer.getString("answer").startsWith("Respuesta de prueba: desde QBIT"));
        } finally {
            context.unbindService(connection);
            thread.quitSafely();
        }
    }

    @Test public void soloAtiendeAAppsAutorizadas() {
        assertTrue(QbitAiService.ALLOWED.contains("com.gotti23b.qbit"));
        assertEquals(2, QbitAiService.ALLOWED.size());
    }
}
