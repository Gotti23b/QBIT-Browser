package com.gotti23b.qbitbrowser;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Servicio para QBIT Android: recibe una pregunta, la hace en la IA elegida (AiEngine) y devuelve la
 * respuesta. Se usa con un Messenger (bindService con la acción com.gotti23b.qbitbrowser.AI).
 *
 * Protocolo:
 *   MSG_ASK (1)    → data: "message", "provider" (opcional), "id" (opcional) · replyTo obligatorio
 *                  ← MSG_ANSWER (2): "id", "ok", "answer", "provider", "error"
 *   MSG_STATUS (3) ← MSG_STATUS_REPLY (4): "version", "provider", "providers" (claves), "names"
 *
 * Solo atiende a QBIT (com.gotti23b.qbit) y a esta misma app: Android identifica la app que manda
 * cada mensaje (sendingUid) y nadie más puede usar ese nombre de paquete en el teléfono.
 */
public final class QbitAiService extends Service {
    public static final String ACTION = "com.gotti23b.qbitbrowser.AI";
    public static final int MSG_ASK = 1, MSG_ANSWER = 2, MSG_STATUS = 3, MSG_STATUS_REPLY = 4, MSG_DENIED = 9;
    static final Set<String> ALLOWED = new HashSet<>(Arrays.asList("com.gotti23b.qbit", BuildConfig.APPLICATION_ID));

    private final Messenger messenger = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message msg) {
            Messenger reply = msg.replyTo;
            if (reply == null) return;
            if (!allowed(msg.sendingUid)) { send(reply, Message.obtain(null, MSG_DENIED)); return; }
            Bundle data = msg.getData();
            if (msg.what == MSG_STATUS) {
                Message out = Message.obtain(null, MSG_STATUS_REPLY);
                Bundle b = new Bundle();
                b.putString("version", BuildConfig.VERSION_NAME);
                b.putString("provider", Store.aiProvider(QbitAiService.this));
                ArrayList<String> keys = new ArrayList<>(), names = new ArrayList<>();
                for (AiEngine.Provider p : AiEngine.PROVIDERS.values()) { keys.add(p.key); names.add(p.name); }
                b.putStringArrayList("providers", keys);
                b.putStringArrayList("names", names);
                out.setData(b);
                send(reply, out);
            } else if (msg.what == MSG_ASK) {
                String id = data.getString("id", "");
                AiEngine.get(QbitAiService.this).ask(data.getString("message"), data.getString("provider"), (ok, answer, provider, error) -> {
                    Message out = Message.obtain(null, MSG_ANSWER);
                    Bundle b = new Bundle();
                    b.putString("id", id);
                    b.putBoolean("ok", ok);
                    b.putString("answer", answer);
                    b.putString("provider", provider);
                    b.putString("error", error);
                    out.setData(b);
                    send(reply, out);
                });
            }
        }
    });

    private boolean allowed(int uid) {
        if (uid < 0) return false;
        String[] packages = getPackageManager().getPackagesForUid(uid);
        if (packages == null) return false;
        for (String p : packages) if (ALLOWED.contains(p)) return true;
        return false;
    }

    private static void send(Messenger to, Message m) {
        try { to.send(m); } catch (RemoteException ignored) { }
    }

    @Override public IBinder onBind(Intent intent) { return messenger.getBinder(); }
}
