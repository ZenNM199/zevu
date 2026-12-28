// Zevu 0.2.3 — keadaan bantu (sync diam, penjaga latar, penanda chat Muse).
// Berkas sendiri di app data supaya parser manual store utama tidak disentuh
// dan sidik jari chat tidak pernah ikut snapshot ke frontend.
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::BTreeMap;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};

pub const WEB_QUOTA_FLOOR_MS: u64 = 60 * 60_000;
pub const GUARD_HARD_LIMIT_MS: u64 = 90 * 60_000;

pub fn now_ms() -> u64 {
  std::time::SystemTime::now()
    .duration_since(std::time::UNIX_EPOCH)
    .map(|d| d.as_millis() as u64)
    .unwrap_or(0)
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct ChatWatch {
  pub salt: String,
  pub seen: Vec<String>,
  pub baseline_top: Vec<String>,
  pub changed: bool,
  pub reason: String, // "baru" | "berubah" | ""
  pub last_checked_at_ms: u64,
  pub last_ok_at_ms: u64,
  pub last_opened_at_ms: u64,
  pub needs_rebaseline: bool,
  pub last_state: String, // ok|login|blocked|empty|busy|vps|skipped
}

/// Bukti satu gelombang sync otomatis yang BENAR-BENAR selesai (18 Des
/// 2026, Owner minta bukti kelihatan, bukan tebakan). Ditulis sesudah
/// semua tugas gelombangnya beres, bukan saat mulai — cap mulai yang lama
/// (`last_silent_sync_at_ms`) tetap cuma buat cooldown jadwal.
/// `source`: "jadwal" (jalan sendiri) | "buka" (aplikasi dibuka/akun baru
/// login) | "tes" (tombol tes di Setting). `details` = (kunci akun, kode
/// hasil) buat yang dicek tapi tidak sehat, supaya sebabnya bisa disebut
/// bahasa manusia di layar tanpa mengarang.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct AutoSyncRecord {
  pub started_at_ms: u64,
  pub finished_at_ms: u64,
  pub source: String,
  pub checked: u32,
  pub ok: u32,
  pub problem: u32,
  /// Dilewati aturan jalur diam: lagi dibuka, tunnel VPS mati, atau
  /// kuncinya lagi dipakai Room Chat.
  pub skipped: u32,
  /// Belum gilirannya: halaman berat per akun paling sering sejam sekali.
  pub waiting: u32,
  pub details: Vec<(String, String)>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Aux {
  pub last_silent_sync_at_ms: u64,
  pub last_auto_sync: Option<AutoSyncRecord>,
  pub last_web_quota_at_ms: BTreeMap<String, u64>,
  pub chat_watch: BTreeMap<String, ChatWatch>,
  /// off | sync | rotate  (bawaan: saat Sync Akun saja)
  pub chat_watch_mode: String,
  pub guard_enabled: bool,
  pub guard_last_error: String,
}
impl Default for Aux {
  fn default() -> Self {
    Self {
      last_silent_sync_at_ms: 0,
      last_auto_sync: None,
      last_web_quota_at_ms: BTreeMap::new(),
      chat_watch: BTreeMap::new(),
      chat_watch_mode: "sync".to_string(),
      guard_enabled: true,
      guard_last_error: String::new(),
    }
  }
}

fn aux_path(dir: &Path) -> PathBuf { dir.join("zevu-023.json") }
fn aux_lock() -> &'static Mutex<()> {
  static L: OnceLock<Mutex<()>> = OnceLock::new();
  L.get_or_init(|| Mutex::new(()))
}
pub fn load_aux(dir: &Path) -> Aux {
  std::fs::read_to_string(aux_path(dir))
    .ok()
    .and_then(|s| serde_json::from_str(&s).ok())
    .unwrap_or_default()
}
pub fn update_aux<T>(dir: &Path, f: impl FnOnce(&mut Aux) -> T) -> T {
  let _g = aux_lock().lock().unwrap_or_else(|e| e.into_inner());
  let mut aux = load_aux(dir);
  let out = f(&mut aux);
  if let Ok(s) = serde_json::to_string(&aux) {
    let tmp = dir.join("zevu-023.json.tmp");
    if std::fs::write(&tmp, s).is_ok() {
      let _ = std::fs::rename(&tmp, aux_path(dir));
    }
  }
  out
}

