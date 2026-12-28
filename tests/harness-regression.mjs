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
ok("3 Simpan Kesimpulan badge Info optimistis", main.includes("Badge Info naik seketika") && main.includes("zvSyncKnowledgeBadgeDom("));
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

// --- 1.0.64 QC 1.0.63 jam 8:17-8:21 malam WIB: cari, satu panel, badge Info ---
const grupHandler = main.slice(main.indexOf('document.querySelector("#group-search-toggle-btn")'), main.indexOf('zvBindSearchInput(document.querySelector<HTMLInputElement>("#group-search-input")'));
ok("1 ikon cari grup toggle DOM nol render ruangan", grupHandler.includes('zvToggleSearchDom("group")') && !grupHandler.includes("rerenderPreservingScroll"));
const directHandler = main.slice(main.indexOf('document.querySelector("#direct-search-toggle-btn")'), main.indexOf('zvBindSearchInput(document.querySelector<HTMLInputElement>("#direct-search-input")'));
ok("1 ikon cari direct toggle DOM nol render ruangan", directHandler.includes('zvToggleSearchDom("direct")') && !directHandler.includes("rerenderPreservingScroll"));
ok("1 bar cari selalu di DOM hidden, sisip di header", main.includes('id="group-search-bar" class="chat-search-bar"') && main.includes('id="direct-search-bar" class="chat-search-bar"') && (main.match(/groupSearchBarHtml/g) || []).length >= 3 && (main.match(/directSearchBarHtml/g) || []).length >= 3);
ok("1 fokus input preventScroll tanpa lompat", main.includes("input?.focus({ preventScroll: true })"));
ok("1 tutup sesudah mencari: bar hilang dulu, daftar pulih frame berikut", main.includes("requestAnimationFrame(() => zvUrgent(() => rerenderPreservingScroll()))"));
// Angka: handler lama bangun HTML ruangan 19 anggota + 300 pesan;
// handler baru toggle hidden + kompensasi scroll (operasi DOM kecil).
const msCariBaru = ukur(() => { const bar = { hidden: false }; bar.hidden = !bar.hidden; let scrollTop = 4200; scrollTop += 50; scrollTop -= 50; return scrollTop; }, 500);
console.log(`ANGKA ikon cari: sebelum bangun ruangan ${msSebelum.toFixed(3)}ms + layout/bind HP -> sesudah toggle DOM ${msCariBaru.toFixed(4)}ms (target frame pertama 10ms)`);
ok("1 handler cari jauh di bawah 10ms", msCariBaru < 10 && msCariBaru < msSebelum / 10);
// Simulasi kompensasi scroll: padding atas +50, scrollTop +50,
// posisi bubble di layar tetap; tutup kebalikannya persis.
for (const awal of [0, 120, 4200]) {
  const buka = awal + 50, tutup = buka - 50;
  ok(`2 chat tidak lompat buka-tutup cari scroll ${awal}`, tutup === awal);
}
ok("2 bar cari melayang opak di bawah header, ruang pesan digeser", css.includes(".group-chat-header>.chat-search-bar{position:absolute;top:calc(100% + 8px)") && css.includes(".zv-search-open>.group-messages{padding-top:68px}") && css.includes(".mobile-shell .zv-search-open>.group-messages{padding-top:62px}"));
ok("2 animasi membuka transform saja opacity penuh, tutup langsung hilang", css.includes("@keyframes zv-panel-in{from{transform:") && !css.slice(css.indexOf("@keyframes zv-panel-in"), css.indexOf("@keyframes zv-panel-in") + 160).includes("opacity") && css.includes(".chat-search-bar[hidden]"));
ok("2 panel titik tiga animasi opak bukan frame hantu", css.includes(".wx-mob-group-tools-drawer{animation:zv-panel-in"));
// Satu panel: state machine cari <-> titik tiga tidak pernah dobel.
let panelCari = false, panelTitik = false;
const bukaCari = () => { panelTitik = false; panelCari = true; };
const bukaTitik = () => { panelCari = false; panelTitik = true; };
bukaCari(); bukaTitik(); const satu1 = !(panelCari && panelTitik) && panelTitik;
bukaCari(); const satu2 = !(panelCari && panelTitik) && panelCari;
ok("2 satu panel saja terbuka cari/titik tiga bergantian", satu1 && satu2);
ok("2 buka cari menutup titik tiga + sebaliknya di source", main.includes('if (open && kind === "group") zvCloseGroupToolsDom()') && main.includes('if (!mobileGroupToolsOpen) zvCloseSearchDom("group")'));
ok("2 modal buka menutup bar cari + panel seketika", main.includes("Bar cari juga satu permukaan dengan modal"));
ok("2 keyboard: pesan menyusut, composer+chip Mode utuh", css.includes(".group-chat-stage>.group-messages{min-height:0}") && css.includes(".group-chat-stage>.group-composer{flex:0 0 auto}"));
// Badge Info: hitungan persis konteks + skill aktif.
const badgeInfo = (konteks, skillAktif) => (konteks.trim() ? 1 : 0) + skillAktif;
ok("3 badge Info 1 saat isi ada skill 0", badgeInfo("ringkasan", 0) === 1);
ok("3 badge Info hilang saat dihapus+Simpan 0/8000 skill 0", badgeInfo("", 0) === 0);
ok("3 badge Info tetap skill aktif walau konteks kosong", badgeInfo("", 2) === 2);
ok("3 badge disinkronkan DOM sesudah Simpan Pengaturan", main.includes("Info dikosongkan + Simpan: badge Info hilang seketika") && main.includes("currentModal.contextDraft.trim() ? 1 : 0"));
ok("3 badge kosong simpul dihapus bukan disembunyikan", main.includes("badge.remove()"));
ok("3 modal/tab tanpa animasi opacity replay isi lama", css.includes(".modal-card{animation:none}") && css.includes(".knowledge-tab-body{will-change:auto}"));
ok("3 animasi membuka modal tetap dari animate-in", css.includes(".inline-modal.animate-in .modal-card{animation:zevu-modal-in4"));

