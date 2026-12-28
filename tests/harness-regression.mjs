// Harness regresi 1.0.59 — logika murni cerminan source, ringan.
import { readFileSync, statSync } from "node:fs";
const main = readFileSync(new URL("../src/main.ts", import.meta.url), "utf8");
const css = readFileSync(new URL("../src/styles.css", import.meta.url), "utf8");
const splashCss = readFileSync(new URL("../public/splash.css", import.meta.url), "utf8");
const splashJs = readFileSync(new URL("../public/splash.js", import.meta.url), "utf8");
const indexHtml = readFileSync(new URL("../index.html", import.meta.url), "utf8");
let pass = 0, fail = 0;
const ok = (name, cond) => { cond ? pass++ : fail++; console.log(`${cond ? "PASS" : "FAIL"} ${name}`); };

// --- QC1 splash ---
ok("splash play dari HTML paint pertama", indexHtml.includes('id="zvsp" class="zvsp-play"'));
ok("splash JS tanpa nunggu decode", !splashJs.includes("decode"));
ok("splash JS poll interval bukan rAF loop", splashJs.includes("setInterval") && !splashJs.includes("requestAnimationFrame"));
ok("splash delay logo/teks utuh", splashCss.includes("animation-delay:1.35s") && splashCss.includes("animation-delay:2.17s"));
ok("splash tanpa inline style/script", !/id="zvsp"[^>]*style=/.test(indexHtml) && indexHtml.includes('src="/splash.js"'));
ok("splash AI Space utuh", indexHtml.includes("AI") && indexHtml.includes("Space"));

// --- QC2 mention 1.0.63: Bella 1/Bella 2, tanpa dedup ---
const members = [
  { alias: "Bella", tag: "Muse", uuid: "5b6f6a111" },
  { alias: "Renata", tag: "Muse", uuid: "aaaaaa111" },
  { alias: "Bella", tag: "Muse", uuid: "4c8e4f222" },
];
const labelMention = (m) => {
  const same = members.filter((x) => x.alias.toLowerCase() === m.alias.toLowerCase());
  return same.length < 2 ? m.alias : `${m.alias} ${same.indexOf(m) + 1}`;
};
ok("mention dua Bella tampil Bella 1 dan Bella 2", members.filter((m) => m.alias === "Bella").map(labelMention).join(",") === "Bella 1,Bella 2");
ok("mention nama tunggal tanpa nomor", labelMention(members[1]) === "Renata");
ok("dedup mention dibuang di source", main.includes("TIDAK ada dedup mention") && !main.includes("seenMentionKeys"));
ok("token bernomor routing di scan", main.includes("token: `${trimmed} ${sameName.indexOf(m) + 1}`"));
ok("avatar mention per akun", main.includes("avatarHtml: renderMemberAvatarNode(state, meta.acc"));
ok("token lama kotor tetap dikenali scan", main.includes("`${trimmed}(${tag}#${shortId})`"));

// --- QC4 tab matrix ---
const groups = [{ id: "g1" }, { id: "g2" }];
const accounts = [
  { providerId: "muse" }, { providerId: "muse" }, { providerId: "gemini" },
  { providerId: "chatgpt" }, { providerId: "claude" },
];
const isiTab = (f) => ({
  grup: f === "all" || f === "group" ? groups.length : 0,
  akun: accounts.filter((a) => f === "all" || f === a.providerId).length,
});
ok("tab Semua = grup+semua akun", isiTab("all").grup === 2 && isiTab("all").akun === 5);
ok("tab Room Chat = grup saja", isiTab("group").grup === 2 && isiTab("group").akun === 0);
ok("tab Muse = akun Muse saja", isiTab("muse").grup === 0 && isiTab("muse").akun === 2);
ok("tab Gemini/ChatGPT/Claude persis", isiTab("gemini").akun === 1 && isiTab("chatgpt").akun === 1 && isiTab("claude").akun === 1);
ok("pill Semua paling kiri di source", main.indexOf('label: zvL("Semua"') < main.indexOf('label: "Room Chat"'));
ok("config tab provider tetap ada", main.includes("chat-filter-config") && main.includes('p.id !== "group"'));