/// Lantai web diam: boleh dicek hanya kalau terakhir >=60 menit lalu.
pub fn web_quota_due(aux: &Aux, key: &str, now: u64) -> bool {
  match aux.last_web_quota_at_ms.get(key) {
    None => true,
    Some(&t) => now.saturating_sub(t) >= WEB_QUOTA_FLOOR_MS,
  }
}

// ---------- penanda chat: logika murni ----------
pub fn hash_chat_id(salt: &str, id: &str) -> String {
  let mut h = Sha256::new();
  h.update(salt.as_bytes());
  h.update(b":");
  h.update(id.as_bytes());
  format!("{:x}", h.finalize())[..16].to_string()
}

/// Terapkan satu bacaan daftar ID (terurut, maks 40) yang PASTI dikenali.
/// Bacaan gagal tidak boleh masuk sini sama sekali.
pub fn apply_chat_reading(w: &mut ChatWatch, ids: &[String], now: u64) {
  if w.salt.is_empty() {
    w.salt = uuid::Uuid::new_v4().simple().to_string();
  }
  let hashes: Vec<String> = ids.iter().take(40).map(|i| hash_chat_id(&w.salt, i)).collect();
  w.last_checked_at_ms = now;
  w.last_ok_at_ms = now;
  w.last_state = "ok".to_string();
  if hashes.is_empty() { return; }
  let first = w.baseline_top.is_empty() && w.seen.is_empty();
  if first || w.needs_rebaseline {
    w.baseline_top = hashes.iter().take(5).cloned().collect();
    w.changed = false;
    w.reason.clear();
    w.needs_rebaseline = false;
  } else if hashes.iter().any(|h| !w.seen.contains(h)) {
    w.changed = true;
    w.reason = "baru".to_string();
  } else if hashes.iter().take(5).cloned().collect::<Vec<_>>() != w.baseline_top {
    // Chat lama naik/berubah urutan. Hilang dari daftar saja tidak dihitung:
    // kalau teratas baru adalah sub-urutan garis dasar (cuma ada yang hilang),
    // jangan kasih titik.
    let top: Vec<String> = hashes.iter().take(5).cloned().collect();
    let mut it = w.baseline_top.iter();
    let only_removed = top.iter().all(|h| it.any(|b| b == h));
    if !only_removed {
      w.changed = true;
      if w.reason != "baru" { w.reason = "berubah".to_string(); }
    }
  }
  for h in hashes {
    if let Some(p) = w.seen.iter().position(|x| *x == h) { w.seen.remove(p); }
    w.seen.push(h);
  }
  if w.seen.len() > 200 {
    let excess = w.seen.len() - 200;
    w.seen.drain(..excess);
  }
}

pub fn mark_opened(w: &mut ChatWatch, now: u64) {
  w.changed = false;
  w.reason.clear();
  w.needs_rebaseline = true;
  w.last_opened_at_ms = now;
}

