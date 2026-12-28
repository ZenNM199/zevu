package com.ldjx.accountmanager

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature

/**
 * Gerbang rute tunggal untuk SEMUA WebView akun (Zevu 0.1.5).
 *
 * ProxyController Android itu global satu proses, jadi kebenaran rute
 * tidak bisa per-WebView. Aturan yang ditegakkan pemanggil + gerbang ini:
 *
 * 1. Sebelum rute diganti, pemanggil MENGHANCURKAN semua WebView akun yang
 *    rutenya beda (halaman latar Room Chat beda rute, halaman parkir
 *    RecentAccountPages kalau rute baru berproxy; membuka halaman akun
 *    foreground menghancurkan semua halaman latar). Tidak pernah ada dua
 *    rute hidup bersamaan, jadi tidak ada trafik background yang ikut
 *    jalur akun lain atau bocor direct.
 * 2. Akun VPS: tunnel dipastikan nyala dulu (VpsProfileManager.ensureByPort)
 *    sebelum gerbang disentuh. Gagal = halaman tidak dibuat sama sekali.
 * 3. Proxy dipasang/dilepas di sini dan callback-nya DITUNGGU; halaman
 *    hanya dibuat/dimuat sesudah [apply] memanggil onReady. Aturan proxy
 *    tunggal tanpa fallback direct: tunnel mati = koneksi gagal, bukan
 *    dialihkan ke IP WiFi/data.
 * 4. Halaman berproxy tidak pernah diparkir hidup: selesai dipakai
 *    di-destroy, baru proxy dilepas.
 *
 * WebView utama Tauri memuat tauri.localhost (di-bypass) dan UI lokal;
 * trafik eksternal UI selama proxy terpasang ikut proxy itu, bukan
 * sebaliknya. DNS halaman berproxy dikirim sebagai nama domain lewat
 * bridge lokal ke SOCKS5, jadi resolusi terjadi di VPS.
 */
internal object WebViewRouteGate {
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Rute yang sedang terpasang: "" = langsung, selain itu URL proxy. */
    @Volatile
    var currentRoute: String = ""
        private set

    // Rute terakhir yang DIKONFIRMASI callback Chromium. Gerbang ini
    // satu-satunya yang menyentuh ProxyController di aplikasi, jadi
    // rute yang sama persis tidak perlu diterapkan ulang: dulu tiap
    // pindah akun langsung-ke-langsung tetap menunggu callback
    // clearProxyOverride sebelum halaman boleh dimuat, penantian
    // buatan sendiri di jalur terpanas. Rute BEDA tetap selalu
    // diterapkan dan ditunggu callback-nya, tanpa kecuali.
    @Volatile private var confirmedRoute: String? = null

    // Nomor penerapan terbaru. Dua apply() beruntun (pindah akun cepat)
    // callback Chromium-nya tidak dijamin datang berurutan; tanpa nomor
    // ini callback lama yang datang belakangan bisa menulis
    // confirmedRoute rute LAMA dan memuat halaman lama di bawah rute
    // baru. Hanya penerapan terbaru yang boleh mengonfirmasi/memuat.
    @Volatile private var applyGeneration = 0L
    // Penerapan yang callback-nya belum datang: Chromium TETAP akan
    // mengubah proxy-nya walau callback lama kita abaikan, jadi jalan
    // pintas "rute sama" hanya sah kalau tidak ada yang menggantung.
    @Volatile private var applyPending = false

    fun routeOf(proxyUrl: String?): String = proxyUrl?.trim()?.trimEnd('/').orEmpty()

    private fun isSupportedProxyRule(rule: String): Boolean {
        if (rule.isEmpty() || rule.any { it.isWhitespace() } || rule.contains('@')) return false
        // Bukan cuma awalan skema: "http://" atau host tanpa port yang
        // lolos ke ProxyController bisa ditolak Chromium di belakang
        // layar. Yang sampai ke sini dari Rust selalu skema://host:port
        // (format_account_proxy), jadi bentuk lain = jalur tidak utuh
        // dan akun ditahan, bukan dicoba-coba.
        val uri = runCatching { Uri.parse(rule) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase() !in setOf("http", "https", "socks", "socks4", "socks5")) return false
        if (uri.host.isNullOrBlank() || uri.port !in 1..65535) return false
        if (!uri.userInfo.isNullOrEmpty() || !uri.query.isNullOrEmpty() ||
            !uri.fragment.isNullOrEmpty()
        ) return false
        return uri.path.isNullOrEmpty() || uri.path == "/"
    }

    /**
     * Akun yang DITANDAI berjalur (port tunnel VPS/WireGuard ada) tetapi
     * alamat proxy-nya kosong/tidak utuh = jalur gagal disiapkan di
     * hulu. Itu TIDAK PERNAH berarti "langsung": kembalikan alasan
     * penahanan supaya pemanggil menolak sebelum halaman apa pun ada.
     * Proxy biasa yang bentuknya rusak juga ditahan di sini, bukan
     * sesudah halaman dibuat.
     */
    fun missingRouteReason(proxyUrl: String?, vpsSocksPort: Int): String? {
        val route = routeOf(proxyUrl)
        if (route.isEmpty()) {
            return if (vpsSocksPort > 0) {
                "Jalur akun ini tidak dapat disiapkan, sehingga akun ditahan dan tidak " +
                    "dibuka melalui IP WiFi/Data Anda. Periksa profil VPS/WireGuard-nya, lalu coba lagi."
            } else null
        }
        return if (isSupportedProxyRule(route)) null else
            "Alamat proxy akun tidak utuh, sehingga akun ditahan dan tidak dibuka " +
                "melalui IP WiFi/Data Anda. Periksa pengaturan proxy akun ini."
    }

