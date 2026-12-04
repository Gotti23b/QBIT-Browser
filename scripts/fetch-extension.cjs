"use strict";
// Copia la extensión QBIT (fuente única: carpeta browser-extension del repo Gotti23b/QBIT) a ./extension.
// Uso: node scripts/fetch-extension.cjs [ruta a una copia local del repo QBIT]
// Sin ruta, descarga la última versión de main con git.
const fs = require("node:fs");
const os = require("node:os");
const path = require("node:path");
const { execFileSync } = require("node:child_process");
const root = path.join(__dirname, "..");
const target = path.join(root, "extension");
let source = process.argv[2] || process.env.QBIT_REPO || "";
let temp = null;
if (!source) {
  temp = fs.mkdtempSync(path.join(os.tmpdir(), "qbit-src-"));
  execFileSync("git", ["clone", "--depth", "1", "--filter=blob:none", "--sparse", "https://github.com/Gotti23b/QBIT", temp], { stdio: "inherit" });
  execFileSync("git", ["-C", temp, "sparse-checkout", "set", "browser-extension"], { stdio: "inherit" });
  source = temp;
}
const from = path.join(source, "browser-extension");
if (!fs.existsSync(path.join(from, "manifest.json"))) throw new Error("No encontré browser-extension/manifest.json en " + source);
fs.rmSync(target, { recursive: true, force: true });
fs.cpSync(from, target, { recursive: true });
if (temp) fs.rmSync(temp, { recursive: true, force: true });
const manifest = JSON.parse(fs.readFileSync(path.join(target, "manifest.json"), "utf8"));
console.log("Extensión QBIT " + manifest.version + " copiada a extension/");
