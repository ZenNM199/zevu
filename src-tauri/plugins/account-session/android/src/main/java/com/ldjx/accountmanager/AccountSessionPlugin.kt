package com.ldjx.accountmanager

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import android.provider.Settings
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.FileProvider
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import app.tauri.annotation.Command
import app.tauri.annotation.InvokeArg
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Channel
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSArray
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

internal object AccountSessionLanguage {
    private const val PREFS_NAME = "maam_ui_prefs"
    private const val PREF_ENGLISH_KEY = "ui_english"

    @Volatile
    var english = Locale.getDefault().language == "en"

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        english = if (prefs.contains(PREF_ENGLISH_KEY)) {
            prefs.getBoolean(PREF_ENGLISH_KEY, english)
        } else {
            Locale.getDefault().language == "en"
        }
    }

    fun setEnglish(context: Context, value: Boolean) {
        english = value
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREF_ENGLISH_KEY, value)
            .apply()
    }

    // Zevu: bahasa bawaan Indonesia. Argumen pertama warisan upstream (China)
    // tidak pernah ditampilkan; yang tampil Indonesia, cadangan English.
    private val indonesian = mapOf(
        "← Accounts" to "← Akun",
        "Refresh" to "Segarkan",
        "Close" to "Tutup",
        "Downloads" to "Unduhan",
        "Verifying session…" to "Memeriksa sesi…",
        "Press back again to exit" to "Tekan kembali sekali lagi untuk keluar",
        "System WebView does not support MULTI_PROFILE" to "WebView sistem tidak mendukung sesi terpisah per akun",
        "Failed to open account session" to "Gagal membuka sesi akun",
        "Signed-in account" to "Akun yang masuk",
        "Account profile does not exist" to "Profil akun tidak ditemukan",
        "Switch request expired" to "Permintaan ganti akun sudah kedaluwarsa",
        "Target profile view is still active" to "Halaman profil itu masih terbuka",
        "System profile is busy; retry after restart" to "Profil sistem sedang dipakai, coba lagi setelah aplikasi dibuka ulang",
        "Account page was reclaimed by the system. Please reopen." to "Halaman akun ditutup sistem, silakan buka lagi",
        "Top-level page origin or profile ownership check failed" to "Pemeriksaan asal halaman atau pemilik profil gagal, kembali ke daftar akun",
        "Android WebView profile verification failed" to "Pemeriksaan profil WebView Android gagal, halaman diblokir",
        "Failed to check Android WebView capabilities" to "Gagal memeriksa kemampuan WebView Android",
        "Failed to delete Android profile" to "Gagal menghapus profil Android",
        "Open" to "Buka",
        "Cached file not found" to "Berkas tembolok tidak ditemukan",
        "Cancel" to "Batal",
        "Connecting to download server…" to "Menghubungkan ke server unduhan…",
        "Could not apply the account proxy to the download" to "Proksi akun tidak bisa diterapkan ke unduhan",
        "Could not open the QR scanner" to "Pemindai QR tidak bisa dibuka",
        "Could not save file" to "Berkas tidak bisa disimpan",
        "Download failed" to "Unduhan gagal",
        "Download redirect missing target URL" to "Pengalihan unduhan tidak punya alamat tujuan",
        "Downloading installer…" to "Mengunduh pemasang…",
        "Failed to copy cookies. Please retry later." to "Gagal menyalin cookie, coba lagi nanti",
        "Failed to create temporary download file" to "Gagal membuat berkas unduhan sementara",
        "Failed to download update" to "Gagal mengunduh pembaruan",
        "Failed to export cookies. Please retry later." to "Gagal mengekspor cookie, coba lagi nanti",
        "Failed to export file" to "Gagal mengekspor berkas",
        "Failed to import cookies. Check format and retry." to "Gagal mengimpor cookie, periksa formatnya lalu coba lagi",
        "Failed to open URL in system browser" to "Gagal membuka alamat di peramban sistem",
        "Failed to open system installer" to "Gagal membuka pemasang sistem",
        "Failed to read blob file" to "Gagal membaca berkas unduhan",
        "Failed to save data" to "Gagal menyimpan data",
        "Failed to write download chunk" to "Gagal menulis bagian unduhan",
        "Failed to write to clipboard. Please retry." to "Gagal menyalin ke papan klip, coba lagi",
        "File exceeds 256MB limit" to "Berkas melebihi batas 256 MB",
        "Files → Downloads" to "Berkas → Unduhan",
        "Installer SHA-256 verification failed. Please retry." to "Pemeriksaan SHA-256 pemasang gagal, coba lagi",
        "Invalid data download link" to "Tautan unduhan data tidak valid",
        "Invalid filename" to "Nama berkas tidak valid",
        "Network download failed" to "Unduhan jaringan gagal",
        "Network request failed" to "Permintaan jaringan gagal",
        "No cookies to copy yet. Please sign in first." to "Belum ada cookie untuk disalin, masuk dulu ya",
        "No valid cookies found for Android profile. Check format." to "Tidak ada cookie valid untuk profil Android, periksa formatnya",
        "Only HTTPS or private LAN HTTP URLs are allowed" to "Hanya alamat HTTPS atau HTTP jaringan lokal pribadi yang diizinkan",
        "Only HTTPS update URLs are allowed" to "Hanya alamat pembaruan HTTPS yang diizinkan",
        "Only http/https authorization URLs are allowed" to "Hanya alamat otorisasi http/https yang diizinkan",
        "Only http/https external URLs are allowed" to "Hanya alamat eksternal http/https yang diizinkan",
        "QR Sync" to "Sinkron QR",
        "Redirect missing Location header" to "Pengalihan tidak punya alamat tujuan",
        "Redirect to non-HTTPS URL rejected" to "Pengalihan ke alamat non-HTTPS ditolak",
        "Response body too large" to "Isi respons terlalu besar",
        "Server error (HTTP " to "Kesalahan server (HTTP ",
        "Session switched" to "Sesi sudah berganti",
        "Too many download redirects" to "Terlalu banyak pengalihan unduhan",
        "Too many network redirects" to "Terlalu banyak pengalihan jaringan",
        "Unable to create download file" to "Tidak bisa membuat berkas unduhan",
        "Unable to create download folder" to "Tidak bisa membuat folder unduhan",
        "Unable to open auth tab" to "Tidak bisa membuka tab otorisasi",
        "Unable to publish download file" to "Tidak bisa menerbitkan berkas unduhan",
        "Unable to write download file" to "Tidak bisa menulis berkas unduhan",
        "Unsupported HTTP method" to "Metode HTTP tidak didukung",
        "Unsupported download URL protocol" to "Protokol alamat unduhan tidak didukung",
        "Unsupported download link protocol" to "Protokol tautan unduhan tidak didukung",
        "Verifying installer integrity…" to "Memeriksa keutuhan pemasang…",
        "Android WebView could not apply the account proxy" to "WebView Android tidak bisa menerapkan proksi akun",
    )

    private val indonesianPrefixes = listOf(
        "Failed to open account session: " to "Gagal membuka sesi akun: ",
        "Download failed: " to "Unduhan gagal: ",
        "Downloading " to "Mengunduh ",
        "Saving " to "Menyimpan ",
        "Saved to Downloads: " to "Tersimpan di Unduhan: ",
        "Saved to app downloads: " to "Tersimpan di unduhan aplikasi: ",
        "Find downloaded files in " to "Cari berkas unduhan di ",
        "Sign-in domain · " to "Domain masuk · ",
        "Failed to download update (HTTP " to "Gagal mengunduh pembaruan (HTTP ",
    )

    fun text(indonesianText: String, english: String): String {
        if (this.english) return english
        if (indonesianText.isNotBlank()) return indonesianText
        indonesian[english]?.let { return it }
        for ((prefix, replacement) in indonesianPrefixes) {
            if (english.startsWith(prefix)) {
                return replacement + english.removePrefix(prefix)
            }
        }
        return english
    }

    fun localizeTitle(raw: String): String {
        // Judul data lama yang masih mengandung karakter Cina tidak pernah tampil.
        if (raw.any { it.code in 0x3400..0x9FFF }) return if (this.english) "Account" else "Akun"
        return if (this.english) raw.replace("Akun yang masuk", "Signed-In Account") else raw
    }
}

internal object AccountSessionTheme {
    private const val PREFS_NAME = "maam_ui_prefs"
    private const val PREF_DARK_KEY = "ui_dark"

    @Volatile
    var dark: Boolean = false

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        dark = prefs.getBoolean(PREF_DARK_KEY, false)
    }

    fun setDark(context: Context, value: Boolean) {
        dark = value
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREF_DARK_KEY, value)
            .apply()
    }
}

@InvokeArg
class WorkGuardArgs {
    var chatJobs: Int = 0
    var chatMembers: Int = 0
    var syncActive: Boolean = false
    var syncCurrent: Int = 0
    var syncTotal: Int = 0
}

@InvokeArg
class UiThemeArgs {
    var dark: Boolean = false
}

@InvokeArg
class UiLanguageArgs {
    var english: Boolean = false
}

@InvokeArg
class SubscribeEventsArgs {
    lateinit var channel: Channel
}

