#[cfg(mobile)]
use serde::{Deserialize, Serialize};
#[cfg(mobile)]
use tauri::{
  ipc::Channel,
  plugin::{Builder, PluginHandle, TauriPlugin},
  AppHandle, Manager, Runtime,
};

#[cfg(target_os = "ios")]
tauri::ios_plugin_binding!(init_plugin_account_session);

#[cfg(mobile)]
pub struct MobileSessionBridge<R: Runtime>(pub PluginHandle<R>);

#[cfg(mobile)]
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct OpenMobileAccountPayload {
  pub provider_id: String,
  pub provider_name: String,
  pub uuid: String,
  pub alias: String,
  pub auto_alias: bool,
  pub entry_url: String,
  pub allowed_hosts: Vec<String>,
  pub proxy_url: Option<String>,
  pub timezone: Option<String>,
  pub timezone_init_script: Option<String>,
  pub switch_seq: u64,
  pub view_instance_id: u64,
  pub is_cold_start: bool,
  /// Room Chat foreground turn: page visible but touch locked, back guarded.
  pub group_turn: bool,
  /// Background quota sync: always navigate the parked hidden page to
  /// entry_url (the usage/limits page), even if it was parked on a chat.
  pub force_navigate: bool,
  /// Port SOCKS lokal profil VPS akun (0 = bukan VPS). proxy_url di sini
  /// bridge HTTP lokal, jadi identitas rute VPS diteruskan terpisah;
  /// Kotlin memastikan tunnel nyala sebelum halaman dibuat.
  pub vps_socks_port: u16,
}

#[cfg(mobile)]
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MobileCapabilitiesResponse {
  pub multi_profile_supported: bool,
  pub profile_names: Vec<String>,
}

#[cfg(mobile)]
#[derive(Debug, Clone, Deserialize)]
#[serde(tag = "kind", rename_all = "camelCase")]
pub enum MobileSessionEvent {
  #[serde(rename_all = "camelCase")]
  PageCommitVisible {
    provider_id: String,
    uuid: String,
    switch_seq: u64,
    view_instance_id: u64,
    url: String,
  },
  #[serde(rename_all = "camelCase")]
  IdentityDetected {
    provider_id: String,
    uuid: String,
    switch_seq: u64,
    view_instance_id: u64,
    identity: String,
    #[serde(default)]
    avatar_url: Option<String>,
    #[serde(default)]
    quota_text: Option<String>,
    #[serde(default)]
    quota_percent: Option<u8>,
    #[serde(default)]
    quota_detail_json: Option<String>,
  },
  #[serde(rename_all = "camelCase")]
  SessionFailed {
    switch_seq: u64,
    view_instance_id: u64,
    reason: String,
  },
  #[serde(rename_all = "camelCase")]
  ActivityClosed {
    switch_seq: u64,
    view_instance_id: u64,
  },
  #[serde(rename_all = "camelCase")]
  ExternalAuthUnavailable {
    switch_seq: u64,
    view_instance_id: u64,
    reason: String,
    #[serde(default)]
    url: Option<String>,
  },
  #[serde(rename_all = "camelCase")]
  OAuthCallback {
    url: String,
  },
  #[serde(rename_all = "camelCase")]
  RecreateRequested {
    previous_switch_seq: u64,
  },
  #[serde(rename_all = "camelCase")]
  UpdateProgress {
    stage: String,
    downloaded: u64,
    #[serde(default)]
    total: Option<u64>,
    #[serde(default)]
    percent: Option<u8>,
    message: String,
  },
  #[serde(rename_all = "camelCase")]
  SwitchRequested {
    action: String,
    provider_id: String,
    uuid: String,
    #[serde(default)]
    tap_gen: u64,
  },
  #[serde(rename_all = "camelCase")]
  SessionLoggedOut {
    provider_id: String,
    uuid: String,
    switch_seq: u64,
    view_instance_id: u64,
  },
}

#[cfg(mobile)]
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MobileFetchTextResponse {
  pub status: u16,
  pub body: String,
}