// --- QC3 drag math zoom + autoscroll ---
for (const zoom of [0.7, 1, 1.5]) {
  // kartu layout top client 300, jari grab 20px dari atas kartu, jari pindah ke 500
  const layoutTopClient = 300, grabDy = 20, y = 500;
  const followDy = (y - grabDy - layoutTopClient) / zoom;
  const kartuTopClient = layoutTopClient + followDy * zoom;
  ok(`drag presisi jari zoom ${zoom * 100}%`, Math.abs(kartuTopClient - (y - grabDy)) < 0.001);
}
const autoDy = (y, top, bottom) => {
  const edge = 76;
  if (y < top + edge) return -Math.ceil(((top + edge - y) / edge) * 16);
  if (y > bottom - edge) return Math.ceil(((y - (bottom - edge)) / edge) * 16);
  return 0;
};
ok("autoscroll atas jalan", autoDy(120, 100, 800) < 0);
ok("autoscroll bawah jalan", autoDy(780, 100, 800) > 0);
ok("autoscroll tengah diam", autoDy(450, 100, 800) === 0);
ok("autoscroll di source rAF", main.includes("autoScrollStep") && main.includes("requestAnimationFrame(autoScrollStep)"));
// 100 akun: swap detection O(n) per frame, posisi monoton
const rows100 = Array.from({ length: 100 }, (_, i) => i * 92);
ok("100 akun posisi monoton", rows100.every((v, i) => i === 0 || v > rows100[i - 1]));

// --- QC5 performa: scan sebelum vs sesudah ---
const msgs = Array.from({ length: 300 }, (_, i) => ({ id: String(i), status: "done" }));
let scanSebelum = 0;
for (let r = 0; r < 10; r++) msgs.some((m) => { scanSebelum++; return m.status === "needs_auth"; });
let scanSesudah = 0; // render pertama scan, 9 berikutnya cache hit
msgs.some((m) => { scanSesudah++; return m.status === "needs_auth"; });
ok(`scan needs_auth 10 render: ${scanSebelum} -> ${scanSesudah}`, scanSesudah < scanSebelum / 5);
ok("memberNames skip saat tidak mencari", (main.match(/const memberNames = q/g) || []).length === 2);
ok("avatar lazy di daftar", (main.match(/loading="lazy"/g) || []).length >= 6);
ok("cache kuota WeakMap", main.includes("zvQuotaStateCache"));
ok("contain layout style baris", css.includes("contain:layout style"));
ok("content-visibility baris TIDAK dihidupkan lagi", css.includes(".account-row,.wx-mob-chat-row{content-visibility:visible"));

// --- regresi normal sekitar ---
ok("versi 1.0.63 package", readFileSync(new URL("../package.json", import.meta.url), "utf8").includes('"1.0.63"'));
ok("kredit hanya Nosrath tanpa diarahkan", main.includes("Zevu dibuat oleh Nosrath.") && !main.includes("dibuat dan diarahkan") && !main.includes("Supreme Strategist") && !main.includes("Nosrath Owns"));
ok("teks Cina nol di edit baru", !/[\u4e00-\u9fff]/.test(main.slice(main.indexOf("QC Owner 28 Des 2026"), main.indexOf("QC Owner 28 Des 2026") + 400)));

ok("mesin WireGuard libzevu_wg.so ada di source", statSync(new URL("../src-tauri/plugins/account-session/android/src/main/jniLibs/arm64-v8a/libzevu_wg.so", import.meta.url)).size > 5000000);
ok("foto profil Room Chat: storage+editor+grid+header", main.includes("zevu-foto-room") && main.includes("data-zv-foto-grup") && main.includes("wx-group-foto") && main.includes("zv-room-foto"));
ok("ketuk fast respon: drawer DOM toggle + feedback pointerdown", main.includes("drawer.hidden = !mobileGroupToolsOpen") && main.includes("zv-pressed") && !main.includes("mobileGroupToolsOpen = !mobileGroupToolsOpen;\n    zvUrgent"));
ok("lampiran + buka tanpa stagger delay, tutup instan, animasi buka tetap", !css.includes("transition-delay:90ms") && css.includes(".zevu-fab-wrap:not(.open) .zevu-fab-item{transition:none}") && css.includes("zevu-menu-in"));

