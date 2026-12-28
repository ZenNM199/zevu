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
    // Parkir hangat LRU (QC HP 19 Des 2026). Dulu efektif cuma SATU
    // halaman parkir (batas 2, take() memangkas sisa ke 1) dan
    // kedaluwarsa 120 detik, jadi bolak-balik tiga akun saja selalu
    // dingin -- padahal di video Owner halaman hangat tampil <0,3
    // detik. Sekarang sampai 3 halaman parkir di HP RAM >=7 GB (POCO
    // F5 8/12 GB; renderer chat AI kira-kira 150-300 MB per halaman,
    // tiga parkir ter-pause + prioritas dilepas masih jauh di bawah
    // RAM-nya, angka konservatif karena MB aslinya cuma HP yang bisa
    // ukur), 2 di >=5 GB, 1 di bawahnya, nol di low-RAM. Umur 10
    // menit: halaman ter-pause tidak menjalankan timer, yang dibuang
    // saat memori rendah tetap semuanya. Pramuat akun yang belum
    // diketuk SENGAJA tidak ada: membakar RAM/jaringan buat tebakan,
    // sedangkan yang Owner pakai berulang sudah hangat dari sini.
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
        parkLimit = when {
            info.totalMem >= 7_000_000_000L -> 3
            info.totalMem >= 5_000_000_000L -> 2
            else -> 1
        }
        return !manager.isLowRamDevice && !info.lowMemory
    }

    private fun isReusable(view: WebView, spec: AndroidAccountSessionSpec): Boolean {
        val uri = view.url?.let(Uri::parse) ?: return false
        val entryHost = Uri.parse(spec.entryUrl).host ?: return false
        return AccountSessionCoordinator.hostMatchesAllowed(uri, listOf(entryHost)) &&
            AccountSessionCoordinator.hostMatchesAllowed(uri, spec.allowedHosts) &&
            runCatching { WebViewCompat.getProfile(view).name == spec.uuid }.getOrDefault(false)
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