#[cfg(target_os = "android")]
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AndroidInstallApkResponse {
  pub status: String,
  pub message: String,
}

#[cfg(mobile)]
pub fn init<R: Runtime>() -> TauriPlugin<R> {
  Builder::new("account-session")
    .setup(|app, api| {
      #[cfg(target_os = "android")]
      let handle =
        api.register_android_plugin("com.ldjx.accountmanager", "AccountSessionPlugin")?;
      #[cfg(target_os = "ios")]
      let handle = api.register_ios_plugin(init_plugin_account_session)?;
      app.manage(MobileSessionBridge(handle));
      Ok(())
    })
    .build()
}


#[cfg(mobile)]
async fn with_timeout<T>(
  secs: u64,
  fut: impl std::future::Future<Output = Result<T, String>>,
) -> Result<T, String> {
  match tokio::time::timeout(std::time::Duration::from_secs(secs), fut).await {
    Ok(res) => res,
    Err(_) => Err("Operasi sesi kehabisan waktu, coba lagi.".to_string()),
  }
}

#[cfg(mobile)]
pub async fn subscribe_events(
  app: &AppHandle,
  channel: Channel<serde_json::Value>,
) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async::<serde_json::Value>(
      "subscribeEvents",
      serde_json::json!({ "channel": channel }),
    )
    .await
    .map(|_| ())
    .map_err(|e| e.to_string())
}

#[cfg(mobile)]
pub async fn set_ui_language(app: &AppHandle, english: bool) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async::<serde_json::Value>(
      "setUiLanguage",
      serde_json::json!({ "english": english }),
    )
    .await
    .map(|_| ())
    .map_err(|err| err.to_string())
}

#[cfg(mobile)]
pub async fn set_ui_theme(app: &AppHandle, dark: bool) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async::<serde_json::Value>(
      "setUiTheme",
      serde_json::json!({ "dark": dark }),
    )
    .await
    .map(|_| ())
    .map_err(|err| err.to_string())
}

#[cfg(mobile)]
pub async fn check_capabilities(app: &AppHandle) -> Result<MobileCapabilitiesResponse, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(3, async {
    bridge
      .0
      .run_mobile_plugin_async("checkCapabilities", serde_json::json!({}))
      .await
      .map_err(|e| e.to_string())
  })
  .await
}

#[cfg(mobile)]
pub async fn open_account_session(
  app: &AppHandle,
  payload: OpenMobileAccountPayload,
) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  // 0.4.1: penyembuhan + port resmi alternatif (6 x 15 dtk jabat tangan) terburuk di Kotlin = verifikasi gagal
  // <=24 dtk + nyalakan ulang (jabat tangan <=15) + verifikasi ulang
  // <=24, tunnel baru tidak tembus dapat satu restart lagi; 40 dtk lama
  // memotongnya di tengah dan melapor gagal padahal tunnelnya sembuh.
  with_timeout(240, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>("openAccountSession", payload)
      .await
      .map(|_| ())
      .map_err(|e| e.to_string())
  })
  .await
}

#[cfg(mobile)]
pub async fn update_account_title(
  app: &AppHandle,
  switch_seq: u64,
  title: &str,
) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(3, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>(
        "updateAccountTitle",
        serde_json::json!({ "switchSeq": switch_seq, "title": title }),
      )
      .await
      .map(|_| ())
      .map_err(|e| e.to_string())
  })
  .await
}

#[cfg(mobile)]
pub async fn close_active_session(app: &AppHandle, switch_seq: u64) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(3, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>(
        "closeActiveSession",
        serde_json::json!({ "switchSeq": switch_seq }),
      )
      .await
      .map(|_| ())
      .map_err(|e| e.to_string())
  })
  .await
}

#[cfg(mobile)]
pub async fn delete_profile(app: &AppHandle, uuid: &str) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(5, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>(
        "deleteProfile",
        serde_json::json!({ "uuid": uuid }),
      )
      .await
      .map(|_| ())
      .map_err(|e| e.to_string())
  })
  .await
}

