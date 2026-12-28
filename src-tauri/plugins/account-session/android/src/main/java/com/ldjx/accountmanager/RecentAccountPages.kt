package com.ldjx.accountmanager

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.MutableContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat

internal object RecentAccountPages : ComponentCallbacks2 {
    // Parkir hangat LRU (QC HP 19 Des 2026; batas 1.0.65). Batas 3
    // lama membuat rotasi 4 akun PASTI dingin di akun keempat
    // (LRU membuang yang paling lama sebelum sempat dipakai lagi),
    // jadi RAM >=7 GB sekarang 5 parkir -- rotasi 4-5 akun semua
    // hangat. Batasnya dinamis dari availMem saat itu juga, bukan
    // cuma totalMem: RAM bebas menyempit = batas ikut turun dan
    // trim membuang kelebihannya; lowMemory/low-RAM tetap trim(0)
    // semuanya. Umur 10 menit: halaman ter-pause tidak menjalankan
    // timer. Pramuat akun yang belum diketuk SENGAJA tidak ada:
    // membakar RAM/jaringan buat tebakan, sedangkan yang Owner
    // pakai berulang sudah hangat dari sini.
    private const val IDLE_TIMEOUT_MS = 600_000L
    private data class Entry(val view: WebView, val expiresAt: Long)

    private val pages = linkedMapOf<Pair<String, String>, Entry>()
    private val handler = Handler(Looper.getMainLooper())
    private val expire = Runnable { trim(parkLimit) }
    @Volatile private var parkLimit = 1
    private var memoryManager: ActivityManager? = null