/// Skrip baca daftar chat Muse: BERLAPIS dan MENOLAK kalau ragu.
/// Hanya mengembalikan keadaan + ID dari href + hitungan bentuk. Judul,
/// cuplikan, isi tidak pernah keluar halaman. Daftar dianggap pasti hanya
/// kalau: host muse.ai, ada >=1 tautan thread berbentuk /c|/chat|/hatch/<id>
/// dengan ID masuk akal, dan tautan itu kelihatan (bukan sisa DOM sembunyi)
/// ATAU ada wadah navigasi/daftar yang jelas. Satu tautan thread tunggal yang
/// sama dengan halaman yang sedang dibuka = bukan daftar (ditolak).
pub const MUSE_CHAT_LIST_JS: &str = r#"JSON.stringify((() => {
  try {
    const host = location.hostname.toLowerCase();
    // HP 18 Des jam 11:50 siang: bacaan pertama 500 ms sering masih
    // about:blank / lagi dialihkan. Dulu itu dijawab 'blocked' dan
    // perulangannya BERHENTI di bacaan pertama — hasilnya tautan 0,
    // lebar tidak ada. Sekarang 'loading': ditunggu sampai halamannya
    // benar-benar sampai, lebarnya selalu ikut.
    if (host !== 'muse.ai' && host !== 'www.muse.ai')
      return {state:'loading', ids:[], shape:{host:host, width:innerWidth, height:innerHeight, ready:document.readyState}};
    const path = location.pathname || '/';
    if (/\/(login|signin|sign-in|auth|logout)(\/|$)/i.test(path))
      return {state:'login', ids:[], shape:{path:path, width:innerWidth, height:innerHeight}};
    const bodyText = (document.body && document.body.innerText || '');
    const hasPassword = !!document.querySelector('input[type="password"]');
    const links = Array.from(document.querySelectorAll('a[href]'));
    const re = /^\/(c|chat|hatch)\/([A-Za-z0-9][A-Za-z0-9_-]{5,127})\/?$/;
    const seen = new Set(); const ids = []; const kinds = {c:0, chat:0, hatch:0};
    let visible = 0, total = 0, inNav = 0, unreadMarks = 0;
    for (const a of links) {
      let u; try { u = new URL(a.getAttribute('href'), location.href); } catch (_) { continue; }
      if (u.hostname.toLowerCase() !== host) continue;
      const m = u.pathname.match(re); if (!m) continue;
      total += 1;
      const r = a.getBoundingClientRect();
      const cs = getComputedStyle(a);
      const vis = r.width > 4 && r.height > 4 && cs.display !== 'none' && cs.visibility !== 'hidden';
      if (vis) visible += 1;
      if (a.closest('nav,aside,[role="navigation"],[role="list"],[role="listbox"],[role="menu"]')) inNav += 1;
      const al = (a.getAttribute('aria-label') || '');
      if (/unread|belum dibaca|new message|pesan baru/i.test(al)) unreadMarks += 1;
      const diNav = !!a.closest('nav,aside,[role="navigation"],[role="list"],[role="listbox"],[role="menu"]');
      // Di HP daftar chat Muse tinggal di laci menu yang tertutup:
      // tautannya ada tapi tidak kelihatan. Tautan di wadah navigasi
      // tetap daftar aslinya, jadi jangan dibuang cuma karena laci
      // tertutup. Yang bukan di navigasi dan tidak kelihatan tetap ditolak.
      if (!vis && !diNav) continue;
      const id = m[1] + '/' + m[2];
      if (seen.has(id)) continue;
      seen.add(id); kinds[m[1]] += 1; ids.push(id);
      if (ids.length >= 40) break;
    }
    const shape = {path:path, links:links.length, threadLinks:total, visible:visible, inNav:inNav,
      kinds:kinds, unreadMarks:unreadMarks, width:innerWidth, height:innerHeight,
      hasPassword:hasPassword, ready:document.readyState};
    if (hasPassword && ids.length === 0) return {state:'login', ids:[], shape:shape};
    if (/verify you are human|captcha|just a moment|access denied/i.test(bodyText.slice(0,4000)) && ids.length === 0)
      return {state:'blocked', ids:[], shape:shape};
    if (ids.length === 0) return {state:'empty', ids:[], shape:shape};
    // Ragu = tolak: satu-satunya tautan adalah halaman yang sedang dibuka,
    // atau tidak ada satu pun di wadah navigasi dan jumlahnya cuma satu.
    const cur = path.replace(/^\//,'').replace(/\/$/,'');
    if (ids.length === 1 && (ids[0] === cur || inNav === 0)) return {state:'empty', ids:[], shape:shape};
    return {state:'ok', ids:ids, shape:shape};
  } catch (e) { return {state:'empty', ids:[], shape:{error:String(e).slice(0,120), width:innerWidth}}; }
})())"#;

