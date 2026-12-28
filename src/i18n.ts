import { english } from "./locales/en";
import { indonesian } from "./locales/id";
import { backendExactId, backendPatternsId } from "./locales/backend-id";

// Bahasa Indonesia adalah default mutlak untuk build ini.
// Pilihan tersimpan hanya "id" atau "en"; nilai lama dimigrasikan ke "id".
// Kunci terjemahan netral (bukan bahasa lain). Backend mengirim string
// kanonis English; di mode Indonesia dipetakan di sini lewat kamus persis
// + pola template. Fallback TIDAK pernah mengembalikan karakter Cina dan
// tidak pernah menampilkan sisa potongan angka/kode.
export type AppLanguage = "id" | "en";

const LANGUAGE_STORAGE_KEY = "maam_language";
const translationsEn: Readonly<Record<string, string>> = english;
const translationsId: Readonly<Record<string, string>> = indonesian;
const CJK_RE = /[\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]/;

function loadLanguage(): AppLanguage {
  try {
    const saved = localStorage.getItem(LANGUAGE_STORAGE_KEY);
    if (saved === "id" || saved === "en") return saved;
  } catch {
  }
  return "id";
}

let language = loadLanguage();
document.documentElement.lang = language === "id" ? "id-ID" : "en";
document.title = language === "en" ? "Zevu · AI Account Manager" : "Zevu · Pengelola Akun AI";

export function getLanguage(): AppLanguage {
  return language;
}

export function setLanguage(next: AppLanguage): void {
  language = next;
  document.documentElement.lang = next === "id" ? "id-ID" : "en";
  document.title = next === "en" ? "Zevu · AI Account Manager" : "Zevu · Pengelola Akun AI";
  try {
    localStorage.setItem(LANGUAGE_STORAGE_KEY, next);
  } catch {
  }
}

