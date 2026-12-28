// Uji SESI_BROWSER_SCRIPT (AccountWebActivity.kt) di Node dengan DOM
// tiruan. Latar: 1.0.63 di HP Owner kartu browser tidak berubah sama
// sekali -- pindai lama menolak diam-diam sebelum ganti teks jalan
// (judul di dalam leluhur bersama = kartu utuh, guard tinggi kepala
// >45% layar, pola judul jangkar, teks tombol harus persis).
// Di sini script diekstrak dari source Kotlin apa adanya lalu
// dijalankan melawan struktur video Owner + varian DOM nyata.
// Semua varian wajib: teks jadi "Kontrol" + header rapat + wadah
// kanvas mengisi sisa tinggi + kanvas/lapisan input tidak disentuh
// + tidak ada simpul DOM disisipkan/dihapus.
import { readFileSync } from "node:fs";
import { execFileSync } from "node:child_process";
import vm from "node:vm";

const KT = new URL(
  "../src-tauri/plugins/account-session/android/src/main/java/com/ldjx/accountmanager/AccountWebActivity.kt",
  import.meta.url);

function ekstrakScript(sumber) {
  const marker = 'SESI_BROWSER_SCRIPT = """';
  const i = sumber.indexOf(marker);
  if (i < 0) throw new Error("SESI_BROWSER_SCRIPT tidak ketemu");
  const awal = sumber.indexOf("\n", i) + 1;
  const akhir = sumber.indexOf('\n        """', awal);
  if (akhir < 0) throw new Error("penutup SESI_BROWSER_SCRIPT tidak ketemu");
  return sumber.slice(awal, akhir);
}
const scriptBaru = ekstrakScript(readFileSync(KT, "utf8"));

// ---------- DOM tiruan secukupnya untuk API yang dipakai script ----------
class Gaya {
  constructor() { this.peta = new Map(); }
  setProperty(nama, nilai, prioritas) {
    this.peta.set(nama, { nilai: String(nilai), prioritas: prioritas || "" });
  }
  getPropertyValue(nama) { return this.peta.get(nama)?.nilai || ""; }
  getPropertyPriority(nama) { return this.peta.get(nama)?.prioritas || ""; }
  get cssText() {
    return [...this.peta].map(([k, v]) =>
      `${k}: ${v.nilai}${v.prioritas ? " !" + v.prioritas : ""};`).join(" ");
  }
  set cssText(teks) {
    this.peta.clear();
    for (const bagian of String(teks || "").split(";")) {
      const i = bagian.indexOf(":");
      if (i < 0) continue;
      const nama = bagian.slice(0, i).trim();
      let nilai = bagian.slice(i + 1).trim();
      let prioritas = "";
      if (/!important$/i.test(nilai)) {
        prioritas = "important";
        nilai = nilai.replace(/!important$/i, "").trim();
      }
      if (nama) this.peta.set(nama, { nilai, prioritas });
    }
  }
}
class SimpulTeks {
  constructor(nilai) { this.nodeType = 3; this.nodeValue = nilai; this.parentElement = null; }
  get textContent() { return this.nodeValue; }
}
function cocokSelector(el, selector) {
  return selector.split(",").some((s) => {
    s = s.trim();
    if (s === "*") return true;
    const m = s.match(/^([a-zA-Z][\w-]*)?\[([\w-]+)="([^"]*)"\]$/);
    if (m) return (!m[1] || el.tagName === m[1].toUpperCase())
      && el.getAttribute(m[2]) === m[3];
    return el.tagName === s.toUpperCase();
  });
}
class Elemen {
  constructor(tag, opsi = {}, anak = []) {
    this.tagName = tag.toUpperCase();
    this.nodeType = 1;
    this.parentElement = null;
    this.simpulAnak = [];
    this.atribut = new Map(Object.entries(opsi.attrs || {}));
    this.style = new Gaya();
    if (opsi.style) this.style.cssText = opsi.style;
    this.kotak = { width: 390, height: 40, top: 0, left: 0, ...(opsi.rect || {}) };
    for (const a of anak) this.tambah(a);
  }
  tambah(a) {
    const simpul = typeof a === "string" ? new SimpulTeks(a) : a;
    simpul.parentElement = this;
    this.simpulAnak.push(simpul);
    return simpul;
  }
  get children() { return this.simpulAnak.filter((a) => a.nodeType === 1); }
  get textContent() { return this.simpulAnak.map((a) => a.textContent).join(""); }
  getAttribute(nama) { return this.atribut.has(nama) ? this.atribut.get(nama) : null; }
  setAttribute(nama, nilai) { this.atribut.set(nama, String(nilai)); }
  contains(lain) {
    for (let e = lain; e; e = e.parentElement) if (e === this) return true;
    return false;
  }
  keturunan() {
    const hasil = [];
    const jalan = (el) => { for (const a of el.children) { hasil.push(a); jalan(a); } };
    jalan(this);
    return hasil;
  }
  querySelectorAll(selector) {
    return this.keturunan().filter((el) => cocokSelector(el, selector));
  }
  querySelector(selector) { return this.querySelectorAll(selector)[0] || null; }
  getBoundingClientRect() {
    const k = this.kotak;
    return { ...k, right: k.left + k.width, bottom: k.top + k.height };
  }
  compareDocumentPosition(lain) {
    let akar = this;
    while (akar.parentElement) akar = akar.parentElement;
    const urut = [akar, ...akar.keturunan()];
    const i = urut.indexOf(this), j = urut.indexOf(lain);
    if (j < i) return 2; // DOCUMENT_POSITION_PRECEDING
    if (j > i) return 4; // DOCUMENT_POSITION_FOLLOWING
    return 0;
  }
}
const el = (tag, opsi, anak) => new Elemen(tag, opsi, anak);
const R = (width, height, top) => ({ rect: { width, height, top, left: 0 } });