#[cfg(mobile)]
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct MobileImportedCookie {
  pub name: String,
  pub value: String,
  pub domain: String,
  pub path: String,
  pub secure: bool,
  pub http_only: bool,
  pub same_site: Option<String>,
  pub max_age_secs: Option<i64>,
}

#[cfg(mobile)]
pub async fn copy_profile_cookie(
  app: &AppHandle,
  uuid: &str,
  url: &str,
  text: Option<String>,
) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async::<serde_json::Value>(
      "copyProfileCookie",
      serde_json::json!({ "uuid": uuid, "url": url, "text": text }),
    )
    .await
    .map(|_| ())
    .map_err(|e| e.to_string())
}

#[cfg(mobile)]
pub async fn import_profile_cookies(
  app: &AppHandle,
  uuid: &str,
  url: &str,
  cookies: Vec<String>,
  cookie_specs: Vec<MobileImportedCookie>,
) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async::<serde_json::Value>(
      "importProfileCookies",
      serde_json::json!({
        "uuid": uuid,
        "url": url,
        "cookies": cookies,
        "cookieSpecs": cookie_specs,
      }),
    )
    .await
    .map(|_| ())
    .map_err(|e| e.to_string())
}

#[cfg(mobile)]
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MobileExportedCookie {
  pub name: String,
  pub value: String,
  pub domain: String,
  pub path: String,
  pub secure: bool,
  pub http_only: bool,
  pub same_site: Option<String>,
  pub max_age_secs: Option<i64>,
}

#[cfg(mobile)]
#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct MobileExportCookiesResponse {
  cookies: Vec<MobileExportedCookie>,
}

#[cfg(mobile)]
pub async fn export_profile_cookies(
  app: &AppHandle,
  uuid: &str,
  allowed_hosts: Vec<String>,
  urls: Vec<String>,
) -> Result<Vec<MobileExportedCookie>, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  let resp: MobileExportCookiesResponse = bridge
    .0
    .run_mobile_plugin_async(
      "exportProfileCookies",
      serde_json::json!({ "uuid": uuid, "allowedHosts": allowed_hosts, "urls": urls }),
    )
    .await
    .map_err(|e| e.to_string())?;
  Ok(resp.cookies)
}

#[cfg(mobile)]
pub async fn open_external_url(app: &AppHandle, url: &str) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async::<serde_json::Value>(
      "openExternalUrl",
      serde_json::json!({ "url": url }),
    )
    .await
    .map(|_| ())
    .map_err(|e| e.to_string())
}

#[cfg(target_os = "android")]
pub async fn open_auth_tab(app: &AppHandle, url: &str) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async::<serde_json::Value>(
      "openAuthTab",
      serde_json::json!({ "url": url }),
    )
    .await
    .map(|_| ())
    .map_err(|e| e.to_string())
}

#[cfg(target_os = "ios")]
#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct MobileWebAuthResponse {
  callback_url: String,
}

#[cfg(target_os = "ios")]
pub async fn authenticate_web_session(
  app: &AppHandle,
  url: &str,
  callback_scheme: &str,
  ephemeral: bool,
) -> Result<String, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  let resp: MobileWebAuthResponse = bridge
    .0
    .run_mobile_plugin_async(
      "authenticateWebSession",
      serde_json::json!({
        "url": url,
        "callbackScheme": callback_scheme,
        "ephemeral": ephemeral,
      }),
    )
    .await
    .map_err(|e| e.to_string())?;
  Ok(resp.callback_url)
}

#[cfg(mobile)]
pub async fn fetch_text(
  app: &AppHandle,
  url: &str,
  user_agent: &str,
  accept: Option<&str>,
) -> Result<MobileFetchTextResponse, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async(
      "fetchText",
      serde_json::json!({
        "url": url,
        "userAgent": user_agent,
        "accept": accept,
      }),
    )
    .await
    .map_err(|e| e.to_string())
}

#[cfg(mobile)]
pub async fn http_request(
  app: &AppHandle,
  method: &str,
  url: &str,
  headers: std::collections::HashMap<String, String>,
  body: Option<String>,
) -> Result<MobileFetchTextResponse, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async(
      "httpRequest",
      serde_json::json!({
        "method": method,
        "url": url,
        "headers": headers,
        "body": body,
      }),
    )
    .await
    .map_err(|e| e.to_string())
}