const ESCAPE_MAP: Record<string, string> = {
  "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
};
export function escapeHtml(value: string): string {
  // Satu lintasan (dulu 5 replace berurutan, ribuan panggilan per render)
  return value.replace(/[&<>"']/g, (c) => ESCAPE_MAP[c]);
}

type MessageValue = string | number | boolean | null | undefined;

function interpolate(message: string, values: MessageValue[]): string {
  if (values.length === 0) return message;
  return message.replace(/\{(\d+)\}/g, (placeholder, index) =>
    Number(index) < values.length ? String(values[Number(index)]) : placeholder
  );
}

function lookup(source: string): string {
  if (language === "id" && Object.hasOwn(translationsId, source)) return translationsId[source];
  if (Object.hasOwn(translationsEn, source)) return translationsEn[source];
  // Nama layanan / teks bebas: tampilkan apa adanya, kecuali sisa Cina dari
  // data lama — itu tidak pernah lolos ke layar.
  if (CJK_RE.test(source)) return language === "id" ? "Lainnya" : "Other";
  return source;
}

export function t(source: string, ...values: MessageValue[]): string {
  return interpolate(lookup(source), values);
}

// 0.2.2 performa: hasil lookup+escape per kunci tidak berubah selama
// bahasa sama; dulu dihitung ulang ratusan kali tiap render.
const tHtmlCache = new Map<string, string>();
export function tHtml(source: string, ...values: MessageValue[]): string {
  const key = `${language}\u0000${source}`;
  let base = tHtmlCache.get(key);
  if (base === undefined) {
    const message = lookup(source);
    base = message === source ? source : escapeHtml(message);
    if (tHtmlCache.size > 2000) tHtmlCache.clear();
    tHtmlCache.set(key, base);
  }
  return interpolate(base, values);
}

const compiledPatterns: ReadonlyArray<readonly [RegExp, string]> = backendPatternsId.map(
  ([source, template]) => [new RegExp(source, "s"), template] as const
);

function localizeBackendId(text: string): string | null {
  if (Object.hasOwn(backendExactId, text)) return backendExactId[text];
  for (const [re, template] of compiledPatterns) {
    const match = text.match(re);
    if (match) {
      return template.replace(/\$(\d+)/g, (_, n) => {
        const value = match[Number(n)] ?? "";
        // Parameter yang sendirinya string backend (status, sebab) ikut diterjemahkan.
        return backendExactId[value.trim()] ?? value;
      });
    }
  }
  // "Kepala pesan: detail teknis" — terjemahkan kepalanya kalau dikenal.
  const split = text.match(/^(.{3,80}?):\s+(.+)$/s);
  if (split) {
    const head = backendExactId[split[1]] ?? backendExactId[`${split[1]}:`];
    if (head) return `${head.replace(/:$/, "")}: ${localizeBackendId(split[2]) ?? split[2]}`;
  }
  return null;
}

export function tBackend(source: string): string {
  if (!source) return source;
  const trimmed = source.trim();
  if (CJK_RE.test(trimmed)) {
    // Sisa data lama / layanan luar. Jangan tampilkan Cina, jangan tampilkan
    // sisa potongan angka. Satu kalimat manusia yang jujur.
    return language === "id"
      ? "Terjadi kegagalan. Silakan coba lagi, atau buka akun tersebut untuk melihat penyebabnya."
      : "Something went wrong. Please try again, or open the account to see the cause.";
  }
  if (language === "en") return source;
  // 0.2.2 performa (terbukti harness): teks yang tidak ada di kamus
  // dulu memindai 813 pola regex SETIAP panggilan, tiap render, untuk
  // teks kuota/status yang sama persis. Hasilnya di-cache terbatas;
  // terjemahan yang tampil identik.
  const hit = tBackendCache.get(trimmed);
  if (hit !== undefined) return hit;
  const out = localizeBackendId(trimmed) ?? source;
  if (tBackendCache.size > 800) tBackendCache.clear();
  tBackendCache.set(trimmed, out);
  return out;
}
const tBackendCache = new Map<string, string>();

export function tError(err: unknown): string {
  return tBackend(String(err));
}

// Badge tahap Room Chat / Mode Ringan (18 Des 2026 malam). Backend
// menyimpan label kanonis Inggris; data lama dari aplikasi lama, impor,
// atau sinkronisasi bisa membawa label Cina mentah. Di sini label fase
// tampil dengan kata yang jelas dan kapital huruf depan tiap kata, label
// lama yang dikenal diterjemahkan dulu ke kanonisnya, dan label Cina yang
// tidak dikenal disembunyikan — bukan ditampilkan, bukan jadi kalimat
// error panjang di dalam badge. Kode karakter lama ditulis sebagai
// escape supaya source tetap nol karakter Cina; tabelnya cermin persis
// normalize_stage_label di storage.rs.
const LEGACY_STAGE: Readonly<Record<string, string>> = {
  "\u6307\u6325\u62c6\u89e3": "Command breakdown",
  "\u65b9\u6848\u521d\u7a3f": "Plan draft",
  "\u4ea4\u53c9\u8bc4\u5ba1": "Cross-review",
  "\u7efc\u5408\u5b9a\u7a3f": "Final draft",
  "\u601d\u8003\u4e2d…": "Thinking…",
  "\u8f93\u5165\u4e2d…": "Typing…",
  "\u7b49\u5f85\u6388\u6743…": "Waiting for authorization…",
  "\u5df2\u53d1\u9001\u81f3\u8fdc\u7a0b\u7535\u8111\u6267\u884c…": "Sent to remote computer for execution…",
  "\u5df2\u8bfb\u53d6\u7b14\u8bb0\uff0c\u7ee7\u7eed\u56de\u590d…": "Note read, continuing reply…",
  "\u5df2\u6267\u884c\u684c\u9762\u64cd\u4f5c\uff0c\u7b49\u5f85\u7ee7\u7eed…": "Desktop action done, waiting to continue…",
  "\u6536\u5230\u8fdc\u7a0b\u6307\u4ee4\uff0c\u6b63\u5728\u5904\u7406…": "Remote command received, processing…",
  "\u5df2\u62d2\u7edd\uff0c\u7ee7\u7eed\u5904\u7406…": "Denied, continuing…",
  "\u5df2\u6388\u6743\uff0c\u7ee7\u7eed\u6267\u884c…": "Authorized, continuing…",
  "\u5df2\u62d2\u7edd\uff0c\u7b49\u5f85\u56de\u590d…": "Denied, waiting for reply…",
  "\u8fdc\u7a0b\u5df2\u62d2\u7edd\uff0c\u7ee7\u7eed\u5904\u7406…": "Rejected remotely, continuing…",
  "\u8fdc\u7a0b\u5df2\u6388\u6743\uff0c\u7ee7\u7eed\u6267\u884c…": "Authorized remotely, continuing…",
};
const STAGE_ID: Readonly<Record<string, string>> = {
  "Command breakdown": "Komandan Memecah Tugas",
  "Plan draft": "Draf Rencana",
  "Cross-review": "Koreksi Draf",
  "Final draft": "Hasil Akhir",
};
const STAGE_EN: Readonly<Record<string, string>> = {
  "Command breakdown": "Commander Breakdown",
  "Plan draft": "Plan Draft",
  "Cross-review": "Cross-Review",
  "Final draft": "Final Draft",
};

export function tStageLabel(source: string): string {
  let v = (source ?? "").trim();
  if (!v) return "";
  if (CJK_RE.test(v)) {
    const known = LEGACY_STAGE[v];
    if (known) {
      v = known;
    } else {
      const digits = v.replace(/^A2A/, "").replace(/\D/g, ""); // angka 2 di A2A bukan nomor lompatan
      if (digits && v.startsWith("\u6307\u6325\u6d3e\u5355")) v = `Commander Dispatch \u00b7 R${digits}`;
      else if (digits && v.startsWith("\u6307\u6325\u6c47\u603b")) v = `Commander Summary \u00b7 R${digits}`;
      else if (digits && v.startsWith("A2A ") && v.includes("#")) v = `A2A relay #${digits}`;
      else if (digits && v.startsWith("A2A ")) v = `A2A relay hop ${digits}`;
      else return "";
    }
  }
  const id = language === "id";
  const exact = (id ? STAGE_ID : STAGE_EN)[v];
  if (exact) return exact;
  let m = v.match(/^Commander Dispatch \u00b7 R(\d+)$/);
  if (m) return id ? `Tugas Komandan \u00b7 R${m[1]}` : `Commander Task \u00b7 R${m[1]}`;
  m = v.match(/^Commander Summary \u00b7 R(\d+)$/);
  if (m) return id ? `Kesimpulan Komandan \u00b7 R${m[1]}` : `Commander Summary \u00b7 R${m[1]}`;
  m = v.match(/^A2A relay #(\d+)$/);
  if (m) return id ? `Estafet A2A #${m[1]}` : `A2A Relay #${m[1]}`;
  m = v.match(/^A2A relay hop (\d+)$/);
  if (m) return id ? `Estafet A2A Ke-${m[1]}` : `A2A Relay Hop ${m[1]}`;
  // Status berjalan (Berpikir…, Mengetik…, menunggu izin, dan sekelasnya)
  // kalimat informasi, lewat kamus backend biasa.
  return tBackend(v);
}