function buatDokumen(isiBody) {
  const body = el("body", R(390, 800, 0), isiBody);
  const html = el("html", R(390, 800, 0), [body]);
  const document = {
    body,
    documentElement: html,
    querySelectorAll: (s) => html.querySelectorAll(s),
    createTreeWalker(akar) {
      const teks = [];
      const jalan = (e) => {
        for (const a of e.simpulAnak) {
          if (a.nodeType === 3) teks.push(a); else jalan(a);
        }
      };
      jalan(akar);
      let i = 0;
      return { nextNode: () => teks[i++] || null };
    },
  };
  return document;
}
function jalankan(script, document) {
  const sandbox = {
    console,
    document,
    innerWidth: 390,
    innerHeight: 800,
    setTimeout,
    clearTimeout,
    setInterval: () => 0,
    addEventListener: () => {},
    MutationObserver: class { observe() {} },
    NodeFilter: { SHOW_TEXT: 4 },
    Node: { DOCUMENT_POSITION_PRECEDING: 2, DOCUMENT_POSITION_FOLLOWING: 4 },
    visualViewport: undefined,
  };
  sandbox.window = sandbox;
  sandbox.top = sandbox;
  sandbox.globalThis = sandbox;
  vm.createContext(sandbox);
  vm.runInContext(script, sandbox);
  return sandbox;
}
function hitungSimpul(akar) {
  let n = 1;
  for (const a of akar.simpulAnak) n += a.nodeType === 1 ? hitungSimpul(a) : 1;
  return n;
}

// ---------- pembangun potongan kartu ----------
const tombol = (isi, opsi = {}) => el("button", { ...R(110, 40, 100), ...opsi },
  Array.isArray(isi) ? isi : [isi]);
const kanvasBlok = () => {
  const canvas = el("canvas", { ...R(390, 420, 300), style: "width: 390px;" });
  const input = el("div", { ...R(390, 420, 300), style: "position: absolute; inset: 0;" });
  const letterbox = el("div", R(390, 460, 280), [canvas, input]);
  const wadah = el("div", { ...R(390, 500, 240), style: "margin-top: 40px;" }, [letterbox]);
  return { wadah, letterbox, canvas, input };
};
const tabBar = () => el("nav", R(390, 44, 196),
  [el("span", R(90, 30, 200), ["pr.social"])]);

let pass = 0, fail = 0;
const ok = (nama, kondisi) => {
  kondisi ? pass++ : fail++;
  console.log(`${kondisi ? "PASS" : "FAIL"} ${nama}`);
};
const gaya = (e, nama) => e.style.getPropertyValue(nama);