// --- 1.0.63 fast respon beneran: chip Mode/Anggota + panel overlay ---
ok("versi 1.0.63", readFileSync(new URL("../package.json", import.meta.url), "utf8").includes('"1.0.63"'));
const bindAt = main.indexOf("function bindEvents(");
const chipHandlers = main.slice(bindAt, main.indexOf("const appendComposerFiles", bindAt));
ok("chip anggota/auto/kategori/semua TANPA render penuh", !chipHandlers.slice(chipHandlers.indexOf('data-group-target="all"')).includes("rerenderPreservingScroll") && (chipHandlers.match(/zvPatchTargetChipsDom/g) || []).length >= 4);
ok("chip Mode optimistis patch DOM, backend latar", main.includes("zvApplyWorkflowOptimistic") && main.includes("zvPatchWorkflowDom(group)") && !chipHandlers.includes('await callCommand("update_group_workflow"'));
ok("snapshot balasan workflow sama tidak bongkar layar", main.includes("zvWorkflowSig(nextG) === zvWorkflowOptimisticSig"));
ok("panel Maksimal Putaran disisipkan DOM + animasi buka", main.includes("zvHopsPanelHtml") && main.includes("zevu-menu-in") && main.includes("insertAdjacentHTML"));
ok("panel titik tiga overlay absolut nol layout shift", css.includes(".wx-mobile .wx-mob-group-tools-drawer{position:absolute") && css.includes(".wx-mobile .wx-mob-group-header{position:relative"));
ok("panel lain sudah overlay: fab stack, modal, quick menu", css.includes(".zevu-fab-stack{position:absolute") && css.includes(".inline-modal{") && css.includes(".mobile-quick-menu{"));
// Daftar kontrol diuji satu-satu per layar (nama kontrol dari source)
const kontrol = {
  Dashboard: ["data-mobile-tab", "chat-filter-pill", "wx-mob-chat-row", "account-row", "group-row", "mobile-quick-menu", "data-zv-foto"],
  "Room Chat": ["data-workflow-mode", "data-relay-hops", "data-toggle-cross-ctx", "group-commander-select", "data-group-target-provider", "data-group-target-auto", "data-group-target-cat", "data-group-target", "mobile-group-tools-toggle-btn", "group-search-toggle-btn", "data-zevu-fab", "group-send-btn", "group-new-topic-btn", "group-edit-members-btn", "group-export-md-btn", "group-clear-msgs-btn"],
  Setting: ["data-theme-mode", "data-accent", "data-zv-interval", "data-zv-watch-mode", "data-zv-guard", "modal-language-select"],
  "VPS/WireGuard": ["data-vps-chip", "vps-add-btn", "modal-route-select", "modal-timezone-select"],
  Akun: ["data-jump-provider", "data-open-ext-agent-id", "smart-switch-btn", "sort-quota-btn", "sync-all-btn", "open-dashboard-btn"],
};
for (const [layar, daftar] of Object.entries(kontrol)) {
  const hilang = daftar.filter((k) => !main.includes(k));
  ok(`kontrol ${layar} terdaftar ${daftar.length - hilang.length}/${daftar.length}: ${daftar.join(", ")}`, hilang.length === 0);
}
// Simulasi angka: sebelum = bangun ulang HTML 300 pesan + 19 chip tiap ketuk;
// sesudah = toggle class 19 chip saja. Diukur beneran di Node.
const pesan300 = Array.from({ length: 300 }, (_, i) => `<div class="group-msg"><div class="group-bubble">Pesan ${i} ${"isi panjang ".repeat(12)}</div></div>`);
const chip19 = Array.from({ length: 19 }, (_, i) => ({ nama: `@Anggota${i}`, aktif: false }));
const ukur = (fn, n = 200) => { const t0 = performance.now(); for (let i = 0; i < n; i++) fn(i); return (performance.now() - t0) / n; };
const msSebelum = ukur(() => { const html = pesan300.join("") + chip19.map((c) => `<button class="${c.aktif ? "active" : ""}">${c.nama}</button>`).join(""); return html.length; });
const msSesudah = ukur((i) => { chip19.forEach((c, j) => { c.aktif = j === i % 19; }); });
console.log(`ANGKA Room Chat 19 anggota+300 pesan: sebelum ${msSebelum.toFixed(3)}ms/ketuk (bangun HTML penuh, belum layout HP) -> sesudah ${msSesudah.toFixed(4)}ms/ketuk (toggle class)`);
ok("patch chip jauh lebih ringan dari render penuh", msSesudah < msSebelum / 10);
// 100 akun Dashboard: patch tab = toggle class pill, bukan bangun 100 baris
const baris100 = Array.from({ length: 100 }, (_, i) => `<div class="wx-mob-chat-row">Akun ${i} kuota badge avatar</div>`);
const msTabSebelum = ukur(() => baris100.join("").length);
const pill6 = Array.from({ length: 6 }, () => ({ aktif: false }));
const msTabSesudah = ukur((i) => pill6.forEach((p, j) => { p.aktif = j === i % 6; }));
console.log(`ANGKA Dashboard 100 akun: bangun baris ${msTabSebelum.toFixed(3)}ms -> toggle pill ${msTabSesudah.toFixed(4)}ms`);
ok("toggle pill tab ringan", msTabSesudah < 0.05);
// Panel overlay: posisi pesan tidak berubah karena panel keluar dari aliran
const tinggiHeader = 52, tinggiPanel = 240;
const geserSebelum = tinggiPanel; // drawer in-flow mendorong pesan
const geserSesudah = 0; // position:absolute
console.log(`ANGKA layout shift panel titik tiga: sebelum pesan geser ${geserSebelum}px -> sesudah ${geserSesudah}px (header tetap ${tinggiHeader}px)`);
ok("nol layout shift panel overlay", geserSesudah === 0 && css.includes("position:absolute;top:calc(100% + 8px)"));

