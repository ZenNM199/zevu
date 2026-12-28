package id.zevu.app

import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.activity.enableEdgeToEdge

class MainActivity : TauriActivity() {
  private fun webViewUtama(): android.webkit.WebView? {
    fun cari(v: View): android.webkit.WebView? {
      if (v is android.webkit.WebView) return v
      if (v is ViewGroup) for (n in 0 until v.childCount) cari(v.getChildAt(n))?.let { return it }
      return null
    }
    return runCatching { cari(window.decorView) }.getOrNull()
  }

  override fun onPause() {
    super.onPause()
    // WryActivity mem-pause WebView utama di onPause. Padahal frontend di
    // WebView itu yang menjalankan pindah akun dari lembar native halaman
    // akun: sesudah tertutup activity akun cukup lama, JS-nya berhenti
    // menjawab (video HP Owner 19 Des 2026: "Membuka..." 30,0 detik
    // persis dua kali, akun yang sama terikat <0,2 detik sesudah Back
    // membangunkannya lagi). WebView utama tetap dihidupkan; halaman
    // tetap hidden, jadi timer frontend yang menjaga document.hidden
    // tetap diam, yang hidup cuma kemampuan menjawab perintah.
    runCatching { webViewUtama()?.onResume() }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    // Keyboard: PERSIS Zevu asli (dikembalikan 18 Des 2026 malam WIB
    // sesudah regresi 0.3.0, lihat STATE-REGRESI-0.3.0.md).
    // enableEdgeToEdge saja; native TIDAK memasang padding IME,
    // TIDAK menggeser WebView, TIDAK mengirim geseran per frame ke
    // frontend. Satu-satunya yang menggerakkan tata letak saat
    // keyboard naik/turun adalah visualViewport di frontend, sama
    // seperti asli yang terbukti normal di HP Owner. Jangan tambah
    // sumber kedua lagi: padding + transform + visualViewport
    // bersamaan itulah yang membuat kolom chat lompat setinggi
    // keyboard ke atas layar.
    try {
      val content = findViewById<ViewGroup>(android.R.id.content)
      val target: View = content?.getChildAt(0) ?: window.decorView
      fun webView(): android.webkit.WebView? {
        fun cari(v: View): android.webkit.WebView? {
          if (v is android.webkit.WebView) return v
          if (v is ViewGroup) for (n in 0 until v.childCount) cari(v.getChildAt(n))?.let { return it }
          return null
        }
        return cari(target)
      }
      // Awal open: jendela + WebView gelap sama splash (#050F0E),
      // BUKAN krem tema terang — krem itu kelip kuning sebelum splash
      // (video HP Owner 23 Des 2026). Sesudah splash selesai latar
      // dipulihkan ke tema Zevu seperti semula.
      try {
        val splashGelap = android.graphics.Color.parseColor("#050F0E")
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(splashGelap))
        webView()?.setBackgroundColor(splashGelap)
        window.decorView.postDelayed({
          try {
            val gelap = getSharedPreferences("maam_ui_prefs", MODE_PRIVATE)
              .getBoolean("ui_dark", false)
            val latar = android.graphics.Color.parseColor(if (gelap) "#0C1810" else "#EDF3DD")
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(latar))
            webView()?.setBackgroundColor(latar)
          } catch (_: Throwable) { }
        }, 3600)
      } catch (_: Throwable) { }
    } catch (_: Throwable) { }
    // 0.2.1: minta refresh tertinggi pada resolusi persis sama (HP
    // 120Hz tidak ditahan 60). Gagal = diam, perilaku lama.
    try {
      val display = if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
      val current = display?.mode
      if (display != null && current != null) {
        val best = display.supportedModes
          .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
          .maxByOrNull { it.refreshRate }
        if (best != null && best.refreshRate > current.refreshRate + 1f) {
          window.attributes = window.attributes.apply {
            preferredDisplayModeId = best.modeId
            preferredRefreshRate = best.refreshRate
          }
        }
      }
    } catch (_: Throwable) { }
  }
}