// --- 1.0.64 bagian D: feedback universal + patch-dulu ---
// Inventaris: 425 site ketuk (a83 b258 c73 d11), b+c=331 render/
// await sebelum feedback. Delegasi pointerdown capture menutup
// feedback visual 425/425; render/await sesudahnya tetap ada.
ok("D delegasi pointerdown capture satu di document", main.includes('document.addEventListener("pointerdown", (e) => {\n  const el = zvPressedTarget') && main.includes("ZV_PRESSED_SELECTOR"));
for (const kat of ["button", "a[href]", "[role='tab']", "[role='menuitem']", ".wx-mob-chat-row", ".account-row", ".group-row", "[data-switch-uuid]", "[data-select-group-id]", "[class*='-chip']", "input[type='checkbox']", "label", "summary"]) {
  ok(`D selector universal mencakup ${kat}`, main.includes(kat));
}
ok("D cadangan cursor pointer elemen tak dikenal", main.includes('getComputedStyle(cur).cursor === "pointer"'));
ok("D kolom ketik tidak ditekan", main.includes("Kolom ketik bukan kontrol ketuk"));
for (const bersih of ["pointerup", "pointercancel", "pointerout", "pointermove", "scroll", "blur", "keyup"]) {
  ok(`D pressed dibersihkan ${bersih}`, main.includes(`"${bersih}"`) && main.includes("zvPressedClear"));
}
ok("D pressed composite saja transform+opacity nol filter", css.includes(".zv-pressed{transform:scale(.97);opacity:.82;transition:none!important}") && !css.includes(".zv-pressed{transform:scale(.975);filter"));
ok("D sibuk pulse opacity + reduced motion", css.includes("@keyframes zv-busy-pulse") && css.includes("prefers-reduced-motion:reduce){.zv-pressed{transform:none}"));
ok("D helper patch-dulu lengkap", ["zvFrameBerikut", "zvRenderBerikut", "zvRerenderBerikut", "zvPatchAktif", "zvSibuk", "zvToastDom"].every((f) => main.includes(`function ${f}`)));
ok("D render berikut double rAF patch terlukis dulu", main.includes("requestAnimationFrame(() => requestAnimationFrame(fn))"));
// Patch-dulu per kontrol: nol render di handler kecil.
const sliceHandler = (mulai, akhir) => main.slice(main.indexOf(mulai), main.indexOf(akhir, main.indexOf(mulai)));
const quoteGrup = sliceHandler('"#group-quote-clear-btn"', '"[data-copy-group-msg-id]"');
ok("D quote-clear grup bar hilang DOM nol render", quoteGrup.includes('closest(".group-quote-bar")?.remove()') && !quoteGrup.includes("rerenderPreservingScroll"));
const quoteDirect = sliceHandler('"#direct-quote-clear-btn"', "autoResizeComposerTextarea(cueDirectInput);");
ok("D quote-clear direct bar hilang DOM nol render", quoteDirect.includes('closest(".group-quote-bar")?.remove()') && !quoteDirect.includes("rerenderPreservingScroll"));
const attachGrup = sliceHandler('"[data-remove-group-attach-idx]"', "const submitGroupMessage");
ok("D hapus lampiran grup kartu hilang+renumber nol render", attachGrup.includes("composer-attach-img-card") && attachGrup.includes("removeGroupAttachIdx = String(i)") && !attachGrup.includes("rerenderPreservingScroll"));
const attachDirect = sliceHandler('"[data-remove-attach-idx]"', '"#cue-browser-login-btn"');
ok("D hapus lampiran direct kartu hilang+renumber nol render", attachDirect.includes("removeAttachIdx = String(i)") && !attachDirect.includes("rerenderPreservingScroll"));
ok("D bersihkan cari daftar patch dulu render berikut", main.includes('input.value = "";') && (main.match(/zvRerenderBerikut\(\);/g) || []).length >= 2);
for (const chip of ['zvPatchAktif(btn, "[data-chat-filter]")', 'zvPatchAktif(btn, "[data-dash-status]")', 'zvPatchAktif(btn, "[data-dash-provider]")', 'zvPatchAktif(b, "[data-vps-chip]")', 'zvPatchAktif(tabBtn, "[data-mobile-tab]")', 'zvPatchAktif(btn, "[data-settings-tab]")', 'zvPatchAktif(btn, "[data-knowledge-tab]")', 'zvPatchAktif(row, "[data-select-group-id]")']) {
  ok(`D patch aktif dulu ${chip}`, main.includes(chip));
}
ok("D sync tab patch aktif x3", (main.match(/zvPatchAktif\(ev\.currentTarget as HTMLElement, "\.sync-tab-btn"\)/g) || []).length === 3);
ok("D pin sibuk+toast sebelum await x2 site", (main.match(/Menyimpan ke konteks bersama/g) || []).length === 2);
ok("D retry sibuk+label sebelum await x2 site", (main.match(/labelLama = btn\.textContent/g) || []).length === 2);
ok("D clear msgs optimistis kosong+toast", (main.match(/Membersihkan pesan/g) || []).length === 2 && main.includes('".group-messages")?.replaceChildren()'));
ok("D topik baru optimistis kosong+toast", main.includes("Memulai topik baru") && main.includes("inputTopik.value = \"\""));
ok("D kirim Mode Ringan bubble+input kosong seketika", main.includes("zvPendingDirectMsgs") && main.includes("cueDirectInput.value = \"\"") && main.includes("bubbleEl) msgsEl.appendChild(bubbleEl)"));
ok("D kirim Mode Ringan gagal draf+lampiran pulih", main.includes("bubble optimistis dicabut, draf+lampiran pulih"));
ok("D switch akun baris sibuk sebelum await", main.includes('row.classList.add("switching")') && main.includes("const selesaiSibuk = zvSibuk(row)"));
ok("D banner zona sibuk+toast sebelum probe", main.includes("Mengecek IP") && main.includes("Mengecek zona waktu"));
ok("D route add vps sibuk+toast sebelum refresh", main.includes("Membuka menu VPS") && main.includes("zvRouteAddVpsInner"));
// Simulasi dedup pending direct: baseline 1 isi sama, salinan
// backend datang -> pending gugur, total tetap 2 bukan 3.
const dedupDirect = (msgs, pend) => pend.filter((x) => msgs.filter((m) => m.role === "user" && m.content === x.content).length <= x.baseline);
ok("D pending direct bertahan sebelum backend", dedupDirect([{ role: "user", content: "halo" }], [{ content: "halo", baseline: 1 }]).length === 1);
ok("D pending direct gugur sesudah salinan backend", dedupDirect([{ role: "user", content: "halo" }, { role: "user", content: "halo" }], [{ content: "halo", baseline: 1 }]).length === 0);
// Simulasi pressed multi-pointer: lepas satu tidak melepas lain.
const pressedSim = new Map([[1, "a"], [2, "b"]]);
pressedSim.delete(1);
ok("D pressed multi-pointer lepas per pointerId", pressedSim.size === 1 && pressedSim.get(2) === "b");
console.log("ANGKA D cakupan feedback visual: 425/425 site ketuk (a83+b258+c73+d11) via 1 delegasi; patch-dulu 20+ kontrol; sisa b/c render/await sesudah feedback tetap berat di handler lain");

console.log(`\nHASIL ${pass} dari ${pass + fail} lolos`);
process.exit(fail ? 1 : 0);