// Pemeriksaan bersama semua varian.
function periksaUmum(nama, ctx) {
  const { kontrol, kartu, wadah, letterbox, canvas, input, sebelum, document } = ctx;
  ok(`${nama}: teks jadi Kontrol`, kontrol.textContent.replace(/\s+/g, " ").trim() === "Kontrol"
    || kontrol.getAttribute("aria-label") === "Kontrol");
  ok(`${nama}: kartu full layar (height 760px)`, gaya(kartu, "height") === "760px");
  ok(`${nama}: kartu margin/padding nol`,
    gaya(kartu, "margin") === "0" && gaya(kartu, "padding") === "0");
  ok(`${nama}: wadah kanvas isi sisa tinggi`,
    gaya(wadah, "flex") === "1 1 auto" && gaya(wadah, "min-height") === "0"
    && gaya(wadah, "margin") === "0");
  ok(`${nama}: letterbox isi sisa tinggi`,
    gaya(letterbox, "flex") === "1 1 auto" && gaya(letterbox, "min-height") === "0");
  ok(`${nama}: kanvas tidak disentuh`, canvas.style.cssText === "width: 390px;");
  ok(`${nama}: lapisan input tidak disentuh`,
    input.style.cssText === "position: absolute; inset: 0;");
  ok(`${nama}: tidak ada simpul DOM disisip/dihapus`,
    hitungSimpul(document.documentElement) === sebelum);
}

// Varian 0: struktur video Owner -- kepala blok judul + baris tombol,
// tab, celah hitam di atas halaman, ruang kosong kanan header.
function varianOwner(script) {
  const henti = tombol("Hentikan");
  const kontrol = tombol("Kontrol browser");
  const tutup = tombol("×", R(40, 40, 100));
  const panah = tombol("↗", R(40, 40, 100));
  const judul = el("h2", R(140, 24, 48), ["Sesi browser"]);
  const status = el("p", R(180, 20, 76), ["Mengerjakan · pr.social"]);
  const blokJudul = el("div", { ...R(390, 64, 40), style: "padding: 16px;" }, [judul, status]);
  const barisAksi = el("div", { ...R(390, 56, 104), style: "padding: 8px 16px;" },
    [henti, kontrol, tutup, panah]);
  const kepala = el("header", R(390, 120, 40), [blokJudul, barisAksi]);
  const { wadah, letterbox, canvas, input } = kanvasBlok();
  const kartu = el("section", { ...R(390, 760, 40), style: "margin: 0 8px;" },
    [kepala, tabBar(), wadah]);
  const document = buatDokumen([el("div", R(390, 800, 0), [kartu])]);
  const sebelum = hitungSimpul(document.documentElement);
  jalankan(script, document);
  return { henti, kontrol, tutup, panah, judul, status, blokJudul, barisAksi,
    kepala, kartu, wadah, letterbox, canvas, input, sebelum, document };
}
{
  const v = varianOwner(scriptBaru);
  periksaUmum("v0 video Owner", v);
  ok("v0: judul Title Case Sesi Browser", v.judul.textContent === "Sesi Browser");
  ok("v0: blok judul rapat (luar 8/12/2, dalam nol)",
    gaya(v.kepala, "padding") === "8px 12px 2px"
    && gaya(v.blokJudul, "padding") === "0"
    && gaya(v.blokJudul, "margin") === "0");
  ok("v0: baris aksi rapat", gaya(v.barisAksi, "padding") === "4px 12px 8px");
  ok("v0: tutup terdorong kanan", gaya(v.tutup, "margin-left") === "auto");
  ok("v0: urutan Hentikan < Kontrol < tutup",
    Number(gaya(v.henti, "order")) < Number(gaya(v.kontrol, "order"))
    && Number(gaya(v.kontrol, "order")) < Number(gaya(v.tutup, "order")));
}

