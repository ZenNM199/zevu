#!/usr/bin/env node
// PAGAR BUILD PERMANEN (janji ke Owner, 18 Des 2026 malam WIB):
// build GAGAL kalau ada huruf Cina/CJK satu pun di kode aplikasi.
//
// Yang dipindai menyeluruh, semua yang bisa tampil atau tersimpan:
//   frontend src/ (TS, CSS, locales Indonesia/Inggris/backend, toast,
//   status, badge Paralel/Tinjauan/Relay A2A/Komandan), index.html,
//   public/ (SVG/JSON/teks), backend Rust src-tauri/src + build.rs +
//   plugin Rust (pesan sistem, notifikasi, migrasi data lama, label
//   tahap runtime), Kotlin/Java Android + string resources XML +
//   manifest + gradle (gen/android/app/src, plugins/.../android),
//   iOS Swift plugin, capabilities/permissions JSON, konfigurasi
//   tauri/Cargo/package, dan scripts/ sendiri.
// Mode --dist memindai bundel hasil Vite juga.
//
// "Huruf" = huruf Han (termasuk ekstensi + kompatibilitas + radikal),
// kana Jepang, hangul Korea, bopomofo. Tanda baca lebar-penuh
// (mis. kurung sudut di pengurai isi pengguna/AI) bukan huruf dan
// tidak digagalkan di sini; jumlahnya dilaporkan terang-terangan.
//
// Bentuk yang ditangkap, bukan cuma huruf mentah:
//   huruf mentah, escape JS/Kotlin/JSON, escape Rust, escape
//   codepoint, entitas HTML desimal/heksa, escape CSS.
//
// SATU-SATUNYA pengecualian, disengaja dan dikunci sempit: kode
// karakter label LAMA di tabel deteksi yang memang harus mengenali
// label Cina dari data lama supaya bisa diterjemahkan/dibuang
// (LEGACY_STAGE + awalan startsWith di src/i18n.ts, match input +
// starts_with + tesnya di storage.rs, plus rentang regex/range
// pendeteksinya). Di source bentuknya escape, bukan huruf mentah;
// hanya boleh muncul sebagai KUNCI/INPUT deteksi, tidak pernah
// sebagai keluaran — escape CJK di posisi lain, di file lain, atau
// huruf mentah di mana pun tetap menggagalkan build. Keluaran kedua
// tabel itu selalu label kanonis Inggris, dan label Cina tak dikenal
// dibuang/disembunyikan, jadi teks deteksi itu tidak bisa tampil.
// Di bundel dist, minifier mengubah escape kunci deteksi jadi huruf
// mentah; mode --dist hanya menerima rangkaian huruf yang persis
// ada di tabel deteksi source, satu rangkaian asing pun gagal.
//
// Jalan tiap build: "npm run build" menjalankannya sebelum tsc dan
// mode --dist sesudah Vite; build-zevu.sh juga menjalankannya di
// awal. Keluar bukan-nol = build berhenti.

import { readFileSync, readdirSync, statSync, existsSync } from "node:fs";
import { join, relative, extname, dirname } from "node:path";
import { fileURLToPath } from "node:url";

const APP = join(dirname(fileURLToPath(import.meta.url)), "..");
const DIST = process.argv.includes("--dist");

const isCjkLetter = (cp) =>
  (cp >= 0x3400 && cp <= 0x4dbf) || // Han ekstensi A
  (cp >= 0x4e00 && cp <= 0x9fff) || // Han
  (cp >= 0xf900 && cp <= 0xfaff) || // Han kompatibilitas
  (cp >= 0x20000 && cp <= 0x2fa1f) || // Han ekstensi B..I + kompat.
  (cp >= 0x2e80 && cp <= 0x2fdf) || // radikal
  (cp >= 0x31c0 && cp <= 0x31ef) || // goresan
  (cp >= 0x3040 && cp <= 0x30ff) || // hiragana + katakana
  (cp >= 0x31f0 && cp <= 0x31ff) || // katakana ekstensi
  (cp >= 0xff66 && cp <= 0xff9d) || // katakana setengah-lebar
  (cp >= 0xac00 && cp <= 0xd7af) || // hangul
  (cp >= 0x1100 && cp <= 0x11ff) || // jamo
  (cp >= 0x3130 && cp <= 0x318f) ||
  (cp >= 0xa960 && cp <= 0xa97f) ||
  (cp >= 0xd7b0 && cp <= 0xd7ff) ||
  (cp >= 0x3100 && cp <= 0x312f) || // bopomofo
  (cp >= 0x31a0 && cp <= 0x31bf);
const isCjkPunct = (cp) =>
  (cp >= 0x3000 && cp <= 0x303f) || (cp >= 0xfe30 && cp <= 0xfe4f) ||
  (cp >= 0xff00 && cp <= 0xff65) || (cp >= 0xffe0 && cp <= 0xffef);

