package com.gotti23b.qbitbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Map;

/** Configuración: buscador, inicio, IA de QBIT, navegador predeterminado, datos y actualizaciones. */
public class SettingsActivity extends Activity {
    private LinearLayout list;
    private TextView defaultState, aiResult, updateResult;
    private int pad;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        pad = Math.round(16 * getResources().getDisplayMetrics().density);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.setBackgroundColor(getColor(R.color.bg));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, pad / 2, pad, pad * 2);
        scroll.addView(list);
        setContentView(scroll);

        text("Configuración", 22, R.color.text).setPadding(0, pad / 2, 0, pad / 2);

        section("Buscador");
        RadioGroup engines = new RadioGroup(this);
        for (Map.Entry<String, String[]> e : Urls.ENGINES.entrySet()) {
            RadioButton r = radio(e.getValue()[0]);
            r.setTag(e.getKey());
            engines.addView(r);
            if (e.getKey().equals(Store.searchEngine(this))) r.setChecked(true);
        }
        engines.setOnCheckedChangeListener((g, id) -> Store.setSearchEngine(this, (String) g.findViewById(id).getTag()));
        list.addView(engines);

        section("Página de inicio");
        EditText home = new EditText(this);
        home.setHint("Vacío = página de inicio de QBIT");
        home.setText(Store.homePage(this));
        home.setSingleLine(true);
        home.setTextColor(getColor(R.color.text));
        home.setHintTextColor(getColor(R.color.muted));
        home.setOnFocusChangeListener((v, focus) -> { if (!focus) Store.setHomePage(this, home.getText().toString()); });
        list.addView(home);

        section("Páginas");
        toggle("JavaScript", "Necesario para la mayoría de los sitios", Store.javaScript(this), (b, on) -> Store.setJavaScript(this, on));
        toggle("Sitio de escritorio en pestañas nuevas", "Pide la versión para computadora", Store.desktopByDefault(this), (b, on) -> Store.setDesktopByDefault(this, on));

        section("IA de QBIT");
        text("QBIT Android le pide las respuestas a esta IA, usando la sesión que iniciaste acá.", 13, R.color.muted);
        RadioGroup providers = new RadioGroup(this);
        for (AiEngine.Provider p : AiEngine.PROVIDERS.values()) {
            RadioButton r = radio(p.name);
            r.setTag(p.key);
            providers.addView(r);
            if (p.key.equals(Store.aiProvider(this))) r.setChecked(true);
        }
        providers.setOnCheckedChangeListener((g, id) -> Store.setAiProvider(this, (String) g.findViewById(id).getTag()));
        list.addView(providers);
        LinearLayout aiButtons = row();
        aiButtons.addView(button("Iniciar sesión", v -> {
            AiEngine.Provider p = AiEngine.provider(Store.aiProvider(this));
            startActivity(new Intent(this, BrowserActivity.class).setAction(Intent.ACTION_VIEW).setData(android.net.Uri.parse(p.url)));
            finish();
        }));
        aiButtons.addView(button("Probar", v -> {
            aiResult.setText("Preguntando…");
            AiEngine.get(this).ask("Respondé solamente con la palabra: listo", null, (ok, answer, provider, error) ->
                    aiResult.setText(ok ? "✓ " + provider + " respondió: " + answer : "✕ " + error));
        }));
        list.addView(aiButtons);
        aiResult = text("", 13, R.color.muted);

        section("Navegador predeterminado");
        defaultState = text("", 14, R.color.text);
        list.addView(button("Establecer como predeterminado", v -> BrowserActivity.requestDefaultBrowser(this)));

        section("Privacidad");
        list.addView(button("Borrar datos de navegación…", v -> clearData()));

        section("Actualizaciones");
        updateResult = text("Versión " + BuildConfig.VERSION_NAME, 14, R.color.text);
        list.addView(button("Buscar actualizaciones", v -> {
            updateResult.setText("Buscando…");
            Updater.check(this, true, message -> updateResult.setText(message));
        }));

        section("Acerca de");
        text("QBIT Browser para Android " + BuildConfig.VERSION_NAME + "\nNavegador de QBIT con la IA integrada.\ngithub.com/Gotti23b/QBIT-Browser", 13, R.color.muted);
    }

    @Override protected void onResume() {
        super.onResume();
        defaultState.setText(BrowserActivity.isDefaultBrowser(this) ? "QBIT Browser es tu navegador predeterminado." : "QBIT Browser no es tu navegador predeterminado.");
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        onResume();
    }

    private void clearData() {
        boolean[] checked = { true, true, false, false };
        String[] items = { "Caché", "Historial", "Cookies y datos de sitios (cierra las sesiones, también la de la IA)", "Favoritos" };
        new AlertDialog.Builder(this).setTitle("Borrar datos")
                .setMultiChoiceItems(items, checked, (d, which, on) -> checked[which] = on)
                .setPositiveButton("Borrar", (d, w) -> {
                    if (checked[0]) { WebView tmp = new WebView(this); tmp.clearCache(true); tmp.destroy(); }
                    if (checked[1]) Store.clearHistory(this);
                    if (checked[2]) { CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData(); }
                    if (checked[3]) for (Store.Entry e : Store.bookmarks(this)) Store.removeBookmark(this, e.url);
                    Toast.makeText(this, "Listo", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancelar", null).show();
    }

    // ── Piezas de la pantalla ──────────────────────────────────────────
    private void section(String title) {
        TextView t = text(title.toUpperCase(), 12, R.color.cyan);
        t.setPadding(0, pad + pad / 2, 0, pad / 3);
        t.setLetterSpacing(0.1f);
    }
    private TextView text(String value, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(getColor(color));
        t.setPadding(0, pad / 4, 0, pad / 4);
        list.addView(t);
        return t;
    }
    private RadioButton radio(String label) {
        RadioButton r = new RadioButton(this);
        r.setId(View.generateViewId());
        r.setText(label);
        r.setTextColor(getColor(R.color.text));
        return r;
    }
    private void toggle(String title, String hint, boolean value, CompoundButton.OnCheckedChangeListener listener) {
        Switch s = new Switch(this);
        s.setText(title + "\n" + hint);
        s.setTextColor(getColor(R.color.text));
        s.setChecked(value);
        s.setPadding(0, pad / 3, 0, pad / 3);
        s.setOnCheckedChangeListener(listener);
        list.addView(s);
    }
    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }
    private Button button(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(click);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }
}