// Varian 1: judul di dalam kartu utuh tinggi >45% layar; tombol beda
// blok langsung di kartu (leluhur bersama = kartu). Ini jalur
// penolakan diam 1.0.63.
function varianKartuUtuh(script) {
  const henti = tombol("Hentikan");
  const kontrol = tombol("Kontrol browser");
  const tutup = tombol("×", R(40, 40, 100));
  const judul = el("h2", R(140, 24, 48), ["Sesi browser"]);
  const status = el("p", R(180, 20, 76), ["Menghubungkan"]);
  const blokJudul = el("div", R(390, 64, 40), [judul, status]);
  const kiri = el("div", R(130, 56, 104), [henti]);
  const kanan = el("div", R(240, 56, 104), [kontrol, tutup]);
  const { wadah, letterbox, canvas, input } = kanvasBlok();
  const isi = el("div", R(390, 760, 40), [blokJudul, kiri, kanan, tabBar(), wadah]);
  const kartu = el("section", R(390, 760, 40), [isi]);
  const document = buatDokumen([kartu]);
  const sebelum = hitungSimpul(document.documentElement);
  jalankan(script, document);
  return { henti, kontrol, tutup, judul, blokJudul, kiri, kanan,
    kartu: isi, wadah, letterbox, canvas, input, sebelum, document };
}
{
  const v = varianKartuUtuh(scriptBaru);
  periksaUmum("v1 kartu utuh >45%", v);
  ok("v1: kartu grid dua baris header", gaya(v.kartu, "display") === "grid");
  ok("v1: blok judul baris 1", gaya(v.blokJudul, "grid-row") === "1");
  ok("v1: Hentikan & Kontrol sebaris baris 2",
    gaya(v.kiri, "grid-row") === "2" && gaya(v.kanan, "grid-row") === "2");
  ok("v1: wadah kanvas baris 1fr", gaya(v.wadah, "grid-row") === "4");
  ok("v1: tutup kanan", gaya(v.tutup, "margin-left") === "auto");
}

// Varian 2: tombol beda induk di dalam satu kepala bersama judul.
{
  const henti = tombol("Hentikan");
  const kontrol = tombol("Kontrol browser");
  const tutup = tombol("×", R(40, 40, 100));
  const judul = el("h2", R(140, 24, 48), ["Sesi browser"]);
  const status = el("p", R(120, 20, 48), ["Mengerjakan"]);
  const blokJudul = el("div", R(390, 32, 40), [judul, status]);
  const kiri = el("div", R(130, 48, 80), [henti]);
  const kanan = el("div", R(240, 48, 80), [kontrol, tutup]);
  const kepala = el("header", { ...R(390, 120, 40), style: "padding: 20px;" },
    [blokJudul, kiri, kanan]);
  const { wadah, letterbox, canvas, input } = kanvasBlok();
  const kartu = el("section", R(390, 760, 40), [kepala, tabBar(), wadah]);
  const document = buatDokumen([kartu]);
  const sebelum = hitungSimpul(document.documentElement);
  jalankan(scriptBaru, document);
  periksaUmum("v2 tombol beda induk", { kontrol, kartu, wadah, letterbox,
    canvas, input, sebelum, document });
  ok("v2: kepala flex wrap rapat", gaya(kepala, "display") === "flex"
    && gaya(kepala, "flex-wrap") === "wrap"
    && gaya(kepala, "padding") === "8px 12px 6px");
  ok("v2: blok judul baris 1 penuh", gaya(blokJudul, "order") === "1"
    && gaya(blokJudul, "flex") === "1 1 100%");
  ok("v2: pembungkus tombol baris 2",
    Number(gaya(kiri, "order")) >= 3 && Number(gaya(kanan, "order")) >= 3);
  ok("v2: tutup kanan", gaya(tutup, "margin-left") === "auto");
}

// Varian 3: teks dalam span bersarang + terbelah antar-span.
for (const [nama, isiKontrol] of [
  ["v3a span bersarang", [el("span", R(110, 20, 100),
    [el("span", R(110, 20, 100), ["Kontrol browser"])])]],
  ["v3b span terbelah", [el("span", R(70, 20, 100), ["Kontrol "]),
    el("span", R(60, 20, 100), ["browser"])]],
  ["v3c ikon + teks contains", [el("span", R(20, 20, 100), ["◉ "]),
    el("span", R(110, 20, 100), ["Kontrol browser ↗"])]],
]) {
  const henti = tombol([el("span", R(90, 20, 100), ["Hentikan"])]);
  const kontrol = tombol(isiKontrol);
  const judul = el("h2", R(140, 24, 48), ["Sesi browser"]);
  const blokJudul = el("div", R(390, 40, 40), [judul]);
  const barisAksi = el("div", R(390, 56, 84), [henti, kontrol]);
  const kepala = el("header", R(390, 100, 40), [blokJudul, barisAksi]);
  const { wadah, letterbox, canvas, input } = kanvasBlok();
  const kartu = el("section", R(390, 760, 40), [kepala, tabBar(), wadah]);
  const document = buatDokumen([kartu]);
  const sebelum = hitungSimpul(document.documentElement);
  jalankan(scriptBaru, document);
  // v3c menyisakan ikon/panah di teks tombol; yang wajib frasa hilang.
  if (nama.startsWith("v3c")) {
    ok(`${nama}: frasa Kontrol browser hilang`,
      !/Kontrol\s+browser/i.test(kontrol.textContent)
      && /Kontrol/.test(kontrol.textContent));
    ok(`${nama}: kartu full layar`, gaya(kartu, "height") === "760px");
    ok(`${nama}: wadah isi sisa`, gaya(wadah, "flex") === "1 1 auto");
    ok(`${nama}: kanvas utuh`, canvas.style.cssText === "width: 390px;");
  } else {
    periksaUmum(nama, { kontrol, kartu, wadah, letterbox, canvas, input,
      sebelum, document });
  }
  ok(`${nama}: header rapat`, gaya(kepala, "padding") === "8px 12px 2px"
    && gaya(blokJudul, "padding") === "0"
    && gaya(barisAksi, "padding") === "4px 12px 8px");
}

