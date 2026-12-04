"use strict";
// Pruebas de QBIT Browser como app independiente (app/main.cjs): argumentos, instancia única,
// páginas internas, datos propios y cierre. Se ejecuta con: npm run test:app
const fs = require("node:fs"), os = require("node:os"), path = require("node:path"), http = require("node:http");
const { app, BrowserWindow, webContents } = require("electron");
const TMP = fs.mkdtempSync(path.join(os.tmpdir(), "qbit-browser-app-"));
app.setPath("userData", path.join(TMP, "data"));
const PORT = 47181;
const server = http.createServer((req, res) => { res.writeHead(200, { "content-type": "text/html; charset=utf-8" }); res.end(`<title>Pagina ${req.url}</title><p>${req.url}</p>`); }).listen(PORT, "127.0.0.1");
const page = fs.writeFileSync(path.join(TMP, "archivo local.html"), "<title>Archivo local</title><p>hola</p>");
process.argv.push("http://127.0.0.1:" + PORT + "/inicial");
const results = [];
const check = (name, ok, detail = "") => { results.push({ name, ok: !!ok, detail: String(detail) }); console.log((ok ? "  ✔ " : "  ✘ ") + name + (detail && !ok ? " · " + detail : "")); };
const wait = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(fn, label, timeout = 10000) { const s = Date.now(); while (Date.now() - s < timeout) { try { const v = await fn(); if (v) return v; } catch {} await wait(100); } throw new Error("Tiempo agotado: " + label); }
const titles = () => webContents.getAllWebContents().map(w => { try { return w.getTitle(); } catch { return ""; } });

const { urlsFromArgv } = require(path.join(__dirname, "..", "app", "main.cjs"));

