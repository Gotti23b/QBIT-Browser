package com.gotti23b.qbitbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Actualizaciones de QBIT Browser para Android desde los Releases de Gotti23b/QBIT-Browser. */
public final class Updater {
    public interface Result { void done(String message); }
    private static final String RELEASES = "https://api.github.com/repos/Gotti23b/QBIT-Browser/releases?per_page=15";
    private static final long DAY = 24 * 60 * 60 * 1000L;

    private Updater() { }

    static void checkAutomatically(Activity activity) {
        if (System.currentTimeMillis() - Store.lastUpdateCheck(activity) < DAY) return;
        Store.setLastUpdateCheck(activity, System.currentTimeMillis());
        check(activity, false, null);
    }

    /** Busca una versión más nueva; si hay, ofrece descargarla e instalarla. */
    static void check(Activity activity, boolean manual, Result result) {
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String latest = null, apk = null, error = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(RELEASES).openConnection();
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                JSONArray releases = new JSONArray(read(c.getInputStream()));
                for (int i = 0; i < releases.length() && apk == null; i++) {
                    JSONObject r = releases.getJSONObject(i);
                    if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue;
                    JSONArray assets = r.optJSONArray("assets");
                    for (int j = 0; assets != null && j < assets.length(); j++) {
                        JSONObject a = assets.getJSONObject(j);
                        if (a.optString("name").matches("QBIT-Browser-Android-.*\\.apk")) {
                            latest = r.optString("tag_name").replaceFirst("^v", "");
                            apk = a.optString("browser_download_url");
                            break;
                        }
                    }
                }
            } catch (Exception e) { error = "No se pudo buscar actualizaciones (" + e.getClass().getSimpleName() + ")."; }
            final String version = latest, url = apk, failure = error;
            main.post(() -> {
                if (activity.isFinishing()) return;
                String message;
                if (failure != null) message = failure;
                else if (url == null || compare(version, BuildConfig.VERSION_NAME) <= 0) message = "Ya tenés la última versión (" + BuildConfig.VERSION_NAME + ").";
                else {
                    message = "Hay una versión nueva: " + version + ".";
                    new AlertDialog.Builder(activity).setTitle("Actualizar QBIT Browser")
                            .setMessage("Está disponible la versión " + version + " (tenés la " + BuildConfig.VERSION_NAME + "). ¿La descargo e instalo?")
                            .setPositiveButton("Actualizar", (d, w) -> download(activity, url, version))
                            .setNegativeButton("Ahora no", null).show();
                }
                if (result != null) result.done(message);
                else if (manual) Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
            });
        }, "qbit-updater").start();
    }

    private static void download(Activity activity, String url, String version) {
        File dir = activity.getExternalFilesDir("updates");
        if (dir == null) { Toast.makeText(activity, "No hay espacio para descargar la actualización", Toast.LENGTH_LONG).show(); return; }
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
            f.delete();
        File target = new File(dir, "QBIT-Browser-" + version + ".apk");
        DownloadManager dm = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url))
                .setTitle("QBIT Browser " + version)
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationUri(Uri.fromFile(target));
        long id = dm.enqueue(request);
        Context app = activity.getApplicationContext();
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return;
                app.unregisterReceiver(this);
                install(app, target);
            }
        };
        ContextCompat.registerReceiver(app, receiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED);
        Toast.makeText(activity, "Descargando la actualización…", Toast.LENGTH_SHORT).show();
    }

    private static void install(Context context, File apk) {
        if (!apk.exists()) { Toast.makeText(context, "La descarga de la actualización falló", Toast.LENGTH_LONG).show(); return; }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(context, "Permití instalar apps desde QBIT Browser y volvé a buscar la actualización", Toast.LENGTH_LONG).show();
            context.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".files", apk);
        context.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** Compara versiones "1.2.3". */
    static int compare(String a, String b) {
        String[] x = (a == null ? "0" : a).split("\\."), y = (b == null ? "0" : b).split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? parse(x[i]) : 0, q = i < y.length ? parse(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }
    private static int parse(String s) { try { return Integer.parseInt(s.replaceAll("\\D.*", "")); } catch (Exception e) { return 0; } }

    private static String read(InputStream in) throws java.io.IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = input.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
}