#[cfg(mobile)]
#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MobileScanQrResponse {
  pub content: String,
  pub cancelled: bool,
}

#[cfg(mobile)]
pub async fn scan_qr_code(app: &AppHandle) -> Result<MobileScanQrResponse, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async("scanQrCode", serde_json::json!({}))
    .await
    .map_err(|e| e.to_string())
}

#[cfg(target_os = "android")]
pub async fn save_download(
  app: &AppHandle,
  source: &std::path::Path,
  filename: &str,
  mime_type: &str,
) -> Result<String, String> {
  #[derive(Deserialize)]
  struct SavedDownload {
    location: String,
  }

  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  let saved: SavedDownload = bridge
    .0
    .run_mobile_plugin_async(
      "saveDownload",
      serde_json::json!({ "source": source, "filename": filename, "mimeType": mime_type }),
    )
    .await
    .map_err(|err| err.to_string())?;
  Ok(saved.location)
}

#[cfg(target_os = "android")]
pub async fn download_and_install_apk(
  app: &AppHandle,
  url: &str,
  sha256: Option<&str>,
  filename: &str,
  user_agent: &str,
) -> Result<AndroidInstallApkResponse, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  bridge
    .0
    .run_mobile_plugin_async(
      "downloadAndInstallApk",
      serde_json::json!({
        "url": url,
        "sha256": sha256,
        "filename": filename,
        "userAgent": user_agent,
      }),
    )
    .await
    .map_err(|e| e.to_string())
}

#[cfg(target_os = "android")]
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MobileEvaluateScriptResponse {
  /// Raw value returned by Android WebView.evaluateJavascript (JSON-encoded
  /// string for string results, "null" for undefined).
  pub result: Option<String>,
  pub url: Option<String>,
  /// Sync latar saja: {"fetchedAt":ms,"inflight":bool} cap waktu bacaan
  /// kuota halaman, supaya cache lama tidak divonis bacaan baru.
  #[serde(default)]
  pub quota_meta: Option<String>,
}

/// Evaluate JS in the *active* account WebView (Room Chat foreground queue).
/// The Kotlin side refuses unless switchSeq + profile uuid still match the
/// bound session, so a script can never land in another account's page.
#[cfg(target_os = "android")]
pub async fn evaluate_account_script(
  app: &AppHandle,
  switch_seq: u64,
  uuid: &str,
  script: &str,
) -> Result<MobileEvaluateScriptResponse, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(8, async {
    bridge
      .0
      .run_mobile_plugin_async(
        "evaluateAccountScript",
        serde_json::json!({ "switchSeq": switch_seq, "uuid": uuid, "script": script }),
      )
      .await
      .map_err(|e| e.to_string())
  })
  .await
}

/// Open (or reuse) a hidden offscreen WebView for a Room Chat member turn.
/// The user never leaves Room Chat; the page lives behind the main UI.
#[cfg(target_os = "android")]
pub async fn open_background_session(
  app: &AppHandle,
  payload: OpenMobileAccountPayload,
) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(240, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>("openBackgroundSession", payload)
      .await
      .map(|_| ())
      .map_err(|e| e.to_string())
  })
  .await
}

#[cfg(target_os = "android")]
pub async fn evaluate_background_script(
  app: &AppHandle,
  switch_seq: u64,
  uuid: &str,
  script: &str,
) -> Result<MobileEvaluateScriptResponse, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(8, async {
    bridge
      .0
      .run_mobile_plugin_async(
        "evaluateBackgroundScript",
        serde_json::json!({ "switchSeq": switch_seq, "uuid": uuid, "script": script }),
      )
      .await
      .map_err(|e| e.to_string())
  })
  .await
}


