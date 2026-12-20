package com.gotti23b.qbitbrowser;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Descargas hechas con QBIT Browser: progreso, abrir, cancelar o quitar de la lista. */
public class DownloadsActivity extends Activity {
    static final class Item { long id; String title; int status; long done, total; String mime; }

    private final List<Item> items = new ArrayList<>();
    private ArrayAdapter<Item> adapter;
    private TextView empty;
    private DownloadManager dm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() { @Override public void run() { reload(); handler.postDelayed(this, 1000); } };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        int pad = Math.round(12 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));
        root.setFitsSystemWindows(true);
        TextView header = new TextView(this);
        header.setText("Descargas");
        header.setTextSize(20);
        header.setTextColor(getColor(R.color.text));
        header.setPadding(pad + pad / 2, pad, pad, pad);
        root.addView(header);
        empty = new TextView(this);
        empty.setText("Todavía no descargaste nada con QBIT Browser.");
        empty.setTextColor(getColor(R.color.muted));
        empty.setPadding(pad * 2, pad, pad * 2, pad);
        root.addView(empty);
        ListView list = new ListView(this);
        list.setDivider(null);
        adapter = new ArrayAdapter<Item>(this, R.layout.item_row, items) {
            @Override public View getView(int position, View view, ViewGroup parent) {
                View row = view != null ? view : getLayoutInflater().inflate(R.layout.item_row, parent, false);
                Item it = items.get(position);
                ((TextView) row.findViewById(R.id.title)).setText(it.title);
                ((TextView) row.findViewById(R.id.subtitle)).setText(describe(it));
                TextView action = row.findViewById(R.id.action);
                boolean running = it.status == DownloadManager.STATUS_RUNNING || it.status == DownloadManager.STATUS_PENDING || it.status == DownloadManager.STATUS_PAUSED;
                action.setText(running ? "■" : "✕");
                action.setContentDescription(running ? "Cancelar" : "Quitar de la lista");
                action.setOnClickListener(v -> {
                    if (running) dm.remove(it.id); // cancela y borra lo descargado a medias
                    Store.removeDownload(DownloadsActivity.this, it.id);
                    reload();
                });
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, position, id) -> open(items.get(position)));
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { handler.removeCallbacks(tick); super.onPause(); }

    private void reload() {
        items.clear();
        List<Long> ids = Store.downloads(this);
        if (!ids.isEmpty()) {
            long[] array = new long[ids.size()];
            for (int i = 0; i < array.length; i++) array[i] = ids.get(i);
            try (Cursor c = dm.query(new DownloadManager.Query().setFilterById(array))) {
                while (c != null && c.moveToNext()) {
                    Item it = new Item();
                    it.id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID));
                    it.title = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE));
                    it.status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                    it.done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                    it.total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    it.mime = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE));
                    items.add(it);
                }
            }
            items.sort((a, b) -> Integer.compare(ids.indexOf(a.id), ids.indexOf(b.id)));
        }
        adapter.notifyDataSetChanged();
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    String describe(Item it) {
        String size = it.total > 0 ? Formatter.formatShortFileSize(this, it.total) : "";
        switch (it.status) {
            case DownloadManager.STATUS_SUCCESSFUL: return "Completa" + (size.isEmpty() ? "" : " · " + size);
            case DownloadManager.STATUS_FAILED: return "Falló";
            case DownloadManager.STATUS_PAUSED: return "En pausa (esperando conexión)";
            case DownloadManager.STATUS_PENDING: return "En espera";
            default:
                int pct = it.total > 0 ? (int) (it.done * 100 / it.total) : -1;
                return "Descargando" + (pct >= 0 ? " · " + pct + "% de " + size : " · " + Formatter.formatShortFileSize(this, it.done));
        }
    }

    private void open(Item it) {
        if (it.status != DownloadManager.STATUS_SUCCESSFUL) { Toast.makeText(this, describe(it), Toast.LENGTH_SHORT).show(); return; }
        Uri uri = dm.getUriForDownloadedFile(it.id);
        if (uri == null) { Toast.makeText(this, "El archivo ya no está", Toast.LENGTH_SHORT).show(); return; }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, it.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No hay una app para abrir este archivo", Toast.LENGTH_SHORT).show();
        }
    }
}