// ---------- penjaga latar: registry Rust yang pegang kebenaran ----------
#[derive(Clone)]
pub struct GuardJob {
  pub kind: String, // chat | sync
  pub members: u32,
  pub current: u32,
  pub total: u32,
  pub started_ms: u64,
}
struct Registry {
  jobs: BTreeMap<String, GuardJob>,
  app: Option<tauri::AppHandle>,
  last_push_ms: u64,
  seq: u64,
}
fn registry() -> &'static Mutex<Registry> {
  static R: OnceLock<Mutex<Registry>> = OnceLock::new();
  R.get_or_init(|| Mutex::new(Registry { jobs: BTreeMap::new(), app: None, last_push_ms: 0, seq: 0 }))
}

/// Ringkasan utuh untuk Kotlin (Kotlin tidak pernah menghitung sendiri).
pub fn guard_summary(jobs: &BTreeMap<String, GuardJob>) -> serde_json::Value {
  let chat: Vec<_> = jobs.values().filter(|j| j.kind == "chat").collect();
  let sync = jobs.values().find(|j| j.kind == "sync");
  serde_json::json!({
    "chatJobs": chat.len(),
    "chatMembers": chat.iter().map(|j| j.members).sum::<u32>(),
    "syncActive": sync.is_some(),
    "syncCurrent": sync.map(|j| j.current).unwrap_or(0),
    "syncTotal": sync.map(|j| j.total).unwrap_or(0),
  })
}

fn prune_expired(reg: &mut Registry, now: u64) {
  reg.jobs.retain(|_, j| now.saturating_sub(j.started_ms) <= GUARD_HARD_LIMIT_MS);
}

pub async fn guard_push(force: bool) {
  let (app, summary) = {
    let mut reg = registry().lock().unwrap_or_else(|e| e.into_inner());
    let now = now_ms();
    prune_expired(&mut reg, now);
    if !force && now.saturating_sub(reg.last_push_ms) < 1000 { return; }
    reg.last_push_ms = now;
    (reg.app.clone(), guard_summary(&reg.jobs))
  };
  #[cfg(target_os = "android")]
  if let Some(app) = app {
    // Gagal mulai service tidak pernah menggagalkan pekerjaannya.
    let _ = crate::platform::mobile::vps_call(&app, "workGuardUpdate", summary).await;
  }
  #[cfg(not(target_os = "android"))]
  let _ = (app, summary);
}

pub struct GuardLeaseInner { id: String }
impl Drop for GuardLeaseInner {
  fn drop(&mut self) {
    {
      let mut reg = registry().lock().unwrap_or_else(|e| e.into_inner());
      reg.jobs.remove(&self.id);
    }
    tauri::async_runtime::spawn(async { guard_push(true).await; });
  }
}
/// Lease bersama: kloning ke tiap tugas kiriman; pekerjaan dianggap selesai
/// saat kloning terakhir lepas (termasuk jalur error/panic tugas).
pub type GuardLease = Arc<GuardLeaseInner>;

pub async fn guard_acquire_chat(app: &tauri::AppHandle, members: u32, enabled: bool) -> Option<GuardLease> {
  if !enabled { return None; }
  let id = {
    let mut reg = registry().lock().unwrap_or_else(|e| e.into_inner());
    reg.app = Some(app.clone());
    reg.seq += 1;
    let id = format!("chat-{}", reg.seq);
    reg.jobs.insert(id.clone(), GuardJob { kind: "chat".into(), members, current: 0, total: 0, started_ms: now_ms() });
    id
  };
  guard_push(true).await; // selagi perintah masih di foreground
  Some(Arc::new(GuardLeaseInner { id }))
}