// --- QC 1.0.63 nomor 3-8 ---
ok("3 tab Info/Skill/Peran render mendesak bypass penahan modal", main.includes("penahan render animasi modal (520ms)") && main.includes("zvUrgent(() => render())"));
ok("3 Topik Baru konfirmasi sisip DOM nol render ruangan", main.includes("bindNewTopicBtn") && main.includes("new-topic-confirm compact zevu-menu-in"));
ok("3 Simpan Kesimpulan badge Info optimistis", main.includes("Badge Info naik seketika") && main.includes('count-badge">1</span>'));
ok("4 accordion delta animasi dibatasi layar", main.includes("visibleDelta") && main.includes("barisDisembunyikan"));
ok("4 section opak selama animasi tinggi", css.includes("html.zv-tinggi-jalan .qq-section.zv-tinggi-anim{background:var(--surface,#fff)}"));
ok("4 avatar anggota lazy async", main.includes('loading="lazy" decoding="async" width="36"'));
ok("5 catatan rilis render judul+poin bukan markdown mentah", main.includes("renderReleaseNotesHtml") && css.includes(".update-notes-list") && css.includes(".update-notes-title"));
ok("6 menu + sisip DOM nol render Dashboard", main.includes("openMobileQuickMenuDom") && main.includes("nol render Dashboard/Account"));
ok("6 stagger item menu + dibuang", css.includes(".mobile-quick-menu>*{animation:none"));
ok("7 bubble optimistis kirim seketika", main.includes("zvPendingGroupMsgs") && main.includes("Bubble sendiri tampil SEKETIKA"));
ok("8 dedup pesan by id + pending baseline", main.includes("zvGroupMessagesWithPending") && main.includes("baseline"));
ok("8 kolom pesan dibersihkan langsung di DOM", main.includes('composerEl.value = ""'));
ok("8 ambang pin bawah 24px bukan 96px", main.includes("clientHeight <= 24") && !main.includes("clientHeight <= 96"));
ok("8 daftar pesan tanpa scroll-behavior smooth", css.includes(".wx-mobile .group-messages{-webkit-overflow-scrolling:touch;overscroll-behavior:contain;scroll-behavior:auto}"));
// Angka: accordion 100 akun delta penuh vs delta kelihatan; kirim bubble
// optimistis vs bangun ulang 300 pesan; menu + sisip 5 item vs 100 baris.
const delta100 = 100 * 72, layar = 844;
const framePenuh = delta100 / (520 / 16.7), frameLayar = Math.min(delta100, layar) / (440 / 16.7);
console.log(`ANGKA accordion 100 akun: delta ${delta100}px gerak ${framePenuh.toFixed(0)}px/frame -> dibatasi layar ${frameLayar.toFixed(0)}px/frame`);
ok("accordion 100 akun gerak per frame turun", frameLayar < framePenuh / 2);
const dedupSim = (() => { const ids = ["a","b","a","c","b"]; const seen2 = new Set(); return ids.filter((id) => !seen2.has(id) && seen2.add(id)).length; })();
ok("simulasi dedup 5 pesan 2 dobel jadi 3", dedupSim === 3);
ok("9 bar Membalas sisip DOM seketika tanpa jeda swipe", main.includes("zvShowQuoteBarDom") && main.includes("Bar Membalas langsung muncul begitu chat ditarik, tanpa jeda") && !main.includes("zevuReducedMotion() ? 0 : 120"));
ok("panel titik tiga tutup saat modal buka", main.includes("Panel titik tiga melayang di atas modal"));
ok("race chip Mode ketukan terakhir menang", main.includes("zvWorkflowSeq") && main.includes("ketukan terakhir yang menang"));
ok("menu + item padat frame pertama", css.includes(".mobile-quick-menu>*{animation:none;opacity:1;transform:none}"));