const TEXT_EXT = new Set([".ts", ".tsx", ".js", ".mjs", ".cjs", ".css",
  ".html", ".htm", ".json", ".rs", ".kt", ".kts", ".java", ".xml",
  ".svg", ".toml", ".properties", ".swift", ".txt", ".gradle", ".pro",
  ".plist", ".yaml", ".yml", ".sh", ".resolved"]);
const SKIP_DIR = new Set(["node_modules", "build", ".gradle", ".kotlin",
  "target", ".git", "jniLibs", "libs"]);

function walk(p, out = []) {
  if (!existsSync(p)) return out;
  const st = statSync(p);
  if (st.isFile()) { out.push(p); return out; }
  for (const name of readdirSync(p)) {
    if (SKIP_DIR.has(name)) continue;
    walk(join(p, name), out);
  }
  return out;
}

// Escape yang bisa menyembunyikan huruf: \uXXXX, \u{XXXX}, \UXXXXXXXX,
// &#123; &#x1f; dan (di CSS) \XXXX.
function escapesIn(line, isCss) {
  const found = [];
  const push = (cp, index, raw) => { if (isCjkLetter(cp)) found.push({ cp, index, raw }); };
  for (const m of line.matchAll(/\\u\{([0-9a-fA-F]{1,6})\}/g)) push(parseInt(m[1], 16), m.index, m[0]);
  for (const m of line.matchAll(/\\u([0-9a-fA-F]{4})/g)) push(parseInt(m[1], 16), m.index, m[0]);
  for (const m of line.matchAll(/\\U([0-9a-fA-F]{8})/g)) push(parseInt(m[1], 16), m.index, m[0]);
  for (const m of line.matchAll(/&#x([0-9a-fA-F]+);/g)) push(parseInt(m[1], 16), m.index, m[0]);
  for (const m of line.matchAll(/&#(\d+);/g)) push(parseInt(m[1], 10), m.index, m[0]);
  if (isCss) for (const m of line.matchAll(/\\([0-9a-fA-F]{4,6})\b/g)) push(parseInt(m[1], 16), m.index, m[0]);
  return found;
}

// Apakah escape di posisi ini input deteksi label lama yang sah?
// Dikunci per file + per bentuk baris; keluaran tidak pernah lolos.
function allowedEscape(rel, line, index, ctx) {
  const before = line.slice(0, index);
  if (rel === "src/i18n.ts") {
    if (line.includes("const CJK_RE =")) return "rentang regex pendeteksi";
    // Kunci LEGACY_STAGE: escape sebelum '":' di dalam bloknya.
    if (ctx.inLegacyStage && !before.includes('":')) return "kunci deteksi label lama";
    // Awalan label berangka: di dalam startsWith("...") saja.
    if (/startsWith\("[^"]*$/.test(before)) return "awalan deteksi label lama";
    return null;
  }
  if (rel === "src-tauri/src/storage.rs") {
    if (line.includes("'..='") && line.includes(".contains(")) return "rentang pendeteksi";
    // Match input normalize_stage_label: escape sebelum '" =>'.
    if (ctx.inNormalize && !before.includes('" =>') && line.includes('" =>')) return "input deteksi label lama";
    if (/starts_with\("[^"]*$/.test(before)) return "awalan deteksi label lama";
    // Input tes label lama: di dalam normalize_stage_label("...").
    if (ctx.inLegacyTest && /normalize_stage_label\("[^"]*$/.test(before)) return "input tes label lama";
    return null;
  }
  return null;
}

function scanSource() {
  const roots = ["src", "index.html", "public", "scripts", "package.json",
    "src-tauri/src", "src-tauri/build.rs", "src-tauri/plugins",
    "src-tauri/capabilities", "src-tauri/permissions",
    "src-tauri/tauri.conf.json", "src-tauri/tauri.android.conf.json",
    "src-tauri/tauri.desktop.conf.json", "src-tauri/Cargo.toml",
    "src-tauri/Info.ios.plist",
    "src-tauri/gen/android/app/src", "src-tauri/gen/android/app/tauri.properties",
    "src-tauri/gen/android/buildSrc/src"];
  const files = roots.flatMap((r) => walk(join(APP, r)))
    .filter((f) => TEXT_EXT.has(extname(f)) || f.endsWith("tauri.properties"));
  const problems = [];
  let punct = 0, allowed = 0;
  const allowedKinds = {};
  for (const file of files) {
    const rel = relative(APP, file);
    const text = readFileSync(file, "utf8");
    const ctx = { inLegacyStage: false, inNormalize: false, inLegacyTest: false };
    text.split("\n").forEach((line, i) => {
      if (line.includes("const LEGACY_STAGE")) ctx.inLegacyStage = true;
      else if (ctx.inLegacyStage && line.trim() === "};") ctx.inLegacyStage = false;
      if (line.includes("pub fn normalize_stage_label")) ctx.inNormalize = true;
      else if (ctx.inNormalize && line.startsWith("}")) ctx.inNormalize = false;
      if (line.includes("fn legacy_stage_labels_become_canonical_never_raw")) ctx.inLegacyTest = true;
      else if (ctx.inLegacyTest && line.trim() === "}") ctx.inLegacyTest = false;
      for (const ch of line) {
        const cp = ch.codePointAt(0);
        if (isCjkPunct(cp)) punct++;
        if (isCjkLetter(cp))
          problems.push(`${rel}:${i + 1} huruf CJK mentah U+${cp.toString(16).toUpperCase()} :: ${line.trim().slice(0, 120)}`);
      }
      for (const e of escapesIn(line, rel.endsWith(".css"))) {
        const why = allowedEscape(rel, line, e.index, ctx);
        if (why) { allowed++; allowedKinds[why] = (allowedKinds[why] || 0) + 1; }
        else problems.push(`${rel}:${i + 1} escape huruf CJK ${e.raw} di luar tabel deteksi label lama :: ${line.trim().slice(0, 120)}`);
      }
    });
  }
  // Pagar jalur tampil: badge tahap hanya boleh dirender lewat
  // tStageLabel (yang menerjemahkan/menyembunyikan label lama).
  const main = readFileSync(join(APP, "src/main.ts"), "utf8");
  if (!main.includes("tStageLabel(msg.stageLabel)"))
    problems.push("src/main.ts badge tahap tidak lagi lewat tStageLabel");
  for (const m of main.matchAll(/\$\{[^}]*\.stageLabel[^}]*\}/g))
    if (!m[0].includes("tStageLabel"))
      problems.push(`src/main.ts stageLabel dirender mentah :: ${m[0].slice(0, 120)}`);
  return { files: files.length, problems, punct, allowed, allowedKinds };
}

// Rangkaian huruf deteksi yang sah, diturunkan dari tabel source.
function allowedRuns() {
  const i18n = readFileSync(join(APP, "src/i18n.ts"), "utf8");
  const runs = new Set();
  const addString = (s) => {
    let cur = "";
    for (const ch of s) {
      if (isCjkLetter(ch.codePointAt(0))) cur += ch;
      else { if (cur) runs.add(cur); cur = ""; }
    }
    if (cur) runs.add(cur);
  };
  const block = i18n.slice(i18n.indexOf("const LEGACY_STAGE"), i18n.indexOf("const STAGE_ID"));
  for (const m of block.matchAll(/"((?:\\u[0-9a-fA-F]{4}|[^"\\])*)"\s*:/g))
    addString(m[1].replace(/\\u([0-9a-fA-F]{4})/g, (_, h) => String.fromCodePoint(parseInt(h, 16))));
  for (const m of i18n.matchAll(/startsWith\("((?:\\u[0-9a-fA-F]{4})+)"\)/g))
    addString(m[1].replace(/\\u([0-9a-fA-F]{4})/g, (_, h) => String.fromCodePoint(parseInt(h, 16))));
  return runs;
}

function scanDist() {
  const runs = allowedRuns();
  const rangeEscapes = new Set([0x3400, 0x4dbf, 0x4e00, 0x9fff, 0xf900, 0xfaff]);
  const files = walk(join(APP, "dist")).filter((f) => TEXT_EXT.has(extname(f)));
  const problems = [];
  let detection = 0;
  for (const file of files) {
    const rel = relative(APP, file);
    const text = readFileSync(file, "utf8");
    let cur = "";
    const flush = () => {
      if (!cur) return;
      if (runs.has(cur)) detection++;
      else problems.push(`${rel} rangkaian huruf CJK asing di bundel (${[...cur].length} huruf, mulai U+${cur.codePointAt(0).toString(16).toUpperCase()})`);
      cur = "";
    };
    for (const ch of text) { if (isCjkLetter(ch.codePointAt(0))) cur += ch; else flush(); }
    flush();
    for (const e of escapesIn(text, rel.endsWith(".css")))
      if (!rangeEscapes.has(e.cp))
        problems.push(`${rel} escape huruf CJK ${e.raw} di bundel di luar rentang pendeteksi`);
  }
  return { files: files.length, problems, detection, runCount: runs.size };
}

const r = DIST ? scanDist() : scanSource();
if (r.problems.length) {
  console.error(`TES CINA GAGAL (${DIST ? "dist" : "source"}): ${r.problems.length} temuan. Build dihentikan.`);
  for (const p of r.problems.slice(0, 40)) console.error("  " + p);
  process.exit(1);
}
if (DIST)
  console.log(`TES CINA LOLOS (dist): ${r.files} file bundel, nol huruf CJK asing; ${r.detection} rangkaian kunci deteksi label lama (dari ${r.runCount} rangkaian sah di tabel source, tidak pernah tampil).`);
else
  console.log(`TES CINA LOLOS (source): ${r.files} file, nol huruf Cina/CJK mentah, nol escape CJK di luar deteksi label lama (${r.allowed} escape deteksi sah: ${JSON.stringify(r.allowedKinds)}); tanda baca lebar-penuh bukan huruf: ${r.punct}.`);