pub async fn guard_sync_update(app: &tauri::AppHandle, active: bool, current: u32, total: u32, enabled: bool) {
  {
    let mut reg = registry().lock().unwrap_or_else(|e| e.into_inner());
    reg.app = Some(app.clone());
    if active && enabled {
      let started = reg.jobs.get("sync").map(|j| j.started_ms).unwrap_or_else(now_ms);
      reg.jobs.insert("sync".into(), GuardJob { kind: "sync".into(), members: 0, current, total, started_ms: started });
    } else {
      reg.jobs.remove("sync");
    }
  }
  guard_push(!active).await;
}

// ---------- sync Muse lewat halaman web: vonis murni ----------
// Kuota di cache halaman BUKAN bukti sync berhasil: probe halaman akun
// memang mengembalikan cache lama selagi bacaan barunya belum selesai.
// Yang dihitung segar hanya bacaan yang cap waktunya (diisi probe saat
// jawaban kuota baru benar-benar terurai) masih dalam jendela ini.
pub const MUSE_QUOTA_FRESH_MS: u64 = 150_000;
pub fn muse_quota_is_fresh(fetched_at_ms: u64, now: u64) -> bool {
  fetched_at_ms > 0
    && fetched_at_ms <= now.saturating_add(60_000)
    && now.saturating_sub(fetched_at_ms) <= MUSE_QUOTA_FRESH_MS
}
/// Vonis akhir sync Muse sesudah jendela polling habis / berhenti.
/// page_answered=false berarti halaman latar tidak pernah menjawab sama
/// sekali (jaringan/rute), bukan "tidak ketahuan".
pub fn muse_sync_outcome(
  page_answered: bool, auth: bool, logged_out: bool,
  has_detail: bool, fetched_at_ms: u64, now: u64,
) -> &'static str {
  if logged_out { return "auth"; }
  if !page_answered { return "net"; }
  if auth && has_detail && muse_quota_is_fresh(fetched_at_ms, now) { return "ok"; }
  // Halaman kebuka (termasuk sesi terbaca) tapi kuota baru tidak terurai,
  // atau yang ada cuma cache lama: jujur "unread", bukan sehat palsu dan
  // bukan akun rusak tanpa sebab.
  "unread"
}
/// Error jalur sync yang dulu ditelan `let _=` jadi kode sebab yang
/// sampai ke kapsul. Urutan penting: rute/VPS menang atas jaringan umum.
pub fn sync_error_outcome(err: &str) -> &'static str {
  let e = err.to_ascii_lowercase();
  if ["vps", "tunnel", "socks", "proxy", "jalur akun", "ditahan", "rute"]
    .iter().any(|k| e.contains(k)) { return "vps"; }
  if ["sedang terbuka", "lagi terbuka", "sibuk", "busy", "belum siap"]
    .iter().any(|k| e.contains(k)) { return "busy"; }
  if ["timeout", "timed out", "network", "jaringan", "connect", "dns",
      "tidak menjawab", "request failed", "error sending"]
    .iter().any(|k| e.contains(k)) { return "net"; }
  "failed"
}