@InvokeArg
class OpenSessionArgs {
    var providerId: String = ""
    var providerName: String = ""
    var uuid: String = ""
    var alias: String = ""
    var autoAlias: Boolean = false
    var entryUrl: String = ""
    var allowedHosts: Array<String> = emptyArray()
    var proxyUrl: String? = null
    var timezone: String? = null
    var timezoneInitScript: String? = null
    var switchSeq: Long = 0L
    var viewInstanceId: Long = 0L
    var isColdStart: Boolean = false
    var groupTurn: Boolean = false
    var forceNavigate: Boolean = false
    // Port SOCKS lokal profil VPS akun ini (0 = bukan akun VPS). proxyUrl
    // yang sampai ke sini adalah bridge HTTP lokal Rust, jadi identitas
    // rute VPS diteruskan terpisah oleh Rust dari proxy asli akun.
    var vpsSocksPort: Int = 0
}


@InvokeArg
class VpsProfileArgs {
    var id: String = ""
    var name: String = ""
    var host: String = ""
    var port: Int = 22
    var username: String = ""
    var authType: String = "password"
    var password: String? = null
    var privateKeyPem: String? = null
    var passphrase: String? = null
    var kind: String = "ssh"
    // WireGuard: isi file .conf pilihan pengguna, hanya untuk disimpan
    // terenkripsi atau dites. Tidak pernah dicatat ke log dan tidak
    // pernah dikembalikan ke layar.
    var wgConf: String? = null
    var wgFileName: String? = null
}

@InvokeArg
class VpsIdArgs {
    var id: String = ""
}

@InvokeArg
class VpsEnsureArgs {
    var localPort: Int = 0
}

@InvokeArg
class VpsFailClosedArgs {
    var id: String = ""
    var enabled: Boolean = false
}

@InvokeArg
class VpsCheckIpArgs {
    var id: String = ""
    var direct: Boolean = false
}

@InvokeArg
class EvaluateScriptArgs {
    var switchSeq: Long = 0L
    var uuid: String = ""
    var script: String = ""
}

@InvokeArg
class UpdateTitleArgs {
    var switchSeq: Long = 0L
    var title: String = ""
}

@InvokeArg
class CloseSessionArgs {
    var switchSeq: Long = 0L
}

@InvokeArg
class CloseSessionIfSeqArgs {
    var oldSeq: Long = 0L
    var nextSeq: Long = 0L
}

@InvokeArg
class SwitcherAccountArg {
    var providerId: String = ""
    var uuid: String = ""
    var alias: String = ""
    var status: String = ""
    var avatarData: String = ""
    var chatDot: Boolean = false
    var ringan: Boolean = false
}

@InvokeArg
class SwitcherSetArgs {
    var accounts: Array<SwitcherAccountArg> = emptyArray()
    var accent: String = ""
    var onAccent: String = ""
}

@InvokeArg
class SwitcherProblemArgs {
    var message: String = ""
}

@InvokeArg
class CloseBackgroundArgs {
    var switchSeq: Long = 0L
    var uuid: String = ""
}

@InvokeArg
class ProbeTimezoneArgs {
    var uuid: String = ""
    var expectedTz: String = ""
}

@InvokeArg
class StageBackgroundAttachmentArgs {
    var switchSeq: Long = 0L
    var uuid: String = ""
    var name: String = ""
    var mimeType: String = ""
    var dataBase64: String = ""
    var append: Boolean = false
    var final: Boolean = false
}

@InvokeArg
class SaveDownloadArgs {
    var source: String = ""
    var filename: String = ""
    var mimeType: String = ""
}

@InvokeArg
class DeleteProfileArgs {
    var uuid: String = ""
}

@InvokeArg
class CopyProfileCookieArgs {
    var uuid: String = ""
    var url: String = ""
    var text: String? = null
}

@InvokeArg
class MobileCookieSpecArg {
    var name: String = ""
    var value: String = ""
    var domain: String = ""
    var path: String = "/"
    var secure: Boolean = true
    var httpOnly: Boolean = false
    var sameSite: String? = null
    var maxAgeSecs: Long? = null
}

@InvokeArg
class ImportProfileCookiesArgs {
    var uuid: String = ""
    var url: String = ""
    var cookies: Array<String> = emptyArray()
    var cookieSpecs: Array<MobileCookieSpecArg> = emptyArray()
}

@InvokeArg
class ExportProfileCookiesArgs {
    var uuid: String = ""
    var allowedHosts: Array<String> = emptyArray()
    var urls: Array<String> = emptyArray()
}

@InvokeArg
class OpenExternalUrlArgs {
    var url: String = ""
}

@InvokeArg
class FetchTextArgs {
    var url: String = ""
    var userAgent: String = ""
    var accept: String? = null
}

@InvokeArg
class HttpRequestArgs {
    var method: String = "GET"
    var url: String = ""
    var headers: Map<String, String>? = null
    var body: String? = null
}

@InvokeArg
class DownloadApkArgs {
    var url: String = ""
    var sha256: String? = null
    var filename: String = ""
    var userAgent: String = ""
}

@TauriPlugin
class AccountSessionPlugin(private val activity: Activity) : Plugin(activity) {
    init {
        AccountSessionLanguage.init(activity)
    }

    @Volatile
    private var lastDownloadedUrl: String? = null

    @Volatile
    private var lastDownloadedPath: String? = null

    @Volatile
    private var lastBackPressMs: Long = 0L

    @Volatile
    private var backCallbackInstalled: Boolean = false