    private val parkedClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
            request.isForMainFrame

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = discardView(view)

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            discardView(view)
            return true
        }
    }

    private fun canRetain(context: Context): Boolean {
        val app = context.applicationContext
        val manager = memoryManager ?: app.getSystemService(ActivityManager::class.java).also {
            memoryManager = it
            app.registerComponentCallbacks(this)
        }
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val dasar = when {
            info.totalMem >= 7_000_000_000L -> 5
            info.totalMem >= 5_000_000_000L -> 3
            else -> 1
        }
        // Batas dinamis availMem: renderer chat AI kira-kira
        // 150-300 MB per halaman parkir ter-pause. RAM bebas di
        // bawah ~900 MB cuma satu yang dipertahankan; makin lega
        // makin naik sampai batas dasarnya. Angka konservatif
        // karena MB aslinya cuma HP yang bisa ukur.
        val dinamis = when {
            info.availMem >= 2_500_000_000L -> 5
            info.availMem >= 1_600_000_000L -> 4
            info.availMem >= 900_000_000L -> 2
            else -> 1
        }
        parkLimit = minOf(dasar, dinamis)
        return !manager.isLowRamDevice && !info.lowMemory
    }

    // Satu-satunya syarat halaman boleh diparkir/dipakai lagi:
    // URL-nya di host yang diizinkan spec + profil WebView-nya
    // persis uuid akun ini. Pemanggil TIDAK menambah syarat lain
    // (committedAuthority/input/popup lama dibuang di 1.0.65:
    // halaman yang baru commit tapi input belum dibuka, atau yang
    // pop up auth-nya baru ditutup, tetap halaman hangat sah).
    // Pengecualian jalur (proxy/VPS/WireGuard) tetap fail-closed
    // di park()/take() pemanggil, bukan di sini.
    internal fun isReusable(view: WebView, spec: AndroidAccountSessionSpec): Boolean {
        val uri = view.url?.let(Uri::parse) ?: return false
        val entryHost = Uri.parse(spec.entryUrl).host ?: return false
        return AccountSessionCoordinator.hostMatchesAllowed(uri, listOf(entryHost)) &&
            AccountSessionCoordinator.hostMatchesAllowed(uri, spec.allowedHosts) &&
            runCatching { WebViewCompat.getProfile(view).name == spec.uuid }.getOrDefault(false)
    }

    // URL chat terakhir per akun (1.0.65): muatan dingin membuka
    // chat terakhir akun itu, bukan entry akar yang memaksa situs
    // memuat ulang daftar + mengalihkan sendiri (chat datang
    // bertahap tumpang tindih di layar). Disimpan saat halaman
    // commit / riwayat berubah, dibaca hanya kalau host-nya masih
    // persis host entry + daftar izin spec -- URL basi/asing tidak
    // pernah dimuat. Kunci per provider+uuid, isolasi profil utuh.
    private fun urlDiizinkan(spec: AndroidAccountSessionSpec, url: String?): String? {
        val bersih = url?.takeIf { it.isNotBlank() && it != "about:blank" } ?: return null
        val uri = runCatching { Uri.parse(bersih) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val entryHost = Uri.parse(spec.entryUrl).host ?: return null
        return bersih.takeIf {
            AccountSessionCoordinator.hostMatchesAllowed(uri, listOf(entryHost)) &&
                AccountSessionCoordinator.hostMatchesAllowed(uri, spec.allowedHosts)
        }
    }

    fun simpanUrlTerakhir(context: Context, spec: AndroidAccountSessionSpec, url: String?) {
        val bersih = urlDiizinkan(spec, url) ?: return
        context.applicationContext
            .getSharedPreferences("zevu-akun-url", Context.MODE_PRIVATE)
            .edit().putString("${spec.providerId}/${spec.uuid}", bersih).apply()
    }

    fun urlTerakhir(context: Context, spec: AndroidAccountSessionSpec): String? {
        val tersimpan = context.applicationContext
            .getSharedPreferences("zevu-akun-url", Context.MODE_PRIVATE)
            .getString("${spec.providerId}/${spec.uuid}", null)
        return urlDiizinkan(spec, tersimpan)
    }

    fun take(context: Context, spec: AndroidAccountSessionSpec): WebView? {
        if (!canRetain(context)) {
            trim(0)
            return null
        }
        trim(parkLimit)
        val view = pages.remove(spec.providerId to spec.uuid)?.view
        if (view == null) return null
        if (spec.isColdStart || !isReusable(view, spec)) {
            view.destroy()
            return null
        }
        return view
    }

    fun park(view: WebView, spec: AndroidAccountSessionSpec) {
        // Lapis terakhir, bukan cuma janji pemanggil: halaman berjalur
        // tidak pernah diparkir hidup. Proxy-nya global dan akan
        // dilepas/diganti akun berikutnya, jadi halaman parkir berjalur
        // adalah halaman yang bangun di IP yang salah.
        if (!spec.proxyUrl.isNullOrBlank() || spec.vpsSocksPort > 0) {
            runCatching { view.stopLoading() }
            view.destroy()
            return
        }
        if (!canRetain(view.context)) {
            trim(0)
            view.destroy()
            return
        }
        if (!isReusable(view, spec)) {
            view.destroy()
            return
        }
        view.webViewClient = parkedClient
        view.onPause()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
        }
        val context = view.context as MutableContextWrapper
        context.baseContext = context.applicationContext
        val key = spec.providerId to spec.uuid
        pages.remove(key)?.view?.destroy()
        pages[key] = Entry(view, SystemClock.elapsedRealtime() + IDLE_TIMEOUT_MS)
        trim(parkLimit)
    }

    fun discardProfile(uuid: String) {
        pages.keys.filter { it.second == uuid }.forEach { pages.remove(it)?.view?.destroy() }
    }

    fun discardAll() = trim(0)

    private fun discardView(view: WebView) {
        val key = pages.entries.firstOrNull { it.value.view === view }?.key ?: return
        pages.remove(key)
        view.destroy()
    }

    private fun trim(limit: Int) {
        handler.removeCallbacks(expire)
        while (pages.isNotEmpty()) {
            val first = pages.entries.first()
            val remaining = first.value.expiresAt - SystemClock.elapsedRealtime()
            if (pages.size <= limit && remaining > 0) {
                handler.postDelayed(expire, remaining)
                return
            }
            pages.remove(first.key)
            first.value.view.destroy()
        }
    }

    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) trim(0)
    }

    override fun onLowMemory() = trim(0)
    // Putar layar / ganti tema sistem BUKAN alasan membuang halaman
    // hangat (dulu trim(0) di sini: satu putaran = semua akun dingin
    // lagi). Tema halaman parkir dicek saat diambil (beda tema =
    // reload satu halaman itu saja); memori rendah tetap membuang.
    override fun onConfigurationChanged(newConfig: Configuration) = Unit
}
