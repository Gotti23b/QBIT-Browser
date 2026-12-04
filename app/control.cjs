"use strict";
// Control desde QBIT Desktop: QBIT le pide a esta app que maneje el navegador (el agente de IA del
// chat: navegar, leer, hacer clic…) o que consulte una pestaña de IA abierta.
//
// Servidor WebSocket solo en 127.0.0.1, en un puerto libre. El puerto y una clave al azar se
// guardan en control.json, dentro de la carpeta de datos de QBIT Browser del usuario: solo los
// programas de esa misma cuenta pueden leerla. Se rechaza toda conexión sin la clave y toda conexión
// que venga de una página web (las páginas siempre mandan el encabezado Origin).
const fs = require("node:fs");
const path = require("node:path");
const crypto = require("node:crypto");
const WebSocket = require("ws");

const MAX_MESSAGE = 1024 * 1024;

function startControlServer({ browser, dataDir, version }) {
  const token = crypto.randomBytes(32).toString("hex");
  const tokenBuffer = Buffer.from(token);
  const file = path.join(dataDir, "control.json");
  const server = new WebSocket.Server({
    host: "127.0.0.1",
    port: 0,
    path: "/qbit-control",
    maxPayload: MAX_MESSAGE,
    verifyClient: (info, done) => {
      const given = Buffer.from(String(info.req.headers["x-qbit-token"] || ""));
      const ok = !info.req.headers.origin && given.length === tokenBuffer.length && crypto.timingSafeEqual(given, tokenBuffer);
      done(ok, ok ? undefined : 401, ok ? undefined : "No autorizado");
    }
  });
  const handlers = {
    ping: () => ({ ok: true, version }),
    action: payload => browser.executeAction(payload && typeof payload === "object" ? payload : {}),
    ask_ai: payload => browser.askAI(String(payload?.message || "").slice(0, 12000)),
    open: async payload => { await browser.open(typeof payload?.url === "string" ? payload.url : ""); return { ok: true }; }
  };
  server.on("connection", socket => {
    socket.on("message", async raw => {
      let message;
      try { message = JSON.parse(String(raw)); } catch { return; }
      const id = message?.id, handler = handlers[message?.type];
      if (!id) return;
      const reply = data => { if (socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify({ id, ...data })); };
      if (!handler) { reply({ ok: false, error: "Acción desconocida." }); return; }
      try { reply({ ok: true, result: await handler(message.payload) }); }
      catch (error) { reply({ ok: false, error: error?.message || String(error) }); }
    });
  });
  const ready = new Promise((resolve, reject) => {
    server.once("listening", () => {
      const info = { port: server.address().port, token, pid: process.pid, version };
      fs.mkdirSync(dataDir, { recursive: true });
      fs.writeFileSync(file, JSON.stringify(info), { mode: 0o600 });
      resolve(info);
    });
    server.once("error", reject);
  });
  const stop = () => {
    try { const saved = JSON.parse(fs.readFileSync(file, "utf8")); if (saved.pid === process.pid) fs.rmSync(file, { force: true }); } catch {}
    try { server.close(); } catch {}
  };
  return { ready, stop, file };
}

module.exports = { startControlServer };