    override fun load(webView: WebView) {
        if (backCallbackInstalled) return
        val compActivity = activity as? ComponentActivity ?: return
        backCallbackInstalled = true
        activity.runOnUiThread {
            compActivity.onBackPressedDispatcher.addCallback(
                compActivity,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        webView.evaluateJavascript(
                            "(function(){ try { return typeof window.__maamHandleAndroidBack === 'function' ? Boolean(window.__maamHandleAndroidBack()) : false; } catch (_) { return false; } })()"
                        ) { result ->
                            if (result != "true") {
                                val now = SystemClock.elapsedRealtime()
                                if (lastBackPressMs > 0L && now - lastBackPressMs <= 2000L) {
                                    lastBackPressMs = 0L
                                    activity.moveTaskToBack(true)
                                } else {
                                    lastBackPressMs = now
                                    Toast.makeText(
                                        activity,
                                        AccountSessionLanguage.text("Tekan kembali lagi untuk keluar", "Press back again to exit"),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    }
                }
            )
        }
    }

    @Command
    fun setUiLanguage(invoke: Invoke) {
        AccountSessionLanguage.setEnglish(activity, invoke.parseArgs(UiLanguageArgs::class.java).english)
        invoke.resolve(JSObject())
    }

    @Command
    fun setUiTheme(invoke: Invoke) {
        AccountSessionTheme.setDark(activity, invoke.parseArgs(UiThemeArgs::class.java).dark)
        invoke.resolve(JSObject())
    }

    @Command
    fun subscribeEvents(invoke: Invoke) {
        val args = invoke.parseArgs(SubscribeEventsArgs::class.java)
        AccountSessionCoordinator.setEventChannel(args.channel)
        invoke.resolve(JSObject())
    }

    @Command
    fun checkCapabilities(invoke: Invoke) {
        activity.runOnUiThread {
            try {
                val supported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
                val profiles = JSArray()
                if (supported) {
                    for (name in ProfileStore.getInstance().allProfileNames) {
                        profiles.put(name)
                    }
                }
                val ret = JSObject().apply {
                    put("multiProfileSupported", supported)
                    put("profileNames", profiles)
                }
                invoke.resolve(ret)
            } catch (t: Throwable) {
                invoke.reject(t.message ?: AccountSessionLanguage.text("Gagal memeriksa kemampuan WebView Android", "Failed to check Android WebView capabilities"))
            }
        }
    }


    private fun vpsProfileFrom(args: VpsProfileArgs) = VpsProfile(
        id = args.id, name = args.name.trim(), host = args.host.trim(),
        port = if (args.port in 1..65535) args.port
            else if (args.kind == "socks5") 1080 else if (args.kind == "https") 8080 else 22,
        username = args.username.trim(), authType = args.authType,
        password = args.password, privateKeyPem = args.privateKeyPem,
        passphrase = args.passphrase, localPort = 0,
        fingerprint = null, egressIp = null,
        kind = args.kind.takeIf { it == "socks5" || it == "https" || it == "wireguard" } ?: "ssh",
        wgConf = if (args.kind == "wireguard") args.wgConf else null,
        wgFileName = if (args.kind == "wireguard") args.wgFileName else null,
    )

    private fun vpsListObject(): JSObject = JSObject().apply {
        put("profiles", org.json.JSONArray(VpsProfileManager.statusJson(activity).toString()))
    }

    @Command
    fun vpsList(invoke: Invoke) {
        try { invoke.resolve(vpsListObject()) }
        catch (t: Throwable) { invoke.reject(t.message ?: "Gagal membaca profil VPS") }
    }

    @Command
    fun vpsSave(invoke: Invoke) {
        try {
            val p = vpsProfileFrom(invoke.parseArgs(VpsProfileArgs::class.java))
            require(p.name.isNotBlank()) { "Nama profil wajib diisi" }
            // WireGuard membaca servernya dari file .conf di manajer
            // profil; kolom host layar memang kosong.
            require(p.kind == "wireguard" || p.host.isNotBlank()) { "IP atau host VPS wajib diisi" }
            // Proxy boleh tanpa login; SSH tetap wajib user.
            require(p.kind != "ssh" || p.username.isNotBlank()) { "SSH user wajib diisi" }
            VpsProfileManager.save(activity, p)
            invoke.resolve(vpsListObject())
        } catch (t: Throwable) { invoke.reject(t.message ?: "Gagal menyimpan profil VPS") }
    }

    @Command
    fun vpsDelete(invoke: Invoke) {
        try {
            VpsProfileManager.delete(activity, invoke.parseArgs(VpsIdArgs::class.java).id)
            invoke.resolve(vpsListObject())
        } catch (t: Throwable) { invoke.reject(t.message ?: "Gagal menghapus profil VPS") }
    }

    @Command
    fun vpsTest(invoke: Invoke) {
        val args = invoke.parseArgs(VpsProfileArgs::class.java)
        thread(name = "vps-test") {
            try {
                val (ip, fp) = VpsProfileManager.test(activity, vpsProfileFrom(args))
                invoke.resolve(JSObject().apply {
                    put("egressIp", ip); put("fingerprint", fp ?: "")
                })
            } catch (t: Throwable) { invoke.reject(t.message ?: "Tes VPS gagal") }
        }
    }

    @Command
    fun vpsConnect(invoke: Invoke) {
        val id = invoke.parseArgs(VpsIdArgs::class.java).id
        thread(name = "vps-connect") {
            try {
                val ip = VpsProfileManager.connectManual(activity, id)
                val profile = VpsProfileManager.profile(activity, id)
                invoke.resolve(JSObject().apply {
                    put("egressIp", ip)
                    put("localPort", profile?.localPort ?: 0)
                    put("profiles", org.json.JSONArray(VpsProfileManager.statusJson(activity).toString()))
                })
            } catch (t: Throwable) { invoke.reject(t.message ?: "Gagal menghubungkan VPS") }
        }
    }

    @Command
    fun vpsDisconnect(invoke: Invoke) {
        val id = invoke.parseArgs(VpsIdArgs::class.java).id
        thread(name = "vps-disconnect") {
            try {
                VpsProfileManager.disconnect(id)
                invoke.resolve(vpsListObject())
            } catch (t: Throwable) { invoke.reject(t.message ?: "Gagal memutus VPS") }
        }
    }

    /** Pastikan tunnel profil dari port SOCKS akun nyala (jalur protocol
     *  Room Chat di Rust memanggil ini sebelum mengirim apa pun). Gagal =
     *  reject pesan manusia, pemanggil menahan akunnya. */
    /** 0.2.3 penjaga latar: Rust mengirim ringkasan utuh, Kotlin cuma
     *  menampilkan. Kosong = service berhenti. Gagal mulai dilaporkan,
     *  pekerjaannya sendiri tidak pernah digagalkan. */
    @Command
    fun workGuardUpdate(invoke: Invoke) {
        val a = invoke.parseArgs(WorkGuardArgs::class.java)
        val err = WorkGuardService.update(activity, a.chatJobs, a.chatMembers, a.syncActive, a.syncCurrent, a.syncTotal)
        invoke.resolve(JSObject().apply {
            put("ok", err == null)
            put("error", err ?: "")
            put("notificationsEnabled",
                androidx.core.app.NotificationManagerCompat.from(activity).areNotificationsEnabled())
        })
    }

    @Command
    fun workGuardStatus(invoke: Invoke) {
        invoke.resolve(JSObject().apply {
            put("notificationsEnabled",
                androidx.core.app.NotificationManagerCompat.from(activity).areNotificationsEnabled())
        })
    }

    /** Buka pengaturan aplikasi Android (Owner yang mutusin baterainya;
     *  HyperOS: Baterai -> Tanpa batasan). Tidak minta pengecualian sendiri. */
    @Command
    fun workGuardBatterySettings(invoke: Invoke) {
        try {
            activity.startActivity(Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + activity.packageName)))
            invoke.resolve(JSObject().apply { put("ok", true) })
        } catch (t: Throwable) { invoke.reject(t.message ?: "Pengaturan aplikasi tidak bisa dibuka") }
    }

    @Command
    fun vpsEnsure(invoke: Invoke) {
        val port = invoke.parseArgs(VpsEnsureArgs::class.java).localPort
        thread(name = "vps-ensure") {
            try {
                val p = VpsProfileManager.ensureByPort(activity, port)
                invoke.resolve(JSObject().apply {
                    put("ok", true); put("name", p.name)
                    put("egressIp", p.egressIp ?: "")
                    put("profiles", org.json.JSONArray(VpsProfileManager.statusJson(activity).toString()))
                })
            } catch (t: Throwable) { invoke.reject(t.message ?: "VPS tidak bisa dihubungi, akun ditahan.") }
        }
    }

    /** Tes fail-closed aman (0.2.0): tunnel profil sengaja dibuat tidak
     *  bisa nyala di memori saja (127.0.0.1:9), server dan profil asli
     *  tidak disentuh, kedaluwarsa sendiri 15 menit. */
    @Command
    fun vpsFailClosedTest(invoke: Invoke) {
        val args = invoke.parseArgs(VpsFailClosedArgs::class.java)
        thread(name = "vps-fail-closed") {
            try {
                VpsProfileManager.setFailClosedTest(activity, args.id, args.enabled)
                invoke.resolve(vpsListObject())
            } catch (t: Throwable) { invoke.reject(t.message ?: "Tes fail-closed gagal diubah") }
        }
    }

    /** Cek IP keluar saat itu juga (0.1.6). Profil VPS: HANYA lewat SOCKS
     *  tunnel profil itu, tunnel mati = reject, tidak pernah direct.
     *  direct=true: IP WiFi/data HP ini, dilabeli begitu di UI. */
    @Command
    fun vpsCheckIp(invoke: Invoke) {
        val args = invoke.parseArgs(VpsCheckIpArgs::class.java)
        thread(name = "vps-check-ip") {
            try {
                val profile: VpsProfile?
                val r: IpCheckResult
                if (args.direct) {
                    profile = null
                    r = IpCheck.checkDirect()
                } else {
                    val (p, res) = VpsProfileManager.checkIp(activity, args.id)
                    profile = p; r = res
                }
                invoke.resolve(JSObject().apply {
                    put("ip", r.ip)
                    put("city", r.city ?: "")
                    put("region", r.region ?: "")
                    put("country", r.country ?: "")
                    put("countryCode", r.countryCode ?: "")
                    put("timezone", r.timezone ?: "")
                    put("source", r.source)
                    put("checkedAtMs", r.checkedAtMs)
                    put("direct", args.direct)
                    put("expectedIp", profile?.egressIp ?: "")
                    put("profileName", profile?.name ?: "")
                    put("profiles", org.json.JSONArray(VpsProfileManager.statusJson(activity).toString()))
                })
            } catch (t: Throwable) {
                invoke.reject(t.message ?: "Cek IP gagal")
            }
        }
    }

    /** Akun VPS: tunnel WAJIB nyala sebelum halaman/proxy disentuh. Gagal =
     *  invoke ditolak dengan pesan jelas dan [block] tidak pernah jalan,
     *  jadi tidak ada halaman yang sempat keluar direct. */
    private fun withVpsRouteReady(args: OpenSessionArgs, invoke: Invoke, block: () -> Unit) {
        if (args.vpsSocksPort <= 0) { block(); return }
        thread(name = "vps-route-ready") {
            try {
                VpsProfileManager.ensureByPort(activity, args.vpsSocksPort)
                block()
            } catch (t: Throwable) {
                invoke.reject(t.message ?: "VPS tidak bisa dihubungi, akun ditahan.")
            }
        }
    }