// Varian 4: status tanpa judul pola lama (judul = nama situs,
// status "Berjalan") -- pola jangkar lama menolak di sini.
{
  const henti = tombol("Hentikan");
  const kontrol = tombol("Kontrol browser");
  const tutup = tombol("×", R(40, 40, 100));
  const judulSitus = el("h2", R(120, 24, 48), ["pr.social"]);
  const status = el("p", R(160, 20, 76), ["Berjalan · pr.social"]);
  const blokJudul = el("div", R(390, 64, 40), [judulSitus, status]);
  const barisAksi = el("div", R(390, 56, 104), [henti, kontrol, tutup]);
  const kepala = el("header", R(390, 120, 40), [blokJudul, barisAksi]);
  const { wadah, letterbox, canvas, input } = kanvasBlok();
  const kartu = el("section", R(390, 760, 40), [kepala, tabBar(), wadah]);
  const document = buatDokumen([kartu]);
  const sebelum = hitungSimpul(document.documentElement);
  jalankan(scriptBaru, document);
  periksaUmum("v4 status tanpa judul lama", { kontrol, kartu, wadah,
    letterbox, canvas, input, sebelum, document });
  ok("v4: status dikenali & dirapatkan", gaya(status, "font-size") === "13px");
  ok("v4: baris aksi rapat", gaya(barisAksi, "padding") === "4px 12px 8px");
  ok("v4: tutup kanan", gaya(tutup, "margin-left") === "auto");
}

// Varian 5: tombol ikon, label hanya di aria-label.
{
  const henti = tombol("■", { attrs: { "aria-label": "Hentikan" } });
  const kontrol = tombol("◉", { attrs: { "aria-label": "Kontrol browser" } });
  const judul = el("h2", R(140, 24, 48), ["Sesi browser"]);
  const blokJudul = el("div", R(390, 40, 40), [judul]);
  const barisAksi = el("div", R(390, 56, 84), [henti, kontrol]);
  const kepala = el("header", R(390, 100, 40), [blokJudul, barisAksi]);
  const { wadah, letterbox, canvas, input } = kanvasBlok();
  const kartu = el("section", R(390, 760, 40), [kepala, tabBar(), wadah]);
  const document = buatDokumen([kartu]);
  const sebelum = hitungSimpul(document.documentElement);
  jalankan(scriptBaru, document);
  periksaUmum("v5 aria-label saja", { kontrol, kartu, wadah, letterbox,
    canvas, input, sebelum, document });
  ok("v5: aria-label jadi Kontrol", kontrol.getAttribute("aria-label") === "Kontrol");
}

// Varian 6: satu kepala utuh judul+status+tombol seinduk langsung.
{
  const henti = tombol("Hentikan");
  const kontrol = tombol("Kontrol browser");
  const tutup = tombol("×", R(40, 40, 100));
  const judul = el("h2", R(140, 24, 48), ["Sesi browser"]);
  const status = el("p", R(120, 20, 48), ["Mengerjakan"]);
  const kepala = el("header", { ...R(390, 110, 40), style: "padding: 24px;" },
    [judul, status, henti, kontrol, tutup]);
  const { wadah, letterbox, canvas, input } = kanvasBlok();
  const kartu = el("section", R(390, 760, 40), [kepala, tabBar(), wadah]);
  const document = buatDokumen([kartu]);
  const sebelum = hitungSimpul(document.documentElement);
  jalankan(scriptBaru, document);
  periksaUmum("v6 kepala seinduk", { kontrol, kartu, wadah, letterbox,
    canvas, input, sebelum, document });
  ok("v6: judul order 1 status order 2",
    gaya(judul, "order") === "1" && gaya(status, "order") === "2");
  ok("v6: tombol sesudah status",
    Number(gaya(henti, "order")) > 2 && Number(gaya(kontrol, "order")) > 2);
  ok("v6: tutup kanan", gaya(tutup, "margin-left") === "auto");
}