#[cfg(test)]
mod tests {
  use super::*;
  fn ids(v: &[&str]) -> Vec<String> { v.iter().map(|s| s.to_string()).collect() }
  #[test] fn chat_rules() {
    let mut w = ChatWatch::default();
    apply_chat_reading(&mut w, &ids(&["c/aaaaaa","c/bbbbbb","c/cccccc"]), 1);
    assert!(!w.changed, "cek pertama = garis dasar");
    apply_chat_reading(&mut w, &ids(&["c/aaaaaa","c/bbbbbb"]), 2);
    assert!(!w.changed, "hilang saja bukan titik");
    apply_chat_reading(&mut w, &ids(&["c/cccccc","c/aaaaaa","c/bbbbbb"]), 3);
    assert!(w.changed && w.reason == "berubah");
    mark_opened(&mut w, 4);
    assert!(!w.changed);
    apply_chat_reading(&mut w, &ids(&["c/cccccc","c/aaaaaa","c/bbbbbb"]), 5);
    assert!(!w.changed, "garis dasar baru sesudah dibuka");
    apply_chat_reading(&mut w, &ids(&["c/zzzzzz","c/cccccc"]), 6);
    assert!(w.changed && w.reason == "baru");
    assert!(w.seen.iter().all(|h| h.len() == 16 && !h.contains('/')));
    let many: Vec<String> = (0..300).map(|i| format!("c/id{i:06}")).collect();
    for chunk in many.chunks(40) { apply_chat_reading(&mut w, chunk, 7); }
    assert!(w.seen.len() <= 200);
  }
  #[test] fn floor_and_guard() {
    let mut aux = Aux::default();
    assert!(web_quota_due(&aux, "a", 10_000_000));
    aux.last_web_quota_at_ms.insert("a".into(), 10_000_000);
    assert!(!web_quota_due(&aux, "a", 10_000_000 + 59*60_000));
    assert!(web_quota_due(&aux, "a", 10_000_000 + 60*60_000));
    assert_eq!(guard_summary(&BTreeMap::new())["chatJobs"], 0);
    let mut jobs = BTreeMap::new();
    jobs.insert("x".into(), GuardJob{kind:"chat".into(),members:3,current:0,total:0,started_ms:0});
    assert_eq!(guard_summary(&jobs)["chatMembers"], 3);
  }
  #[test] fn muse_sync_verdicts() {
    let now = 1_000_000_000u64;
    assert_eq!(muse_sync_outcome(true, true, false, true, now - 3_000, now), "ok");
    assert_eq!(muse_sync_outcome(true, true, false, true, now - 3_600_000, now), "unread");
    assert_eq!(muse_sync_outcome(true, true, false, true, 0, now), "unread");
    assert_eq!(muse_sync_outcome(true, true, false, false, now, now), "unread");
    assert_eq!(muse_sync_outcome(true, false, true, false, 0, now), "auth");
    assert_eq!(muse_sync_outcome(false, false, false, false, 0, now), "net");
    assert!(muse_quota_is_fresh(now - 90_000, now), "halaman parkir <90 dtk memang tidak refetch");
    assert!(!muse_quota_is_fresh(now - 151_000, now));
    assert!(!muse_quota_is_fresh(now + 120_000, now), "cap waktu masa depan ditolak");
  }
  #[test] fn sync_errors_are_not_swallowed() {
    assert_eq!(sync_error_outcome("tunnel VPS mati, akun ditahan"), "vps");
    assert_eq!(sync_error_outcome("Halaman akun sedang terbuka"), "busy");
    assert_eq!(sync_error_outcome("error sending request: connect timeout"), "net");
    assert_eq!(sync_error_outcome("Matching account record not found"), "failed");
  }
  #[test] fn auto_sync_record_persists_and_old_aux_still_loads() {
    // Berkas lama tanpa catatan bukti tidak boleh gagal dibaca.
    let old: Aux = serde_json::from_str(
      r#"{"lastSilentSyncAtMs":123,"chatWatchMode":"sync","guardEnabled":true}"#).unwrap();
    assert!(old.last_auto_sync.is_none());
    assert_eq!(old.last_silent_sync_at_ms, 123);
    let mut aux = Aux::default();
    aux.last_auto_sync = Some(AutoSyncRecord {
      started_at_ms: 10, finished_at_ms: 20, source: "jadwal".into(),
      checked: 5, ok: 4, problem: 1, skipped: 1, waiting: 2,
      details: vec![("claude:x".into(), "unread".into())],
    });
    let back: Aux = serde_json::from_str(&serde_json::to_string(&aux).unwrap()).unwrap();
    let r = back.last_auto_sync.unwrap();
    assert_eq!((r.finished_at_ms, r.source.as_str(), r.checked, r.waiting), (20, "jadwal", 5, 2));
    assert_eq!(r.details[0].1, "unread");
  }
}
