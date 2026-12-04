"use strict";
// QBIT Browser como app independiente. El navegador en sí está en src/ (el mismo módulo que usa QBIT Desktop).
const fs = require("node:fs");
const path = require("node:path");
const { pathToFileURL } = require("node:url");
const { execFile } = require("node:child_process");
const { app, protocol, shell } = require("electron");

const ROOT = path.join(__dirname, "..");
app.setName("QBIT Browser");
if (process.platform === "win32") app.setAppUserModelId("com.gotti23b.qbitbrowser");

// El esquema qbit:// (páginas internas) tiene que declararse antes de que la app esté lista.
protocol.registerSchemesAsPrivileged([{ scheme: "qbit", privileges: { standard: true, secure: true, supportFetchAPI: true } }]);
// Segundo plano: las ventanas no se pausan al minimizarse, quedar tapadas o perder el foco.
app.commandLine.appendSwitch("disable-renderer-backgrounding");
app.commandLine.appendSwitch("disable-background-timer-throttling");
app.commandLine.appendSwitch("disable-backgrounding-occluded-windows");

/**
 * Direcciones o archivos recibidos al abrir QBIT Browser (vínculos, "Abrir con", acceso directo).
 * Windows las pasa como "--single-argument <dirección>" (ver build/installer.nsh): todo lo que
 * sigue a esa marca es una sola dirección, aunque tenga espacios, y nunca se toma como opción.
 */
function urlsFromArgv(argv, cwd = process.cwd()) {
  const args = argv.slice(app.isPackaged ? 1 : 2);
  const single = args.indexOf("--single-argument");
  // En desarrollo ("electron . <dirección>") la carpeta de la app también llega como argumento.
  const raw = single >= 0 ? [args.slice(single + 1).join(" ")] : args.filter(a => a && !a.startsWith("-") && (app.isPackaged || path.resolve(cwd, a) !== ROOT));
  const urls = [];
  for (const item of raw) {
    const value = String(item || "").trim().replace(/^"(.*)"$/, "$1");
    if (!value) continue;
    if (/^[a-z][a-z0-9+.-]*:/i.test(value) && !/^[a-z]:[\\/]/i.test(value)) { urls.push(value); continue; }
    const file = path.resolve(cwd, value);
    if (fs.existsSync(file)) urls.push(pathToFileURL(file).href);
  }
  return urls;
}

if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  start();
}

function start() {
  const extensionDir = app.isPackaged ? path.join(process.resourcesPath, "browser-extension") : path.join(ROOT, "extension");
  const { createQbitBrowser } = require(path.join(ROOT, "src", "index.cjs"));
  let autoUpdater = null;
  try { ({ autoUpdater } = require("electron-updater")); } catch { autoUpdater = null; }

  const browser = createQbitBrowser({
    standalone: true,
    getAppRoot: () => ROOT,
    iconPath: [path.join(ROOT, "assets", "qbit-browser.ico"), path.join(ROOT, "assets", "qbit-browser.png")].find(f => fs.existsSync(f)) || null,
    extensionDir,
    dataDir: app.getPath("userData"),
    defaultBrowser: process.platform === "win32" ? {
      // Windows guarda la elección de la persona en UserChoice; QBIT Browser no puede cambiarla solo.
      isDefault: () => new Promise(resolve => {
        execFile("reg", ["query", "HKCU\\Software\\Microsoft\\Windows\\Shell\\Associations\\UrlAssociations\\https\\UserChoice", "/v", "ProgId"], { windowsHide: true }, (error, stdout) => resolve(!error && /QBITBrowserURL/i.test(String(stdout))));
      }),
      openSettings: async () => {
        try { await shell.openExternal("ms-settings:defaultapps?registeredAppUser=" + encodeURIComponent("QBIT Browser")); }
        catch { await shell.openExternal("ms-settings:defaultapps"); }
      }
    } : null,
    updates: {
      check: async () => {
        if (!app.isPackaged || !autoUpdater) return { message: "Las actualizaciones automáticas funcionan en la versión instalada." };
        const result = await autoUpdater.checkForUpdates();
        const latest = result?.updateInfo?.version;
        if (latest && latest !== app.getVersion()) return { message: "Descargando la versión " + latest + "; se instala al cerrar QBIT Browser." };
        return { message: "Ya tenés la última versión (" + app.getVersion() + ")." };
      }
    }
  });

  const openUrls = async urls => {
    if (!urls.length) { await browser.open(); return; }
    for (const url of urls) await browser.open(url);
  };

  app.on("second-instance", (_event, argv, cwd) => { void openUrls(urlsFromArgv(argv, cwd)).catch(error => console.error(error)); });
  app.on("window-all-closed", () => app.quit());

  let control = null;
  app.on("will-quit", () => control?.stop());

  app.whenReady().then(async () => {
    protocol.handle("qbit", request => browser.serveInternal(request));
    await browser.init();
    // QBIT Desktop se conecta acá para que el agente del chat maneje esta app (ver control.cjs).
    try {
      const { startControlServer } = require("./control.cjs");
      control = startControlServer({ browser, dataDir: app.getPath("userData"), version: app.getVersion() });
      await control.ready;
    } catch (error) { console.error("No se pudo iniciar el control desde QBIT:", error); }
    await openUrls(urlsFromArgv(process.argv));
    if (app.isPackaged && autoUpdater) {
      autoUpdater.autoDownload = true;
      autoUpdater.autoInstallOnAppQuit = true;
      autoUpdater.checkForUpdates().catch(() => {});
      setInterval(() => autoUpdater.checkForUpdates().catch(() => {}), 6 * 60 * 60 * 1000).unref();
    }
  }).catch(error => {
    console.error(error);
    app.exit(1);
  });
}

module.exports = { urlsFromArgv };
