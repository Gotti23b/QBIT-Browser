"use strict";
// Genera assets/qbit-browser.ico (Windows) y assets/qbit-browser.png desde assets/qbit-browser.svg.
const fs = require("node:fs");
const path = require("node:path");
const sharp = require("sharp");
const root = path.join(__dirname, "..");
const source = path.join(root, "assets", "qbit-browser.svg");
(async () => {
  const sizes = [16, 24, 32, 48, 64, 128, 256];
  const images = [];
  for (const size of sizes) images.push(await sharp(source, { density: 512 }).resize(size, size, { fit: "contain" }).png().toBuffer());
  const header = Buffer.alloc(6 + images.length * 16);
  header.writeUInt16LE(0, 0); header.writeUInt16LE(1, 2); header.writeUInt16LE(images.length, 4);
  let offset = header.length;
  images.forEach((png, i) => {
    const e = 6 + i * 16, size = sizes[i];
    header.writeUInt8(size === 256 ? 0 : size, e); header.writeUInt8(size === 256 ? 0 : size, e + 1);
    header.writeUInt16LE(1, e + 4); header.writeUInt16LE(32, e + 6);
    header.writeUInt32LE(png.length, e + 8); header.writeUInt32LE(offset, e + 12);
    offset += png.length;
  });
  fs.writeFileSync(path.join(root, "assets", "qbit-browser.ico"), Buffer.concat([header, ...images]));
  fs.writeFileSync(path.join(root, "assets", "qbit-browser.png"), await sharp(source, { density: 512 }).resize(512, 512).png().toBuffer());
  console.log("Íconos generados: qbit-browser.ico (" + sizes.join(", ") + ") y qbit-browser.png (512)");
})().catch(error => { console.error(error); process.exitCode = 1; });