    /**
     * Pasang [route] ("" = lepas proxy) lalu panggil [onReady] di main
     * thread SESUDAH WebView mengonfirmasi perubahan. Selalu diterapkan
     * ulang walaupun sama, supaya tidak pernah bergantung pada ingatan
     * state yang mungkin sudah diubah jalur lain. [onFail] kalau WebView
     * tidak mendukung proxy override padahal rute berproxy diminta:
     * pemanggil wajib menahan halaman, bukan membuka direct.
     */
    fun apply(route: String, onReady: () -> Unit, onFail: (String) -> Unit) {
        val generation = ++applyGeneration
        if (confirmedRoute == route && !applyPending) { onReady(); return }
        val hasProxySupport = WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
        if (route.isEmpty() && !hasProxySupport) {
            currentRoute = ""
            confirmedRoute = ""
            onReady()
            return
        }
        val executor = java.util.concurrent.Executor { r -> mainHandler.post(r) }
        applyPending = true
        try {
            if (route.isEmpty()) {
                ProxyController.getInstance().clearProxyOverride(executor) {
                    if (generation != applyGeneration) return@clearProxyOverride
                    applyPending = false
                    currentRoute = ""
                    confirmedRoute = ""
                    onReady()
                }
            } else {
                check(hasProxySupport) {
                    "WebView sistem pada perangkat ini tidak mendukung proxy per aplikasi, " +
                        "sehingga akun VPS ditahan agar IP Anda tidak terungkap. Perbarui Android System WebView."
                }
                check(isSupportedProxyRule(route)) { "Alamat proxy akun tidak dikenal, sehingga akun ditahan." }
                val cfg = ProxyConfig.Builder()
                    .addProxyRule(route)
                    .addBypassRule("localhost")
                    .addBypassRule("127.0.0.1")
                    .addBypassRule("[::1]")
                    .addBypassRule("tauri.localhost")
                    .addBypassRule("*.localhost")
                    .build()
                ProxyController.getInstance().setProxyOverride(cfg, executor) {
                    if (generation != applyGeneration) return@setProxyOverride
                    applyPending = false
                    currentRoute = route
                    confirmedRoute = route
                    onReady()
                }
            }
        } catch (t: Throwable) {
            if (generation == applyGeneration) applyPending = false
            // Hanya pesan penahanan kita sendiri (check di atas) yang
            // tampil; error mentah Chromium/Android tidak pernah ke layar.
            onFail(
                (t as? IllegalStateException)?.message
                    ?: "WebView Android tidak dapat menerapkan jalur akun, sehingga akun ditahan dan tidak dibuka melalui IP WiFi/Data Anda. Perbarui Android System WebView, lalu coba lagi."
            )
        }
    }

    /**
     * Lepas proxy tanpa menunggu (halaman berproxy-nya sudah dihancurkan
     * pemanggil lebih dulu). Aman dipanggil kapan pun.
     */
    fun clear() {
        applyGeneration++ // callback penerapan lama tidak boleh hidup lagi
        currentRoute = ""
        confirmedRoute = null // tanpa callback: jangan pura-pura terkonfirmasi
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                ProxyController.getInstance().clearProxyOverride({ it.run() }, {})
            }
        }
    }

    /**
     * WebRTC bisa membuka UDP di luar proxy HTTP di Chromium tertentu.
     * Halaman berproxy tidak diberi RTCPeerConnection sama sekali, jadi
     * jalur itu tertutup sejak document start. Situs chat AI tidak
     * membutuhkannya; deteksi fitur melihatnya tidak tersedia.
     *
     * Service worker sama berbahayanya dengan cara lain: ia hidup di
     * profil, bukan di halaman, jadi menghancurkan WebView dan melepas
     * proxy TIDAK membunuhnya. Fetch latarnya sesudah itu keluar
     * langsung atau ikut tunnel akun berikutnya. WebView Android tidak
     * punya API "matikan service worker profil ini", jadi untuk akun
     * berjalur registrasinya ditolak sejak document start dan yang
     * telanjur terdaftar dari versi lama dicabut pada muatan pertama
     * yang masih di bawah proxy-nya sendiri. Harga: akun berjalur
     * kehilangan offline/push PWA situs; chat-nya sendiri tidak butuh
     * itu. Akun langsung tidak disentuh sama sekali.
     *
     * QUIC tidak punya sakelar di API WebView. Permintaan yang lewat
     * proxy HTTP tidak bisa memakai QUIC (UDP langsung), jadi selama
     * aturan proxy tunggal tanpa fallback ini terpasang, QUIC bukan
     * jalan keluar terpisah; itu sifat Chromium, bukan sesuatu yang
     * bisa dibuktikan dari Kotlin di sini.
     */
    const val BLOCK_WEBRTC_SCRIPT: String =
        "(function(){try{Object.defineProperty(window,'RTCPeerConnection'," +
            "{value:undefined,configurable:false,writable:false});}catch(e){}" +
            "try{Object.defineProperty(window,'webkitRTCPeerConnection'," +
            "{value:undefined,configurable:false,writable:false});}catch(e){}" +
            "try{Object.defineProperty(window,'RTCDataChannel'," +
            "{value:undefined,configurable:false,writable:false});}catch(e){}" +
            "try{var sw=navigator.serviceWorker;if(sw){" +
            "try{sw.getRegistrations().then(function(rs){" +
            "rs.forEach(function(r){try{r.unregister();}catch(e){}});}).catch(function(){});}catch(e){}" +
            "try{Object.defineProperty(sw,'register',{configurable:true,writable:true," +
            "value:function(){return Promise.reject(new Error('service worker disabled'));}});}catch(e){}" +
            "}}catch(e){}})();"
}