app.whenReady().then(async () => {
  console.log("QBIT Browser — app independiente");
  try {
    // Argumentos (en desarrollo, argv[0] es Electron y argv[1] el script).
    const ex = ["electron", "app"];
    check("Dirección como argumento", JSON.stringify(urlsFromArgv([...ex, "https://example.com/a"])) === '["https://example.com/a"]');
    check("--single-argument conserva espacios y no toma opciones", JSON.stringify(urlsFromArgv([...ex, "--single-argument", "https://e.com/a b", "--inspect"])) === '["https://e.com/a b --inspect"]');
    check("En desarrollo no abre la carpeta de la app", urlsFromArgv(["electron", "--disable-setuid-sandbox", ".", "https://e.com/"], path.join(__dirname, "..")).join() === "https://e.com/");
    check("Ignora opciones sueltas", urlsFromArgv([...ex, "--foo", "--bar=1"]).length === 0);
    const local = urlsFromArgv([...ex, "archivo local.html"], TMP)[0] || "";
    check("Archivo local → file://", local.startsWith("file://") && local.includes("archivo%20local.html"), local);
    check("Ruta de Windows no se confunde con un esquema", urlsFromArgv([...ex, "C:\\no-existe\\x.html"]).length === 0);

    await waitFor(() => titles().includes("Pagina /inicial"), "abre la dirección del inicio");
    check("Abre la dirección recibida al iniciar", true);
    const shells = () => BrowserWindow.getAllWindows().filter(w => !w.isDestroyed() && w.getTitle() !== "");
    check("Ventana de QBIT Browser", shells().length >= 1);
    check("Datos en la carpeta propia de la app", fs.existsSync(path.join(TMP, "data", "settings.json")) || fs.existsSync(path.join(TMP, "data", "session.json")) || fs.readdirSync(path.join(TMP, "data")).length > 0);

    // Segunda instancia: Windows la abre con el vínculo; se abre en la ventana existente.
    const before = BrowserWindow.getAllWindows().length;
    app.emit("second-instance", {}, ["electron", "app", "--single-argument", "http://127.0.0.1:" + PORT + "/segunda"], TMP);
    await waitFor(() => titles().includes("Pagina /segunda"), "vínculo desde otra instancia");
    check("Vínculo desde otra instancia: pestaña en la ventana existente", BrowserWindow.getAllWindows().length === before);
    app.emit("second-instance", {}, ["electron", "app", "archivo local.html"], TMP);
    await waitFor(() => titles().includes("Archivo local"), "archivo local");
    check("Abrir un archivo .html (Abrir con / doble clic)", true);

    // Control desde QBIT Desktop (agente del chat): control.json + WebSocket con clave.
    const WebSocket = require("ws");
    const controlFile = path.join(TMP, "data", "control.json");
    const ctl = await waitFor(() => fs.existsSync(controlFile) && JSON.parse(fs.readFileSync(controlFile, "utf8")), "control.json");
    check("Publica el puerto de control para QBIT (control.json)", ctl.port > 0 && ctl.token.length === 64 && ctl.pid === process.pid);
    const tryConnect = headers => new Promise(resolve => { const ws = new WebSocket("ws://127.0.0.1:" + ctl.port + "/qbit-control", { headers }); ws.once("open", () => resolve(ws)); ws.once("error", () => resolve(null)); ws.once("unexpected-response", () => resolve(null)); });
    check("Rechaza conexiones sin la clave", (await tryConnect({ "x-qbit-token": "x".repeat(64) })) === null);
    check("Rechaza conexiones desde páginas web (Origin)", (await tryConnect({ "x-qbit-token": ctl.token, origin: "https://malicioso.example" })) === null);
    const ws = await tryConnect({ "x-qbit-token": ctl.token });
    check("QBIT se conecta con la clave", !!ws);
    let seq = 0;
    const request = (type, payload) => new Promise(resolve => { const id = "t" + (++seq); const on = raw => { const m = JSON.parse(String(raw)); if (m.id === id) { ws.off("message", on); resolve(m); } }; ws.on("message", on); ws.send(JSON.stringify({ id, type, payload })); });
    const tabs = await request("action", { action: "list_tabs" });
    check("El agente lista las pestañas de la app", tabs.ok && /\/inicial/.test(tabs.result.message) && /\/segunda/.test(tabs.result.message), JSON.stringify(tabs).slice(0, 200));
    const nav = await request("action", { action: "new_tab", url: "http://127.0.0.1:" + PORT + "/agente" });
    await waitFor(() => titles().includes("Pagina /agente"), "pestaña del agente");
    check("El agente abre y navega pestañas en la app", nav.ok);
    const ai = await request("ask_ai", { message: "hola" });
    check("Consulta de IA sin pestaña de IA: responde vacío (QBIT sigue con el conector)", ai.ok && !ai.result);
    const bad = await request("borrar_todo", {});
    check("Acciones desconocidas se rechazan", bad.ok === false);
    ws.close();

    // Páginas internas: información de la app independiente.
    const tabWc = webContents.getAllWebContents().find(w => w.getTitle() === "Pagina /segunda");
    await tabWc.loadURL("qbit://settings/");
    await waitFor(() => tabWc.executeJavaScript("!!document.getElementById('predeterminado')"), "configuración");
    await wait(600);
    const info = await tabWc.executeJavaScript("Q.call('appInfo')");
    check("Configuración: app independiente, sin Classroom", info.standalone === true && info.classroom === false);
    check("Sección Google Classroom oculta", await tabWc.executeJavaScript("document.getElementById('integraciones').classList.contains('hidden')"));
    const isWin = process.platform === "win32";
    check("Navegador predeterminado " + (isWin ? "disponible en Windows" : "oculto fuera de Windows"), info.defaultBrowser.supported === isWin && (await tabWc.executeJavaScript("document.getElementById('predeterminado').classList.contains('hidden')")) === !isWin);
    await tabWc.loadURL("qbit://about/");
    await waitFor(() => tabWc.executeJavaScript("document.getElementById('version').textContent.length > 0"), "acerca de");
    const version = await tabWc.executeJavaScript("document.getElementById('version').textContent");
    const pkg = require(path.join(__dirname, "..", "package.json"));
    check("Acerca de: versión propia", version.startsWith("Versión " + pkg.version) && !/QBIT Desktop/.test(version), version);
    check("Acerca de: botón Buscar actualizaciones", await tabWc.executeJavaScript("!document.getElementById('check-updates').classList.contains('hidden')"));
    const upd = await tabWc.executeJavaScript("Q.call('checkForUpdates').then(r => r.message)");
    check("Buscar actualizaciones responde", /versión instalada|última versión|Descargando/.test(upd), upd);
    // Extensión QBIT integrada, cargada desde la carpeta de la app.
    const ext = await waitFor(() => webContents.getAllWebContents().find(w => /^chrome-extension:/.test(w.getURL())) || (require("electron").session.fromPartition("persist:qbit-browser").extensions?.getAllExtensions?.() || []).find(e => /QBIT/i.test(e.name)), "extensión QBIT", 8000).catch(() => null);
    check("Extensión QBIT integrada", !!ext);
  } catch (error) { check("Sin errores inesperados", false, error.stack || error.message); }

  // Cerrar todas las ventanas cierra la app.
  let quit = false;
  app.once("will-quit", e => { quit = true; e.preventDefault(); finish(); });
  for (const w of BrowserWindow.getAllWindows()) w.close();
  setTimeout(() => { if (!quit) { check("Cerrar la última ventana cierra la app", false, BrowserWindow.getAllWindows().map(w => (w.isDestroyed() ? "x" : w.getTitle() + "/" + w.isVisible())).join(", ")); finish(); } }, 5000);
  function finish() {
    if (quit && !results.some(r => r.name.startsWith("Cerrar"))) check("Cerrar la última ventana cierra la app", true);
    check("Al cerrar se borra control.json", !fs.existsSync(path.join(TMP, "data", "control.json")));
    const passed = results.filter(r => r.ok).length;
    console.log("RESULTS:" + JSON.stringify({ passed, failed: results.length - passed, total: results.length, results }));
    server.close();
    app.exit(passed === results.length ? 0 : 1);
  }
});