    @Command
    fun openAccountSession(invoke: Invoke) {
        try {
            val args = invoke.parseArgs(OpenSessionArgs::class.java)
            // Berjalur tapi proxy kosong/rusak: ditolak sebelum tunnel,
            // halaman latar, atau activity disentuh. Kosong di sini
            // dulu terbaca "langsung" oleh gerbang rute.
            WebViewRouteGate.missingRouteReason(args.proxyUrl, args.vpsSocksPort)?.let {
                invoke.reject(it); return
            }
            withVpsRouteReady(args, invoke) {
            activity.runOnUiThread {
                try {
                    if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                        invoke.reject(AccountSessionLanguage.text("WebView sistem tidak mendukung sesi terpisah per akun. Perbarui Android System WebView.", "System WebView does not support MULTI_PROFILE"))
                        return@runOnUiThread
                    }
                    // Proxy WebView global: halaman latar yang rutenya beda
                    // akan ikut rute halaman ini, jadi harus mati dulu.
                    // Satu-satunya yang selamat: kerja latar yang SEDANG
                    // jalan, langsung, akun lain, dan halaman baru ini juga
                    // langsung. Rutenya tidak berubah sama sekali, jadi
                    // sync/giliran itu tidak perlu dibunuh tanpa kabar
                    // hanya karena Owner membuka akun langsung lain.
                    // Berjalur tetap dihancurkan: melepas proxy foreground
                    // nanti bisa membocorkan halaman latar yang masih hidup.
                    val ruteBaru = WebViewRouteGate.routeOf(args.proxyUrl)
                    for (uuid in backgroundWebViews.keys.toList()) {
                        val selamat = ruteBaru.isEmpty() && uuid != args.uuid &&
                            (backgroundRoutes[uuid] ?: "").isEmpty() &&
                            backgroundSeq[uuid] != null
                        if (!selamat) destroyBackgroundSession(uuid)
                    }
                    if (args.isColdStart) {
                        val allNames = ProfileStore.getInstance().allProfileNames
                        if (!allNames.contains(args.uuid)) {
                            invoke.reject(AccountSessionLanguage.text("Profil akun tidak ditemukan", "Account profile does not exist"))
                            return@runOnUiThread
                        }
                    }

                    val spec = AndroidAccountSessionSpec(
                        providerId = args.providerId,
                        providerName = args.providerName,
                        uuid = args.uuid,
                        alias = args.alias,
                        autoAlias = args.autoAlias,
                        entryUrl = args.entryUrl,
                        allowedHosts = args.allowedHosts.toList(),
                        timezone = args.timezone,
                        timezoneInitScript = args.timezoneInitScript,
                        proxyUrl = args.proxyUrl,
                        switchSeq = args.switchSeq,
                        viewInstanceId = args.viewInstanceId,
                        isColdStart = args.isColdStart,
                        groupTurn = args.groupTurn,
                        vpsSocksPort = args.vpsSocksPort,
                        vpsName = if (args.vpsSocksPort > 0)
                            VpsProfileManager.profileByLocalPort(activity, args.vpsSocksPort)?.name else null,
                        vpsEgressIp = if (args.vpsSocksPort > 0)
                            VpsProfileManager.profileByLocalPort(activity, args.vpsSocksPort)?.egressIp else null,
                    )

                    val existing = AccountSessionCoordinator.beginSession(spec)
                    if (!AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)) {
                        invoke.reject(AccountSessionLanguage.text("Permintaan pindah akun telah kedaluwarsa", "Switch request expired"))
                        return@runOnUiThread
                    }
                    if (existing != null && !existing.isFinishing && !existing.isDestroyed) {
                        existing.bindSessionSpec(spec)
                    } else {
                        val intent = Intent(activity, AccountWebActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        activity.startActivity(intent)
                    }
                    invoke.resolve(JSObject())
                } catch (t: Throwable) {
                    val detail = t.message ?: t.javaClass.simpleName
                    invoke.reject(AccountSessionLanguage.text("Gagal membuka sesi akun: $detail", "Failed to open account session: $detail"))
                }
            }
            }
        } catch (t: Throwable) {
            val detail = t.message ?: t.javaClass.simpleName
            invoke.reject(AccountSessionLanguage.text("Gagal membuka sesi akun: $detail", "Failed to open account session: $detail"))
        }
    }

    @Command
    fun evaluateAccountScript(invoke: Invoke) {
        val args = invoke.parseArgs(EvaluateScriptArgs::class.java)
        activity.runOnUiThread {
            val act = AccountSessionCoordinator.activeActivity()
            if (act == null || act.isFinishing || act.isDestroyed) {
                invoke.reject("Halaman akun belum terbuka, coba lagi sebentar.")
                return@runOnUiThread
            }
            val accepted = act.evaluateGroupScript(args.switchSeq, args.uuid, args.script) { raw, url ->
                val ret = JSObject().apply {
                    if (raw != null) put("result", raw)
                    if (!url.isNullOrEmpty()) put("url", url)
                }
                invoke.resolve(ret)
            }
            if (!accepted) {
                invoke.reject("Halaman akun sudah berganti, jawaban dibatalkan agar tidak masuk ke akun lain.")
            }
        }
    }


    // ---- Hidden background WebViews for Room Chat member turns ----
    // One offscreen WebView per account uuid, attached behind the main UI
    // (full size for correct layout, alpha 0, no touch/focus) so the user
    // stays in Room Chat while Gemini/ChatGPT/Claude answer in background.
    private val backgroundWebViews = mutableMapOf<String, WebView>()
    private val backgroundSeq = mutableMapOf<String, Long>()
    // Rute tiap halaman latar ("" = langsung). Hanya satu rute boleh hidup
    // bersamaan; lihat WebViewRouteGate.
    private val backgroundRoutes = mutableMapOf<String, String>()

    private fun destroyBackgroundSession(uuid: String) {
        backgroundSeq.remove(uuid)
        backgroundRoutes.remove(uuid)
        backgroundChooserFiles.remove(uuid)
        backgroundWebViews.remove(uuid)?.let { wv ->
            (wv.parent as? android.view.ViewGroup)?.removeView(wv)
            runCatching { wv.stopLoading() }
            wv.destroy()
        }
    }

    private fun destroyAllBackgroundSessions() {
        for (uuid in backgroundWebViews.keys.toList()) destroyBackgroundSession(uuid)
    }
    // File asli yang menunggu diserahkan ke file chooser halaman latar
    // (jalur unggah manual yang sama, bukan event sintetis).
    private val backgroundChooserFiles = mutableMapOf<String, Uri>()

    @Command
    fun openBackgroundSession(invoke: Invoke) {
        val args = invoke.parseArgs(OpenSessionArgs::class.java)
        WebViewRouteGate.missingRouteReason(args.proxyUrl, args.vpsSocksPort)?.let {
            invoke.reject(it); return
        }
        // 0.1.5: rute ditegakkan sebelum halaman ada. Tunnel VPS nyala
        // dulu (gagal = ditahan, halaman tidak dibuat), halaman beda rute
        // dihancurkan, proxy global dipasang/dilepas dan ditunggu, baru
        // halaman giliran ini dibuat. Giliran Room Chat + sync kuota sudah
        // serial satu lock di Rust, jadi tidak ada dua giliran bersamaan.
        withVpsRouteReady(args, invoke) {
            activity.runOnUiThread {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    invoke.reject("WebView sistem tidak mendukung sesi terpisah per akun")
                    return@runOnUiThread
                }
                val foreground = AccountSessionCoordinator.activeActivity()
                if (foreground != null && !foreground.isDestroyed) {
                    invoke.reject(
                        "Halaman akun sedang terbuka. Kembali dulu ke Room Chat, " +
                            "lalu kirim ulang supaya jalur tiap akun tidak tercampur."
                    )
                    return@runOnUiThread
                }
                if (AccountSessionCoordinator.isUuidActive(args.uuid)) {
                    invoke.reject("Halaman akun ini sedang terbuka, tutup dulu lalu kirim ulang dari Room Chat.")
                    return@runOnUiThread
                }
                val route = WebViewRouteGate.routeOf(args.proxyUrl)
                for ((uuid, r) in backgroundRoutes.toList()) {
                    if (r != route) destroyBackgroundSession(uuid)
                }
                // Halaman parkir direct tidak boleh hidup di bawah proxy akun
                // lain; halaman berproxy memang tidak pernah diparkir.
                if (route.isNotEmpty()) RecentAccountPages.discardAll()
                WebViewRouteGate.apply(
                    route,
                    onReady = { createOrReuseBackgroundSession(args, invoke, route) },
                    onFail = { invoke.reject(it) },
                )
            }
        }
    }

    private fun createOrReuseBackgroundSession(args: OpenSessionArgs, invoke: Invoke, route: String) {
        try {
            var wv = backgroundWebViews[args.uuid]
            if (wv == null) {
                // Evict oldest beyond 3 hidden pages (RAM guard).
                while (backgroundWebViews.size >= 3) {
                    destroyBackgroundSession(backgroundWebViews.keys.first())
                }
                val created = WebView(android.content.MutableContextWrapper(activity))
                androidx.webkit.WebViewCompat.setProfile(created, args.uuid)
                if (androidx.webkit.WebViewCompat.getProfile(created).name != args.uuid) {
                    created.destroy()
                    invoke.reject("Pemeriksaan profil WebView latar gagal, halaman diblokir")
                    return
                }
                created.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    setSupportMultipleWindows(false)
                    javaScriptCanOpenWindowsAutomatically = false
                    allowFileAccess = false
                    // WAJIB true: file staged diserahkan ke halaman
                    // sebagai content:// Uri FileProvider lewat
                    // onShowFileChooser; dengan allowContentAccess
                    // false WebView tidak bisa membaca Uri itu dan
                    // unggahan Gemini diam-diam tidak pernah mulai
                    // (bukti HP 1.0.32 label galeri terklik, error).
                    allowContentAccess = true
                    mediaPlaybackRequiresUserGesture = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    // Samakan dengan halaman foreground: tanpa ini UA
                    // WebView mentah (ada penanda wv) bisa membuat
                    // layanan menyajikan UI unggah yang berbeda.
                    val cleanUa = userAgentString
                        .replace("; wv", "")
                        .replace("Version/4.0 ", "")
                    if (cleanUa != userAgentString) userAgentString = cleanUa
                }
                // WAJIB ada WebChromeClient: tanpa ini permintaan file
                // chooser dari halaman (klik Unggah file Gemini) jatuh
                // ke void dan unggahan tidak pernah mulai. Bila ada
                // file Room Chat yang sudah di-stage, serahkan file
                // asli itu lewat callback, persis unggah manual.
                created.webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onShowFileChooser(
                        webView: WebView?,
                        filePathCallback: android.webkit.ValueCallback<Array<Uri>>?,
                        fileChooserParams: FileChooserParams?,
                    ): Boolean {
                        // Jangan remove permanen di panggilan pertama agar retry attempt 3
                        // tetap menerima staged URI (pembersihan tetap dilakukan oleh caller
                        // saat lampiran selesai/batal atau saat overwrite lampiran berikutnya).
                        val staged = backgroundChooserFiles[args.uuid]
                        if (staged != null && filePathCallback != null) {
                            val scheme = staged.scheme ?: "none"
                            webView?.post {
                                webView.evaluateJavascript("window.__zevuAttDebug='native-chooser-ok:$scheme';", null)
                            }
                            filePathCallback.onReceiveValue(arrayOf(staged))
                            return true
                        }
                        webView?.post {
                            webView.evaluateJavascript("window.__zevuAttDebug='native-chooser-kosong';", null)
                        }
                        filePathCallback?.onReceiveValue(null)
                        return true
                    }
                }
                runCatching {
                    val cm = androidx.webkit.WebViewCompat.getProfile(created).cookieManager
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(created, true)
                }
                args.timezoneInitScript?.takeIf { it.isNotBlank() }?.let { script ->
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        runCatching {
                            androidx.webkit.WebViewCompat.addDocumentStartJavaScript(created, script, setOf("*"))
                        }
                    }
                }
                if (route.isNotEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    runCatching {
                        androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                            created, WebViewRouteGate.BLOCK_WEBRTC_SCRIPT, setOf("*"))
                    }
                }
                created.webViewClient = object : android.webkit.WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: android.webkit.WebResourceRequest,
                    ): Boolean {
                        val scheme = request.url?.scheme?.lowercase() ?: ""
                        return scheme !in setOf("http", "https", "about", "blob", "data")
                    }
                    override fun onRenderProcessGone(
                        view: WebView,
                        detail: android.webkit.RenderProcessGoneDetail,
                    ): Boolean {
                        destroyBackgroundSession(args.uuid)
                        return true
                    }
                }
                created.alpha = 0f
                created.isFocusable = false
                created.isFocusableInTouchMode = false
                created.isClickable = false
                created.setOnTouchListener { _, _ -> true }
                val decor = activity.window.decorView as? android.view.ViewGroup
                decor?.addView(
                    created,
                    0,
                    android.widget.FrameLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                created.onResume()
                backgroundWebViews[args.uuid] = created
                wv = created
            }
            backgroundSeq[args.uuid] = args.switchSeq
            backgroundRoutes[args.uuid] = route
            val cur = wv.url ?: ""
            if (cur.isEmpty() || cur == "about:blank" ||
                (args.forceNavigate && cur != args.entryUrl)
            ) {
                wv.loadUrl(args.entryUrl)
            }
            invoke.resolve(JSObject())
        } catch (t: Throwable) {
            invoke.reject("Gagal membuka halaman latar akun: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    @Command
    fun stageBackgroundAttachment(invoke: Invoke) {
        val args = invoke.parseArgs(StageBackgroundAttachmentArgs::class.java)
        activity.runOnUiThread {
            try {
                if (backgroundSeq[args.uuid] != args.switchSeq) {
                    invoke.reject("Halaman latar akun belum siap, coba lagi sebentar.")
                    return@runOnUiThread
                }
                val safeName = args.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .ifBlank { "lampiran.bin" }
                val dir = File(activity.cacheDir, "zevu-bg-att/" + args.uuid)
                dir.mkdirs()
                val out = File(dir, safeName)
                val bytes = android.util.Base64.decode(args.dataBase64, android.util.Base64.DEFAULT)
                FileOutputStream(out, args.append).use { it.write(bytes) }
                if (args.final) {
                    val uri = FileProvider.getUriForFile(
                        activity,
                        activity.packageName + ".fileprovider",
                        out,
                    )
                    runCatching {
                        activity.grantUriPermission(
                            activity.packageName,
                            uri,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    backgroundChooserFiles[args.uuid] = uri
                }
                invoke.resolve(JSObject())
            } catch (t: Throwable) {
                invoke.reject("Gagal menyiapkan lampiran: ${t.message ?: t.javaClass.simpleName}")
            }
        }
    }

    /** Pembersihan staged chooser sesudah lampiran selesai/batal
     *  (Hermes 23 Des 2026): onShowFileChooser tidak lagi menghapus
     *  permanen di panggilan pertama, jadi caller wajib membersihkan
     *  di sini agar file lama tidak tersisa ke pesan berikutnya. */
    @Command
    fun clearStagedChooserFile(invoke: Invoke) {
        val args = invoke.parseArgs(EvaluateScriptArgs::class.java)
        activity.runOnUiThread {
            backgroundChooserFiles.remove(args.uuid)
            invoke.resolve(JSObject())
        }
    }

    /** Cek Zona Waktu di dalam akun (Hermes 23 Des 2026): probe lokal
     *  di WebView akun itu, foreground dulu, kalau tidak ada halaman
     *  latar Mode Ringan/Room Chat akun yang sama. Nol jaringan. */
    @Command
    fun probeAccountTimezone(invoke: Invoke) {
        val args = invoke.parseArgs(ProbeTimezoneArgs::class.java)
        activity.runOnUiThread {
            val foreground = AccountSessionCoordinator.activeActivity()
            if (foreground != null && !foreground.isDestroyed) {
                foreground.probeTimezone(args.expectedTz, args.uuid) { r ->
                    if (r != null) {
                        invoke.resolve(JSObject(TimezoneProbe.toJson(r).toString()))
                    } else {
                        probeBackgroundTimezone(args, invoke)
                    }
                }
            } else {
                probeBackgroundTimezone(args, invoke)
            }
        }
    }

    private fun probeBackgroundTimezone(args: ProbeTimezoneArgs, invoke: Invoke) {
        val wv = backgroundWebViews[args.uuid]
        if (wv == null) {
            invoke.reject(
                "Halaman akun ini belum terbuka di latar, jadi zona waktunya belum bisa dibaca. " +
                    "Kirim satu pesan dulu di Mode Ringan atau buka halaman akunnya, lalu ketuk Cek Zona lagi."
            )
            return
        }
        wv.evaluateJavascript(TimezoneProbe.PROBE_JS) { raw ->
            val r = TimezoneProbe.parse(raw, args.expectedTz)
            invoke.resolve(JSObject(TimezoneProbe.toJson(r).toString()))
        }
    }

    @Command
    fun evaluateBackgroundScript(invoke: Invoke) {
        val args = invoke.parseArgs(EvaluateScriptArgs::class.java)
        activity.runOnUiThread {
            val wv = backgroundWebViews[args.uuid]
            if (wv == null || backgroundSeq[args.uuid] != args.switchSeq) {
                invoke.reject("Halaman latar akun belum siap, coba lagi sebentar.")
                return@runOnUiThread
            }
            wv.evaluateJavascript(args.script) { raw ->
                val ret = JSObject().apply {
                    if (raw != null) put("result", raw)
                    wv.url?.takeIf { it.isNotEmpty() }?.let { put("url", it) }
                }
                invoke.resolve(ret)
            }
        }
    }

    // Sync Muse latar: jalankan probe identitas/kuota yang SAMA PERSIS
    // dengan halaman akun foreground di WebView latar berprofil akun ini.
    // Sesi tidak pernah keluar dari WebView-nya (tidak ada cookie/token
    // yang diekspor); rute VPS sudah ditegakkan openBackgroundSession
    // sebelum halaman dibuat. Cap waktu bacaan kuota ikut dikembalikan
    // supaya Rust bisa bedakan bacaan baru dari cache lama halaman.
    @Command
    fun evaluateBackgroundIdentityProbe(invoke: Invoke) {
        val args = invoke.parseArgs(CloseBackgroundArgs::class.java)
        activity.runOnUiThread {
            val wv = backgroundWebViews[args.uuid]
            if (wv == null || backgroundSeq[args.uuid] != args.switchSeq) {
                invoke.reject("Halaman latar akun belum siap, coba lagi sebentar.")
                return@runOnUiThread
            }
            wv.evaluateJavascript(AccountWebActivity.IDENTITY_PROBE_SCRIPT) { raw ->
                wv.evaluateJavascript(
                    "JSON.stringify({fetchedAt: window.__maamQuotaFetchedAt || 0, " +
                        "inflight: Boolean(window.__maamQuotaInflight)})"
                ) { meta ->
                    val ret = JSObject().apply {
                        if (raw != null) put("result", raw)
                        if (meta != null) put("quotaMeta", meta)
                        wv.url?.takeIf { it.isNotEmpty() }?.let { put("url", it) }
                    }
                    invoke.resolve(ret)
                }
            }
        }
    }

    @Command
    fun closeBackgroundSession(invoke: Invoke) {
        val args = invoke.parseArgs(CloseBackgroundArgs::class.java)
        activity.runOnUiThread {
            if ((backgroundRoutes[args.uuid] ?: "").isNotEmpty()) {
                // Halaman berproxy/VPS tidak pernah diparkir hidup: dihancurkan
                // selesai giliran, BARU proxy dilepas. Tidak ada momen halaman
                // VPS hidup tanpa proxy-nya. Giliran berikutnya reload dari
                // URL thread-nya, sedikit lebih lambat, itu harga amannya.
                destroyBackgroundSession(args.uuid)
                if (backgroundWebViews.isEmpty()) WebViewRouteGate.clear()
            } else if (backgroundSeq[args.uuid] != null && args.switchSeq > (backgroundSeq[args.uuid] ?: 0L)) {
                // Park the hidden direct page for the next turn (thread +
                // session stay); only the turn binding is released.
                backgroundSeq.remove(args.uuid)
            }
            invoke.resolve(JSObject())
        }
    }

    @Command
    fun updateAccountTitle(invoke: Invoke) {
        val args = invoke.parseArgs(UpdateTitleArgs::class.java)
        activity.runOnUiThread {
            AccountSessionCoordinator.markCommittedAndReveal(args.switchSeq, args.title)
            invoke.resolve(JSObject())
        }
    }

    @Command
    fun closeActiveSession(invoke: Invoke) {
        val args = invoke.parseArgs(CloseSessionArgs::class.java)
        activity.runOnUiThread {
            val previous = AccountSessionCoordinator.currentActiveSpec()
            val act = AccountSessionCoordinator.invalidateAndClose(args.switchSeq)
            act?.closeAndFinishFromManager(keepPage = previous != null && args.switchSeq > previous.switchSeq)
            invoke.resolve(JSObject())
        }
    }

    /** 0.2.3: tutup sesi lama persis seq-nya, tidak pernah akun baru. */
    @Command
    fun closeSessionIfSeq(invoke: Invoke) {
        val args = invoke.parseArgs(CloseSessionIfSeqArgs::class.java)
        activity.runOnUiThread {
            AccountSessionCoordinator.invalidateIfSeq(args.oldSeq, args.nextSeq)
                ?.closeAndFinishFromManager(keepPage = true)
            invoke.resolve(JSObject())
        }
    }

    /** Daftar Pindah Akun dari frontend: nama/status/foto lokal saja. */
    @Command
    fun accountSwitcherSet(invoke: Invoke) {
        val args = invoke.parseArgs(SwitcherSetArgs::class.java)
        AccountSwitcherState.accounts = args.accounts
            .filter { it.uuid.isNotBlank() && it.providerId.isNotBlank() }
            .take(200)
            .map { SwitcherAccount(it.providerId, it.uuid, it.alias, it.status,
                if (it.avatarData.startsWith("data:image/")) it.avatarData else "",
                it.chatDot, it.ringan) }
        runCatching { android.graphics.Color.parseColor(args.accent) }
            .getOrNull()?.let { AccountSwitcherState.accent = it }
        runCatching { android.graphics.Color.parseColor(args.onAccent) }
            .getOrNull()?.let { AccountSwitcherState.onAccent = it }
        invoke.resolve(JSObject())
    }

    /** VPS ditahan / pindah gagal sebelum akun lama disentuh. */
    @Command
    fun accountSwitcherProblem(invoke: Invoke) {
        val args = invoke.parseArgs(SwitcherProblemArgs::class.java)
        activity.runOnUiThread {
            AccountSwitcherState.clearPending()
            AccountSessionCoordinator.activeActivity()?.switcherProblem(args.message)
            invoke.resolve(JSObject())
        }
    }

    /** QC 0.4.10: pindah gagal koneksi, tetap di akun tujuan dengan
     *  kartu Akun Ditahan Sambung Lagi, tidak mental akun sebelumnya. */
    @Command
    fun accountSwitcherHeld(invoke: Invoke) {
        activity.runOnUiThread {
            AccountSwitcherState.clearPending()
            AccountSessionCoordinator.activeActivity()?.switcherHeld()
            invoke.resolve(JSObject())
        }
    }

    /** Pindah gagal SESUDAH sesi lama dilepas Rust: activity ditutup
     *  bersih, Owner kembali ke asal dengan kabar dari frontend.
     *  Halaman lama tidak ditinggal basi di layar. */
    @Command
    fun accountSwitcherAbort(invoke: Invoke) {
        activity.runOnUiThread {
            AccountSwitcherState.clearPending()
            AccountSessionCoordinator.activeActivity()?.closeAndFinishFromManager()
            invoke.resolve(JSObject())
        }
    }

    @Command
    fun deleteProfile(invoke: Invoke) {
        val args = invoke.parseArgs(DeleteProfileArgs::class.java)
        activity.runOnUiThread {
            try {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    invoke.resolve(JSObject())
                    return@runOnUiThread
                }
                if (AccountSessionCoordinator.isUuidActive(args.uuid)) {
                    invoke.reject(AccountSessionLanguage.text("Halaman profil tersebut masih aktif", "Target profile view is still active"))
                    return@runOnUiThread
                }
                RecentAccountPages.discardProfile(args.uuid)
                val store = ProfileStore.getInstance()
                if (store.allProfileNames.contains(args.uuid)) {
                    val deleted = store.deleteProfile(args.uuid)
                    if (!deleted) {
                        invoke.reject(AccountSessionLanguage.text("Profil sistem sedang digunakan. Silakan coba lagi setelah aplikasi dibuka kembali.", "System profile is busy; retry after restart"))
                        return@runOnUiThread
                    }
                }
                invoke.resolve(JSObject())
            } catch (t: Throwable) {
                invoke.reject(t.message ?: AccountSessionLanguage.text("Gagal menghapus Android Profile", "Failed to delete Android profile"))
            }
        }
    }

    @Command
    fun copyProfileCookie(invoke: Invoke) {
        val args = invoke.parseArgs(CopyProfileCookieArgs::class.java)
        activity.runOnUiThread {
            try {
                val cookies = if (!args.text.isNullOrEmpty()) {
                    args.text!!
                } else {
                    if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                        invoke.reject(AccountSessionLanguage.text("WebView sistem tidak mendukung sesi terpisah per akun. Perbarui Android System WebView.", "System WebView does not support MULTI_PROFILE"))
                        return@runOnUiThread
                    }
                    ProfileStore.getInstance().getProfile(args.uuid)
                        ?.cookieManager?.getCookie(args.url)
                }
                if (cookies.isNullOrEmpty()) {
                    invoke.reject(AccountSessionLanguage.text("Belum ada Cookie yang dapat disalin untuk akun ini. Silakan masuk terlebih dahulu.", "No cookies to copy yet. Please sign in first."))
                    return@runOnUiThread
                }
                val clipboard = activity.getSystemService(ClipboardManager::class.java)
                if (clipboard == null) {
                    invoke.reject(AccountSessionLanguage.text("Gagal menyalin ke papan klip sistem. Silakan coba lagi.", "Failed to write to clipboard. Please retry."))
                    return@runOnUiThread
                }
                val clip = ClipData.newPlainText("Cookie", cookies)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
                clipboard.setPrimaryClip(clip)
                invoke.resolve(JSObject())
            } catch (error: Exception) {
                invoke.reject(AccountSessionLanguage.text("Gagal menyalin Cookie. Silakan coba lagi nanti.", "Failed to copy cookies. Please retry later."))
            }
        }
    }

    @Command
    fun importProfileCookies(invoke: Invoke) {
        val args = invoke.parseArgs(ImportProfileCookiesArgs::class.java)
        activity.runOnUiThread {
            try {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    invoke.reject(AccountSessionLanguage.text("WebView sistem tidak mendukung sesi terpisah per akun. Perbarui Android System WebView.", "System WebView does not support MULTI_PROFILE"))
                    return@runOnUiThread
                }
                val cookieManager = ProfileStore.getInstance().getOrCreateProfile(args.uuid).cookieManager
                cookieManager.setAcceptCookie(true)
                val pairs = ArrayList<Pair<String, String>>()
                if (args.cookieSpecs.isNotEmpty()) {
                    for (spec in args.cookieSpecs) {
                        val name = spec.name.trim()
                        if (name.isEmpty()) continue
                        val rawDom = spec.domain.trim().lowercase()
                        val bareHost = rawDom.trimStart('.')
                        val targetUrl = if (bareHost.isNotEmpty() && !bareHost.contains('/') && !bareHost.contains(' ')) {
                            "https://$bareHost/"
                        } else {
                            args.url
                        }
                        val path = spec.path.ifBlank { "/" }
                        val maxAge = (spec.maxAgeSecs ?: 604800L).coerceIn(60L, 365L * 86400L)
                        val sb = StringBuilder()
                        sb.append(name).append('=').append(spec.value)
                        if (!name.startsWith("__Host-") && rawDom.startsWith(".")) {
                            sb.append("; Domain=").append(rawDom)
                        }
                        sb.append("; Path=").append(path)
                        sb.append("; Max-Age=").append(maxAge)
                        if (spec.secure) sb.append("; Secure")
                        if (spec.httpOnly) sb.append("; HttpOnly")
                        when (spec.sameSite?.trim()?.lowercase()) {
                            "lax" -> sb.append("; SameSite=Lax")
                            "strict" -> sb.append("; SameSite=Strict")
                            "none", "no_restriction" -> sb.append("; SameSite=None")
                        }
                        pairs.add(Pair(targetUrl, sb.toString()))
                    }
                } else {
                    for (header in args.cookies) {
                        if (header.isNotBlank()) {
                            val targetUrl = resolveCookieTargetUrl(header, args.url)
                            pairs.add(Pair(targetUrl, header))
                        }
                    }
                }
                if (pairs.isEmpty()) {
                    invoke.reject(AccountSessionLanguage.text("Tidak ada Cookie yang dapat disimpan ke profil Android. Periksa formatnya.", "No valid cookies found for Android profile. Check format."))
                    return@runOnUiThread
                }
                RecentAccountPages.discardProfile(args.uuid)
                val remaining = AtomicInteger(pairs.size)
                for ((targetUrl, header) in pairs) {
                    cookieManager.setCookie(targetUrl, header) {
                        if (remaining.decrementAndGet() == 0) {
                            cookieManager.flush()
                            invoke.resolve(JSObject())
                        }
                    }
                }
            } catch (error: Exception) {
                invoke.reject(AccountSessionLanguage.text("Gagal mengimpor Cookie. Periksa formatnya, lalu coba lagi.", "Failed to import cookies. Check format and retry."))
            }
        }
    }

    private fun resolveCookieTargetUrl(header: String, fallbackUrl: String): String {
        val parts = header.split(';')
        for (i in 1 until parts.size) {
            val kv = parts[i].trim()
            if (kv.startsWith("domain=", ignoreCase = true)) {
                val rawDomain = kv.substring(7).trim().trim('.', ' ', '"')
                if (rawDomain.isNotEmpty() && !rawDomain.contains('/') && !rawDomain.contains(' ')) {
                    return "https://$rawDomain/"
                }
            }
        }
        return fallbackUrl
    }

    @Command
    fun exportProfileCookies(invoke: Invoke) {
        val args = invoke.parseArgs(ExportProfileCookiesArgs::class.java)
        activity.runOnUiThread {
            try {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    invoke.reject(AccountSessionLanguage.text("WebView sistem tidak mendukung sesi terpisah per akun. Perbarui Android System WebView.", "System WebView does not support MULTI_PROFILE"))
                    return@runOnUiThread
                }
                val cookieManager = ProfileStore.getInstance().getProfile(args.uuid)?.cookieManager
                val arr = JSArray()
                val allowedSet = args.allowedHosts
                    .map { it.trim().trimStart('.').lowercase() }
                    .filter { it.isNotEmpty() }
                    .toSet()
                if (cookieManager != null) {
                    val seen = HashSet<String>()
                    for (rawUrl in args.urls) {
                        val u = rawUrl.trim()
                        if (u.isEmpty()) continue
                        val host = try {
                            Uri.parse(u).host?.lowercase()?.trimStart('.') ?: ""
                        } catch (_: Exception) {
                            ""
                        }
                        if (host.isEmpty()) continue
                        val rawCookie = cookieManager.getCookie(u) ?: continue
                        for (pair in rawCookie.split(';')) {
                            val trimmed = pair.trim()
                            val eqIdx = trimmed.indexOf('=')
                            if (eqIdx <= 0) continue
                            val name = trimmed.substring(0, eqIdx).trim()
                            val value = trimmed.substring(eqIdx + 1).trim()
                            if (name.isEmpty()) continue
                            val dedupKey = "$host|$name"
                            if (!seen.add(dedupKey)) continue
                            val exportedDomain = if (!name.startsWith("__Host-") && allowedSet.contains(host)) {
                                ".$host"
                            } else {
                                host
                            }
                            val item = JSObject().apply {
                                put("name", name)
                                put("value", value)
                                put("domain", exportedDomain)
                                put("path", "/")
                                put("secure", u.startsWith("https://", ignoreCase = true))
                                put("httpOnly", false)
                                put("maxAgeSecs", 604800L)
                            }
                            arr.put(item)
                        }
                    }
                }
                val ret = JSObject().apply {
                    put("cookies", arr)
                }
                invoke.resolve(ret)
            } catch (error: Exception) {
                invoke.reject(AccountSessionLanguage.text("Gagal mengekspor Cookie. Silakan coba lagi nanti.", "Failed to export cookies. Please retry later."))
            }
        }
    }

    @Command
    fun openExternalUrl(invoke: Invoke) {
        val args = invoke.parseArgs(OpenExternalUrlArgs::class.java)
        activity.runOnUiThread {
            try {
                val uri = Uri.parse(args.url)
                val scheme = uri.scheme?.lowercase() ?: ""
                if (scheme != "http" && scheme != "https") {
                    invoke.reject(AccountSessionLanguage.text("Hanya tautan eksternal http/https yang diizinkan.", "Only http/https external URLs are allowed"))
                    return@runOnUiThread
                }
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.startActivity(intent)
                invoke.resolve(JSObject())
            } catch (t: Throwable) {
                invoke.reject(t.message ?: AccountSessionLanguage.text("Tautan tidak dapat dibuka di browser sistem.", "Failed to open URL in system browser"))
            }
        }
    }

    @Command
    fun openAuthTab(invoke: Invoke) {
        val args = invoke.parseArgs(OpenExternalUrlArgs::class.java)
        activity.runOnUiThread {
            try {
                val uri = Uri.parse(args.url)
                val scheme = uri.scheme?.lowercase() ?: ""
                if (scheme != "http" && scheme != "https") {
                    invoke.reject(AccountSessionLanguage.text("Hanya tautan otorisasi http/https yang diizinkan.", "Only http/https authorization URLs are allowed"))
                    return@runOnUiThread
                }
                val customTabPkg = runCatching {
                    CustomTabsClient.getPackageName(activity, null)
                }.getOrNull()
                val customTabsIntent = CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
                    .setInstantAppsEnabled(false)
                    .build()
                if (!customTabPkg.isNullOrBlank()) {
                    customTabsIntent.intent.`package` = customTabPkg
                }
                try {
                    customTabsIntent.launchUrl(activity, uri)
                } catch (_: Throwable) {
                    val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                        addCategory(Intent.CATEGORY_BROWSABLE)
                    }
                    activity.startActivity(fallback)
                }
                invoke.resolve(JSObject())
            } catch (t: Throwable) {
                invoke.reject(t.message ?: AccountSessionLanguage.text("Jendela otorisasi tidak dapat dibuka.", "Unable to open auth tab"))
            }
        }
    }

    @Command
    fun fetchText(invoke: Invoke) {
        val args = invoke.parseArgs(FetchTextArgs::class.java)
        thread(name = "maam-update-fetch") {
            var conn: HttpURLConnection? = null
            try {
                conn = openHttpConnection(args.url, args.userAgent, args.accept, 20_000)
                val status = conn.responseCode
                val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                val body = if (stream != null) {
                    stream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var totalRead = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            totalRead += n
                            if (totalRead > 2 * 1024 * 1024) {
                                throw IllegalStateException(AccountSessionLanguage.text("Isi respons terlalu besar", "Response body too large"))
                            }
                            out.write(buf, 0, n)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                } else {
                    ""
                }
                val ret = JSObject().apply {
                    put("status", status)
                    put("body", body)
                }
                invoke.resolve(ret)
            } catch (t: Throwable) {
                invoke.reject(t.message ?: AccountSessionLanguage.text("Permintaan jaringan gagal", "Network request failed"))
            } finally {
                conn?.disconnect()
            }
        }
    }

    @Command
    fun httpRequest(invoke: Invoke) {
        val args = invoke.parseArgs(HttpRequestArgs::class.java)
        thread(name = "maam-relay-http") {
            var conn: HttpURLConnection? = null
            try {
                val method = args.method.uppercase()
                if (method !in setOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS")) {
                    throw IllegalArgumentException(AccountSessionLanguage.text("Metode HTTP tidak didukung", "Unsupported HTTP method"))
                }
                val parsed = URL(args.url)
                val allowLocalHttp =
                    parsed.protocol.equals("http", ignoreCase = true) && isPrivateOrLocalHost(parsed.host ?: "")
                if (!parsed.protocol.equals("https", ignoreCase = true) && !allowLocalHttp) {
                    throw IllegalArgumentException(AccountSessionLanguage.text("Hanya alamat HTTPS atau WebDAV di jaringan lokal yang diizinkan", "Only HTTPS or private LAN HTTP URLs are allowed"))
                }
                conn = (parsed.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    requestMethod = method
                    useCaches = false
                    args.headers?.forEach { (k, v) ->
                        setRequestProperty(k, v)
                    }
                    if (args.body != null && (method == "POST" || method == "PUT" || method == "PATCH")) {
                        doOutput = true
                        val bytes = args.body!!.toByteArray(Charsets.UTF_8)
                        setFixedLengthStreamingMode(bytes.size)
                        outputStream.use { it.write(bytes) }
                    }
                }
                val status = conn.responseCode
                val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                val body = if (stream != null) {
                    stream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var totalRead = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            totalRead += n
                            if (totalRead > 24 * 1024 * 1024) {
                                throw IllegalStateException(AccountSessionLanguage.text("Isi respons terlalu besar", "Response body too large"))
                            }
                            out.write(buf, 0, n)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                } else {
                    ""
                }
                val ret = JSObject().apply {
                    put("status", status)
                    put("body", body)
                }
                invoke.resolve(ret)
            } catch (t: Throwable) {
                invoke.reject(t.message ?: AccountSessionLanguage.text("Permintaan jaringan gagal", "Network request failed"))
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun isPrivateOrLocalHost(host: String): Boolean {
        val lower = host.trim().lowercase()
        if (lower == "localhost" || lower.endsWith(".local") || lower == "127.0.0.1" || lower == "::1" || lower == "[::1]") {
            return true
        }
        val parts = lower.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 }) {
            return false
        }
        if (parts[0] == 10 || parts[0] == 127) return true
        if (parts[0] == 192 && parts[1] == 168) return true
        if (parts[0] == 172 && parts[1] in 16..31) return true
        if (parts[0] == 169 && parts[1] == 254) return true
        return false
    }

    @Command
    fun downloadAndInstallApk(invoke: Invoke) {
        val args = invoke.parseArgs(DownloadApkArgs::class.java)
        thread(name = "maam-update-apk") {
            var conn: HttpURLConnection? = null
            val rawName = args.filename.substringAfterLast('/').substringAfterLast('\\').trim()
            val safeName = rawName
                .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .trimStart('.')
                .ifEmpty { "update.apk" }
                .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
            val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
            val targetFile = File(updatesDir, safeName)
            val partFile = File(updatesDir, "$safeName.part")
            val expectedSha = args.sha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

            try {
                val canReuse = targetFile.exists() && targetFile.length() > 0L && (
                    (expectedSha != null && computeSha256Hex(targetFile) == expectedSha) ||
                        (expectedSha == null && lastDownloadedUrl == args.url && lastDownloadedPath == targetFile.absolutePath)
                )

                if (!canReuse) {
                    AccountSessionCoordinator.emitUpdateProgress(
                        stage = "downloading",
                        downloaded = 0L,
                        total = null,
                        percent = 0,
                        message = AccountSessionLanguage.text("Menghubungkan ke server unduhan…", "Connecting to download server…"),
                    )
                    conn = openHttpConnection(args.url, args.userAgent, null, 60_000)
                    val status = conn.responseCode
                    if (status !in 200..299) {
                        throw IllegalStateException(AccountSessionLanguage.text("Gagal mengunduh paket update (HTTP $status)", "Failed to download update (HTTP $status)"))
                    }
                    val totalBytes = conn.contentLengthLong.takeIf { it > 0L }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var downloaded = 0L
                    var lastEmitTime = 0L
                    var lastEmitPercent = -1

                    if (partFile.exists()) {
                        partFile.delete()
                    }
                    conn.inputStream.use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                downloaded += n
                                val pct = totalBytes?.let { ((downloaded * 100L) / it).toInt().coerceIn(0, 100) }
                                val now = System.currentTimeMillis()
                                if (now - lastEmitTime >= 150L || (pct != null && pct != lastEmitPercent)) {
                                    lastEmitTime = now
                                    if (pct != null) lastEmitPercent = pct
                                    AccountSessionCoordinator.emitUpdateProgress(
                                        stage = "downloading",
                                        downloaded = downloaded,
                                        total = totalBytes,
                                        percent = pct,
                                        message = AccountSessionLanguage.text("Mengunduh berkas pemasang…", "Downloading installer…"),
                                    )
                                }
                            }
                            output.fd.sync()
                        }
                    }

                    AccountSessionCoordinator.emitUpdateProgress(
                        stage = "verifying",
                        downloaded = downloaded,
                        total = totalBytes,
                        percent = 100,
                        message = AccountSessionLanguage.text("Memeriksa keutuhan berkas pemasang…", "Verifying installer integrity…"),
                    )
                    val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                    if (expectedSha != null && actualSha != expectedSha) {
                        partFile.delete()
                        throw IllegalStateException(AccountSessionLanguage.text("Verifikasi SHA-256 pemasang gagal. Silakan coba lagi.", "Installer SHA-256 verification failed. Please retry."))
                    }

                    if (targetFile.exists()) {
                        targetFile.delete()
                    }
                    if (!partFile.renameTo(targetFile)) {
                        FileInputStream(partFile).use { input ->
                            FileOutputStream(targetFile).use { output ->
                                input.copyTo(output)
                                output.fd.sync()
                            }
                        }
                        partFile.delete()
                    }

                    updatesDir.listFiles()?.forEach { f ->
                        if (f.name != targetFile.name) {
                            f.delete()
                        }
                    }
                    lastDownloadedUrl = args.url
                    lastDownloadedPath = targetFile.absolutePath
                }

                activity.runOnUiThread {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
                            val permIntent = Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${activity.packageName}"),
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            activity.startActivity(permIntent)
                            val msg = AccountSessionLanguage.text(
                                "Aktifkan “Izinkan aplikasi dari sumber tidak dikenal” terlebih dahulu, lalu kembali dan ketuk Instal kembali.",
                                "Enable \"Install unknown apps\" in settings, then return and tap Install again.",
                            )
                            AccountSessionCoordinator.emitUpdateProgress(
                                stage = "needs_permission",
                                downloaded = targetFile.length(),
                                total = targetFile.length(),
                                percent = 100,
                                message = msg,
                            )
                            val ret = JSObject().apply {
                                put("status", "needs_permission")
                                put("message", msg)
                            }
                            invoke.resolve(ret)
                            return@runOnUiThread
                        }

                        val apkUri = FileProvider.getUriForFile(
                            activity,
                            "${activity.packageName}.fileprovider",
                            targetFile,
                        )
                        val installIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(apkUri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        activity.startActivity(installIntent)
                        val msg = AccountSessionLanguage.text(
                            "Pemasang sistem telah dibuka. Ikuti petunjuk untuk menyelesaikan pembaruan.",
                            "System installer opened. Follow prompts to update.",
                        )
                        AccountSessionCoordinator.emitUpdateProgress(
                            stage = "ready",
                            downloaded = targetFile.length(),
                            total = targetFile.length(),
                            percent = 100,
                            message = msg,
                        )
                        val ret = JSObject().apply {
                            put("status", "installer_launched")
                            put("message", msg)
                        }
                        invoke.resolve(ret)
                    } catch (t: Throwable) {
                        val err = t.message ?: AccountSessionLanguage.text("Gagal membuka pemasang sistem", "Failed to open system installer")
                        AccountSessionCoordinator.emitUpdateProgress("error", 0L, null, null, err)
                        invoke.reject(err)
                    }
                }
            } catch (t: Throwable) {
                if (partFile.exists()) {
                    partFile.delete()
                }
                val err = t.message ?: AccountSessionLanguage.text("Gagal mengunduh paket pembaruan", "Failed to download update")
                AccountSessionCoordinator.emitUpdateProgress("error", 0L, null, null, err)
                invoke.reject(err)
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun openHttpConnection(
        rawUrl: String,
        userAgent: String,
        accept: String?,
        readTimeoutMs: Int,
    ): HttpURLConnection {
        var currentUrl = URL(rawUrl)
        if (!currentUrl.protocol.equals("https", ignoreCase = true)) {
            throw IllegalArgumentException(AccountSessionLanguage.text("Hanya alamat pembaruan HTTPS yang diizinkan.", "Only HTTPS update URLs are allowed"))
        }
        for (hop in 0 until 10) {
            val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                if (userAgent.isNotEmpty()) {
                    setRequestProperty("User-Agent", userAgent)
                }
                if (!accept.isNullOrEmpty()) {
                    setRequestProperty("Accept", accept)
                }
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrEmpty()) {
                    throw IllegalStateException(AccountSessionLanguage.text("Pengalihan tidak memiliki alamat tujuan.", "Redirect missing Location header"))
                }
                val nextUrl = URL(currentUrl, location)
                if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                    throw IllegalStateException(AccountSessionLanguage.text("Pengalihan ke alamat non-HTTPS ditolak.", "Redirect to non-HTTPS URL rejected"))
                }
                currentUrl = nextUrl
                continue
            }
            return conn
        }
        throw IllegalStateException(AccountSessionLanguage.text("Terlalu banyak pengalihan jaringan.", "Too many network redirects"))
    }

    @Command
    fun saveDownload(invoke: Invoke) {
        val args = invoke.parseArgs(SaveDownloadArgs::class.java)
        val context = activity.applicationContext
        thread {
            try {
                val mediaCache = File(context.applicationInfo.dataDir, "media_cache").canonicalFile
                val staging = File(context.cacheDir, "download_staging").canonicalFile
                val source = File(args.source).canonicalFile
                require((source.parentFile == mediaCache || source.parentFile == staging) && source.isFile) {
                    AccountSessionLanguage.text("Berkas tembolok tidak ditemukan.", "Cached file not found")
                }
                val saved = AndroidDownloads.save(context, args.filename, args.mimeType) { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                }
                val location = if (saved.publicDownloads) {
                    "Download/${saved.filename}"
                } else {
                    saved.directory?.resolve(saved.filename)?.absolutePath ?: saved.filename
                }
                invoke.resolve(JSObject().apply { put("location", location) })
            } catch (error: Exception) {
                invoke.reject(error.message ?: AccountSessionLanguage.text("Gagal menyimpan berkas", "Could not save file"))
            }
        }
    }

    @Command
    fun scanQrCode(invoke: Invoke) {
        activity.runOnUiThread {
            try {
                QrScannerBridge.setCallback { content, cancelled, error ->
                    if (error != null) {
                        invoke.reject(error)
                    } else {
                        val ret = JSObject().apply {
                            put("content", content ?: "")
                            put("cancelled", cancelled)
                        }
                        invoke.resolve(ret)
                    }
                }
                val intent = Intent(activity, QrScannerActivity::class.java)
                activity.startActivity(intent)
            } catch (t: Throwable) {
                invoke.reject(t.message ?: AccountSessionLanguage.text("Pemindai kode QR tidak dapat dibuka.", "Could not open the QR scanner"))
            }
        }
    }

    private fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