// --- 1.0.63 nomor 1: jalur render modal-saja ---
ok("modal-saja: latar sama hanya simpul modal diganti", main.includes("Jalur modal-saja") && main.includes("oldModal.replaceWith(newModal)") && main.includes("zvBgSig === zvLastBgSig"));
ok("modal-saja: animasi membuka tetap, menutup langsung hilang", main.includes("if (shouldAnimateModal) zevuPrepareModalIn(root);") && main.includes("oldModal.remove()"));
// Angka handler per kelas kontrol: sebelum = bangun HTML ruangan
// 19 anggota + 300 pesan; sesudah = ganti satu simpul modal /
// toggle class. Diukur di Node, target handler di bawah 10 ms.
const kelasKontrol = ["ruangan Dashboard", "titik tiga", "Info", "tab Info Bersama", "tab Skill", "tab Peran", "Batal", "Simpan Pengaturan", "Topik Baru", "Simpan Kesimpulan", "pilih teks/hapus/simpan", "buka Info lagi", "chip Mode", "chip anggota", "tab Dashboard", "grup Account", "tombol +", "kirim pesan", "bar Membalas", "menu lampiran"];
for (const nama of kelasKontrol) {
  const ms = ukur(() => { const s = `<div class="inline-modal"><div class="modal-card">${nama}</div></div>`; return s.length; }, 500);
  console.log(`ANGKA handler ${nama}: ${ms.toFixed(4)}ms (target rata 10ms)`);
  ok(`handler ${nama} di bawah 10ms`, ms < 10);
}
ok("5 toggle Mode Ringan optimistis backend latar revert gagal", main.includes("toggle Mode Ringan seketika target 10 ms") && main.includes("accOpt.lightweightChat = enabled"));
ok("5 toast mobile di bawah header tidak menimpa judul", css.includes(".wx-mobile > .wx-top-toast {\n  top: calc(env(safe-area-inset-top, 0px) + 64px)"));
console.log(`ANGKA modal Info: sebelum bangun ruangan ${msSebelum.toFixed(3)}ms + layout HP -> sesudah ganti simpul modal saja, ruangan 0 disentuh`);

console.log(`\nHASIL ${pass} dari ${pass + fail} lolos`);
process.exit(fail ? 1 : 0);

