package com.gotti23b.qbitbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Favoritos o historial: buscar, abrir (o en pestaña nueva con toque largo) y borrar. */
public class EntriesActivity extends Activity {
    private final List<Store.Entry> shown = new ArrayList<>();
    private ArrayAdapter<Store.Entry> adapter;
    private EditText filter;
    private TextView empty;
    private boolean history;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        history = "history".equals(getIntent().getStringExtra("mode"));
        setTitle(history ? "Historial" : "Favoritos");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));
        root.setFitsSystemWindows(true);
        int pad = Math.round(12 * getResources().getDisplayMetrics().density);

        TextView header = new TextView(this);
        header.setText(history ? "Historial" : "Favoritos");
        header.setTextSize(20);
        header.setTextColor(getColor(R.color.text));
        header.setPadding(pad + pad / 2, pad, pad, pad / 2);
        root.addView(header);

        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(pad, 0, pad, pad / 2);
        filter = new EditText(this);
        filter.setHint(history ? "Buscar en el historial" : "Buscar en favoritos");
        filter.setSingleLine(true);
        filter.setTextColor(getColor(R.color.text));
        filter.setHintTextColor(getColor(R.color.muted));
        filter.setBackgroundResource(R.drawable.field_bg);
        filter.setPadding(pad + 4, pad / 2, pad, pad / 2);
        bar.addView(filter, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (history) {
            Button clear = new Button(this);
            clear.setText("Borrar todo");
            clear.setOnClickListener(v -> new AlertDialog.Builder(this).setMessage("¿Borrar todo el historial?")
                    .setPositiveButton("Borrar", (d, w) -> { Store.clearHistory(this); reload(); })
                    .setNegativeButton("Cancelar", null).show());
            bar.addView(clear);
        }
        root.addView(bar);

        empty = new TextView(this);
        empty.setText(history ? "Todavía no hay historial." : "Todavía no guardaste favoritos. Usá ⋮ → Agregar a favoritos.");
        empty.setTextColor(getColor(R.color.muted));
        empty.setPadding(pad * 2, pad * 2, pad * 2, pad);
        root.addView(empty);

        ListView list = new ListView(this);
        list.setDivider(null);
        adapter = new ArrayAdapter<Store.Entry>(this, R.layout.item_row, shown) {
            @Override public View getView(int position, View view, ViewGroup parent) {
                View row = view != null ? view : getLayoutInflater().inflate(R.layout.item_row, parent, false);
                Store.Entry e = shown.get(position);
                ((TextView) row.findViewById(R.id.title)).setText(e.title);
                String when = history ? DateUtils.getRelativeTimeSpanString(e.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) + " · " : "";
                ((TextView) row.findViewById(R.id.subtitle)).setText(when + e.url);
                row.findViewById(R.id.action).setOnClickListener(v -> {
                    if (history) Store.removeHistory(EntriesActivity.this, e.url, e.at); else Store.removeBookmark(EntriesActivity.this, e.url);
                    reload();
                });
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, position, id) -> open(shown.get(position).url, false));
        list.setOnItemLongClickListener((p, v, position, id) -> { open(shown.get(position).url, true); return true; });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        filter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { reload(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        reload();
    }

    private void reload() {
        String q = Store.lower(filter.getText().toString().trim());
        shown.clear();
        for (Store.Entry e : history ? Store.history(this) : Store.bookmarks(this)) {
            if (q.isEmpty() || Store.lower(e.title).contains(q) || Store.lower(e.url).contains(q)) shown.add(e);
        }
        adapter.notifyDataSetChanged();
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void open(String url, boolean newTab) {
        setResult(RESULT_OK, new Intent().putExtra("url", url).putExtra("newTab", newTab));
        finish();
    }
}