// Varian 7: kartu hilang -> style dipulihkan persis.
{
  const henti = tombol("Hentikan");
  const kontrol = tombol("Kontrol browser");
  const blokJudul = el("div", R(390, 40, 40),
    [el("h2", R(140, 24, 48), ["Sesi browser"])]);
  const barisAksi = el("div", R(390, 56, 84), [henti, kontrol]);
  const kepala = el("header", R(390, 100, 40), [blokJudul, barisAksi]);
  const { wadah } = kanvasBlok();
  const kartu = el("section", { ...R(390, 760, 40), style: "margin: 0 8px;" },
    [kepala, tabBar(), wadah]);
  const document = buatDokumen([kartu]);
  const ctx = jalankan(scriptBaru, document);
  ok("v7: terpasang dulu", gaya(kartu, "height") === "760px");
  ctx.__zevuSesiBrowser();
  ok("v7: pindai ulang idempoten", kontrol.textContent.trim() === "Kontrol"
    && gaya(kartu, "height") === "760px");
  document.body.simpulAnak = [];
  ctx.__zevuSesiBrowser();
  ctx.__zevuSesiBrowser();
  ok("v7: style kartu pulih persis", kartu.style.cssText === "margin: 0 8px;");
  ok("v7: style kepala pulih", kepala.style.cssText === "");
  ok("v7: style wadah pulih", wadah.style.cssText === "margin-top: 40px;");
}

// Varian 8: kartu pratinjau kecil di aliran chat -- kepala rapat,
// teks pendek, tapi TIDAK dipaksa full layar.
{
  const henti = tombol("Hentikan");
  const kontrol = tombol("Kontrol browser");
  const blokJudul = el("div", R(350, 40, 300),
    [el("h2", R(140, 24, 308), ["Sesi browser"])]);
  const barisAksi = el("div", R(350, 56, 344), [henti, kontrol]);
  const kepala = el("header", R(350, 100, 300), [blokJudul, barisAksi]);
  const canvas = el("canvas", { ...R(350, 120, 444), style: "width: 350px;" });
  const wadah = el("div", R(350, 140, 424), [canvas]);
  const kartu = el("section", R(350, 264, 300), [kepala, wadah]);
  const document = buatDokumen([kartu]);
  jalankan(scriptBaru, document);
  ok("v8 pratinjau kecil: teks jadi Kontrol",
    kontrol.textContent.trim() === "Kontrol");
  ok("v8 pratinjau kecil: tidak dipaksa full layar",
    gaya(kartu, "height") === "");
  ok("v8 pratinjau kecil: header rapat",
    gaya(barisAksi, "padding") === "4px 12px 8px");
  ok("v8 pratinjau kecil: kanvas utuh", canvas.style.cssText === "width: 350px;");
}

// Info pembanding: script lama dari git HEAD (kalau masih versi lama)
// pada varian 1 -- membuktikan penolakan diamnya. Bukan assert.
try {
  const lama = execFileSync("git", ["show",
    "HEAD:src-tauri/plugins/account-session/android/src/main/java/com/ldjx/accountmanager/AccountWebActivity.kt"],
    { cwd: new URL("..", import.meta.url), encoding: "utf8" });
  const scriptLama = ekstrakScript(lama);
  if (scriptLama !== scriptBaru) {
    const v = varianKartuUtuh(scriptLama);
    console.log(`INFO script lama v1: kontrol="${v.kontrol.textContent.trim()}" `
      + `kartuHeight="${gaya(v.kartu, "height")}" (penolakan diam 1.0.63)`);
    const v0 = varianOwner(scriptLama);
    console.log(`INFO script lama v0: kontrol="${v0.kontrol.textContent.trim()}" `
      + `kartuHeight="${gaya(v0.kartu, "height")}"`);
  }
} catch (e) {
  console.log(`INFO pembanding lama dilewati: ${e.message}`);
}

console.log(`\n${pass} PASS, ${fail} FAIL`);
process.exit(fail ? 1 : 0);