/// Probe identitas/kuota halaman akun (script foreground yang sama persis)
/// di WebView latar akun ini. Tidak ada cookie/token yang keluar dari
/// WebView; rute VPS ditegakkan saat halaman latar dibuka.
#[cfg(target_os = "android")]
pub async fn evaluate_background_identity_probe(
  app: &AppHandle,
  switch_seq: u64,
  uuid: &str,
) -> Result<MobileEvaluateScriptResponse, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(8, async {
    bridge
      .0
      .run_mobile_plugin_async(
        "evaluateBackgroundIdentityProbe",
        serde_json::json!({ "switchSeq": switch_seq, "uuid": uuid }),
      )
      .await
      .map_err(|e| e.to_string())
  })
  .await
}

#[cfg(target_os = "android")]
pub async fn close_background_session(
  app: &AppHandle,
  switch_seq: u64,
  uuid: &str,
) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(3, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>(
        "closeBackgroundSession",
        serde_json::json!({ "switchSeq": switch_seq, "uuid": uuid }),
      )
      .await
      .map(|_| ())
      .map_err(|e| e.to_string())
  })
  .await
}

/// Stage a real attachment file for the hidden page's native file
/// chooser. Chunked base64 append; `final` registers the content Uri
/// that onShowFileChooser hands to the page (manual-upload path).
#[cfg(target_os = "android")]
pub async fn stage_background_attachment(
  app: &AppHandle,
  switch_seq: u64,
  uuid: &str,
  name: &str,
  mime_type: &str,
  data_base64: &str,
  append: bool,
  is_final: bool,
) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(15, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>(
        "stageBackgroundAttachment",
        serde_json::json!({
          "switchSeq": switch_seq,
          "uuid": uuid,
          "name": name,
          "mimeType": mime_type,
          "dataBase64": data_base64,
          "append": append,
          "final": is_final,
        }),
      )
      .await
      .map(|_| ())
      .map_err(|e| e.to_string())
  })
  .await
}

/// Clear the staged native-chooser file after an attachment finishes
/// or is cancelled (Hermes 23 Dec 2026).
#[cfg(target_os = "android")]
pub async fn clear_staged_chooser_file(
  app: &AppHandle,
  switch_seq: u64,
  uuid: &str,
) -> Result<(), String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(3, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>(
        "clearStagedChooserFile",
        serde_json::json!({ "switchSeq": switch_seq, "uuid": uuid, "script": "" }),
      )
      .await
      .map(|_| ())
      .map_err(|e| e.to_string())
  })
  .await
}

#[cfg(mobile)]
pub async fn vps_call(
  app: &AppHandle,
  method: &str,
  payload: serde_json::Value,
) -> Result<serde_json::Value, String> {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  // 0.4.1: sambung/ensure/tes/cek IP boleh menyembuhkan tunnel
  // (lihat open_account_session; cek IP penuh +32 dtk di atasnya).
  // Panggilan ringan tetap 45 dtk supaya UI tidak menggantung.
  let batas = match method {
    "vpsConnect" | "vpsEnsure" | "vpsTest" | "vpsCheckIp" | "vpsSave" => 240,
    _ => 45,
  };
  with_timeout(batas, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>(method, payload)
      .await
      .map_err(|e| e.to_string())
  })
  .await
}

/// 0.2.3: tutup sesi lama persis seq-nya. Close dengan nextSeq bisa tiba
/// sesudah akun baru diikat dan mematikan activity akun baru.
#[cfg(mobile)]
pub async fn close_session_if_seq(app: &AppHandle, old_seq: u64, next_seq: u64) -> Result<(), String> {
  #[cfg(not(target_os = "android"))]
  {
    let _ = old_seq;
    return close_active_session(app, next_seq).await;
  }
  #[cfg(target_os = "android")]
  {
  let bridge = app.state::<MobileSessionBridge<tauri::Wry>>();
  with_timeout(3, async {
    bridge
      .0
      .run_mobile_plugin_async::<serde_json::Value>(
        "closeSessionIfSeq",
        serde_json::json!({ "oldSeq": old_seq, "nextSeq": next_seq }),
      )
      .await
      .map(|_| ())
      .map_err(|e| e.to_string())
  })
  .await
  }
}
