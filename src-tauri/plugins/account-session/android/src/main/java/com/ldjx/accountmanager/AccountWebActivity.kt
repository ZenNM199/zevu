package com.ldjx.accountmanager

import androidx.appcompat.app.AppCompatDelegate
import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.Context
import android.content.MutableContextWrapper
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.lifecycle.Lifecycle
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class AccountWebActivity : AppCompatActivity() {

    private lateinit var headerTitleView: TextView
    private lateinit var headerChevView: android.widget.ImageView
    private var switcherSheet: AccountSwitcherSheet? = null
    private lateinit var routeBar: LinearLayout
    private lateinit var routeDot: View
    private lateinit var routeShield: android.widget.ImageView
    private lateinit var routeText: TextView
    private lateinit var routeCheckIpBtn: Button
    private lateinit var routeCheckTzBtn: Button
    private lateinit var ipPopup: IpPopup
    private lateinit var loadingPanel: LinearLayout
    private lateinit var loadingTitle: TextView
    private lateinit var loadingSub: TextView
    private val ipCheckSeq = java.util.concurrent.atomic.AtomicLong(0)
    private val ipCheckRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    private val tunnelRecovering = java.util.concurrent.atomic.AtomicBoolean(false)
    // Anggaran pemulihan otomatis tunnel per halaman. Listener lokal
    // bisa "nyala" padahal server di seberang mati, jadi tanpa anggaran
    // ini polanya tak berujung: error -> ensure sukses -> reload ->
    // error lagi, secepat halaman gagal, toast bertumpuk, baterai dan
    // jaringan dibakar. Tiga putaran dengan jeda membesar, lalu berhenti
    // dan menyerahkan ke ketukan Owner (Segarkan / Cek IP).
    @Volatile private var tunnelRecoverCycles = 0
    @Volatile private var tunnelGiveUpShown = false
    private lateinit var backBtn: Button
    private lateinit var refreshBtn: Button
    private lateinit var closePopupBtn: Button
    private lateinit var mainWebContainer: FrameLayout
    private lateinit var loadingView: ProgressBar
    private lateinit var popupOverlayRoot: LinearLayout
    private lateinit var popupDomainLabel: TextView
    private lateinit var popupWebContainer: FrameLayout
    private lateinit var downloadBannerRoot: LinearLayout
    private lateinit var downloadBannerText: TextView
    private lateinit var downloadBannerDetail: TextView
    private lateinit var downloadTextColumn: LinearLayout
    private lateinit var downloadStatusSlot: FrameLayout
    private lateinit var downloadStatusIcon: android.widget.ImageView
    private lateinit var downloadSpinner: ProgressBar
    private lateinit var downloadOpenBtn: Button
    private lateinit var downloadDirBtn: android.widget.ImageView
    private lateinit var downloadCloseBtn: android.widget.ImageView
    private lateinit var fullscreenContainer: FrameLayout
    // 0.2.6: penjaga keyboard kanvas remote + layar penuh akun.
    private lateinit var accountTopBar: LinearLayout
    private lateinit var rootFrame: FrameLayout
    // Area isi di bawah bilah atas + bilah jalur. Kunci halaman
    // berjalur (0.4.2) tinggal di sini, bukan di root: yang mati
    // hanya halaman web-nya, panah Pindah Akun dan bilah atas tetap
    // hidup.
    private lateinit var contentFrame: FrameLayout
    private var kunciJalur: RouteLockController? = null
    private fun kunciJalurAktif(): Boolean = kunciJalur?.aktif == true
    private lateinit var keyboardBtn: android.widget.ImageView
    private lateinit var layarPenuhBtn: android.widget.ImageView
    private lateinit var layarPenuhChip: LinearLayout
    private lateinit var chipKeyboardBtn: android.widget.ImageView
    private lateinit var chipKanvasBtn: android.widget.ImageView
    private lateinit var chipRouteDot: View
    private var layarPenuh: Boolean = false
    private var imeKelihatan: Boolean = false
    private var imeHilangMs: Long = 0L
    private var imeDitutupBack: Boolean = false
    private var chipBawahPx: Int = 0 // inset bawah (keyboard) buat jaga chip
    // QC 0.3.1: chip gulir halaman (naik/turun), terpisah dari chip
    // layar penuh supaya chip layar penuh tidak berubah perilaku.
    private lateinit var gulirChip: LinearLayout
    private var gulirAktifArah: Int = 0
    private var gulirTahanJalan: Boolean = false
    private var gulirTahanRunnable: Runnable? = null
    private var gulirBtnAktif: View? = null
    private var gulirTungguLayout: Boolean = false
    // 0.3.2: gulir permukaan kanvas (Kontrol browser Muse) lewat roda
    // mouse sungguhan dari Kotlin, bukan skrip halaman.
    private var gulirKanvasRunnable: Runnable? = null
    private var gulirKanvasSisa: Int = 0
    private var gulirKanvasArah: Int = 0
    private var gulirKanvasTahan: Boolean = false
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var currentSpec: AndroidAccountSessionSpec? = null
    // Tujuan ketukan yang halamannya belum ter-bind: namanya sudah
    // tampil di header + kerangka memuat sejak ketukan, lembar yang
    // dibuka lagi menandai tujuan ini, dan kegagalan memulihkan
    // halaman lama persis seperti sebelum ketukan.
    private var tujuanPindah: SwitcherAccount? = null
    private var judulSebelumPindah: CharSequence = ""
    private var pindahGen: Int = 0
    private var mainWebView: WebView? = null
    // Swap atomik 1.0.65: halaman lama tetap tampil padat selagi
    // halaman tujuan memuat INVISIBLE di belakangnya; keduanya
    // bertukar sekali saat tujuan commit + visual state sampai
    // layar, lalu halaman lama diparkir. Hanya untuk pindah
    // direct->direct; jalur proxy/VPS/WireGuard tetap fail-closed
    // (halaman lama dilepas seketika, tidak pernah tampil di bawah
    // proxy akun lain). tampilGen membatalkan callback swap basi
    // dari bind yang sudah digantikan ketukan berikutnya.
    private var halamanLama: WebView? = null
    private var halamanLamaSpec: AndroidAccountSessionSpec? = null
    private var tampilGen: Int = 0
    private var committedAuthority: String? = null
    private var popupWebView: WebView? = null
    private var mainInputEnabled: Boolean = false
    private var lastGroupBackMs: Long = 0L
    private var popupInputEnabled: Boolean = false
    private var closingFromManager: Boolean = false
    // QC 0.2.9 video 4a: halaman TIDAK dilepas selagi activity masih
    // di layar (dulu removeAllViews sebelum finish = header web +
    // badan putih kosong 48-62ms, lalu Room Chat). Halaman tetap
    // padat sampai activity hilang, baru dilepas/diparkir di onDestroy.
    private var simpanHalamanSaatHancur = false
    private var capturedIdentityHint: String? = null
    private var pendingFilePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingWebPermissionRequest: PermissionRequest? = null
    private var pendingWebPermissionAllowedResources: Array<String>? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private var identityProbeRunnable: Runnable? = null
    private var probeAwaitingConfirm: Boolean = false
    private val downloadExecutor = Executors.newFixedThreadPool(3)
    private val probeExecutor = Executors.newCachedThreadPool()
    private val activeSessionGeneration = AtomicLong(1L)
    private val blobLock = Any()
    private val pendingBlobTokens = HashMap<String, BlobInitMeta>()
    private val activeBlobSessions = HashMap<String, BlobTransferSession>()
    private val blobBridge = AndroidBlobDownloadBridge()
    private var downloadBannerHideRunnable: Runnable? = null
    private var lastDownloadedUri: Uri? = null
    private var lastDownloadedMime: String = "*/*"
    private var lastDownloadedFallbackDir: File? = null

    private data class BlobInitMeta(
        val generation: Long,
        val defaultName: String,
        val fallbackMime: String,
    )

    private data class BlobTransferSession(
        val token: String,
        val generation: Long,
        val defaultName: String,
        val tempFile: File,
        val stream: FileOutputStream,
        var mimeType: String,
        var hintName: String,
        var totalBytes: Long = 0L,
    )

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingFilePathCallback ?: return@registerForActivityResult
        pendingFilePathCallback = null
        if (result.resultCode != RESULT_OK) {
            callback.onReceiveValue(null)
            return@registerForActivityResult
        }
        val data = result.data
        val clip = data?.clipData
        val uris = if (clip != null && clip.itemCount > 0) {
            Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
        } else {
            WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
        }
        callback.onReceiveValue(uris)
    }

    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val req = pendingWebPermissionRequest ?: return@registerForActivityResult
        val targetResources = pendingWebPermissionAllowedResources ?: emptyArray()
        pendingWebPermissionRequest = null
        pendingWebPermissionAllowedResources = null
        val granted = targetResources.filter { res ->
            when (res) {
                PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> true
                PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                else -> false
            }
        }.toTypedArray()
        if (granted.isNotEmpty()) {
            runCatching { req.grant(granted) }.onFailure { runCatching { req.deny() } }
        } else {
            runCatching { req.deny() }
        }
    }

    companion object {
        private var proxyOwner: java.lang.ref.WeakReference<AccountWebActivity>? = null

        // 0.2.6 (video Owner 13:26): kanvas "Kontrol browser" Muse
        // memfokuskan input tersembunyi penerus ketikan tiap ketukan,
        // jadi Gboard naik terus waktu Owner cuma mau scrolling.
        // State-nya statis karena WebView parkir bisa hidup lebih lama
        // dari activity-nya; bridge cuma membuka satu boolean baca-saja.
        @Volatile private var keyboardDiizinkan: Boolean = false
        @Volatile private var penjagaKeyboardMati: Boolean = false

        class KeyboardBridge {
            @JavascriptInterface
            fun allowed(): Boolean = keyboardDiizinkan || penjagaKeyboardMati
        }
        private val KEYBOARD_BRIDGE = KeyboardBridge()

        // QC 0.3.1: gulir halaman akun dari chip naik/turun. Halaman AI
        // modern (Muse/Gemini/ChatGPT/Claude) yang bergulir BUKAN
        // dokumennya, tapi wadah daftar chat di dalam, jadi
        // WebView.scrollBy saja tidak menggerakkan apa pun. Skrip ini
        // mencari wadah yang benar tiap ketukan: mulai dari elemen di
        // tengah layar lalu naik ke induknya (cepat, dan yang di tengah
        // layar memang yang sedang dibaca Owner; modal besar yang
        // sedang terbuka ikut menang dengan sendirinya), cadangan
        // pindai seluruh halaman, terakhir dokumen. Kolom ketik,
        // textarea, dan wadah kecil (blok kode, bilah samping sempit)
        // tidak pernah dipilih; wadah yang sudah mentok ke arah tujuan
        // dilewati supaya guliran lanjut ke wadah luarnya. Fokus tidak
        // disentuh sama sekali: tidak ada focus()/blur() di sini, jadi
        // keyboard dan kolom chat tidak ikut berubah.
        // Ketuk = 30% tinggi wadah dalam 260ms (QC HP 19 Des 2026:
        // 45% pun masih kejauhan kata Owner, dia yang menetapkan
        // 30%; konteks lama masih kelihatan sebagian besar); ketuk cepat berulang menambah tujuan yang sama,
        // bukan mengantre. Tahan = jalan per frame dari 0,65
        // layar/detik naik ke 1,2 layar/detik, berhenti seketika saat berhenti()
        // dipanggil, tanpa sisa lompatan. scroll-behavior: smooth
        // milik situs ditahan jadi auto selama guliran kita (kalau
        // tidak, tiap frame dianimasikan ulang oleh browser dan
        // guliran tertinggal), lalu dikembalikan persis seperti semula.
        // QC HP 1.0.47 (video 16:40): penampil gambar Muse masuk
        // keadaan layar penuh tanpa X dan tanpa kolom bawah. Bukan
        // lapisan kita (header, bilah jalur, chip gulir semua di
        // tempatnya, bilah unduhan tidak ada, layar penuh kita mati)
        // dan bukan render belum selesai (gambarnya tajam penuh,
        // tata letaknya memang berubah tepi-ke-tepi): itu keadaan
        // penampil situsnya sendiri yang kontrolnya hilang. Back
        // sekarang menutup penampil gambar/video dulu sebelum keluar
        // dari akun: tombol tutup situs kalau ada, Escape kalau
        // kontrolnya hilang, terakhir lapisannya disembunyikan dan
        // kunci halaman dibuka. Owner tidak perlu keluar aplikasi.
        private const val PENAMPIL_MEDIA_SCRIPT = """
            (() => {
              const tahap = __TAHAP__;
              const vw = window.innerWidth, vh = window.innerHeight;
              const kelihatan = (el) => {
                const r = el.getBoundingClientRect();
                if (r.width <= 0 || r.height <= 0) return null;
                const s = getComputedStyle(el);
                if (s.display === 'none' || s.visibility === 'hidden' || +s.opacity <= 0.05) return null;
                return r;
              };
              // Penampil gambar/video = media besar di dalam lapisan tetap yang
              // menutupi hampir seluruh layar. Gambar besar di aliran chat tidak
              // pernah punya leluhur seperti itu, jadi Back biasa tidak dicuri.
              const cariPenampil = () => {
                let terbaik = null;
                for (const media of document.querySelectorAll('img,video')) {
                  const r = kelihatan(media);
                  if (!r || r.width < vw * 0.6 || r.height < vh * 0.28) continue;
                  if (r.bottom < vh * 0.2 || r.top > vh * 0.8) continue;
                  let lapisan = null, el = media;
                  while (el && el !== document.body) {
                    const s = getComputedStyle(el);
                    const lr = el.getBoundingClientRect();
                    if ((s.position === 'fixed' || el.tagName === 'DIALOG') &&
                        lr.width >= vw * 0.9 && lr.height >= vh * 0.82) { lapisan = el; break; }
                    el = el.parentElement;
                  }
                  if (!lapisan) continue;
                  const cx = Math.min(vw - 2, Math.max(2, r.left + r.width / 2));
                  const cy = Math.min(vh - 2, Math.max(2, r.top + r.height / 2));
                  const atas = document.elementFromPoint(cx, cy);
                  if (!atas || !(lapisan.contains(atas) || atas.contains(lapisan))) continue;
                  const luas = r.width * r.height;
                  if (!terbaik || luas > terbaik.luas) terbaik = { lapisan, media, luas };
                }
                return terbaik;
              };
              const penampil = cariPenampil();
              if (!penampil) return 'tidakada';
              const lapisan = penampil.lapisan;
              if (tahap === 0) {
                const tombol = [...lapisan.querySelectorAll('button,[role="button"],a')]
                  .filter((b) => kelihatan(b));
                const berlabel = tombol.find((b) => /close|tutup|dismiss|kembali|back|keluar/i.test(
                  (b.getAttribute('aria-label') || '') + ' ' + (b.title || '')) ||
                  ['×','✕','✖'].includes((b.textContent || '').trim()));
                // X ikon tanpa label: tombol kecil berikon di pojok kiri atas.
                const ikonKiri = tombol.filter((b) => {
                  const r = b.getBoundingClientRect();
                  return r.width <= 60 && r.height <= 60 && r.top < vh * 0.14 &&
                    r.left < vw * 0.25 && b.querySelector('svg') && !(b.textContent || '').trim();
                }).sort((a, b) => a.getBoundingClientRect().left - b.getBoundingClientRect().left)[0];
                const sasaran = berlabel || ikonKiri;
                if (sasaran) { sasaran.click(); return 'tombol'; }
                for (const jenis of ['keydown', 'keyup']) {
                  const ev = new KeyboardEvent(jenis, { key: 'Escape', code: 'Escape',
                    keyCode: 27, which: 27, bubbles: true, cancelable: true });
                  (document.activeElement || document.body).dispatchEvent(ev);
                  document.dispatchEvent(new KeyboardEvent(jenis, { key: 'Escape',
                    code: 'Escape', keyCode: 27, which: 27, bubbles: true, cancelable: true }));
                }
                return 'escape';
              }
              // Riwayat halaman sengaja tidak dimundurkan: kalau situs tidak
              // mencatat penampil di riwayat, Owner malah terlempar dari chatnya.
              // Jalan terakhir: lapisannya disembunyikan dan kunci gulir/ketuk
              // halaman dibuka, supaya chat di belakangnya bisa dipakai lagi
              // tanpa keluar aplikasi. Segarkan memulihkan keadaan situs penuh.
              lapisan.style.setProperty('display', 'none', 'important');
              for (const el of [document.body, document.documentElement]) {
                el.style.removeProperty('overflow');
                el.style.removeProperty('pointer-events');
                el.removeAttribute('data-scroll-locked');
              }
              document.querySelectorAll('[inert]').forEach((el) => el.removeAttribute('inert'));
              return 'paksa';
            })()
            """

        private const val GULIR_SCRIPT = """
            (() => {
              if (window.__zevuGulir) return;
              var anim = null, tahan = null;
              function jangkauan(el) { return el.scrollHeight - el.clientHeight; }
              function bisa(el, arah) {
                return arah > 0 ? el.scrollTop < jangkauan(el) - 1 : el.scrollTop > 1;
              }
              function jepit(v, el) { return Math.max(0, Math.min(jangkauan(el), v)); }
              function tahanSmooth(el) {
                var lama = el.style.getPropertyValue('scroll-behavior');
                var prioritas = el.style.getPropertyPriority('scroll-behavior');
                el.style.setProperty('scroll-behavior', 'auto', 'important');
                return function () {
                  if (lama) el.style.setProperty('scroll-behavior', lama, prioritas);
                  else el.style.removeProperty('scroll-behavior');
                };
              }
              function berhentiAnim() {
                if (!anim) return;
                cancelAnimationFrame(anim.raf); anim.pulih(); anim = null;
              }
              function berhentiTahan() {
                if (!tahan) return;
                cancelAnimationFrame(tahan.raf); tahan.pulih(); tahan = null;
              }
              function nilai(el, arah, kenaTitik, longgar) {
                if (!el || el.nodeType !== 1) return -1;
                var tag = el.tagName;
                if (tag === 'TEXTAREA' || tag === 'INPUT' || tag === 'SELECT') return -1;
                if (el.isContentEditable) return -1;
                var vh = innerHeight, vw = innerWidth;
                var range = jangkauan(el);
                if (range < 40 || el.clientHeight < 140) return -1;
                if (!bisa(el, arah)) return -1;
                var r = el.getBoundingClientRect();
                var visH = Math.min(r.bottom, vh) - Math.max(r.top, 0);
                var visW = Math.min(r.right, vw) - Math.max(r.left, 0);
                if (longgar) { if (visH < 120 || visW < vw * 0.3) return -1; }
                else if (visH < vh * 0.35 || visW < vw * 0.45) return -1;
                if (el === document.scrollingElement) {
                  if (getComputedStyle(document.documentElement).overflowY === 'hidden') return -1;
                  if (document.body && getComputedStyle(document.body).overflowY === 'hidden') return -1;
                } else {
                  var oy = getComputedStyle(el).overflowY;
                  if (oy !== 'auto' && oy !== 'scroll') return -1;
                }
                // Luas kelihatan paling menentukan, panjang isi
                // membedakan wadah chat panjang dari induk yang cuma
                // bisa bergeser sedikit, kena titik tengah jadi
                // penegas terakhir.
                return (visH / vh) * (visW / vw) * 2
                  + Math.min(range / vh, 6) * 0.35 + (kenaTitik ? 0.5 : 0);
              }
              function pilih(arah) {
                var daftar = [], sudah = new Set();
                function kumpul(el, kena) {
                  if (!el) return;
                  if (sudah.has(el)) {
                    if (kena) for (var i = 0; i < daftar.length; i++)
                      if (daftar[i].el === el) daftar[i].kena = true;
                    return;
                  }
                  sudah.add(el); daftar.push({ el: el, kena: kena });
                }
                [0.35, 0.5, 0.65].forEach(function (f) {
                  var el = document.elementFromPoint(innerWidth / 2, innerHeight * f);
                  while (el) { kumpul(el, true); el = el.parentElement; }
                });
                kumpul(document.scrollingElement, true);
                function terbaik(longgar) {
                  var menang = null, skor = -1;
                  daftar.forEach(function (c) {
                    var n = nilai(c.el, arah, c.kena, longgar);
                    if (n > skor) { skor = n; menang = c.el; }
                  });
                  return menang;
                }
                var el = terbaik(false);
                if (el) return el;
                var semua = document.querySelectorAll('body *');
                for (var i = 0; i < semua.length; i++) {
                  var c = semua[i];
                  if (c.clientHeight >= 140 && c.scrollHeight - c.clientHeight >= 40)
                    kumpul(c, false);
                }
                return terbaik(false) || terbaik(true);
              }
              function nama(el) { return el ? (el.id || el.tagName) : null; }
              window.__zevuGulir = {
                pilih: function (arah) { return nama(pilih(arah)); },
                halaman: function (arah) {
                  berhentiTahan();
                  var el = pilih(arah);
                  if (!el) { berhentiAnim(); return null; }
                  var awal = (anim && anim.el === el) ? anim.tujuan : el.scrollTop;
                  berhentiAnim();
                  var tujuan = jepit(awal + arah * el.clientHeight * 0.30, el);
                  if (matchMedia('(prefers-reduced-motion: reduce)').matches) {
                    var pulihSaja = tahanSmooth(el); el.scrollTop = tujuan; pulihSaja();
                    return nama(el);
                  }
                  anim = { el: el, tujuan: tujuan, dari: el.scrollTop,
                           t0: performance.now(), raf: 0, pulih: tahanSmooth(el) };
                  var langkah = function (kini) {
                    if (!anim || anim.el !== el) return;
                    if (!el.isConnected) { berhentiAnim(); return; }
                    var t = Math.min(1, (kini - anim.t0) / 260);
                    var e = 1 - Math.pow(1 - t, 3);
                    el.scrollTop = jepit(anim.dari + (anim.tujuan - anim.dari) * e, el);
                    if (t < 1) anim.raf = requestAnimationFrame(langkah);
                    else berhentiAnim();
                  };
                  anim.raf = requestAnimationFrame(langkah);
                  return nama(el);
                },
                mulai: function (arah) {
                  berhentiTahan(); berhentiAnim();
                  var el = pilih(arah);
                  if (!el) return null;
                  var kini = performance.now();
                  tahan = { el: el, t0: kini, terakhir: kini, raf: 0, pulih: tahanSmooth(el) };
                  var langkah = function (sekarang) {
                    if (!tahan || tahan.el !== el) return;
                    if (!el.isConnected || sekarang - tahan.t0 > 120000) {
                      berhentiTahan(); return;
                    }
                    var dt = Math.min(50, sekarang - tahan.terakhir);
                    tahan.terakhir = sekarang;
                    var umur = (sekarang - tahan.t0) / 1000;
                    var laju = el.clientHeight * (0.65 + Math.min(0.55, umur * 0.45));
                    el.scrollTop = jepit(el.scrollTop + arah * laju * dt / 1000, el);
                    tahan.raf = requestAnimationFrame(langkah);
                  };
                  tahan.raf = requestAnimationFrame(langkah);
                  return nama(el);
                },
                berhenti: function () { berhentiTahan(); berhentiAnim(); return true; }
              };
              document.addEventListener('visibilitychange', function () {
                if (document.hidden) window.__zevuGulir.berhenti();
              });
              addEventListener('pagehide', function () { window.__zevuGulir.berhenti(); });
            })();
        """

        // 0.3.2 (video HP Owner 18 Des malam): chip gulir mati persis di
        // "Kontrol browser" Muse, karena isi browser cloud itu kanvas/
        // video/iframe dari server Muse -- tidak ada wadah scrollTop
        // yang bisa digeser skrip halaman, dan frame-nya lintas asal.
        // Skrip kecil ini CUMA melaporkan permukaan di tengah layar:
        // kanvas/video/iframe BESAR (minimal 65% lebar dan 40% tinggi
        // layar kelihatan) yang memang ada di tumpukan elemen titik
        // tengah, lengkap titik amannya sebagai pecahan layar. Lapisan
        // input tembus pandang di atas kanvas tetap ketemu karena yang
        // dibaca tumpukannya, bukan elemen teratas saja. Video/kartu
        // sematan kecil di chat (16:9 kira-kira seperempat tinggi
        // layar) tidak lolos ambang, jadi halaman biasa tetap jalur
        // skrip lama persis. Tidak ada nama situs/URL yang di-hardcode:
        // yang dinilai bentuk permukaannya, jadi penyedia mana pun yang
        // menampilkan kanvas remote besar ikut terbantu, dan kalau
        // Muse mengubah tata letaknya deteksinya tidak ikut patah.
        // Titik roda di tengah lebar dan 58% tinggi kanvas: isi halaman
        // remote, jauh dari tab/kolom alamat browser remote di atas dan
        // dari bilah bawahnya. Nol focus()/blur()/klik di sini.
        private const val KANVAS_GULIR_SCRIPT = """
            (() => {
              try {
                var vw = innerWidth, vh = innerHeight;
                if (!vw || !vh || !document.elementsFromPoint) return null;
                var tumpuk = document.elementsFromPoint(vw / 2, vh / 2);
                for (var i = 0; i < Math.min(tumpuk.length, 8); i++) {
                  var el = tumpuk[i], tag = el.tagName;
                  if (tag !== 'CANVAS' && tag !== 'VIDEO' && tag !== 'IFRAME') continue;
                  // Rect nyata: Kanvas Utuh menyamarkan rect ke klien
                  // situs, angka gulir harus tetap dari tampilan asli.
                  var r = Element.prototype.getBoundingClientRect.call(el);
                  var kiri = Math.max(r.left, 0), atas = Math.max(r.top, 0);
                  var w = Math.min(r.right, vw) - kiri;
                  var h = Math.min(r.bottom, vh) - atas;
                  if (w < vw * 0.65 || h < vh * 0.40) continue;
                  var gaya = getComputedStyle(el);
                  if (gaya.visibility === 'hidden' || gaya.display === 'none'
                      || Number(gaya.opacity) === 0) continue;
                  return JSON.stringify({ tag: tag,
                    x: (kiri + w / 2) / vw, y: (atas + h * 0.58) / vh,
                    w: w / vw, h: h / vh, hPx: h });
                }
                return null;
              } catch (e) { return null; }
            })()
        """

        // Kanvas Utuh/Besar (QC HP 19 Des 2026, video 1.0.45).
        // AKAR TERUKUR: layar penuh ruang kanvas y419-2257 HP
        // (1.838px, di bawah kepala Muse, di atas navigasi Muse),
        // tapi jendela remote-nya sendiri lebih tinggi dari ruang
        // itu -- menu bawah situs ada DI BAWAH navigasi Muse, jadi
        // tidak akan pernah kelihatan dengan menggeser. Tombol rapat
        // lama membuktikannya sekaligus gagal: geseran 31px CSS
        // dipasang ke semua lapisan seukuran di tumpukan titik
        // tengah, termasuk induk-induknya, jadi geserannya berlipat
        // jadi +-355-406px HP di video -- menu bawah muncul, tab +
        // kolom alamat remote di atas yang kepotong. Menggeser itu
        // jalan buntu: yang dipindah cuma sisi yang hilang.
        // SEKARANG: ukuran SEBENARNYA diukur di HP saat itu juga
        // (kotak penuh elemen dari getBoundingClientRect walau
        // kepotong induknya, ruang kelihatan dari induk pemotong +
        // pindai titik supaya bilah Muse yang menumpang ikut
        // dihitung), lalu kanvas + lapisan inputnya diubah ukuran
        // SUNGGUHAN (position fixed + lebar/tinggi nyata, bukan
        // transform yang menipu) supaya seluruh jendela masuk ke
        // ruangnya, proporsional, di tengah. Induk tidak pernah
        // disentuh, jadi tidak ada lagi geseran berlipat. Klien yang
        // membaca rect saat ketukan (cara klien remote pada umumnya)
        // presisi persis karena rect nyata = tampilan nyata; klien
        // yang menyimpan ukuran lama bisa meleset, dan itu tidak
        // bisa dibuktikan tanpa akun hidup -- makanya Kanvas Besar
        // (asli Muse, pulih persis) selalu satu ketukan jauhnya,
        // dan event ketukan Muse tidak pernah dicegat/diubah buta.
        // Video yang isinya dipotong object-fit cover/contain
        // dipaskan dari ukuran intrinsiknya. Kanvas yang sudah utuh
        // tidak disentuh sama sekali. Hanya kanvas/video/iframe
        // besar di tengah layar; halaman chat biasa nol sentuhan.
        private const val KANVAS_FIT_SCRIPT = """
            (() => {
              try {

                // ---- QC HP 1.0.46: klik meleset + fit lepas ----
                // Video Owner: ketukan menu bawah memilih teks kartu
                // Berita di atasnya, hover /leaderboard -- klien Muse
                // memetakan ke ruang ukuran LAMA (induk/ukuran tersimpan
                // tidak ikut menyusut), jadi rect tampilan saja tidak
                // cukup. Semua model dibuat sepakat: koordinat ketukan
                // dipetakan balik ke ruang asli DI ANDROID (event asli
                // manusia, lihat pasangSentuh di bawah), dan rect/
                // ukuran elemen yang dibaca klien disamarkan ke ukuran
                // asli itu juga -- samaran tetap perlu, tanpanya model
                // rect-saat-ketuk menghitung (titik asli - kotak
                // menyusut) / kotak menyusut dan meleset ke arah
                // berlawanan. Model induk, ukuran tersimpan, rect, dan
                // offsetX/Y semuanya mendarat sama, tidak dobel.
                // Roda gulir tidak disentuh (scroll 30% terbukti HP),
                // ketukan di luar kanvas/Hentikan/modal tidak disentuh.
                function rectNyata(el) {
                  return Element.prototype.getBoundingClientRect.call(el);
                }
                function lepasSamaran(f) {
                  (f.lapis || []).forEach(function (x) {
                    try { delete x.el.getBoundingClientRect; } catch (e) {}
                    ['clientWidth','clientHeight','offsetWidth','offsetHeight']
                      .forEach(function (k) { try { delete x.el[k]; } catch (e) {} });
                  });
                }
                function samarkan(f) {
                  f.lapis.forEach(function (x) {
                    var a = f.asal;
                    try {
                      x.el.getBoundingClientRect = function () {
                        return { left: a.left, top: a.top, x: a.left, y: a.top,
                          width: a.width, height: a.height,
                          right: a.left + a.width, bottom: a.top + a.height,
                          toJSON: function () { return this; } };
                      };
                      [['clientWidth', a.width], ['offsetWidth', a.width],
                       ['clientHeight', a.height], ['offsetHeight', a.height]]
                        .forEach(function (kv) {
                          Object.defineProperty(x.el, kv[0],
                            { configurable: true, get: function () { return Math.round(kv[1]); } });
                        });
                    } catch (e) {}
                  });
                }
                // Ketukan ASLI manusia (perintah Owner 19 Des sore):
                // cegat sintetis JS (isTrusted false) DICABUT. Yang
                // memetakan koordinat sekarang lapisan Android, pada
                // MotionEvent sistem yang sama, sebelum masuk WebView
                // -- halaman menerima event dari mesin input Chromium
                // sendiri (isTrusted true). Tugas skrip ini tinggal
                // dua: (1) melaporkan kotak tampil + kotak asli +
                // visualViewport ke Android, (2) gerbang per gestur.
                // Gerbang itu wajib ada karena jebakan geometri:
                // ketukan menu yang dipetakan ke ruang asli jatuh di
                // BAWAH kanvas yang menyusut (y 855 lawan kanvas
                // berakhir 814, persis di bilah navigasi Muse), jadi
                // pemetaan naif di Android mendarat di bilah Muse,
                // bukan kanvas. Selama satu gestur saja, lapisan
                // input teratas diperluas kotak sentuhnya ke kotak
                // asli dengan padding sebesar selisihnya -- isi
                // (gambar kanvas / lapisan input) tetap persis di
                // tempat tampilnya, kotak isi tidak berubah (pengamat
                // ukuran isi klien tidak bangun), offsetX/Y dan
                // clientWidth jadi ruang asli secara alami. Selesai
                // gestur dipulihkan persis (jeda 400ms supaya klik
                // yang dilahirkan Chromium sesudah jari lepas masih
                // mendarat di lapisan yang sama). Gerbang menolak
                // (sentuhan jalan normal tanpa diubah) kalau titik
                // jari di luar kotak tampil, yang teratas di titik
                // itu modal/elemen Muse lain, fit sudah lepas,
                // kanvasnya iframe (memperluas iframe mengubah
                // viewport dalamnya), atau kotak tampil tidak muat
                // di dalam kotak asli.
                function kotakKirim(f) {
                  var vv = window.visualViewport;
                  return { tujuan: f.tujuan, asal: f.asal, vv: {
                    w: vv ? vv.width : innerWidth, h: vv ? vv.height : innerHeight,
                    ox: vv ? vv.offsetLeft : 0, oy: vv ? vv.offsetTop : 0 } };
                }
                function laporKanvas(f) {
                  try {
                    // Tanpa dedupe: petunjuk di Android bisa terhapus
                    // (pindah activity/akun) selagi fit halaman tetap
                    // hidup, dan dedupe lama membuat penjaga tidak
                    // pernah melaporkannya lagi.
                    var s = JSON.stringify(kotakKirim(f));
                    if (window.__zevuKanvasBridge) __zevuKanvasBridge.lapor(s);
                  } catch (e) {}
                }
                // QC HP 1.0.48 (video 63,7 dtk): menu bawah baru bisa
                // diklik sesudah Owner bolak-balik keluar-masuk layar
                // penuh. Frame membuktikan fit awal BEDA ukuran dari
                // fit yang akhirnya bekerja (lebar 1.065 -> 1.005px HP)
                // dan mode Besar pun meleset ke atas (teks di atas menu
                // terpilih t22,5): klien Muse baru selesai mengubah
                // ukuran sesi remote-nya BELAKANGAN, sesudah fit 350ms
                // kita memin kotak lama. Jadwal 1/2,2/4 dtk dan penjaga
                // lama cuma memeriksa kotak TAMPIL (yang kita pin, jadi
                // selalu "benar"), tidak pernah ukuran kliennya, jadi
                // ukuran asli basi selamanya sampai resize jendela
                // berikutnya. Tandanya: backing kanvas/video + kotak
                // induknya. Berubah = fit basi, ukur ulang dari nol
                // sendiri, tanpa Owner bolak-balik.
                function tandaKlien(el) {
                  try {
                    var b = el.tagName === 'CANVAS' ? [el.width, el.height]
                      : el.tagName === 'VIDEO' ? [el.videoWidth, el.videoHeight] : [0, 0];
                    var q = el.parentElement ? rectNyata(el.parentElement) : null;
                    return [b[0], b[1], q ? Math.round(q.width) : 0,
                            q ? Math.round(q.height) : 0].join('/');
                  } catch (e) { return ''; }
                }
                function fitBasi(f) {
                  return !!(f && f.tanda && innerHeight >= f.vhAwal * 0.82
                    && tandaKlien(f.utama) !== f.tanda);
                }
                function pulihSentuh(f) {
                  if (f.sentuhTimer) { clearTimeout(f.sentuhTimer); f.sentuhTimer = null; }
                  if (f.sentuhCss != null && f.sentuh) {
                    try { f.sentuh.style.cssText = f.sentuhCss; } catch (e) {}
                    f.sentuhCss = null;
                  }
                  (f.sentuhPinjam || []).forEach(function (x) {
                    try { x.el.style.cssText = x.css; } catch (e) {}
                  });
                  f.sentuhPinjam = [];
                }

                // QC HP 1.0.49 (video 54,4 dtk): ketukan menu bawah
                // SUDAH tepat sasaran, tapi kursor panah klien Muse
                // digambar di koordinat HASIL PEMETAAN, bukan di jari.
                // Terukur di frame: kanvas x36-1041 y384-2256px HP,
                // kursor t13/t31 di bilah navigasi Muse (y+-2330,
                // persis titik menu yang dipetakan ke kotak asli),
                // t43 keluar tepi kiri. Kursor yang bisa keluar kotak
                // kanvas itu lapisan DOM klien, bukan isi aliran
                // remote (isi aliran terklip kanvas dan ikut menyusut).
                // Jalur ketukan TIDAK disentuh sama sekali; yang
                // digeser hanya gambar kursornya, balik ke ruang
                // tampil: titik mana pun di ruang asli yang klien
                // yakini, gambarnya ditaruh di titik tampil yang sama.
                // Itu benar buat ketukan, geseran, roda gulir, maupun
                // kursor yang digerakkan agen remote sendiri.
                // Dua bentuk lapisan kursor ditangani: (1) kanvas
                // hamparan besar pointer-events none yang dulu lolos
                // dari elementsFromPoint -- ikut dipaskan seperti
                // lapisan lain (lihat pemilihan lapis di kerja());
                // (2) elemen kecil (panah/I-beam) -- dikenali dari
                // kelakuannya, bukan ditebak dari nama: kecil,
                // absolute/fixed, tanpa teks, bukan tombol, dan
                // PINDAH ke titik hasil pemetaan sesudah gestur yang
                // kita setujui. Tidak ketemu yang terbukti = tidak
                // ada yang digeser, ketukan tetap persis seperti
                // sebelumnya.
                function geserKursor(f, el) {
                  // Anak lapisan yang kita paskan: posisinya relatif
                  // kotak tampil, jadi di layar ia bergeser sebesar
                  // selisih tampil-asli (lapisan sentuh sedang
                  // diperluas ke kotak asli = nol geseran).
                  var tj = f.tujuan, a = f.asal;
                  for (var i = 0; i < f.lapis.length; i++) {
                    if (f.lapis[i].el !== el && f.lapis[i].el.contains(el)) {
                      if (f.lapis[i].el === f.sentuh && f.sentuhCss != null)
                        return { x: 0, y: 0 };
                      return { x: tj.left - a.left, y: tj.top - a.top };
                    }
                  }
                  return { x: 0, y: 0 };
                }
                function koreksiKursor(f) {
                  try {
                    var k = f && f.kursor;
                    if (!k || !k.el.isConnected) return;
                    var r = rectNyata(k.el);
                    if (!r.width || !r.height) return;
                    var rawL = r.left - k.korX, rawT = r.top - k.korY;
                    var g = geserKursor(f, k.el), tj = f.tujuan, a = f.asal;
                    var px = rawL - g.x - k.dx, py = rawT - g.y - k.dy;
                    var kx = tj.left + (px - a.left) / a.width * tj.width + k.dx - rawL;
                    var ky = tj.top + (py - a.top) / a.height * tj.height + k.dy - rawT;
                    if (Math.abs(kx - k.korX) < 0.5 && Math.abs(ky - k.korY) < 0.5) return;
                    k.korX = kx; k.korY = ky;
                    k.el.style.setProperty('translate', kx + 'px ' + ky + 'px', 'important');
                  } catch (e) {}
                }
                function calonKursor(f) {
                  var out = [];
                  var semua = document.querySelectorAll('div,span,img,svg,canvas,i');
                  for (var i = 0; i < semua.length; i++) {
                    var el = semua[i];
                    if (el.childElementCount > 2 || el === f.utama
                        || el.contains(f.utama)) continue;
                    if (f.lapis.some(function (z) { return z.el === el; })) continue;
                    if ((el.textContent || '').trim()) continue;
                    if (el.closest && el.closest('button,a,[role="button"]')) continue;
                    var r = rectNyata(el);
                    if (r.width < 6 || r.height < 6 || r.width > 80 || r.height > 80)
                      continue;
                    var st = getComputedStyle(el);
                    if (st.position !== 'absolute' && st.position !== 'fixed') continue;
                    if (st.visibility === 'hidden' || st.display === 'none'
                        || Number(st.opacity) === 0) continue;
                    if (st.pointerEvents !== 'none'
                        && ['IMG','SVG','CANVAS'].indexOf(el.tagName) < 0) continue;
                    out.push({ el: el, left: r.left, top: r.top });
                  }
                  return out;
                }
                function cariKursor(f) {
                  var t = f.kurTitik;
                  if (!t || f.kursor) return;
                  var dasar = f.kurDasar || [];
                  var terbaik = null;
                  calonKursor(f).forEach(function (c) {
                    var g = geserKursor(f, c.el);
                    var mx = t.mx + g.x, my = t.my + g.y;
                    var r = rectNyata(c.el);
                    // Ujung panah di titiknya, I-beam/tangan di
                    // tengahnya: titik wajib di dalam kotak (+12px).
                    if (mx < r.left - 12 || mx > r.right + 12
                        || my < r.top - 12 || my > r.bottom + 12) return;
                    var lama = null;
                    dasar.forEach(function (d) { if (d.el === c.el) lama = d; });
                    var pindah = !lama || Math.abs(r.left - lama.left) > 3
                      || Math.abs(r.top - lama.top) > 3;
                    var jarak = Math.abs(mx - (r.left + r.width / 2))
                      + Math.abs(my - (r.top + r.height / 2));
                    var nilai = (pindah ? 0 : 10000) + jarak;
                    if (!terbaik || nilai < terbaik.nilai)
                      terbaik = { el: c.el, r: r, g: g, nilai: nilai, pindah: pindah };
                  });
                  if (!terbaik) return;
                  f.kursor = { el: terbaik.el, korX: 0, korY: 0,
                    dx: terbaik.r.left - terbaik.g.x - t.mx,
                    dy: terbaik.r.top - terbaik.g.y - t.my };
                  koreksiKursor(f);
                  // Klien menggerakkan kursor lewat style-nya sendiri;
                  // tiap perubahan langsung dikoreksi lagi. Penjaga
                  // 600ms jadi jaring kalau jalurnya lain.
                  try {
                    f.kurObs = new MutationObserver(function () { koreksiKursor(f); });
                    f.kurObs.observe(terbaik.el, { attributes: true, attributeFilter: ['style'] });
                  } catch (e) {}
                }
                function mulaiKursor(f, mx, my) {
                  try {
                    f.kurTitik = { mx: mx, my: my };
                    f.kurAktif = true;
                    if (f.kursor) { koreksiKursor(f); return; }
                    if (!f.kurDasar) f.kurDasar = calonKursor(f);
                    if (f.kurTimer) clearInterval(f.kurTimer);
                    var n = 0;
                    f.kurTimer = setInterval(function () {
                      n++;
                      if (window.__zevuFit !== f || f.kursor || n > 60) {
                        clearInterval(f.kurTimer); f.kurTimer = null;
                        if (!f.kursor) f.kurDasar = null; // gestur berikut coba lagi
                        return;
                      }
                      cariKursor(f);
                    }, 40);
                  } catch (e) {}
                }
                function dengarKursor() {
                  if (window.__zevuKurDengar) return;
                  window.__zevuKurDengar = true;
                  ['pointerdown','pointermove'].forEach(function (nama) {
                    window.addEventListener(nama, function (e) {
                      var f = window.__zevuFit;
                      if (!f || !f.kurAktif) return;
                      // Event gestur yang disetujui gerbang sudah
                      // dalam ruang asli (Android yang memetakan).
                      f.kurTitik = { mx: e.clientX, my: e.clientY };
                      if (f.kursor) requestAnimationFrame(function () { koreksiKursor(f); });
                    }, { capture: true, passive: true });
                  });
                }
                function lepasKursor(f) {
                  try {
                    if (f.kurTimer) clearInterval(f.kurTimer);
                    if (f.kurObs) f.kurObs.disconnect();
                    if (f.kursor) f.kursor.el.style.removeProperty('translate');
                  } catch (e) {}
                  f.kursor = null; f.kurDasar = null; f.kurAktif = false;
                }
                function pasangSentuh() {
                  window.__zevuFitSentuh = function (x, y) {
                    try {
                      var f = window.__zevuFit;
                      if (!f || !f.sentuh || f.utama.tagName === 'IFRAME') return null;
                      if (fitBasi(f) && window.__zevuFitKerja) {
                        // Ketukan pertama pun tidak boleh dikorbankan:
                        // ukur ulang sekarang, baru petakan gestur ini.
                        window.__zevuFitKerja('utuh');
                        f = window.__zevuFit;
                        if (!f || !f.sentuh || f.utama.tagName === 'IFRAME') return null;
                      }
                      pulihSentuh(f); // uji titik dari keadaan bersih
                      var tj = f.tujuan, a = f.asal;
                      if (x < tj.left || x > tj.left + tj.width
                          || y < tj.top || y > tj.top + tj.height) return null;
                      if (tj.left < a.left - 2 || tj.top < a.top - 2
                          || tj.left + tj.width > a.left + a.width + 2
                          || tj.top + tj.height > a.top + a.height + 2) return null;
                      var q = rectNyata(f.utama);
                      if (Math.abs(q.left - tj.left) > 3 || Math.abs(q.top - tj.top) > 3
                          || Math.abs(q.width - tj.width) > 3
                          || Math.abs(q.height - tj.height) > 3) return null;
                      var atas = document.elementsFromPoint(x, y)[0];
                      if (!atas || atas.nodeType !== 1) return null;
                      var ok = f.lapis.some(function (z) {
                          return z.el === atas || z.el.contains(atas); })
                        || (atas.contains && atas.contains(f.utama)
                            && atas !== document.body
                            && atas !== document.documentElement);
                      if (!ok) return null; // modal/bilah Muse: normal
                      var el = f.sentuh, r0 = rectNyata(el), st = el.style;
                      var w0 = parseFloat(st.width), h0 = parseFloat(st.height);
                      var l0 = parseFloat(st.left), t0 = parseFloat(st.top);
                      if (!w0 || !h0 || !r0.width || !r0.height) return null;
                      var sx = r0.width / w0, sy = r0.height / h0;
                      f.sentuhCss = st.cssText;
                      function pasang(k, v) { st.setProperty(k, v, 'important'); }
                      pasang('left', (l0 + (a.left - r0.left) / sx) + 'px');
                      pasang('top', (t0 + (a.top - r0.top) / sy) + 'px');
                      pasang('width', (a.width / sx) + 'px');
                      pasang('height', (a.height / sy) + 'px');
                      pasang('padding-left', Math.max(0, (r0.left - a.left) / sx) + 'px');
                      pasang('padding-right',
                        Math.max(0, (a.left + a.width - r0.right) / sx) + 'px');
                      pasang('padding-top', Math.max(0, (r0.top - a.top) / sy) + 'px');
                      pasang('padding-bottom',
                        Math.max(0, (a.top + a.height - r0.bottom) / sy) + 'px');
                      pasang('background', 'transparent');
                      pasang('z-index', '2147483646');
                      pasang('pointer-events', 'auto');
                      var r1 = rectNyata(el);
                      if (Math.abs(r1.left - a.left) > 4 || Math.abs(r1.top - a.top) > 4
                          || Math.abs(r1.width - a.width) > 4
                          || Math.abs(r1.height - a.height) > 4) {
                        pulihSentuh(f); return null;
                      }
                      // QC HP 1.0.47, video 16:56: ketukan Dompet di menu
                      // kanvas malah membuka Ruang di bilah Muse. Gerbang
                      // lama cuma membuktikan KOTAK lapisan benar, tidak
                      // pernah membuktikan lapisan itu yang KENA sentuh:
                      // z-index sebesar apa pun tidak bisa keluar dari
                      // konteks tumpukan induknya (bilah fixed Muse tetap
                      // di atas), dan induk ber-transform/filter +
                      // overflow hidden mengklip lapisan fixed walau
                      // rect-nya utuh. Harness lama lolos karena
                      // bilahnya aliran biasa tanpa z-index. Sekarang
                      // titik hasil pemetaan diuji sasarannya beneran:
                      // klip induk dibuka hanya kalau perlu, elemen yang
                      // menumpang di titik itu dimatikan sentuhnya hanya
                      // selama gestur ini, dan pemetaan HANYA jalan
                      // kalau yang teratas terbukti lapisan kanvas.
                      // Tidak terbukti = gestur normal tanpa pemetaan
                      // (ketukan tetap di kanvas yang kelihatan, tidak
                      // pernah terlempar ke bilah Muse).
                      var mx = Math.max(0, Math.min(innerWidth - 1,
                        a.left + (x - tj.left) / tj.width * a.width));
                      var my = Math.max(0, Math.min(innerHeight - 1,
                        a.top + (y - tj.top) / tj.height * a.height));
                      f.sentuhPinjam = [];
                      function pinjam(e2) {
                        if (!f.sentuhPinjam.some(function (z) { return z.el === e2; }))
                          f.sentuhPinjam.push({ el: e2, css: e2.style.cssText });
                      }
                      function tumpukan() { return document.elementsFromPoint(mx, my); }
                      function lapisanKita(e2) {
                        return !!e2 && f.lapis.some(function (z) {
                          return z.el === e2 || z.el.contains(e2); });
                      }
                      if (!tumpukan().some(lapisanKita)) {
                        for (var ind = el.parentElement; ind && ind !== document.body;
                             ind = ind.parentElement) {
                          var gi = getComputedStyle(ind);
                          if (gi.overflowX !== 'visible' || gi.overflowY !== 'visible') {
                            pinjam(ind);
                            ind.style.setProperty('overflow', 'visible', 'important');
                          }
                        }
                      }
                      for (var kupas = 0; kupas < 12; kupas++) {
                        var teratas = tumpukan()[0];
                        if (!teratas || lapisanKita(teratas)) break;
                        if (teratas.contains && teratas.contains(el)) break;
                        if (teratas === document.body
                            || teratas === document.documentElement) break;
                        pinjam(teratas);
                        teratas.style.setProperty('pointer-events', 'none', 'important');
                      }
                      if (!lapisanKita(tumpukan()[0])) { pulihSentuh(f); return null; }
                      // Jaring pengaman kalau kabar selesai hilang.
                      f.sentuhTimer = setTimeout(function () { pulihSentuh(f); }, 30000);
                      dengarKursor(); mulaiKursor(f, mx, my);
                      return JSON.stringify(kotakKirim(f));
                    } catch (e) { return null; }
                  };
                  window.__zevuFitSentuhSelesai = function () {
                    var f = window.__zevuFit;
                    if (!f) return;
                    if (f.sentuhTimer) clearTimeout(f.sentuhTimer);
                    f.sentuhTimer = setTimeout(function () {
                      pulihSentuh(f); koreksiKursor(f);
                    }, 400);
                    setTimeout(function () {
                      f.kurAktif = false; koreksiKursor(f);
                    }, 1400);
                  };
                }
                // Penjaga fit: klien bisa render ulang/ganti elemen/timpa
                // style sesudah jadwal awal habis (Owner: "kadang tau tau
                // ga full padahal kanvas aktif"). Cek hemat 600ms, pasang
                // lagi hanya kalau benar lepas, jeda anti-bertengkar,
                // diam saat keyboard naik, mati saat Besar/keluar.
                function mulaiJaga() {
                  if (window.__zevuFitJaga) return;
                  var pasangUlang = [];
                  window.__zevuFitJaga = setInterval(function () {
                    try {
                      var f = window.__zevuFit;
                      if (!f) { clearInterval(window.__zevuFitJaga);
                        window.__zevuFitJaga = null; return; }
                      if (document.hidden) return;
                      laporKanvas(f); // viewport/keyboard berubah: kabari Android
                      koreksiKursor(f);
                      if (f.sentuhCss != null) return; // gestur jalan
                      if (innerHeight < f.vhAwal * 0.82) return; // keyboard
                      var lepas = !f.utama.isConnected || fitBasi(f);
                      if (!lepas) {
                        var q = rectNyata(f.utama), t = f.tujuan;
                        lepas = Math.abs(q.left - t.left) > 3 || Math.abs(q.top - t.top) > 3
                          || Math.abs(q.width - t.width) > 3
                          || Math.abs(q.height - t.height) > 3;
                      }
                      if (!lepas) return;
                      var kiniMs = Date.now();
                      pasangUlang = pasangUlang.filter(function (x) { return kiniMs - x < 20000; });
                      if (pasangUlang.length >= 10) return; // jangan bergetar
                      if (pasangUlang.length
                          && kiniMs - pasangUlang[pasangUlang.length - 1] < 1200) return;
                      pasangUlang.push(kiniMs);
                      if (window.__zevuFitKerja) window.__zevuFitKerja('utuh');
                    } catch (e) {}
                  }, 600);
                }
                function kerja(MODE) {
                function pulih() {
                  if (!window.__zevuFit) return false;
                  lepasKursor(window.__zevuFit);
                  pulihSentuh(window.__zevuFit);
                  try { if (window.__zevuKanvasBridge) __zevuKanvasBridge.mati(); } catch (e) {}
                  lepasSamaran(window.__zevuFit);
                  window.__zevuFit.lapis.forEach(x => {
                    try { x.el.style.cssText = x.css; } catch (e) {}
                  });
                  window.__zevuFit = null; return true;
                }
                if (MODE !== 'utuh') {
                  if (window.__zevuFitJaga) { clearInterval(window.__zevuFitJaga);
                    window.__zevuFitJaga = null; }
                  return JSON.stringify({ mode: MODE, berubah: pulih() });
                }
                if (window.__zevuFit) {
                  var f = window.__zevuFit;
                  if (f.utama.isConnected && !fitBasi(f)) {
                    var q0 = rectNyata(f.utama), t0 = f.tujuan;
                    if (Math.abs(q0.left - t0.left) <= 2 && Math.abs(q0.top - t0.top) <= 2
                        && Math.abs(q0.width - t0.width) <= 2
                        && Math.abs(q0.height - t0.height) <= 2) {
                      laporKanvas(f);
                      return JSON.stringify({ mode: 'utuh', sudah: true, skala: f.skala });
                    }
                  }
                  pulih();
                  // Pin kita lepas: beri klien kesempatan menata ulang
                  // kotaknya ke ukuran sesi yang sekarang sebelum
                  // diukur lagi (klien yang dengar resize jendela).
                  try { window.dispatchEvent(new Event('resize')); } catch (e) {}
                }
                var vw = innerWidth, vh = innerHeight;
                if (!vw || !vh || !document.elementsFromPoint) return null;
                var tumpuk = document.elementsFromPoint(vw / 2, vh / 2);
                var utama = null, r = null;
                for (var i = 0; i < Math.min(tumpuk.length, 10); i++) {
                  var el = tumpuk[i];
                  if (['CANVAS','VIDEO','IFRAME'].indexOf(el.tagName) < 0) continue;
                  var q = el.getBoundingClientRect();
                  var visW = Math.min(q.right, vw) - Math.max(q.left, 0);
                  var visH = Math.min(q.bottom, vh) - Math.max(q.top, 0);
                  if (visW < vw * 0.65 || visH < vh * 0.40 || q.height < 200) continue;
                  var gaya = getComputedStyle(el);
                  if (gaya.visibility === 'hidden' || gaya.display === 'none'
                      || Number(gaya.opacity) === 0) continue;
                  utama = el; r = q; break;
                }
                if (!utama) return null;
                // Ruang kelihatan: layar, dipotong induk yang memang
                // memotong (overflow bukan visible), lalu dipangkas
                // bilah yang menumpang (kepala/navigasi situs) lewat
                // pindai titik di tiga kolom -- yang kelihatan di satu
                // titik ialah yang tumpukannya masih berisi kanvas dan
                // elemen teratasnya masih lapisan kanvas itu sendiri.
                var slot = { left: 0, top: 0, right: vw, bottom: vh };
                for (var a = utama.parentElement; a; a = a.parentElement) {
                  var g = getComputedStyle(a);
                  if (g.overflowX === 'visible' && g.overflowY === 'visible') continue;
                  var ar = a.getBoundingClientRect();
                  if (g.overflowX !== 'visible') {
                    slot.left = Math.max(slot.left, ar.left);
                    slot.right = Math.min(slot.right, ar.right);
                  }
                  if (g.overflowY !== 'visible') {
                    slot.top = Math.max(slot.top, ar.top);
                    slot.bottom = Math.min(slot.bottom, ar.bottom);
                  }
                }
                var cy = (Math.max(r.top, slot.top) + Math.min(r.bottom, slot.bottom)) / 2;
                var tengah = document.elementsFromPoint(vw / 2, cy);
                function kelihatan(x, y) {
                  if (y < 0 || y >= vh) return false;
                  var st = document.elementsFromPoint(x, y);
                  return st.length > 0 && st.indexOf(utama) >= 0
                    && tengah.indexOf(st[0]) >= 0;
                }
                var atass = [], bawahs = [];
                [0.2, 0.5, 0.8].forEach(function (fx) {
                  var x = vw * fx;
                  if (!kelihatan(x, cy)) return;
                  var y = cy; while (y - 2 >= slot.top && kelihatan(x, y - 2)) y -= 2;
                  atass.push(y);
                  y = cy; while (y + 2 < slot.bottom && kelihatan(x, y + 2)) y += 2;
                  bawahs.push(y + 2);
                });
                function tengahNilai(v) {
                  v = v.slice().sort(function (m, n) { return m - n; });
                  return v[Math.floor(v.length / 2)];
                }
                if (atass.length) slot.top = Math.max(slot.top, tengahNilai(atass));
                if (bawahs.length) slot.bottom = Math.min(slot.bottom, tengahNilai(bawahs));
                var slotW = slot.right - slot.left, slotH = slot.bottom - slot.top;
                if (slotW < 80 || slotH < 80) return null;
                var srcW = r.width, srcH = r.height, paksa = false;
                if (utama.tagName === 'VIDEO' && utama.videoWidth && utama.videoHeight) {
                  var fit = getComputedStyle(utama).objectFit;
                  if (fit === 'cover' || fit === 'contain') {
                    srcW = utama.videoWidth; srcH = utama.videoHeight; paksa = true;
                  }
                }
                var asalH = r.height;
                if (utama.tagName === 'CANVAS' && utama.width >= 200 && utama.height >= 200) {
                  // Kotak elemen bisa tetap lama walau sesi remote sudah
                  // berubah (video: Besar pun meleset). Backing kanvas
                  // ialah ukuran sesi yang sebenarnya; aspeknya beda
                  // >3% dari kotak = kotak basi, tinggi asli dihitung
                  // dari backing, bukan dari kotak lama itu.
                  var hBacking = r.width * utama.height / utama.width;
                  if (Math.abs(hBacking - r.height) / r.height > 0.03) {
                    srcH = hBacking; asalH = hBacking; paksa = true;
                  }
                }
                if (!paksa && r.left >= slot.left - 2 && r.top >= slot.top - 2
                    && r.right <= slot.right + 2 && r.bottom <= slot.bottom + 2)
                  return JSON.stringify({ mode: 'utuh', sudah: true, skala: 1 });
                var skala = Math.min(slotW / srcW, slotH / srcH);
                var tujuan = { width: srcW * skala, height: srcH * skala };
                tujuan.left = slot.left + (slotW - tujuan.width) / 2;
                tujuan.top = slot.top + (slotH - tujuan.height) / 2;
                // Lapisan yang ikut: kanvasnya + lapisan input/kursor
                // seukuran kanvas atau ruangnya. INDUK TIDAK PERNAH
                // (itu akar geseran berlipat tombol rapat lama), anak
                // kanvas tidak, dan dari calon bertumpuk cuma daunnya.
                function dekat(q, b) {
                  return Math.abs(q.left - b.left) <= 14 && Math.abs(q.width - (b.right - b.left)) <= 14;
                }
                var calon = tengah.filter(function (el) {
                  if (el === utama || el === document.body || el === document.documentElement)
                    return false;
                  if (el.contains(utama) || utama.contains(el)) return false;
                  var q = el.getBoundingClientRect();
                  return q.width >= vw * 0.65 && q.height >= vh * 0.35
                    && (dekat(q, r) || dekat(q, slot));
                });
                calon = calon.filter(function (el) {
                  return !calon.some(function (lain) { return lain !== el && el.contains(lain); });
                });
                // Hamparan kanvas pointer-events none (lapisan
                // kursor klien remote pada umumnya) tidak pernah
                // muncul di elementsFromPoint, jadi dulu tertinggal
                // di kotak asli dan kursornya meluber keluar kanvas
                // (video 1.0.49). Yang seukuran kanvas/ruangnya dan
                // menumpang di atasnya ikut dipaskan; kanvas lain
                // di halaman tidak disentuh.
                document.querySelectorAll('canvas').forEach(function (el) {
                  if (el === utama || el.contains(utama) || utama.contains(el)
                      || calon.indexOf(el) >= 0) return;
                  var q = el.getBoundingClientRect();
                  if (q.width < vw * 0.65 || q.height < vh * 0.35) return;
                  if (!dekat(q, r) && !dekat(q, slot)) return;
                  if (Math.abs(q.height - r.height) > 24
                      && Math.abs(q.height - slotH) > 24) return;
                  var st = getComputedStyle(el);
                  if (st.pointerEvents !== 'none' || st.visibility === 'hidden'
                      || st.display === 'none') return;
                  calon.push(el);
                });
                var sasaran = [utama].concat(calon);
                var lapis = sasaran.map(function (el) {
                  return { el: el, css: el.style.cssText };
                });
                var kini = { left: tujuan.left, top: tujuan.top,
                             width: tujuan.width, height: tujuan.height };
                function pasang() {
                  sasaran.forEach(function (el) {
                    var st = el.style;
                    [['position','fixed'], ['left', kini.left + 'px'],
                     ['top', kini.top + 'px'], ['right','auto'], ['bottom','auto'],
                     ['width', kini.width + 'px'], ['height', kini.height + 'px'],
                     ['min-width','0'], ['min-height','0'],
                     ['max-width','none'], ['max-height','none'],
                     ['margin','0'], ['padding','0'], ['border','0'],
                     ['box-sizing','border-box'], ['transform','none'],
                     ['clip-path','none'], ['object-fit','fill'],
                     ['aspect-ratio','auto']].forEach(function (kv) {
                      st.setProperty(kv[0], kv[1], 'important');
                    });
                  });
                }
                pasang();
                // Induk ber-transform membuat fixed menempel ke induk
                // itu, bukan layar: ukur hasil nyata lalu koreksi,
                // supaya kotak akhir persis tujuan di layar.
                for (var k = 0; k < 2; k++) {
                  var q2 = utama.getBoundingClientRect();
                  if (Math.abs(q2.left - tujuan.left) <= 1
                      && Math.abs(q2.top - tujuan.top) <= 1
                      && Math.abs(q2.width - tujuan.width) <= 1
                      && Math.abs(q2.height - tujuan.height) <= 1) break;
                  if (!q2.width || !q2.height) break;
                  kini.width *= tujuan.width / q2.width;
                  kini.height *= tujuan.height / q2.height;
                  kini.left += tujuan.left - q2.left;
                  kini.top += tujuan.top - q2.top;
                  pasang();
                }
                window.__zevuFit = { utama: utama, lapis: lapis,
                                     tujuan: tujuan, skala: skala, vhAwal: vh,
                                     asal: { left: r.left, top: r.top,
                                             width: r.width, height: asalH } };
                window.__zevuFit.tanda = tandaKlien(utama);
                samarkan(window.__zevuFit); pasangSentuh(); mulaiJaga();
                var tumpukSentuh = document.elementsFromPoint(
                  tujuan.left + tujuan.width / 2, tujuan.top + tujuan.height / 2);
                window.__zevuFit.sentuh = null;
                for (var si = 0; si < tumpukSentuh.length && !window.__zevuFit.sentuh; si++)
                  lapis.forEach(function (z) {
                    if (z.el === tumpukSentuh[si]) window.__zevuFit.sentuh = z.el; });
                if (!window.__zevuFit.sentuh) window.__zevuFit.sentuh = utama;
                laporKanvas(window.__zevuFit);
                return JSON.stringify({ mode: 'utuh', berubah: true, skala: skala,
                  lapis: sasaran.length, slotH: slotH, asalH: r.height,
                  w: tujuan.width, h: tujuan.height });
                }
                window.__zevuFitKerja = kerja;
                return kerja('__MODE__');
              } catch (e) { return null; }
            })()
        """

        // Sesi Browser rapat (QC HP Owner 28 Des 2026 jam 7:43 dan
        // 7:46 malam WIB, video 53a69a71 + ef42f031): pratinjau
        // browser akun Muse mulai jauh di bawah bar rute -- kepala
        // kartu tiga tingkat (judul, status, baris tombol), bar tab
        // longgar, lalu celah hitam letterbox sebelum jendela remote
        // tampil, dan ruang kosong besar di kanan judul. Kartu itu UI
        // halaman Muse di dalam WebView, bukan native, jadi yang
        // dirapatkan injeksi CSS/JS generik berbasis teks ini:
        // pasangan tombol Hentikan + Kontrol browser dicari, kepala
        // kartunya dibuat dua baris rapat (baris 1 judul "Sesi
        // Browser" + status pendek sebaris, baris 2 Hentikan, Kontrol,
        // tutup, panah), bar tab diringkas, dan wadah kanvas diberi
        // seluruh tinggi layar yang tersisa supaya jendela remote
        // naik full layar. "Kontrol browser" dipendekkan "Kontrol",
        // judul dibetulkan Title Case "Sesi Browser". Universal:
        // semua akun dan mode termasuk akun yang belum ditambahkan,
        // karena yang dikenali teks tombolnya, bukan nama akun/URL.
        // PILIHAN AMAN SOAL KETUKAN KANVAS: tidak ada position fixed,
        // transform, atau ukuran eksplisit pada elemen kanvas/video/
        // iframe dan lapisan inputnya -- elemen itu tidak disentuh
        // sama sekali, jadi rect tampil, kotak asli, dan pemetaan
        // ketukan Kanvas Utuh (KANVAS_FIT_SCRIPT, yang memang tidak
        // pernah menyentuh induk) tetap sepakat; wadah yang membesar
        // cuma mengubah slot yang diukur ulang fit itu, dan perubahan
        // kotak induk memang sudah jadi pemicu ukur-ulang fitBasi.
        // Yang diubah hanya margin/padding/flex kartu, kepala, baris
        // tombol, bar tab, dan rantai wadah di atas kanvas, semua
        // dalam aliran normal halaman. Tidak ada simpul DOM yang
        // disisipkan/dihapus (React pemilik DOM-nya), hanya teks
        // tombol/judul diganti di simpul teks yang sama. Hentikan,
        // tutup, dan modal tidak disentuh handler/pointer-events-nya.
        // Tinggi penuh hanya kalau kartu memang panel layar penuh;
        // kartu pratinjau kecil di aliran chat cuma dirapatkan
        // kepalanya. Kartu hilang = semua style dipulihkan persis
        // dari cssText aslinya.
        // KEGAGALAN 1.0.63 (video HP Owner 310163a2, kartu tidak
        // berubah sama sekali): pindai lama menolak diam-diam di
        // banyak gerbang berurutan SEBELUM ganti teks sempat jalan
        // -- judul dicari di dalam leluhur bersama kedua tombol
        // (bisa kartu utuh), lalu kepala=leluhur itu dan guard
        // tinggi kepala >45% layar menolak; judul tidak cocok pola
        // jangkar lama juga menolak; lebar kepala <50% layar juga;
        // tombol harus teks persis; leluhur bersama dibatasi 8
        // tingkat. Sekarang: "Kontrol" diganti paling dulu tanpa
        // syarat layout, tombol dikenali persis/contains/span
        // anak/aria-label, judul/status opsional pola contains,
        // tidak ada guard tinggi/lebar kepala, dan tiap tahap
        // layout (kartu, header, tombol, wadah kanvas, tab) jalan
        // sendiri-sendiri -- satu tahap gagal tidak menggagalkan
        // tahap lain. Header blok terpisah, satu kepala, tombol
        // beda induk, sampai tombol beda blok langsung di kartu
        // (grid) semuanya dirapatkan dua baris. Uji varian DOM:
        // tests/sesi-browser-dom.mjs.
        private const val SESI_BROWSER_SCRIPT = """
            (() => {
              try {
                if (window.top !== window) return;
                if (window.__zevuSesiBrowser) { window.__zevuSesiBrowser(); return; }
                var asli = new WeakMap();
                var disentuh = [];
                // Pasangan tombol yang sedang dijaga + keadaan panel
                // penuhnya. Pengamat berhenti memindai sesudah
                // pasangan ketemu (lihat aturPengamat di bawah).
                var pasanganAktif = null;
                var panelAktif = false;
                var pengamat = null;
                function teks(el) {
                  return ((el && el.textContent) || '').replace(/\s+/g, ' ').trim();
                }
                function pasang(el, pasangan) {
                  if (!el || !el.style) return;
                  if (!asli.has(el)) asli.set(el, el.style.cssText);
                  if (disentuh.indexOf(el) < 0) disentuh.push(el);
                  pasangan.forEach(function (kv) {
                    if (el.style.getPropertyValue(kv[0]) !== kv[1]
                        || el.style.getPropertyPriority(kv[0]) !== 'important')
                      el.style.setProperty(kv[0], kv[1], 'important');
                  });
                }
                function pulihkanSemua() {
                  disentuh.forEach(function (el) {
                    if (asli.has(el)) {
                      try { el.style.cssText = asli.get(el); } catch (e) {}
                      asli.delete(el);
                    }
                  });
                  disentuh = [];
                }
                function sumberLabel(el) {
                  var s = [teks(el)];
                  ['aria-label', 'title'].forEach(function (nama) {
                    var v = el.getAttribute && el.getAttribute(nama);
                    if (v) s.push(v.replace(/\s+/g, ' ').trim());
                  });
                  return s;
                }
                function simpulTeks(el) {
                  var hasil = [];
                  var jalan = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
                  var n;
                  while ((n = jalan.nextNode())) hasil.push(n);
                  return hasil;
                }
                // Pendekkan "Kontrol browser" -> "Kontrol" TANPA syarat
                // layout apa pun: ini jalan paling dulu, bentuk DOM
                // kartu seperti apa pun. Teks bisa utuh satu simpul,
                // bersarang di span, terbelah antar-span, atau hanya
                // ada di aria-label/title tombol ikon.
                function pendekkan(el) {
                  ['aria-label', 'title'].forEach(function (nama) {
                    var v = el.getAttribute && el.getAttribute(nama);
                    if (!v) return;
                    var baru = v.replace(/Kontrol\s+browser/i, 'Ambil Kontrol')
                      .replace(/Control\s+browser/i, 'Take Control')
                      .replace(/^Kontrol$/i, 'Ambil Kontrol').replace(/^Ambil\s+Alih$/i, 'Ambil Kontrol')
                      .replace(/^Control$/i, 'Take Control');
                    if (baru !== v) el.setAttribute(nama, baru);
                  });
                  var simpul = simpulTeks(el);
                  var kena = false;
                  simpul.forEach(function (n) {
                    if (/Kontrol\s+browser/i.test(n.nodeValue) || /^\s*Ambil\s+Alih\s*$/i.test(n.nodeValue)) {
                      n.nodeValue = n.nodeValue.replace(/Kontrol\s+browser/i, 'Ambil Kontrol').replace(/^\s*(Kontrol|Ambil\s+Alih)\s*$/i, 'Ambil Kontrol');
                      kena = true;
                    } else if (/Control\s+browser/i.test(n.nodeValue)) {
                      n.nodeValue = n.nodeValue.replace(/Control\s+browser/i, 'Take Control').replace(/^\s*Control\s*$/i, 'Take Control');
                      kena = true;
                    }
                  });
                  if (kena) return;
                  // Teks terbelah antar-span/simpul, termasuk
                  // terbelah di tengah kata: cari frasa di gabungan
                  // simpul teks, tulis ulang di simpul awalnya.
                  var gabungan = simpul.map(function (n) { return n.nodeValue; }).join('');
                  var cocok = gabungan.match(/(Kontrol|Control)\s+browser/i);
                  if (!cocok) return;
                  var ganti = /control/i.test(cocok[1]) ? 'Take Control' : 'Ambil Kontrol';
                  var mulai = cocok.index, selesai = mulai + cocok[0].length;
                  var posisi = 0;
                  simpul.forEach(function (n) {
                    var awal = posisi, akhir = posisi + n.nodeValue.length;
                    posisi = akhir;
                    if (akhir <= mulai || awal >= selesai) return;
                    var sebelum = awal < mulai ? n.nodeValue.slice(0, mulai - awal) : '';
                    var sesudah = akhir > selesai ? n.nodeValue.slice(selesai - awal) : '';
                    n.nodeValue = sebelum + (awal <= mulai ? ganti : '') + sesudah;
                  });
                }
                function gantiTeks(el, pola, ganti, sekali) {
                  if (!el) return;
                  var simpul = simpulTeks(el);
                  for (var i = 0; i < simpul.length; i++) {
                    if (!simpul[i].nodeValue.trim()) continue;
                    if (pola.test(simpul[i].nodeValue)) {
                      simpul[i].nodeValue = simpul[i].nodeValue.replace(pola, ganti);
                      if (sekali) break;
                    }
                  }
                }
                function leluhurBersama(a, b) {
                  if (!a) return b ? b.parentElement : null;
                  if (!b) return a.parentElement;
                  var rantai = [];
                  for (var el = a; el; el = el.parentElement) rantai.push(el);
                  for (var el2 = b; el2; el2 = el2.parentElement)
                    if (rantai.indexOf(el2) >= 0) return el2;
                  return null;
                }
                function kedalaman(el) {
                  var d = 0;
                  for (var e = el; e && e.parentElement; e = e.parentElement) d++;
                  return d;
                }
                function kotak(el) {
                  try { return el.getBoundingClientRect(); }
                  catch (e) { return { width: 0, height: 0, top: 0, left: 0 }; }
                }
                function posisi(el) {
                  var sebaris = el.style && el.style.getPropertyValue('position');
                  if (sebaris) return sebaris;
                  try {
                    return (window.getComputedStyle
                      ? getComputedStyle(el).position : '') || '';
                  } catch (e) { return ''; }
                }
                // Permukaan remote = kanvas/video/iframe TERBESAR di
                // kartu, bukan yang pertama ketemu (ikon video kecil
                // tidak boleh jadi penentu panel penuh).
                function permukaanTerbesar(wadah) {
                  if (!wadah) return null;
                  var daftar = wadah.querySelectorAll('canvas,video,iframe');
                  var terbaik = null, luas = -1;
                  for (var i = 0; i < daftar.length; i++) {
                    var k = kotak(daftar[i]);
                    if (k.width * k.height > luas) {
                      luas = k.width * k.height; terbaik = daftar[i];
                    }
                  }
                  return terbaik;
                }
                // Kenali tombol dari teks/aria-label/title: persis
                // maupun contains (ikon + teks, span anak). Pasangan
                // dipilih yang leluhur bersamanya paling dekat, jadi
                // tombol serupa di tempat lain tidak ikut tertangkap.
                function cariPasangan() {
                  var daftar = document.querySelectorAll('button,[role="button"]');
                  var calonH = [], calonK = [];
                  for (var i = 0; i < daftar.length; i++) {
                    var el = daftar[i];
                    var sumber = sumberLabel(el);
                    var skorH = null, skorK = null;
                    sumber.forEach(function (s) {
                      if (/^(Hentikan|Stop)$/i.test(s)) skorH = 0;
                      else if (/(^|[^A-Za-z])(Hentikan|Stop)([^A-Za-z]|$)/i.test(s)
                          && skorH === null) skorH = 2;
                      if (/(Kontrol|Control)\s+browser/i.test(s)) skorK = 0;
                      else if (/^(Ambil Kontrol|Ambil Alih|Serahkan Kembali|Take Control|Release Control|Kontrol|Control)$/i.test(s) && skorK === null) skorK = 1;
                    });
                    if (skorH !== null) calonH.push({ el: el, skor: skorH });
                    if (skorK !== null) calonK.push({ el: el, skor: skorK });
                  }
                  var terbaik = null;
                  calonH.forEach(function (h) {
                    calonK.forEach(function (k) {
                      if (h.el === k.el) return;
                      var bersama = leluhurBersama(h.el, k.el);
                      if (!bersama) return;
                      var jarak = (kedalaman(h.el) - kedalaman(bersama))
                        + (kedalaman(k.el) - kedalaman(bersama));
                      var nilai = jarak * 10 + h.skor + k.skor;
                      if (!terbaik || nilai < terbaik.nilai)
                        terbaik = { henti: h.el, kontrol: k.el, nilai: nilai };
                    });
                  });
                  if (terbaik) return terbaik;
                  return {
                    henti: calonH.length ? calonH[0].el : null,
                    kontrol: calonK.length ? calonK[0].el : null
                  };
                }
                // Judul/status hanya pelengkap, bukan syarat: pola
                // contains longgar, elemen terkecil yang cocok.
                function cariTeksKecil(wadah, pola) {
                  if (!wadah) return null;
                  var terbaik = null;
                  var semua = wadah.querySelectorAll('*');
                  for (var i = 0; i < semua.length; i++) {
                    var el = semua[i];
                    if (el.querySelector('button,[role="button"],canvas,video,iframe'))
                      continue;
                    var t = teks(el);
                    if (!t || t.length > 90 || !pola.test(t)) continue;
                    if (!terbaik || t.length < teks(terbaik).length
                        || (t.length === teks(terbaik).length
                            && kedalaman(el) > kedalaman(terbaik))) terbaik = el;
                  }
                  return terbaik;
                }
                // Blok = potongan kartu yang memuat el: naik sampai
                // tepat di bawah kartu, atau berhenti sebelum wadah
                // yang memuat permukaan remote. Tidak ada syarat
                // tinggi/lebar blok di sini.
                function blokDari(el, kartu, permukaan) {
                  if (!el) return null;
                  var cur = el;
                  while (cur.parentElement && cur.parentElement !== kartu
                      && cur.parentElement !== document.body
                      && cur.parentElement !== document.documentElement) {
                    var induk = cur.parentElement;
                    if (permukaan && induk !== kartu && induk.contains(permukaan)) break;
                    if (kartu && induk !== kartu && !kartu.contains(induk)) break;
                    cur = induk;
                  }
                  return cur;
                }
                function anakLangsung(induk, el) {
                  var cur = el;
                  while (cur && cur.parentElement && cur.parentElement !== induk)
                    cur = cur.parentElement;
                  return cur;
                }
                function rapikanBaris(el, padding) {
                  pasang(el, [['display', 'flex'], ['flex-wrap', 'wrap'],
                    ['align-items', 'center'], ['justify-content', 'flex-start'],
                    ['column-gap', '8px'],
                    ['row-gap', '2px'], ['flex', '0 0 auto'], ['width', '100%'],
                    ['min-width', '0'], ['min-height', '0'], ['margin', '0'],
                    ['padding', padding], ['box-sizing', 'border-box']]);
                }
                // Pembungkus antara blok header dan judul/status
                // ikut dirapatkan: padding aslinya (mis. 16px) tidak
                // boleh menyisakan ruang kosong di dalam blok.
                function rantaiDalam(batas, el, lain) {
                  if (!batas || !el) return;
                  for (var cur = el.parentElement;
                       cur && cur !== batas && cur !== document.body;
                       cur = cur.parentElement) {
                    pasang(cur, [['display', 'flex'], ['flex-wrap', 'wrap'],
                      ['align-items', 'baseline'], ['column-gap', '8px'],
                      ['row-gap', '2px'], ['margin', '0'], ['padding', '0'],
                      ['min-width', '0'],
                      ['flex', (lain && cur.contains(lain))
                        ? '1 1 100%' : '0 1 auto']]);
                  }
                }
                function pindai() {
                  if (!document.body) return;
                  var pasangan;
                  try { pasangan = cariPasangan(); } catch (e) { return; }
                  var henti = pasangan.henti, kontrol = pasangan.kontrol;
                  if (!henti && !kontrol) {
                    // Kartu hilang: style dipulihkan persis, pengamat
                    // balik mencari di seluruh dokumen.
                    if (disentuh.length) pulihkanSemua();
                    pasanganAktif = null; panelAktif = false;
                    aturPengamat(null);
                    return;
                  }
                  // 1) Teks duluan, terpisah dari layout: kegagalan
                  // layout tidak boleh menggagalkan "Kontrol".
                  if (kontrol) try { pendekkan(kontrol); } catch (e) {}
                  var vw = innerWidth, vh = innerHeight;
                  if (!vw || !vh) return;
                  // 2) Kartu + permukaan remote: naik leluhur sampai
                  // ketemu yang lolos gerbang panel penuh ketat di
                  // bawah; kandidat longgar cuma disimpan buat
                  // lingkup pengamat, tidak pernah di-layout.
                  var kartu = null, permukaan = null, kandidat = null;
                  try {
                    var awal = kontrol || henti;
                    for (var el = awal.parentElement, langkah = 0;
                         el && el !== document.body
                           && el !== document.documentElement && langkah < 14;
                         el = el.parentElement, langkah++) {
                      if (henti && kontrol && !el.contains(henti)) continue;
                      var k = kotak(el);
                      var calon = permukaanTerbesar(el);
                      if (!kandidat && calon) kandidat = el;
                      if (!calon) continue;
                      var kp = kotak(calon);
                      if (k.width >= vw * 0.85 && k.height >= vh * 0.4
                          && kp.width >= vw * 0.65 && kp.height >= vh * 0.35) {
                        kartu = el; permukaan = calon; break;
                      }
                    }
                    if (!kartu) {
                      kartu = kandidat;
                      if (!kartu) {
                        var bersama0 = leluhurBersama(henti, kontrol);
                        kartu = (bersama0 && bersama0 !== document.body)
                          ? bersama0 : awal.parentElement;
                      }
                      permukaan = permukaanTerbesar(kartu);
                    }
                  } catch (e) {}
                  if (!kartu) return;
                  var kotakKartu = kotak(kartu);
                  var kotakPermukaan = permukaan ? kotak(permukaan)
                    : { width: 0, height: 0 };
                  // Gerbang panel penuh KETAT (1.0.65): layout hanya
                  // bila kartu >=85% lebar + >=40% tinggi layar,
                  // permukaan >=65% lebar + >=35% tinggi, dan
                  // Hentikan+Kontrol di kartu yang sama. Di luar
                  // itu NOL style layout -- kartu melayang kecil di
                  // aliran chat kembali persis asli Muse, hanya
                  // rename Kontrol yang jalan.
                  var panelPenuh = !!(henti && kontrol && permukaan
                    && kartu.contains(henti) && kartu.contains(kontrol)
                    && kotakKartu.width >= vw * 0.85
                    && kotakKartu.height >= vh * 0.4
                    && kotakKartu.top >= -vh * 0.1
                    && kotakKartu.top < vh * 0.55
                    && kotakPermukaan.width >= vw * 0.65
                    && kotakPermukaan.height >= vh * 0.35);
                  pasanganAktif = (henti && kontrol)
                    ? { henti: henti, kontrol: kontrol } : null;
                  panelAktif = panelPenuh;
                  aturPengamat(pasanganAktif ? kartu : null);
                  if (!panelPenuh) {
                    if (disentuh.length) pulihkanSemua();
                    return;
                  }
                  // 3) Judul/status opsional.
                  var judul = null, status = null;
                  try {
                    judul = cariTeksKecil(kartu,
                      /sesi browser|browser session|membuka halaman|opening page|menyiapkan pratinjau|preparing browser/i);
                    status = cariTeksKecil(kartu,
                      /mengerjakan|menghubungkan|berjalan|menunggu|working|connecting|running|waiting/i);
                    if (!judul && kartu.parentElement) {
                      var judulLuar = cariTeksKecil(kartu.parentElement,
                        /sesi browser|browser session|membuka halaman|opening page|menyiapkan pratinjau|preparing browser/i);
                      if (judulLuar && !kartu.contains(judulLuar)
                          && kotak(judulLuar).top <= kotak(kontrol || henti).top + 4)
                        judul = judulLuar;
                    }
                    if (status === judul) status = null;
                    if (judul && status && judul.contains(status)) status = null;
                    if (judul && status && status.contains(judul)) judul = null;
                  } catch (e) {}
                  var blokJudul = judul ? blokDari(judul, kartu, permukaan) : null;
                  var blokStatus = status ? blokDari(status, kartu, permukaan) : null;
                  var blokHenti = henti ? blokDari(henti, kartu, permukaan) : null;
                  var blokKontrol = kontrol ? blokDari(kontrol, kartu, permukaan) : null;
                  var bersama = leluhurBersama(henti, kontrol);
                  // Kepala tunggal: leluhur bersama kedua tombol yang
                  // tidak memuat permukaan (judul/status boleh di
                  // dalamnya, boleh juga blok terpisah di kartu).
                  var kepala = null;
                  if (bersama && bersama !== document.body && bersama !== kartu
                      && !(permukaan && bersama.contains(permukaan))) kepala = bersama;
                  if (!kepala && blokHenti && blokHenti === blokKontrol
                      && blokHenti !== kartu) kepala = blokHenti;
                  // Rantai wadah permukaan (permukaan sendiri dan
                  // lapisan inputnya tidak disentuh).
                  var rantai = [];
                  if (permukaan && kartu.contains(permukaan)) {
                    for (var el3 = permukaan.parentElement;
                         el3 && el3 !== kartu && kartu.contains(el3);
                         el3 = el3.parentElement) rantai.push(el3);
                  }
                  var rantaiTop = rantai.length ? rantai[rantai.length - 1]
                    : (permukaan && permukaan.parentElement === kartu ? permukaan : null);
                  // Bar tab + spacer kosong: anak kartu yang bukan
                  // blok header/rantai/tombol lain.
                  var blokHeader = [blokJudul, blokStatus, blokHenti, blokKontrol, kepala]
                    .filter(function (x) { return !!x; });
                  var tab = [], kosong = [];
                  try {
                    for (var c = 0; c < kartu.children.length; c++) {
                      var anak = kartu.children[c];
                      if (anak === rantaiTop || anak === permukaan) continue;
                      if (blokHeader.some(function (x) {
                        return x === anak || anak.contains(x) || x.contains(anak);
                      })) continue;
                      if (anak.tagName === 'BUTTON'
                          || anak.getAttribute('role') === 'button') continue;
                      if (permukaan && anak.contains(permukaan)) continue;
                      if (!teks(anak) && !anak.children.length) {
                        if (kotak(anak).height >= 8) kosong.push(anak);
                        continue;
                      }
                      if (teks(anak) && kotak(anak).height < 110
                          && !anak.querySelector('canvas,video,iframe'))
                        tab.push(anak);
                    }
                  } catch (e) {}
                  // Tombol lain di kepala (tutup, panah): sebelum
                  // permukaan, di luar rantai wadah, ukuran tombol.
                  // Tombol absolute/fixed TIDAK ikut diurut ulang:
                  // X melayang memang dipasang Muse di pojok, dan
                  // menggesernya lewat order/margin cuma merusak
                  // posisinya. Lebarnya dicatat buat padding-right
                  // header supaya judul/tombol tidak tertimpa X.
                  var lain = [], lebarMelayang = 0;
                  try {
                    var semuaTombol = kartu.querySelectorAll('button,[role="button"]');
                    for (var i = 0; i < semuaTombol.length; i++) {
                      var b = semuaTombol[i];
                      if (b === henti || b === kontrol) continue;
                      if (rantai.some(function (w) { return w.contains(b); })) continue;
                      if (tab.some(function (w) { return w.contains(b); })) continue;
                      if (permukaan && !(permukaan.compareDocumentPosition(b)
                          & Node.DOCUMENT_POSITION_PRECEDING)) continue;
                      var kb = kotak(b);
                      if (kb.height > 72 || kb.width > vw * 0.5) continue;
                      var pos = posisi(b);
                      if (pos === 'absolute' || pos === 'fixed') {
                        var labelB = sumberLabel(b).join(' ');
                        if (/^[×✕xX]$/.test(teks(b))
                            || /tutup|close/i.test(labelB))
                          lebarMelayang = Math.max(lebarMelayang,
                            Math.round(kb.width) || 36);
                        continue;
                      }
                      if (lain.length < 4) lain.push(b);
                    }
                  } catch (e) {}
                  // Tombol beda blok langsung di kartu (leluhur
                  // bersamanya kartu utuh): kartu jadi grid dua baris
                  // header + tab + wadah 1fr, hanya kalau semua anak
                  // kartu terklasifikasi. Selain itu flex kolom.
                  var pakaiGrid = false;
                  try {
                    if (panelPenuh && permukaan && blokHenti && blokKontrol
                        && blokHenti !== blokKontrol
                        && blokHenti.parentElement === kartu
                        && blokKontrol.parentElement === kartu) {
                      pakaiGrid = true;
                      for (var g = 0; g < kartu.children.length; g++) {
                        var anakG = kartu.children[g];
                        if (anakG === rantaiTop || anakG === permukaan) continue;
                        if (blokHeader.indexOf(anakG) >= 0) continue;
                        if (tab.indexOf(anakG) >= 0 || kosong.indexOf(anakG) >= 0)
                          continue;
                        if (lain.indexOf(anakG) >= 0) continue;
                        pakaiGrid = false; break;
                      }
                    }
                  } catch (e) { pakaiGrid = false; }
                  // 4) Kartu full layar.
                  try {
                    var gayaKartu = [['margin', '0'], ['padding', '0'],
                      ['width', '100%'], ['max-width', 'none'], ['border', '0'],
                      ['border-radius', '0'], ['box-sizing', 'border-box'],
                      ['min-height', '0']];
                    if (pakaiGrid) {
                      gayaKartu.push(['display', 'grid'],
                        ['grid-template-columns', 'auto auto 1fr auto auto'],
                        ['grid-template-rows', 'auto auto auto 1fr'],
                        ['align-content', 'stretch']);
                    } else {
                      gayaKartu.push(['display', 'flex'],
                        ['flex-direction', 'column'], ['flex-wrap', 'nowrap']);
                    }
                    if (panelPenuh) {
                      var tinggi = Math.round(vh - Math.max(0, kotakKartu.top));
                      gayaKartu.push(['height', tinggi + 'px'],
                        ['max-height', 'none'], ['flex', '1 1 auto']);
                    }
                    pasang(kartu, gayaKartu);
                  } catch (e) {}
                  // 5) Header dua baris: judul + status, lalu tombol.
                  try {
                    if (judul) {
                      pasang(judul, [['font-size', '16px'], ['line-height', '1.15'],
                        ['font-weight', '600'], ['margin', '0'], ['padding', '0'],
                        ['min-width', '0']]);
                      gantiTeks(judul, /Sesi browser/i, 'Sesi Browser');
                      gantiTeks(judul, /Browser session/i, 'Browser Session');
                    }
                    if (status) {
                      pasang(status, [['font-size', '13px'], ['line-height', '1.15'],
                        ['margin', '0'], ['padding', '0'], ['min-width', '0'],
                        ['white-space', 'nowrap'], ['overflow', 'hidden'],
                        ['text-overflow', 'ellipsis']]);
                      if (judul && teks(status).indexOf('·') < 0
                          && !/^·/.test(teks(status)))
                        gantiTeks(status, /^(\s*)/, '$1· ', true);
                    }
                    var kepalaIsiJudul = kepala && judul && kepala.contains(judul);
                    var kepalaIsiStatus = kepala && status && kepala.contains(status);
                    if (kepala && (kepalaIsiJudul || kepalaIsiStatus
                        || (!blokJudul && !blokStatus))) {
                      // Satu kepala: urutan flex yang membuat dua baris.
                      rapikanBaris(kepala, '0 12px 0');
                      pasang(kepala, [['order', '1']]);
                      if (pakaiGrid) pasang(kepala,
                        [['grid-row', '1'], ['grid-column', '1 / -1']]);
                      var anakJ = judul && kepalaIsiJudul
                        ? anakLangsung(kepala, judul) : null;
                      var anakS = status && kepalaIsiStatus
                        ? anakLangsung(kepala, status) : null;
                      if (anakJ && anakS && anakJ === anakS) {
                        pasang(anakJ, [['display', 'flex'], ['flex-wrap', 'wrap'],
                          ['align-items', 'baseline'], ['column-gap', '8px'],
                          ['row-gap', '2px'], ['flex', '1 1 100%'],
                          ['min-width', '0'], ['margin', '0'], ['padding', '0'],
                          ['order', '1']]);
                        pasang(status, [['flex', '1 1 120px']]);
                        rantaiDalam(anakJ, judul, status);
                      } else {
                        if (anakJ) pasang(anakJ, [['order', '1'],
                          ['flex', anakS ? '0 1 auto' : '1 1 100%'],
                          ['min-width', '0'], ['margin', '0'], ['padding', '0']]);
                        if (anakS) pasang(anakS, [['order', '2'],
                          ['flex', anakJ ? '1 1 120px' : '1 1 100%'],
                          ['min-width', '0'], ['margin', '0'], ['padding', '0']]);
                        if (anakJ) rantaiDalam(anakJ, judul, status);
                        if (anakS) rantaiDalam(anakS, status, judul);
                      }
                    } else {
                      // Blok judul/status terpisah dari baris tombol.
                      if (blokJudul && blokJudul !== kartu) {
                        rapikanBaris(blokJudul, '0 12px 0');
                        pasang(blokJudul, [['order', '1'],
                          ['align-items', 'baseline']]);
                        if (pakaiGrid) pasang(blokJudul, [['grid-row', '1'],
                          ['grid-column', (blokStatus && blokStatus !== blokJudul
                            && blokStatus.parentElement === kartu)
                            ? '1 / 3' : '1 / -1']]);
                        if (status && blokStatus === blokJudul)
                          pasang(status, [['flex', '1 1 120px']]);
                        rantaiDalam(blokJudul, judul, status);
                      }
                      if (blokStatus && blokStatus !== blokJudul
                          && blokStatus !== kartu) {
                        rapikanBaris(blokStatus, '0 12px 0');
                        pasang(blokStatus, [['order', '2']]);
                        if (pakaiGrid) pasang(blokStatus,
                          [['grid-row', '1'], ['grid-column', '3 / -1']]);
                        rantaiDalam(blokStatus, status, judul);
                      }
                      if (kepala) {
                        rapikanBaris(kepala, '0 12px 2px');
                        pasang(kepala, [['order', '3']]);
                      } else {
                        // Tombol beda blok: tiap blok baris rapat;
                        // di grid keduanya sebaris (baris 2).
                        if (blokHenti && blokHenti !== kartu) {
                          rapikanBaris(blokHenti, '0 4px 2px 12px');
                          pasang(blokHenti, [['order', '3'], ['width', 'auto']]);
                          if (pakaiGrid) pasang(blokHenti,
                            [['grid-row', '2'], ['grid-column', '1']]);
                        }
                        if (blokKontrol && blokKontrol !== kartu
                            && blokKontrol !== blokHenti) {
                          rapikanBaris(blokKontrol, '0 12px 2px 4px');
                          pasang(blokKontrol, [['order', '3'],
                            ['width', pakaiGrid ? '100%' : 'auto']]);
                          if (pakaiGrid) pasang(blokKontrol,
                            [['grid-row', '2'], ['grid-column', '2 / -1']]);
                        }
                      }
                    }
                  } catch (e) {}
                  // X melayang tidak digeser; header yang memberi
                  // ruang sebesar X di kanan supaya judul/status/
                  // tombol tidak tertimpa pojoknya.
                  try {
                    if (lebarMelayang > 0) {
                      // Baris judul yang diberi ruang (X di pojok
                      // atas), bukan baris tombol di bawahnya.
                      var targetPad = blokJudul || blokStatus || kepala
                        || blokKontrol || blokHenti;
                      if (targetPad && targetPad !== kartu)
                        pasang(targetPad, [['padding-right',
                          (12 + lebarMelayang + 8) + 'px']]);
                    }
                  } catch (e) {}
                  // 6) Tombol: Hentikan, Kontrol, tutup/panah kanan.
                  try {
                    var wadahAksi = kepala || blokKontrol || blokHenti;
                    var urutan = [];
                    if (henti) urutan.push({ b: henti, padding: '6px 10px 6px 0' });
                    if (kontrol) urutan.push({ b: kontrol, padding: '6px 10px' });
                    lain.forEach(function (b) {
                      urutan.push({ b: b, padding: '6px 10px', lain: true });
                    });
                    var dasarUrutan = (kepala && ((judul && kepala.contains(judul))
                      || (status && kepala.contains(status)))) ? 3 : 1;
                    var bungkusPer = urutan.map(function (item) {
                      if (!wadahAksi || !wadahAksi.contains(item.b)
                          || item.b.parentElement === wadahAksi) return null;
                      var bungkus = anakLangsung(wadahAksi, item.b);
                      return (bungkus && bungkus !== item.b) ? bungkus : null;
                    });
                    var kananSudah = false, lainKe = 0;
                    urutan.forEach(function (item, idx) {
                      var gaya = [['flex', '0 0 auto'], ['margin', '0'],
                        ['min-height', '32px'], ['min-width', '36px'],
                        ['font-size', '14px'], ['line-height', '1.2'],
                        ['white-space', 'nowrap'], ['padding', item.padding],
                        ['order', String(dasarUrutan + idx)]];
                      // 1.0.70 akar QC video f84f2804: lebar tetap tombol
                      // Muse + isi di tengah membuat Hentikan menjorok
                      // 108px dari kiri (judul 35px) dan pill biru
                      // 309px. Lebar pas isi + rata kiri membuang
                      // penyebabnya, bukan cuma justify barisnya.
                      gaya.push(['width', 'auto'], ['max-width', 'fit-content'],
                        ['justify-content', item.b === henti ? 'flex-start' : 'center']);
                      if (item.b === kontrol) gaya.push(['font-weight', '600'], ['font-size', '13px']);
                      if (item.lain && !kananSudah) {
                        gaya.push(['margin-left', 'auto']);
                        kananSudah = true;
                      }
                      pasang(item.b, gaya);
                      // Pembungkus tombol di dalam wadah aksi ikut
                      // diurutkan (tombol beda induk di satu kepala);
                      // pembungkus bersama semua tombol = baris aksi
                      // utuh selebar kepala.
                      var bungkus = bungkusPer[idx];
                      if (bungkus) {
                        var bersamaBungkus = bungkusPer.filter(function (x) {
                          return x === bungkus;
                        }).length > 1;
                        pasang(bungkus, [['display', 'flex'],
                          ['align-items', 'center'], ['justify-content', 'flex-start'],
                          ['gap', '8px'],
                          ['margin', '0'], ['padding', '0'],
                          ['min-width', '0'],
                          ['order', String(bersamaBungkus
                            ? dasarUrutan : dasarUrutan + idx)],
                          ['width', bersamaBungkus ? '100%' : 'auto'],
                          ['max-width', bersamaBungkus ? 'none' : 'fit-content'],
                          ['flex', bersamaBungkus ? '1 1 100%' : '0 0 auto']]);
                      }
                      if (pakaiGrid && item.lain
                          && item.b.parentElement === kartu) {
                        pasang(item.b, [['grid-row', '2'],
                          ['grid-column', String(4 + lainKe++)]]);
                      }
                    });
                  } catch (e) {}
                  // 7) Wadah kanvas mengisi sisa tinggi, permukaan
                  // tidak disentuh. Latar #000 + centering rantai
                  // lama DIBUANG (akar letterbox hitam): latar
                  // transparan, border 0, permukaan mulai dari atas
                  // (justify flex-start), bukan melayang di tengah
                  // bidang hitam.
                  try {
                    /* 1.0.66 sisa rasio remote diisi warna kartu
                       Muse sendiri (bukan hitam, bukan transparan
                       yang menembus latar gelap): pembatas hilang
                       tanpa motong/melarin gambar, ketukan tetap
                       presisi karena kotak kanvas tidak berubah. */
                    var warnaIsi = 'transparent';
                    for (var wi = kartu; wi; wi = wi.parentElement) {
                      var wb = '';
                      try { wb = getComputedStyle(wi).backgroundColor; } catch (e) {}
                      if (wb && wb !== 'transparent'
                          && wb !== 'rgba(0, 0, 0, 0)') { warnaIsi = wb; break; }
                    }
                    rantai.forEach(function (wadah, idx) {
                      var gayaWadah = [['display', 'flex'],
                        ['flex-direction', 'column'], ['flex', '1 1 auto'],
                        ['min-height', '0'], ['min-width', '0'],
                        ['width', '100%'], ['margin', '0'], ['padding', '0'],
                        ['border', '0'], ['border-radius', '0'],
                        ['box-sizing', 'border-box'],
                        ['background-color', warnaIsi], ['order', '5']];
                      if (idx === 0) gayaWadah.push(
                        ['align-items', 'center'],
                        ['justify-content', 'flex-start']);
                      pasang(wadah, gayaWadah);
                    });
                    if (rantaiTop && rantaiTop !== permukaan) {
                      pasang(rantaiTop, [['order', '5']]);
                      if (pakaiGrid) pasang(rantaiTop,
                        [['grid-row', '4'], ['grid-column', '1 / -1'],
                         ['height', '100%']]);
                    }
                  } catch (e) {}
                  // 7b) Titik kecil grip/kursor (QC 1.0.67 video
                  // e4647e93): pegangan seret 2x2 titik putih di
                  // tengah pembatas hitam + titik kursor hitam di
                  // halaman. Akarnya elemen overlay mungil tanpa
                  // teks (grip/handle/cursor/resize, latar
                  // radial-gradient titik, atau svg 4 lingkaran)
                  // yang melayang di atas permukaan remote.
                  // Elemen itu dibuang tampilannya (display none,
                  // dipulihkan persis saat kartu hilang), bukan
                  // ditimpa warna. Ikon/tombol berteks dan elemen
                  // besar tidak disentuh.
                  try {
                    var calonTitik = kartu.querySelectorAll('div,span,button,svg,i');
                    for (var ti = 0; ti < calonTitik.length; ti++) {
                      var tel = calonTitik[ti];
                      if (tel === henti || tel === kontrol) continue;
                      if (teks(tel)) continue;
                      var kt = kotak(tel);
                      if (kt.width < 4 || kt.height < 4
                          || kt.width > 34 || kt.height > 34) continue;
                      var namaT = ((tel.className && tel.className.baseVal !== undefined
                          ? tel.className.baseVal : tel.className) || '')
                        + ' ' + (tel.getAttribute('class') || '') + ' ' + (tel.id || '') + ' '
                        + (tel.getAttribute('aria-label') || '') + ' '
                        + (tel.getAttribute('title') || '');
                      var latarT = '';
                      try { latarT = getComputedStyle(tel).backgroundImage || ''; } catch (e) {}
                      var lingkaran = tel.querySelectorAll
                        ? tel.querySelectorAll('circle').length : 0;
                      var grip = /drag|grip|handle|cursor|resize|seret|pegangan/i.test(namaT)
                        || /radial-gradient/i.test(latarT)
                        || lingkaran === 4;
                      if (!grip) continue;
                      pasang(tel, [['display', 'none']]);
                    }
                  } catch (e) {}
                  // 8) Bar tab ringkas + spacer kosong dibuang tingginya.
                  try {
                    tab.forEach(function (bagian) {
                      pasang(bagian, [['display', 'flex'],
                        ['align-items', 'center'], ['gap', '6px'],
                        ['flex', '0 0 auto'], ['width', '100%'],
                        ['margin', '0'], ['padding', '2px 12px'],
                        ['border', '0'], ['background-color', 'transparent'],
                        ['box-sizing', 'border-box'], ['order', '4'],
                        ['overflow-x', 'auto'], ['overflow-y', 'hidden']]);
                      if (pakaiGrid) pasang(bagian,
                        [['grid-row', '3'], ['grid-column', '1 / -1']]);
                      for (var m = 0; m < bagian.children.length; m++)
                        pasang(bagian.children[m],
                          [['flex', '0 0 auto'], ['margin', '0']]);
                    });
                    kosong.forEach(function (spacer) {
                      if (pakaiGrid) pasang(spacer, [['display', 'none']]);
                      else pasang(spacer, [['flex', '0 0 0px'], ['height', '0'],
                        ['min-height', '0'], ['margin', '0'], ['padding', '0']]);
                    });
                  } catch (e) {}
                }
                window.__zevuSesiBrowser = pindai;
                var jadwal = null;
                function jadwalkan() {
                  if (jadwal) return;
                  jadwal = setTimeout(function () { jadwal = null; pindai(); }, 120);
                }
                // Pengamat childList SAJA (characterData + pindai
                // berkala 1500 ms lama dibuang: streaming chat
                // memicu mutasi teks terus-menerus dan pindai
                // berkala membakar main thread selamanya).
                // Sesudah pasangan tombol ketemu pengamat berhenti
                // memindai dan lingkupnya menyempit ke kartu:
                // callback-nya cuma cek pasangan masih di dokumen;
                // pindai jalan lagi hanya kalau node tombol
                // diganti/hilang, atau kartu kecil berubah isi
                // (mungkin membesar jadi panel penuh). Resize/
                // orientasi/visualViewport tetap memicu pindai
                // karena gerbang panel bergantung ukuran layar.
                function aturPengamat(kartu) {
                  try {
                    if (!pengamat) pengamat = new MutationObserver(function (muts) {
                      /* 1.0.66 akar regresi Kontrol: React menulis
                         ulang teks tombol (characterData) sesudah
                         rename, pengamat childList-saja 1.0.65 tidak
                         melihatnya dan panel aktif berhenti memindai.
                         Sekarang characterData diawasi, tapi pindai
                         hanya bila teks berubah jadi Kontrol browser
                         lagi atau panel belum penuh. */
                      var teksBalik = false;
                      for (var i = 0; i < muts.length; i++) {
                        var m = muts[i];
                        if (m.type === 'characterData' && m.target
                            && /(Kontrol|Control)\s+browser/i.test(m.target.nodeValue || ''))
                          teksBalik = true;
                      }
                      if (pasanganAktif
                          && document.contains(pasanganAktif.henti)
                          && document.contains(pasanganAktif.kontrol)) {
                        if (!panelAktif || teksBalik) jadwalkan();
                        return;
                      }
                      pasanganAktif = null; panelAktif = false;
                      aturPengamat(null);
                      jadwalkan();
                    });
                    pengamat.disconnect();
                    var lingkup = kartu
                      ? (kartu.parentElement || kartu)
                      : document.documentElement;
                    if (lingkup) pengamat.observe(lingkup,
                      { childList: true, characterData: true, subtree: true });
                  } catch (e) {}
                }
                /* Kanvas remote bisa membesar tanpa mutasi DOM
                   (resize sesi di sisi Muse): cek murah 1 dtk
                   hanya teks tombol + keadaan panel, pindai penuh
                   hanya bila perlu. */
                setInterval(function () {
                  try {
                    if (!pasanganAktif) return;
                    if (!panelAktif
                        || /(Kontrol|Control)\s+browser/i.test(teks(pasanganAktif.kontrol)))
                      jadwalkan();
                  } catch (e) {}
                }, 1000);
                aturPengamat(null);
                addEventListener('resize', jadwalkan);
                addEventListener('orientationchange', jadwalkan);
                if (window.visualViewport)
                  visualViewport.addEventListener('resize', jadwalkan);
                pindai();
              } catch (e) {}
            })();
        """

        // Penjaga fokus, dipasang di SEMUA frame (document-start) plus
        // onPageFinished sebagai cadangan. Yang ditahan HANYA editable
        // yang tidak kelihatan mata (mungil, tembus pandang, di luar
        // layar, ter-clip) dan bukan kolom akun/OTP; kolom chat, login,
        // pencarian, dan OTP yang kelihatan tidak disentuh sama sekali.
        // Ragu = biarkan. Blur sinkron di focusin, jadi IME belum sempat
        // naik; tidak ada handler sentuh, scrolling tidak diutak-atik.
        private const val KEYBOARD_GUARD_SCRIPT = """
            (() => {
              try {
                if (window.__zevuKbGuard) return;
                window.__zevuKbGuard = true;
                var lastHidden = null;
                function allowed() {
                  try {
                    if (window.__zevuKbBridge && window.__zevuKbBridge.allowed)
                      return !!window.__zevuKbBridge.allowed();
                  } catch (e) {}
                  return !!window.__zevuKbAllowed;
                }
                function editable(el) {
                  if (!el || !el.tagName) return false;
                  if (el.tagName === 'TEXTAREA') return !el.disabled && !el.readOnly;
                  if (el.tagName === 'INPUT') {
                    var ty = (el.getAttribute('type') || 'text').toLowerCase();
                    return ['text','search','email','password','tel','url','number',''].indexOf(ty) >= 0
                      && !el.disabled && !el.readOnly;
                  }
                  return !!el.isContentEditable;
                }
                function akunAtauOtp(el) {
                  var ty = (el.getAttribute && el.getAttribute('type') || '').toLowerCase();
                  if (ty === 'password' || ty === 'email') return true;
                  var hint = [el.id, el.name,
                    el.getAttribute && el.getAttribute('autocomplete'),
                    el.getAttribute && el.getAttribute('aria-label'),
                    el.getAttribute && el.getAttribute('placeholder')]
                    .join(' ').toLowerCase();
                  if (/(otp|one-time|verification|verifikasi|kode|password|e-mail|email|username|telepon|phone)/.test(hint)) return true;
                  var mode = (el.getAttribute && el.getAttribute('inputmode') || '').toLowerCase();
                  var max = parseInt(el.getAttribute && el.getAttribute('maxlength'), 10);
                  return mode === 'numeric' && max > 0 && max <= 10;
                }
                function tembusPandang(c) {
                  return !c || c === 'transparent' || /^rgba\(\s*\d+\s*,\s*\d+\s*,\s*\d+\s*,\s*0(\.0+)?\s*\)$/.test(c);
                }
                function tersembunyi(el) {
                  if (akunAtauOtp(el)) return false;
                  var cs = getComputedStyle(el);
                  if (cs.display === 'none' || cs.visibility === 'hidden' || cs.visibility === 'collapse') return true;
                  var r = el.getBoundingClientRect();
                  if (r.width <= 2 || r.height <= 2) return true;
                  if (r.width <= 8 && r.height <= 8) return true;
                  if (r.right <= 0 || r.bottom <= 0 || r.left >= innerWidth) return true;
                  if (r.top >= innerHeight + 400) return true;
                  var n = el, langkah = 0;
                  while (n && n.nodeType === 1 && langkah < 8) {
                    if (parseFloat(getComputedStyle(n).opacity) <= 0.01) return true;
                    n = n.parentElement; langkah++;
                  }
                  if (/rect\(0px, 0px, 0px, 0px\)|rect\(0, 0, 0, 0\)/.test(cs.clip || '')) return true;
                  var cp = /inset\(\s*([0-9.]+)%/.exec(cs.clipPath || '');
                  if (cp && parseFloat(cp[1]) >= 50) return true;
                  if (parseFloat(cs.fontSize) <= 1) return true;
                  if (tembusPandang(cs.color) && tembusPandang(cs.caretColor)) return true;
                  return false;
                }
                window.__zevuKbHidden = tersembunyi;
                document.addEventListener('focusin', function (e) {
                  try {
                    var el = (e.composedPath && e.composedPath()[0]) || e.target;
                    if (!editable(el) || !tersembunyi(el)) return;
                    lastHidden = el;
                    if (allowed()) return;
                    el.blur();
                    setTimeout(function () {
                      if (document.activeElement === el && !allowed()) el.blur();
                    }, 0);
                  } catch (err) {}
                }, true);
                window.__zevuKbFocus = function () {
                  var el = (lastHidden && document.contains(lastHidden)) ? lastHidden : null;
                  if (!el) {
                    var c = document.querySelectorAll('textarea, input, [contenteditable]');
                    for (var i = 0; i < c.length; i++)
                      if (editable(c[i]) && tersembunyi(c[i])) { el = c[i]; break; }
                  }
                  if (!el) return false;
                  lastHidden = el;
                  try { el.focus({ preventScroll: true }); } catch (e) { el.focus(); }
                  return document.activeElement === el;
                };
                window.__zevuKbBlur = function () {
                  var a = document.activeElement;
                  if (a && a.blur) a.blur();
                  return true;
                };
              } catch (e) {}
            })();
        """

        private const val QUOTA_HOOK_INIT_SCRIPT = """
            (() => {
              try {
                if (location.protocol !== 'https:') return;
                if (window !== window.top) return;
                if (window.__maamNetHooked) return;
                window.__maamNetHooked = true;
                const initHost = (location.hostname || '').toLowerCase();
                const isPrimaryHost = initHost === 'muse.ai' || initHost.endsWith('.muse.ai') || initHost === 'app.hark.com' || initHost.endsWith('.hark.com') || initHost === 'cue.im' || initHost.endsWith('.cue.im') || initHost === 'manus.im' || initHost.endsWith('.manus.im') || initHost === 'doubao.com' || initHost.endsWith('.doubao.com');
                const setQuota = (text, pct) => {
                  if (!text) return;
                  const cleanPct = typeof pct === 'number' && Number.isFinite(pct)
                    ? Math.max(0, Math.min(100, Math.round(pct)))
                    : null;
                  const obj = { text: String(text).slice(0, 48), pct: cleanPct };
                  window.__maamQuota = obj;
                  try { localStorage.setItem('__maam_cached_quota__', JSON.stringify(obj)); } catch (_) {}
                };
                const saveDetail = (detail) => {
                  if (!detail || !detail.planLabel) return;
                  window.__maamQuotaDetail = detail;
                  try { localStorage.setItem('__maam_cached_quota_detail_v2__', JSON.stringify(detail)); } catch (_) {}
                  const rem = typeof detail.planUsedPercent === 'number'
                    ? Math.max(0, Math.min(100, 100 - detail.planUsedPercent))
                    : null;
                  setQuota(detail.planValue || detail.planLabel, rem);
                };
                const formatHarkReset = (iso) => {
                  if (!iso || typeof iso !== 'string') return null;
                  const d = new Date(iso);
                  if (Number.isNaN(d.getTime())) return null;
                  const pad = (n) => String(n).padStart(2, '0');
                  const hhmm = pad(d.getHours()) + ':' + pad(d.getMinutes());
                  const now = new Date();
                  const todayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
                  const targetStart = new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
                  const diffDays = Math.round((targetStart - todayStart) / 86400000);
                  if (diffDays === 0) return 'Hari ini ' + hhmm + ' reset';
                  if (diffDays === 1) return 'Besok ' + hhmm + ' reset';
                  if (d.getFullYear() === now.getFullYear()) {
                    return (d.getMonth() + 1) + 'Bulanan' + d.getDate() + 'hari ' + hhmm + ' reset';
                  }
                  return d.getFullYear() + 'tahun' + (d.getMonth() + 1) + 'Bulanan' + d.getDate() + 'hari ' + hhmm + ' reset';
                };
                const mapHarkSub = (node) => {
                  if (!(location.hostname || '').toLowerCase().endsWith('hark.com')) return null;
                  if (!node || typeof node !== 'object') return null;
                  const meters = (node.meters && typeof node.meters === 'object' ? (node.meters.harkTokens || node.meters) : null)
                    || (node.harkTokens && typeof node.harkTokens === 'object' ? node.harkTokens : null)
                    || (('dailyLimit' in node || 'poolLimit' in node) ? node : null);
                  if (meters && typeof meters === 'object' && (typeof meters.dailyLimit === 'number' || typeof meters.poolLimit === 'number')) {
                    const rawPlan = (node.plan && typeof node.plan === 'object' && typeof node.plan.name === 'string' && node.plan.name.trim())
                      || (typeof node.planName === 'string' && node.planName.trim())
                      || (typeof node.plan === 'string' && node.plan.trim())
                      || '';
                    const shortPlan = rawPlan.replace(/^hark\s+/i, '').trim();
                    const hasDaily = typeof meters.dailyLimit === 'number' && meters.dailyLimit > 0 && typeof meters.dailyUsed === 'number';
                    const hasMonthly = typeof meters.poolLimit === 'number' && meters.poolLimit > 0 && typeof meters.poolUsed === 'number';
                    if (hasDaily || hasMonthly) {
                      const dailyPct = hasDaily ? Math.max(0, Math.min(100, Math.round((meters.dailyUsed / meters.dailyLimit) * 100))) : null;
                      const monthlyPct = hasMonthly ? Math.max(0, Math.min(100, Math.round((meters.poolUsed / meters.poolLimit) * 100))) : null;
                      if (hasDaily) {
                        return {
                          planLabel: shortPlan ? (shortPlan + ' · Harian') : 'Batas Harian',
                          planValue: 'Terpakai ' + dailyPct + '%',
                          planSubtext: formatHarkReset(meters.dailyResetsAt),
                          planUsedPercent: dailyPct,
                          extraLabel: hasMonthly ? 'Batas Bulanan' : null,
                          extraValue: hasMonthly ? ('Terpakai ' + monthlyPct + '%') : null,
                          extraSubtext: hasMonthly ? formatHarkReset(meters.poolResetsAt) : null,
                          extraUsedPercent: monthlyPct
                        };
                      }
                      return {
                        planLabel: shortPlan ? (shortPlan + ' · Bulanan') : 'Batas Bulanan',
                        planValue: 'Terpakai ' + monthlyPct + '%',
                        planSubtext: formatHarkReset(meters.poolResetsAt),
                        planUsedPercent: monthlyPct,
                        extraLabel: null,
                        extraValue: null,
                        extraSubtext: null,
                        extraUsedPercent: null
                      };
                    }
                  }
                  const u = node.usage || node.billing || node.credits || node.subscription || node;
                  if (!u || typeof u !== 'object' || 'page' in u || 'items' in u || 'messages' in u) return null;
                  const rem = u.remaining ?? u.remaining_credits ?? u.remainingCredits ?? u.credits_remaining ?? u.creditsRemaining ?? u.balance ?? u.creditBalance ?? u.left;
                  const tot = u.total ?? u.limit ?? u.total_credits ?? u.totalCredits ?? u.max ?? u.allowance;
                  const used = u.used ?? u.used_credits ?? u.usedCredits ?? u.consumed;
                  const planName = u.plan_name || u.planName || u.plan || node.plan_name || node.planName || node.plan || (typeof node.tier === 'string' ? node.tier : null) || (typeof u.name === 'string' ? u.name : null) || 'Kuota Hark';
                  if (typeof rem === 'number' || typeof used === 'number') {
                    let usedPct = null;
                    let planVal = '';
                    if (typeof tot === 'number' && tot > 0) {
                      const actualUsed = typeof used === 'number' ? used : (tot - (typeof rem === 'number' ? rem : 0));
                      usedPct = Math.max(0, Math.min(100, Math.round((actualUsed / tot) * 100)));
                      planVal = 'Terpakai ' + usedPct + '%';
                    } else if (typeof rem === 'number') {
                      planVal = 'Sisa ' + rem;
                    }
                    const resetsAt = u.resets_at ?? u.resetsAt;
                    return {
                      planLabel: String(planName),
                      planValue: planVal,
                      planSubtext: resetsAt ? ('Tanggal ' + new Date(resetsAt).toLocaleDateString() + ' reset') : (u.period ? ('Siklus: ' + u.period) : null),
                      planUsedPercent: usedPct,
                      extraLabel: null,
                      extraValue: null,
                      extraSubtext: null,
                      extraUsedPercent: null
                    };
                  }
                  return null;
                };
                const mapSub = (node) => {
                  if (!node || typeof node !== 'object') return null;
                  const harkRes = mapHarkSub(node);
                  if (harkRes) return harkRes;
                  const s = (node.subscription && typeof node.subscription === 'object' && node.subscription.usage)
                    ? node.subscription
                    : node;
                  const u = s.usage;
                  if (!u || typeof u !== 'object') return null;
                  if (!('state' in u) && !('percentUsed' in u) && !('percent_used' in u) && !('quotaStatus' in u) && !('quota_status' in u)) {
                    return null;
                  }
                  const subType = s.subscriptionType || s.subscription_type || '';
                  const tierName = (s.tier && typeof s.tier.name === 'string' && s.tier.name.trim()) || '';
                  const planLabel = (typeof s.usageRowLabel === 'string' && s.usageRowLabel.trim())
                    || (typeof s.usage_row_label === 'string' && s.usage_row_label.trim())
                    || tierName
                    || (subType === 'PAID' ? 'Langganan' : subType === 'COMPLIMENTARY' ? 'Hadiah' : subType === 'FREE' ? 'Gratis' : 'Kuota Dasar');
                  const rawPct = typeof u.percentUsed === 'number' ? u.percentUsed : u.percent_used;
                  const qStatus = u.quotaStatus || u.quota_status || '';
                  let planUsedPercent = null;
                  if (u.state !== 'UNLIMITED' && typeof rawPct === 'number' && Number.isFinite(rawPct)) {
                    planUsedPercent = Math.max(0, Math.min(100, Math.round(rawPct)));
                  } else if (qStatus === 'DEPLETED') {
                    planUsedPercent = 100;
                  }
                  const rawVal = (typeof s.usageRowValueLabel === 'string' && s.usageRowValueLabel.trim())
                    || (typeof s.usage_row_value_label === 'string' && s.usage_row_value_label.trim())
                    || '';
                  const planValue = rawVal
                    || (u.state === 'UNLIMITED' ? 'Kuota Tanpa Batas'
                      : planUsedPercent !== null ? ('Terpakai ' + planUsedPercent + '%')
                      : qStatus === 'DEPLETED' ? 'Habis'
                      : qStatus === 'LOW' ? 'Kuota Hampir Habis'
                      : 'Kuota Cukup');
                  let planSubtext = (typeof s.statusSubtitle === 'string' && s.statusSubtitle.trim())
                    || (typeof s.status_subtitle === 'string' && s.status_subtitle.trim())
                    || (typeof s.usageRowFooter === 'string' && s.usageRowFooter.trim())
                    || (typeof s.usage_row_footer === 'string' && s.usage_row_footer.trim())
                    || null;
                  if (!planSubtext) {
                    const rawReset = u.resetsAt ?? u.resets_at;
                    if (typeof rawReset === 'number' && rawReset > 1000000000) {
                      const ms = rawReset > 100000000000 ? rawReset : rawReset * 1000;
                      const d = new Date(ms);
                      if (!Number.isNaN(d.getTime())) {
                        planSubtext = 'Tanggal ' + (d.getMonth() + 1) + 'Bulanan' + d.getDate() + ' reset';
                      }
                    }
                  }
                  const topupVal = (typeof s.topupRowValueLabel === 'string' && s.topupRowValueLabel.trim())
                    || (typeof s.topup_row_value_label === 'string' && s.topup_row_value_label.trim())
                    || '';
                  const topupBal = typeof s.topupBalance === 'number' ? s.topupBalance : s.topup_balance;
                  const topupTot = typeof s.topupTotal === 'number' ? s.topupTotal : s.topup_total;
                  let extraLabel = null;
                  let extraValue = null;
                  let extraSubtext = null;
                  let extraUsedPercent = null;
                  if (topupVal || (typeof topupTot === 'number' && topupTot > 0)) {
                    extraLabel = (typeof s.topupRowLabel === 'string' && s.topupRowLabel.trim())
                      || (typeof s.topup_row_label === 'string' && s.topup_row_label.trim())
                      || 'Kuota penggunaan ekstra';
                    if (typeof topupTot === 'number' && topupTot > 0 && typeof topupBal === 'number') {
                      extraUsedPercent = Math.max(0, Math.min(100, Math.round(((topupTot - topupBal) / topupTot) * 100)));
                    }
                    extraValue = topupVal || (extraUsedPercent !== null ? ('Terpakai ' + extraUsedPercent + '%') : null);
                    extraSubtext = 'Tidak Pernah Habis';
                  }
                  return {
                    planLabel,
                    planValue,
                    planSubtext,
                    planUsedPercent,
                    extraLabel,
                    extraValue,
                    extraSubtext,
                    extraUsedPercent
                  };
                };
                window.__maamMapSub = mapSub;
                window.__maamSaveDetail = saveDetail;
                window.__maamRefreshHarkQuota = async (force) => {
                  if (window.__maamQuotaInflight) return;
                  const now = Date.now();
                  if (!force && window.__maamQuotaFetchedAt && now - window.__maamQuotaFetchedAt < 90000) return;
                  const curHost = (location.hostname || '').toLowerCase();
                  if (curHost !== 'app.hark.com' && !curHost.endsWith('.hark.com')) return;
                  window.__maamQuotaInflight = true;
                  try {
                    const fetchFn = window.__maamOrigFetch || window.fetch;
                    const res = await fetchFn.call(window, '/api/billing/summary', {
                      credentials: 'include',
                      headers: { Accept: 'application/json' }
                    });
                    if (res && res.ok) {
                      const data = await res.json();
                      const mapped = mapHarkSub(data);
                      if (mapped) {
                        window.__maamQuotaFetchedAt = Date.now();
                        saveDetail(mapped);
                      }
                    }
                    if (!window.__maamApiEmail) {
                      try {
                        const profRes = await fetchFn.call(window, '/api/profile', {
                          credentials: 'include',
                          headers: { Accept: 'application/json' }
                        });
                        if (profRes && profRes.ok) {
                          const prof = await profRes.json();
                          if (prof && typeof prof.email === 'string' && prof.email.includes('@')) {
                            window.__maamApiEmail = prof.email.trim().toLowerCase();
                          }
                        }
                      } catch (_) {}
                    }
                  } catch (_) {
                  } finally {
                    window.__maamQuotaInflight = false;
                  }
                };
                const inspectNode = (node, depth, skipSub) => {
                  if (!node || typeof node !== 'object' || depth > 6) return;
                  if (Array.isArray(node)) {
                    for (let i = 0; i < node.length && i < 15; i++) inspectNode(node[i], depth + 1, skipSub);
                    return;
                  }
                  if (typeof node.email === 'string' && /^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/.test(node.email.trim())) {
                    window.__maamApiEmail = node.email.trim().toLowerCase();
                  }
                  let nextSkipSub = Boolean(skipSub);
                  if (!nextSkipSub) {
                    const mapped = mapSub(node);
                    if (mapped) {
                      saveDetail(mapped);
                      nextSkipSub = true;
                    }
                  }
                  const remCredits = node.remaining_credits ?? node.credits_remaining ?? node.credit_balance ?? node.quota_remaining;
                  if (typeof remCredits === 'number' && Number.isFinite(remCredits)) {
                    const total = node.total_credits ?? node.monthly_limit ?? node.quota_limit;
                    if (typeof total === 'number' && total > 0) {
                      const pct = Math.max(0, Math.min(100, Math.round((remCredits / total) * 100)));
                      setQuota('Sisa ' + remCredits + '/' + total, pct);
                    } else {
                      setQuota('Sisa kuota ' + remCredits, null);
                    }
                  }
                  if (node.code === 'out_of_credits' || node.error === 'rate_limit_exceeded') {
                    setQuota('Kuota Habis', 0);
                  }
                  const keys = Object.keys(node);
                  for (let i = 0; i < keys.length && i < 24; i++) {
                    const v = node[keys[i]];
                    if (v && typeof v === 'object') inspectNode(v, depth + 1, nextSkipSub);
                  }
                };
                const inspectText = (txt) => {
                  if (typeof txt !== 'string' || txt.length < 2 || txt.length > 600000) return;
                  if (!/percent_used|percentUsed|quota_status|quotaStatus|usage_row_value_label|usageRowValueLabel|topup_balance|topupBalance|remaining_credits|credit_balance|out_of_credits|UNLIMITED|email|credits|allowance|balance|usage|tokens|billing|subscription|harkTokens|dailyLimit|dailyUsed|poolLimit|poolUsed|dailyResetsAt|poolResetsAt|meters/i.test(txt)) return;
                  try {
                    inspectNode(JSON.parse(txt), 0, false);
                    return;
                  } catch (_) {}
                  const lines = txt.split('\n');
                  for (let i = 0; i < lines.length && i < 80; i++) {
                    const idx = lines[i].indexOf(':');
                    if (idx > 0 && idx < 12) {
                      const rest = lines[i].slice(idx + 1).trim();
                      if (rest.startsWith('{') || rest.startsWith('[')) {
                        try { inspectNode(JSON.parse(rest), 0, false); } catch (_) {}
                      }
                    }
                  }
                };
                if (isPrimaryHost) {
                  const origFetch = window.fetch;
                  if (typeof origFetch === 'function') {
                    window.__maamOrigFetch = origFetch;
                    window.fetch = function(...args) {
                      const reqUrl = typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url) || '';
                      const p = origFetch.apply(this, args);
                      p.then((res) => {
                        try {
                          const ct = (res.headers && res.headers.get('content-type')) || '';
                          if (!ct.includes('event-stream') && !ct.includes('ndjson') && !ct.includes('stream') && (ct.includes('json') || ct.includes('text'))) {
                            res.clone().text().then(inspectText).catch(() => {});
                          }
                          if (reqUrl.includes('/api/messages') && initHost.endsWith('hark.com')) {
                            clearTimeout(window.__maamPostHarkChatTimer);
                            window.__maamPostHarkChatTimer = setTimeout(() => {
                              if (typeof window.__maamRefreshHarkQuota === 'function') {
                                window.__maamRefreshHarkQuota(true);
                              }
                            }, 6000);
                          }
                        } catch (_) {}
                      }).catch(() => {});
                      return p;
                    };
                  }
                  const OrigWS = window.WebSocket;
                  const skipWsHook = initHost === 'muse.ai' || initHost.endsWith('.muse.ai');
                  if (!skipWsHook && typeof OrigWS === 'function') {
                    window.WebSocket = new Proxy(OrigWS, {
                      construct(target, args, newTarget) {
                        const ws = Reflect.construct(target, args, newTarget);
                        ws.addEventListener('message', (ev) => {
                          if (typeof ev.data === 'string') inspectText(ev.data);
                        });
                        return ws;
                      }
                    });
                  }
                }
              } catch (_) {}
            })();
        """

        private const val ANDROID_DOWNLOAD_BRIDGE_NAME = "__maamAndroidDownload"
        private const val MAX_BLOB_DOWNLOAD_BYTES = 256L * 1024L * 1024L
        private const val BLOB_DOWNLOAD_INIT_SCRIPT = """
            (() => {
              try {
                if (window !== window.top || window.__maamBlobDownloads) return;
                const objectUrls = new Map();
                const downloads = new Map();
                window.__maamBlobDownloads = downloads;
                window.__maamObjectUrls = objectUrls;
                const createObjectURL = URL.createObjectURL.bind(URL);
                const revokeObjectURL = URL.revokeObjectURL.bind(URL);
                URL.createObjectURL = (object) => {
                  const url = createObjectURL(object);
                  if (object instanceof Blob) objectUrls.set(url, object);
                  return url;
                };
                URL.revokeObjectURL = (url) => {
                  // Situs biasa me-revoke seketika sesudah klik; blob-nya
                  // ditahan 2 menit supaya unduhan tetap bisa dibaca.
                  const kunci = String(url);
                  setTimeout(() => objectUrls.delete(kunci), 120000);
                  return revokeObjectURL(url);
                };
                const remember = (link) => {
                  const url = link?.href;
                  if (!url || !url.startsWith('blob:')) return;
                  const expiresAt = Date.now() + 15000;
                  downloads.set(url, { name: link.download, blob: objectUrls.get(url), expiresAt });
                  setTimeout(() => {
                    if (downloads.get(url)?.expiresAt === expiresAt) downloads.delete(url);
                  }, 15000);
                };
                const click = HTMLAnchorElement.prototype.click;
                HTMLAnchorElement.prototype.click = function () {
                  remember(this);
                  return click.call(this);
                };
                document.addEventListener('click', (event) => {
                  const path = typeof event.composedPath === 'function' ? event.composedPath() : null;
                  let link = path ? path.find((el) => el instanceof HTMLAnchorElement && el.hasAttribute('href')) : null;
                  if (!link) link = event.target?.closest?.('a[href]');
                  if (link instanceof HTMLAnchorElement) remember(link);
                }, true);
              } catch (_) {}
            })();
        """

        private val DOWNLOAD_HINT_EXTENSIONS = setOf(
            "pdf", "zip", "rar", "7z", "tar", "gz", "tgz",
            "png", "jpg", "jpeg", "gif", "webp", "svg", "bmp", "ico",
            "mp4", "mov", "webm", "mkv", "avi", "mp3", "wav", "m4a", "ogg", "flac",
            "csv", "tsv", "json", "txt", "md", "xml", "yaml", "yml",
            "doc", "docx", "xls", "xlsx", "ppt", "pptx", "apk",
        )

        private fun sanitizeAndroidUserAgent(raw: String): String {
            return raw
                .replace("; wv)", ")")
                .replace(Regex("""Version/\d+(?:\.\d+)*\s+"""), "")
        }

        private fun parseContentDispositionFilename(header: String?): String? {
            if (header.isNullOrBlank()) return null
            val extMatch = Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;\r\n]+)""").find(header)
            if (extMatch != null) {
                val decoded = runCatching {
                    URLDecoder.decode(extMatch.groupValues[1].trim().trim('"', '\''), "UTF-8")
                }.getOrNull()?.trim()
                if (!decoded.isNullOrEmpty()) return decoded
            }
            val plainMatch = Regex("""filename\s*=\s*(?:"([^"\r\n]+)"|([^;\r\n]+))""", RegexOption.IGNORE_CASE).find(header)
            val raw = plainMatch?.groupValues?.get(1)?.ifEmpty { plainMatch.groupValues[2] }?.trim()
            return raw?.trim('"', '\'')?.takeIf { it.isNotEmpty() }
        }

        private fun sanitizeDownloadFilename(rawName: String?, mimeType: String?): String {
            val cleaned = (rawName ?: "")
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .replace(Regex("""[\r\n\t\u0000-\u001F]"""), "")
                .replace(Regex("""[:*?"<>|]"""), "_")
                .trim()
                .trimStart('.')
            val base = if (cleaned.isEmpty()) "Zevu-" + java.text.SimpleDateFormat(
                "yyyyMMdd-HHmmss", java.util.Locale.US,
            ).format(java.util.Date()) else cleaned
            val cleanMime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            val hasExt = base.contains('.') && base.substringAfterLast('.').length in 1..8
            if (!hasExt && cleanMime.isNotEmpty() && cleanMime != "application/octet-stream") {
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(cleanMime)
                if (!ext.isNullOrEmpty()) {
                    return "$base.$ext"
                }
            }
            return base
        }

        private fun resolveMimeType(filename: String, declaredMime: String?): String {
            val trimmed = declaredMime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            if (trimmed.isNotEmpty() && trimmed != "application/octet-stream") {
                return trimmed
            }
            val ext = filename.substringAfterLast('.', "").lowercase()
            if (ext.isNotEmpty()) {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
            }
            return trimmed.ifEmpty { "application/octet-stream" }
        }

        private fun shouldInterceptUrlAsDownload(uri: Uri?, checkExtension: Boolean): Boolean {
            if (uri == null) return false
            val scheme = uri.scheme?.lowercase().orEmpty()
            if (scheme == "data") return true
            if (scheme != "https" && scheme != "http") return false
            val queryNames = runCatching { uri.queryParameterNames }.getOrDefault(emptySet())
            if (queryNames.any {
                    it.equals("response-content-disposition", ignoreCase = true) ||
                        it.equals("content-disposition", ignoreCase = true) ||
                        it.equals("rscd", ignoreCase = true) ||
                        it.equals("download", ignoreCase = true) ||
                        it.equals("x-amz-signature", ignoreCase = true)
                }
            ) {
                return true
            }
            val disp = runCatching { uri.getQueryParameter("response-content-disposition") }.getOrNull().orEmpty()
            if (disp.contains("attachment", ignoreCase = true)) {
                return true
            }
            if (checkExtension) {
                val lastSeg = uri.lastPathSegment.orEmpty().lowercase()
                val ext = lastSeg.substringAfterLast('.', "")
                if (ext in DOWNLOAD_HINT_EXTENSIONS) {
                    return true
                }
            }
            return false
        }

        private fun isSameSiteOrAllowedHost(initialHost: String?, targetHost: String?, allowedHosts: List<String>): Boolean {
            if (initialHost.isNullOrBlank() || targetHost.isNullOrBlank()) return false
            val a = initialHost.lowercase()
            val b = targetHost.lowercase()
            if (a == b) return true
            for (allowed in allowedHosts) {
                if (allowed == "*") continue
                val clean = allowed.lowercase()
                val aMatch = a == clean || a.endsWith(".$clean")
                val bMatch = b == clean || b.endsWith(".$clean")
                if (aMatch && bMatch) return true
            }
            return false
        }

        // Dipakai juga sync latar (AccountSessionPlugin): satu probe yang
        // sama persis dengan halaman akun yang terbukti jalan di HP, jangan
        // bikin salinan kedua yang bisa beda diam-diam.
        // Bukan const: gabungannya melewati batas string kelas 64KB.
        internal val IDENTITY_PROBE_SCRIPT = QUOTA_HOOK_INIT_SCRIPT + BLOB_DOWNLOAD_INIT_SCRIPT + """
            (() => {
              try {
                if (!window.__maamHooked) {
                  window.__maamHooked = true;
                  const saveVal = (el) => {
                    if (!el || typeof el.value !== 'string') return;
                    const v = el.value.trim();
                    if (/^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/.test(v)) {
                      window.__maamTyped = v.toLowerCase();
                      try { sessionStorage.setItem('__maam_typed_identity__', window.__maamTyped); } catch (_) {}
                    }
                  };
                  document.addEventListener('input', (e) => saveVal(e.target), true);
                  document.addEventListener('change', (e) => saveVal(e.target), true);
                }
                document.querySelectorAll('input').forEach((el) => {
                  const v = (el.value || '').trim();
                  if (/^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/.test(v)) {
                    window.__maamTyped = v.toLowerCase();
                    try { sessionStorage.setItem('__maam_typed_identity__', window.__maamTyped); } catch (_) {}
                  }
                });
                let typed = window.__maamTyped || '';
                try { typed = typed || sessionStorage.getItem('__maam_typed_identity__') || ''; } catch (_) {}
                const host = (location.hostname || '').toLowerCase();
                const path = (location.pathname || '').toLowerCase();
                const isCustom = Boolean(window.__maamIsCustom);
                const customHost = (window.__maamCustomHost || '').toLowerCase();
                const matchesDomain = (h, d) => Boolean(d) && (h === d || h.endsWith('.' + d));
                const baseDomain = (h) => {
                  const parts = (h || '').split('.').filter(Boolean);
                  return parts.length >= 2 ? parts.slice(-2).join('.') : h;
                };
                const customBase = isCustom ? baseDomain(customHost) : '';
                const isPrimary = isCustom
                  ? (matchesDomain(host, customHost) || matchesDomain(host, customBase))
                  : (host === 'muse.ai' || host.endsWith('.muse.ai') || host === 'app.hark.com' || host.endsWith('.hark.com') || host === 'cue.im' || host.endsWith('.cue.im') || host === 'manus.im' || host.endsWith('.manus.im') || host === 'doubao.com' || host.endsWith('.doubao.com'));
                const isExternalLoginHost =
                  host === 'meta.com' || host.endsWith('.meta.com') ||
                  host === 'facebook.com' || host.endsWith('.facebook.com') ||
                  host === 'appleid.apple.com' ||
                  (isCustom && (
                    matchesDomain(host, 'auth.openai.com') ||
                    matchesDomain(host, 'auth0.openai.com') ||
                    matchesDomain(host, 'accounts.anthropic.com') ||
                    matchesDomain(host, 'accounts.x.ai') ||
                    matchesDomain(host, 'login.microsoftonline.com') ||
                    matchesDomain(host, 'login.live.com') ||
                    matchesDomain(host, 'accounts.google.com')
                  ));
                const makeLoggedOut = () => {
                  window.__maamQuota = null;
                  window.__maamQuotaDetail = null;
                  try {
                    localStorage.removeItem('__maam_cached_quota__');
                    localStorage.removeItem('__maam_cached_quota_detail_v2__');
                  } catch (_) {}
                  return JSON.stringify({ auth: false, loggedOut: true, typed, email: '' });
                };
                const makeLoading = () => JSON.stringify({ auth: false, loggedOut: false, typed, email: '' });
                if (document.readyState === 'loading') {
                  return makeLoading();
                }
                const loginInputs = document.querySelectorAll('input[type="email"], input[type="password"], input[autocomplete="one-time-code"], input[placeholder*="Email"], input[placeholder*="HP"], input[placeholder*="email" i], input[placeholder*="phone" i]');
                const hasVisibleLoginInput = () => {
                  for (const inp of loginInputs) {
                    if (inp.disabled || inp.readOnly) continue;
                    const r = inp.getBoundingClientRect();
                    if (r.width > 20 && r.height > 15) return true;
                  }
                  return false;
                };
                const hasChatComposer = Array.from(document.querySelectorAll('textarea, [contenteditable="true"]')).some((el) => {
                  if (el.disabled || el.readOnly) return false;
                  const r = el.getBoundingClientRect();
                  return r.width > 120 && r.height > 20;
                });
                if (isExternalLoginHost) {
                  if (/^\/(login|signin|signup|auth)\b/.test(path) || hasVisibleLoginInput()) {
                    return makeLoggedOut();
                  }
                  return makeLoading();
                }
                if (!isPrimary) {
                  return makeLoading();
                }
                if (host === 'cue.im' || host.endsWith('.cue.im')) {
                  const hasCueTok = /(?:^|;\s*)(?:cue_session_id|session_id)=[^;]+/.test(document.cookie || '');
                  if (path === '/' || path === '') {
                    if (!hasCueTok) {
                      location.replace('/login?from=desktop&type=signIn&desktopAgents=1&redirectUrl=' + encodeURIComponent('https://cue.im/login-success?desktopAgents=1&agentsScheme=cue'));
                      return makeLoggedOut();
                    }
                    location.replace('/login-success?desktopAgents=1&agentsScheme=cue');
                    return makeLoading();
                  }
                }
                if (/^\/(login|signin|signup|auth|sso|verify-phone)(?:\/|$)/.test(path)) {
                  return makeLoggedOut();
                }
                const bodyText = (document.body && document.body.innerText) || '';
                const isDomLoginSuspected =
                  (!hasChatComposer && !/^\/(settings|profile|account)\b/.test(path) && hasVisibleLoginInput()) ||
                  (!hasChatComposer && /masukatau buat akun|Log in or sign up|Sign in to|masukdenganLanjut|melalui Google Lanjut|Continue with Google|melalui Apple Lanjut|Continue with Apple/i.test(bodyText));
                if (isDomLoginSuspected) {
                  if (host.endsWith('muse.ai')) {
                    const mState = window.__maamMuseAuth || (window.__maamMuseAuth = { status: 'unknown', checkedAt: 0, inflight: false });
                    const nowMuseTs = Date.now();
                    if (!mState.inflight && (!mState.checkedAt || nowMuseTs - mState.checkedAt > 8000)) {
                      mState.inflight = true;
                      const fetchFn = window.__maamOrigFetch || window.fetch;
                      fetchFn.call(window, '/api/auth/check', {
                        method: 'POST',
                        credentials: 'include',
                        cache: 'no-store'
                      }).then(r => {
                        mState.checkedAt = Date.now();
                        if (r && (r.status === 401 || r.status === 403)) {
                          mState.status = 'invalid';
                        } else if (r && r.ok) {
                          mState.status = 'ok';
                        }
                      }).catch(() => {
                        mState.checkedAt = Date.now();
                      }).finally(() => {
                        mState.inflight = false;
                      });
                    }
                    if (mState.status === 'invalid') {
                      return makeLoggedOut();
                    }
                    if (mState.status !== 'ok') {
                      return makeLoading();
                    }
                  } else {
                    return makeLoggedOut();
                  }
                }
                if (document.readyState !== 'complete') {
                  return makeLoading();
                }
                if (host === 'doubao.com' || host.endsWith('.doubao.com')) {
                  const dbState = window.__maamDoubaoAuth || (window.__maamDoubaoAuth = { status: 'unknown', checkedAt: 0, inflight: false, name: '', avatar: '' });
                  const nowTs = Date.now();
                  if (!dbState.inflight && (!dbState.checkedAt || nowTs - dbState.checkedAt > 8000)) {
                    dbState.inflight = true;
                    const fetchFn = window.__maamOrigFetch || window.fetch;
                    fetchFn.call(window, 'https://www.doubao.com/passport/account/info/v2/?aid=1068172', {
                      credentials: 'include',
                      cache: 'no-store'
                    }).then(r => (r && r.ok ? r.json() : null)).then(j => {
                      dbState.checkedAt = Date.now();
                      const uid = j && j.data && j.data.user_id_str ? String(j.data.user_id_str).trim() : '';
                      if (j && j.message === 'success' && uid) {
                        dbState.status = 'ok';
                        dbState.name = String(j.data.screen_name || j.data.name || j.data.mobile || '').trim();
                        dbState.avatar = String(j.data.avatar_url || '').trim();
                      } else {
                        dbState.status = 'invalid';
                      }
                    }).catch(() => {
                      dbState.checkedAt = Date.now();
                    }).finally(() => {
                      dbState.inflight = false;
                    });
                  }
                  if (dbState.status === 'invalid') {
                    return makeLoggedOut();
                  }
                  if (dbState.status !== 'ok') {
                    return makeLoading();
                  }
                  return JSON.stringify({ auth: true, loggedOut: false, typed: dbState.name || typed, email: '', avatar: dbState.avatar || '', quotaText: '', quotaPct: null, quotaDetail: '' });
                }
                const bad = /^(support|privacy|help|legal|press|noreply|no-reply|info|security|contact|abuse|feedback|sales|terms)@/i;
                const re = /[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}/g;
                const candidates = [];
                if (window.__maamApiEmail) candidates.push(window.__maamApiEmail);
                document.querySelectorAll('[data-email],[aria-label*="@"],[title*="@"],a[href^="mailto:"]').forEach((el) => {
                  const raw = (el.getAttribute('data-email') || el.getAttribute('aria-label') || el.getAttribute('title') || el.getAttribute('href') || '').replace(/^mailto:/i, '');
                  const m = raw.match(re);
                  if (m) candidates.push(...m);
                });
                try {
                  for (let i = 0; i < localStorage.length; i++) {
                    const k = localStorage.key(i);
                    const val = k ? localStorage.getItem(k) : '';
                    if (val && val.includes('@') && val.length < 4000) {
                      const m = val.match(re);
                      if (m) candidates.push(...m);
                    }
                  }
                } catch (_) {}
                const textMatches = bodyText.match(re);
                if (textMatches) candidates.push(...textMatches);
                const extractAvatar = () => {
                  const list = document.querySelectorAll('[data-hatch-media-owner="avatar-layer"], [data-hatch-avatar-host] img, [data-hatch-avatar-host] video, [class*="hatch-avatar"] img, [class*="avatar" i] img');
                  for (const el of list) {
                    if (el.closest && el.closest('.landing-rebus-avatar-slot')) continue;
                    const r = el.getBoundingClientRect();
                    if (r.width < 16 || r.height < 16 || r.width > 520) continue;
                    try {
                      const sw = el.tagName === 'VIDEO' ? el.videoWidth : el.naturalWidth;
                      const sh = el.tagName === 'VIDEO' ? el.videoHeight : el.naturalHeight;
                      if (!sw || !sh) continue;
                      const c = document.createElement('canvas');
                      c.width = 72; c.height = 72;
                      const ctx = c.getContext('2d');
                      if (!ctx) continue;
                      const side = Math.min(sw, sh);
                      ctx.drawImage(el, (sw - side) / 2, (sh - side) / 2, side, side, 0, 0, 72, 72);
                      const px = ctx.getImageData(0, 0, 72, 72).data;
                      let vis = 0;
                      for (let i = 3; i < px.length; i += 64) { if (px[i] > 12 && ++vis >= 4) break; }
                      if (vis < 4) continue;
                      const d = c.toDataURL('image/webp', 0.85);
                      if (d && d.startsWith('data:image/')) return d;
                    } catch (_) {}
                  }
                  return '';
                };
                if ((host === 'cue.im' || host.endsWith('.cue.im') || host === 'manus.im' || host.endsWith('.manus.im')) && !window.__maamApiEmail && !window.__maamCueIdInflight) {
                  window.__maamCueIdInflight = true;
                  const fetchFn = window.__maamOrigFetch || window.fetch;
                  const mTok = (document.cookie || '').match(/(?:^|;\s*)(?:cue_session_id|session_id)=([^;]+)/);
                  const tok = mTok ? decodeURIComponent(mTok[1]).trim() : '';
                  Promise.resolve(tok ? fetchFn.call(window, 'https://api.manus.im/user.v1.UserService/UserInfo', {
                    method: 'POST',
                    credentials: 'include',
                    cache: 'no-store',
                    headers: {
                      'Content-Type': 'application/json',
                      'Connect-Protocol-Version': '1',
                      'x-product-name': 'manus-agents',
                      'x-client-type': 'web',
                      authorization: 'Bearer ' + tok
                    },
                    body: '{}'
                  }) : null).then(r => (r && r.ok ? r.json() : null)).then(j => {
                    if (j && typeof j.email === 'string' && j.email.includes('@')) {
                      window.__maamApiEmail = j.email.trim().toLowerCase();
                    }
                  }).catch(() => {}).finally(() => {
                    window.__maamCueIdInflight = false;
                  });
                }
                if ((host === 'muse.ai' || host.endsWith('.muse.ai')) && !window.__maamQuotaInflight && (!window.__maamQuotaFetchedAt || Date.now() - window.__maamQuotaFetchedAt > 90000)) {
                  const tpGlobal = globalThis.TURBOPACK;
                  if (tpGlobal && !Array.isArray(tpGlobal) && typeof tpGlobal.push === 'function') {
                    window.__maamQuotaInflight = true;
                    (async () => {
                      try {
                        if (!window.__maamTp) {
                          tpGlobal.push(['__maam_init__', 999999991, (ctx) => { window.__maamTp = ctx; }]);
                          tpGlobal.push(['__maam_run__', { otherChunks: [], runtimeModuleIds: [999999991] }]);
                        }
                        const tp = window.__maamTp;
                        if (!tp) return;
                        if (!window.__maamSubActionId && !window.__maamScriptsScanned) {
                          window.__maamScriptsScanned = true;
                          const fetchFn = window.__maamOrigFetch || window.fetch;
                          for (const sc of document.querySelectorAll('script[src*="/_next/static/"]')) {
                            if (!sc.src) continue;
                            try {
                              const txt = await fetchFn.call(window, sc.src, { cache: 'force-cache' }).then((r) => r.text());
                              const mPre = txt.match(/\.A\((\d+)\)\.then\(\(\{preloadHatchSettingsData\b/);
                              if (mPre) window.__maamPreloadModId = parseInt(mPre[1], 10);
                              const mAct = txt.match(/createServerReference\)\("([0-9a-f]{32,64})"[^)]*"fetchSubscriptionAction"\)/);
                              if (mAct) window.__maamSubActionId = mAct[1];
                            } catch (_) {}
                          }
                        }
                        if (window.__maamPreloadModId && !window.__maamSubActionId && typeof tp.A === 'function') {
                          const origPush = tpGlobal.push.bind(tpGlobal);
                          tpGlobal.push = (...items) => {
                            for (const ch of items) {
                              if (!Array.isArray(ch)) continue;
                              for (let i = 0; i < ch.length; i++) {
                                if (typeof ch[i] === 'function') {
                                  const src = String(ch[i]);
                                  const m = src.match(/createServerReference\)\("([0-9a-f]{32,64})"[^)]*"fetchSubscriptionAction"\)/);
                                  if (m) window.__maamSubActionId = m[1];
                                }
                              }
                            }
                            return origPush(...items);
                          };
                          await tp.A(window.__maamPreloadModId).catch(() => {});
                        }
                        let callServerFn = null;
                        if (tp.c && typeof tp.c.values === 'function') {
                          for (const m of tp.c.values()) {
                            if (m && m.exports && typeof m.exports.callServer === 'function') {
                              callServerFn = m.exports.callServer;
                              break;
                            }
                          }
                        }
                        const aid = window.__maamSubActionId || '40e0249eeae158685b6a8d0c3b203f53dd4f2c7d63';
                        if (callServerFn && aid && typeof window.__maamMapSub === 'function') {
                          const res = await callServerFn(aid, [{ includeAgreement: true }]);
                          const mapped = window.__maamMapSub(res);
                          if (mapped) {
                            window.__maamQuotaFetchedAt = Date.now();
                            if (typeof window.__maamSaveDetail === 'function') {
                              window.__maamSaveDetail(mapped);
                            } else {
                              window.__maamQuotaDetail = mapped;
                              try { localStorage.setItem('__maam_cached_quota_detail_v2__', JSON.stringify(mapped)); } catch (_) {}
                            }
                          }
                        }
                      } catch (_) {
                      } finally {
                        window.__maamQuotaInflight = false;
                      }
                    })();
                  }
                }
                if ((host === 'app.hark.com' || host.endsWith('.hark.com')) && typeof window.__maamRefreshHarkQuota === 'function') {
                  window.__maamRefreshHarkQuota(false);
                }
                // Zevu: sinkron email + paket/batas resmi Gemini/ChatGPT/Claude
                // dari sesi web akun ini sendiri. Angka hanya yang benar-benar
                // dikembalikan layanan; bila tidak ada, label jujur, bukan karangan.
                const svcKind = host === 'gemini.google.com' ? 'gemini'
                  : (host === 'chatgpt.com' || host.endsWith('.chatgpt.com')) ? 'chatgpt'
                  : (host === 'claude.ai' || host.endsWith('.claude.ai')) ? 'claude' : '';
                if (svcKind) {
                  const svcState = window.__maamSvcSync || (window.__maamSvcSync = { checkedAt: 0, inflight: false, email: '', avatar: '', detail: null });
                  if (svcState.email) {
                    window.__maamApiEmail = svcState.email;
                    candidates.unshift(svcState.email);
                  }
                  if (svcState.detail) window.__maamSvcDetail = svcState.detail;
                  const nowSvc = Date.now();
                  const svcThrottle = (svcState.detail && /belum terbaca/.test(svcState.detail.planValue || '')) ? 15000 : 60000;
                  const onUsagePage = /\/usage/.test(location.pathname || '');
                  if (!svcState.inflight && (!svcState.checkedAt || nowSvc - svcState.checkedAt > svcThrottle || (onUsagePage && nowSvc - svcState.checkedAt > 8000))) {
                    svcState.inflight = true;
                    (async () => {
                      const mkDetail = (planValue, sub, used, extraLabel, extraValue, extraSub, extraUsed, badge) => ({
                        planLabel: badge || 'Paket',
                        planValue: planValue,
                        planSubtext: sub || null,
                        planUsedPercent: (typeof used === 'number' && isFinite(used)) ? Math.max(0, Math.min(100, Math.round(used))) : null,
                        extraLabel: extraLabel || null,
                        extraValue: extraValue || null,
                        extraSubtext: extraSub || null,
                        extraUsedPercent: (typeof extraUsed === 'number' && isFinite(extraUsed)) ? Math.max(0, Math.min(100, Math.round(extraUsed))) : null
                      });
                      const fmtReset = (raw) => {
                        try {
                          const d = (typeof raw === 'number') ? new Date(Date.now() + raw * 1000) : new Date(raw);
                          if (!raw || isNaN(d.getTime())) return null;
                          return 'Reset ' + d.toLocaleString('id-ID', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
                        } catch (_) { return null; }
                      };
                      const fetchJson = async (url, opts) => {
                        try {
                          const f = window.__maamOrigFetch || window.fetch;
                          const r = await f.call(window, url, Object.assign({ credentials: 'include', cache: 'no-store' }, opts || {}));
                          if (!r || !r.ok) return null;
                          return await r.json().catch(() => null);
                        } catch (_) { return null; }
                      };
                      const saveSvc = (email, avatar, detail) => {
                        if (email && email.includes('@')) {
                          svcState.email = email.trim().toLowerCase();
                          window.__maamApiEmail = svcState.email;
                        }
                        if (avatar) svcState.avatar = avatar;
                        if (detail) {
                          svcState.detail = detail;
                          window.__maamSvcDetail = detail;
                          window.__maamQuotaDetail = detail;
                          try { localStorage.setItem('__maam_cached_quota_detail_v2__', JSON.stringify(detail)); } catch (_) {}
                        }
                      };
                      try {
                        if (svcKind === 'chatgpt') {
                          const sess = await fetchJson('/api/auth/session');
                          const user = (sess && sess.user) || {};
                          const chk = await fetchJson('/backend-api/accounts/check/v4-2023-04-27?timezone_offset_min=' + (-new Date().getTimezoneOffset()));
                          let planRaw = '';
                          const accounts = chk && chk.accounts ? Object.values(chk.accounts) : [];
                          for (const acc of accounts) {
                            const ent = (acc && acc.entitlement) || {};
                            const inner = (acc && acc.account) || {};
                            planRaw = String(ent.subscription_plan || inner.plan_type || acc.plan_type || '').toLowerCase();
                            if (planRaw) break;
                          }
                          const planMap = { free: 'ChatGPT Gratis', plus: 'ChatGPT Plus', pro: 'ChatGPT Pro', team: 'ChatGPT Team', enterprise: 'ChatGPT Enterprise', edu: 'ChatGPT Edu' };
                          if (!planMap[planRaw]) {
                            const deep = JSON.stringify(chk || {}).toLowerCase();
                            const dm = deep.match(/"(?:subscription_plan|plan_type|plan)"\s*:\s*"(chatgpt)?(free|plus|pro|team|enterprise|edu)(plan)?"/) || deep.match(/"(free|plus|pro|team|enterprise)_plan"/);
                            if (dm) planRaw = dm[2] || dm[1];
                          }
                          const domPlan = bodyText.match(/ChatGPT\s+(Gratis|Free|Plus|Pro|Team|Enterprise|Edu)\b/i);
                          if (!planMap[planRaw] && domPlan) planRaw = /gratis|free/i.test(domPlan[1]) ? 'free' : domPlan[1].toLowerCase();
                          const monthly = bodyText.match(/Batas penggunaan bulanan[\s\S]{0,160}?(\d+)%\s*tersisa/i) || bodyText.match(/Monthly usage limit[\s\S]{0,160}?(\d+)%\s*remaining/i);
                          const monthlyReset = bodyText.match(/Direset dalam\s*([^\n]{2,30})/i) || bodyText.match(/Resets in\s*([^\n]{2,30})/i);
                          let extraLabel = null, extraValue = null, extraSub = null;
                          const init = await fetchJson('/backend-api/conversation/init', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' });
                          const limits = init && Array.isArray(init.limits_progress) ? init.limits_progress : [];
                          const lim = limits.find((l) => l && typeof l.remaining === 'number');
                          if (lim) {
                            extraLabel = 'Batas Model';
                            extraValue = 'Sisa ' + lim.remaining + (lim.feature_name ? ' · ' + String(lim.feature_name).replace(/file_upload/gi,'unggah berkas').replace(/image_generation/gi,'buat gambar').replace(/deep_research/gi,'riset mendalam').replace(/_/g,' ') : '');
                            extraSub = fmtReset(lim.reset_after);
                          }
                          if (planMap[planRaw]) {
                            const badge = 'Paket ' + planMap[planRaw].replace('ChatGPT ','');
                            if (monthly) {
                              const remPct = Math.max(0, Math.min(100, parseInt(monthly[1], 10)));
                              saveSvc(user.email || '', user.image || '', mkDetail(planMap[planRaw],
                                monthlyReset ? ('Batas bulanan direset dalam ' + monthlyReset[1].trim()) : 'Batas penggunaan bulanan',
                                100 - remPct, extraLabel, extraValue, extraSub, null, badge));
                            } else {
                              saveSvc(user.email || '', user.image || '', mkDetail(planMap[planRaw],
                                extraLabel ? null : 'Kuota token tidak ditampilkan ChatGPT di sesi web ini',
                                null, extraLabel, extraValue, extraSub, null, badge));
                            }
                          } else if (user.email) {
                            saveSvc(user.email, user.image || '', mkDetail('ChatGPT · paket belum terbaca',
                              'Layanan tidak menampilkan paket/kuota token di sesi web ini', null, extraLabel, extraValue, extraSub, null));
                          }
                        } else if (svcKind === 'claude') {
                          const acct = await fetchJson('/api/account');
                          const email = acct ? (acct.email_address || acct.email || '') : '';
                          const orgs = await fetchJson('/api/organizations');
                          const orgList = Array.isArray(orgs) ? orgs : [];
                          const org = orgList.find((o) => o && o.uuid && Array.isArray(o.capabilities) && o.capabilities.includes('chat')) || orgList.find((o) => o && o.uuid) || null;
                          if (org) {
                            const caps = Array.isArray(org.capabilities) ? org.capabilities.map((c) => String(c).toLowerCase()) : [];
                            const tier = String(org.rate_limit_tier || '').toLowerCase();
                            let plan = 'Claude Gratis';
                            if (caps.some((c) => c.includes('max_20x')) || tier.includes('max_20x')) plan = 'Claude Max 20x';
                            else if (caps.some((c) => c.includes('max_5x')) || tier.includes('max_5x')) plan = 'Claude Max 5x';
                            else if (caps.some((c) => c.includes('claude_max') || c === 'max')) plan = 'Claude Max';
                            else if (caps.some((c) => c.includes('claude_pro') || c === 'pro')) plan = 'Claude Pro';
                            else if (caps.some((c) => c.includes('team'))) plan = 'Claude Team';
                            else if (caps.some((c) => c.includes('enterprise'))) plan = 'Claude Enterprise';
                            const usage = await fetchJson('/api/organizations/' + org.uuid + '/usage');
                            const normUtil = (u) => {
                              if (!u || typeof u.utilization !== 'number') return null;
                              return u.utilization > 1 ? u.utilization : u.utilization * 100;
                            };
                            const five = usage ? usage.five_hour : null;
                            const seven = usage ? usage.seven_day : null;
                            const fiveUsed = normUtil(five);
                            const sevenUsed = normUtil(seven);
                            if (fiveUsed !== null || sevenUsed !== null) {
                              saveSvc(email, '', mkDetail(plan,
                                fiveUsed !== null ? ('Batas 5 jam terpakai ' + Math.round(fiveUsed) + '%' + (fmtReset(five && five.resets_at) ? ' · ' + fmtReset(five.resets_at) : '')) : null,
                                fiveUsed,
                                sevenUsed !== null ? 'Batas 7 Hari' : null,
                                sevenUsed !== null ? ('Terpakai ' + Math.round(sevenUsed) + '%') : null,
                                sevenUsed !== null ? fmtReset(seven && seven.resets_at) : null,
                                sevenUsed, 'Paket ' + plan.replace('Claude ','')));
                            } else {
                              saveSvc(email, '', mkDetail(plan,
                                'Detail batas pemakaian tidak ditampilkan Claude di sesi web ini', null, null, null, null, null, 'Paket ' + plan.replace('Claude ','')));
                            }
                          } else if (email) {
                            saveSvc(email, '', mkDetail('Claude · paket belum terbaca',
                              'Layanan tidak menampilkan paket/kuota token di sesi web ini', null, null, null, null, null));
                          }
                        } else if (svcKind === 'gemini') {
                          let email = '';
                          document.querySelectorAll('[aria-label*="@"],[title*="@"],[data-email]').forEach((el) => {
                            if (email) return;
                            const raw = (el.getAttribute('aria-label') || el.getAttribute('title') || el.getAttribute('data-email') || '');
                            const m = raw.match(/[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}/);
                            if (m) email = m[0];
                          });
                          const scopedText = Array.from(document.querySelectorAll('header, nav, [role="banner"], [role="navigation"]'))
                            .map((el) => el.innerText || '').join('\n');
                          const btnText = Array.from(document.querySelectorAll('button, a'))
                            .map((el) => (el.innerText || el.getAttribute('aria-label') || '').trim()).join('\n');
                          const hasUpgrade = /upgrade to gemini advanced|upgrade ke gemini advanced|get google ai pro|dapatkan google ai pro|upgrade to google ai/i.test(btnText);
                          let plan = '';
                          if (/google ai ultra/i.test(scopedText)) plan = 'Gemini Ultra (Google AI Ultra)';
                          else if (/google ai pro/i.test(scopedText)) plan = 'Gemini Pro (Google AI Pro)';
                          else if (/gemini advanced/i.test(scopedText)) plan = 'Gemini Advanced';
                          else if (hasUpgrade) plan = 'Gemini Gratis';
                          const usageHead = bodyText.match(/Batas penggunaan\s*\n?\s*(PLUS|PRO|ULTRA|ADVANCED)?/i) || bodyText.match(/Usage limits?\s*\n?\s*(PLUS|PRO|ULTRA|ADVANCED)?/i);
                          const curUse = bodyText.match(/Penggunaan saat ini[\s\S]{0,80}?(\d+)%\s*digunakan/i) || bodyText.match(/Current usage[\s\S]{0,80}?(\d+)%\s*used/i);
                          const curReset = bodyText.match(/Direset pukul\s*([0-9.]+)/i) || bodyText.match(/Resets at\s*([^\n]{2,20})/i);
                          const weekUse = bodyText.match(/Batas mingguan[\s\S]{0,120}?(\d+)%\s*digunakan/i) || bodyText.match(/Weekly limit[\s\S]{0,120}?(\d+)%\s*used/i);
                          const weekReset = bodyText.match(/Batas mingguan[\s\S]{0,80}?Direset pada\s*([^\n]{2,40})/i) || bodyText.match(/Weekly limit[\s\S]{0,80}?Resets on\s*([^\n]{2,40})/i);
                          if (usageHead && usageHead[1]) {
                            const tier = usageHead[1].toUpperCase();
                            plan = tier === 'PLUS' ? 'Gemini AI Plus' : tier === 'PRO' ? 'Gemini AI Pro' : tier === 'ULTRA' ? 'Gemini Ultra (Google AI Ultra)' : 'Gemini Advanced';
                          } else if (usageHead && (curUse || weekUse)) plan = 'Gemini Gratis';
                          else if (/\bPLUS\b/.test(bodyText) && /Batas penggunaan/i.test(bodyText)) plan = 'Gemini AI Plus';
                          const limitMatch = bodyText.match(/(?:reached your [^\n]{0,40}limit|mencapai batas[^\n]{0,60}|limit resets[^\n]{0,60}|batas[^\n]{0,40}reset[^\n]{0,40})/i);
                          const limitText = limitMatch ? limitMatch[0].trim().slice(0, 110) : '';
                          if (plan) {
                            const badge = 'Paket ' + (plan.includes('Plus') ? 'Plus' : plan.includes('Pro') ? 'Pro' : plan.includes('Ultra') ? 'Ultra' : plan.includes('Advanced') ? 'Advanced' : 'Gratis');
                            saveSvc(email, '', mkDetail(plan,
                              curUse ? ('Penggunaan saat ini' + (curReset ? ' · direset pukul ' + curReset[1].trim() : '')) : (limitText || 'Kuota token tidak ditampilkan Gemini di sesi web ini'),
                              curUse ? parseInt(curUse[1], 10) : null,
                              weekUse ? 'Batas Mingguan' : null,
                              weekUse ? ('Terpakai ' + weekUse[1] + '%') : null,
                              weekReset ? ('Direset pada ' + weekReset[1].trim()) : null,
                              weekUse ? parseInt(weekUse[1], 10) : null, badge));
                          } else if (email) {
                            saveSvc(email, '', mkDetail('Gemini · paket belum terbaca',
                              limitText || 'Layanan tidak menampilkan paket/kuota token di sesi web ini', null, null, null, null, null));
                          }
                        }
                      } catch (_) {
                      } finally {
                        svcState.checkedAt = Date.now();
                        svcState.inflight = false;
                        if (!svcState.detail) {
                          const svcName = svcKind === 'chatgpt' ? 'ChatGPT' : svcKind === 'claude' ? 'Claude' : 'Gemini';
                          saveSvc('', '', mkDetail(svcName + ' · paket belum terbaca',
                            'Layanan tidak menampilkan paket/kuota token di sesi web ini', null, null, null, null, null));
                        }
                      }
                    })();
                  }
                }
                let qText = isCustom ? '' : 'Menyinkronkan kuota…';
                let qPct = -1;
                let qDetailStr = '';
                let dObj = window.__maamSvcDetail || window.__maamQuotaDetail || null;
                if (!dObj) {
                  try {
                    const cached = localStorage.getItem('__maam_cached_quota_detail_v2__');
                    if (cached) dObj = JSON.parse(cached);
                  } catch (_) {}
                }
                if ((!dObj || !dObj.planLabel) && host.endsWith('hark.com')) {
                  const mDaily = bodyText.match(/(?:sudah dipakaiBatas Harianyang\s*(\d+(?:\.\d+)?)\s*%|(\d+(?:\.\d+)?)\s*%\s*of\s*daily\s*limit\s*used)/i);
                  const mMonthly = bodyText.match(/(?:sudah dipakaiBatas Bulananyang\s*(\d+(?:\.\d+)?)\s*%|(\d+(?:\.\d+)?)\s*%\s*of\s*monthly\s*limit\s*used)/i);
                  if (mDaily || mMonthly) {
                    const dPct = mDaily ? Math.max(0, Math.min(100, Math.round(parseFloat(mDaily[1] || mDaily[2])))) : null;
                    const mPct = mMonthly ? Math.max(0, Math.min(100, Math.round(parseFloat(mMonthly[1] || mMonthly[2])))) : null;
                    const mDailyReset = bodyText.match(/(?:tiap reset|Daily reset)[\s:：·]*([^\n\r]{2,28})/i);
                    const mMonthlyReset = bodyText.match(/(?:tiapBulananReset|Monthly reset)[\s:：·]*([^\n\r]{2,28})/i);
                    const fmtDomReset = (m) => {
                      if (!m || !m[1]) return null;
                      const s = m[1].trim();
                      return s ? (s.endsWith('Reset') ? s : (s + ' reset')) : null;
                    };
                    dObj = dPct !== null
                      ? {
                          planLabel: 'Batas Harian',
                          planValue: 'Terpakai ' + dPct + '%',
                          planSubtext: fmtDomReset(mDailyReset),
                          planUsedPercent: dPct,
                          extraLabel: mPct !== null ? 'Batas Bulanan' : null,
                          extraValue: mPct !== null ? ('Terpakai ' + mPct + '%') : null,
                          extraSubtext: mPct !== null ? fmtDomReset(mMonthlyReset) : null,
                          extraUsedPercent: mPct
                        }
                      : {
                          planLabel: 'Batas Bulanan',
                          planValue: 'Terpakai ' + mPct + '%',
                          planSubtext: fmtDomReset(mMonthlyReset),
                          planUsedPercent: mPct,
                          extraLabel: null,
                          extraValue: null,
                          extraSubtext: null,
                          extraUsedPercent: null
                        };
                    if (typeof window.__maamSaveDetail === 'function') window.__maamSaveDetail(dObj);
                  }
                }
                if ((!dObj || !dObj.planLabel) && host.endsWith('hark.com')) {
                  const creditEls = document.querySelectorAll('[class*="credit" i], [class*="usage" i], [data-testid*="credit"], [data-testid*="usage"]');
                  for (const el of creditEls) {
                    const txt = (el.innerText || '').trim();
                    const m = txt.match(/(\d+(?:\.\d+)?)\s*\/\s*(\d+(?:\.\d+)?)/);
                    if (m) {
                      const cur = parseFloat(m[1]);
                      const max = parseFloat(m[2]);
                      if (max > 0) {
                        const pct = Math.max(0, Math.min(100, Math.round((cur / max) * 100)));
                        dObj = {
                          planLabel: 'Pemakaian Hark',
                          planValue: 'Terpakai ' + pct + '%',
                          planSubtext: 'Saat ini ' + cur + ' / ' + max,
                          planUsedPercent: pct,
                          extraLabel: null,
                          extraValue: null,
                          extraSubtext: null,
                          extraUsedPercent: null
                        };
                        if (typeof window.__maamSaveDetail === 'function') window.__maamSaveDetail(dObj);
                        break;
                      }
                    }
                  }
                }
                if (dObj && dObj.planLabel) {
                  window.__maamQuotaDetail = dObj;
                  qText = dObj.planValue || dObj.planLabel;
                  if (typeof dObj.planUsedPercent === 'number') qPct = Math.max(0, 100 - dObj.planUsedPercent);
                  qDetailStr = JSON.stringify(dObj);
                } else if (!isCustom) {
                  let qObj = window.__maamQuota || null;
                  if (!qObj) {
                    try {
                      const cachedQ = localStorage.getItem('__maam_cached_quota__');
                      if (cachedQ) qObj = JSON.parse(cachedQ);
                    } catch (_) {}
                  }
                  if (qObj && qObj.text) {
                    window.__maamQuota = qObj;
                    qText = qObj.text;
                    if (typeof qObj.pct === 'number') qPct = qObj.pct;
                  }
                }
                const av = extractAvatar() || (window.__maamSvcSync && window.__maamSvcSync.avatar) || '';
                for (const c of candidates) {
                  const clean = c.toLowerCase();
                  if (!bad.test(clean) && !clean.endsWith('@example.com') && !clean.endsWith('@sentry.io')) {
                    return JSON.stringify({ auth: true, loggedOut: false, typed, email: clean, avatar: av, quotaText: qText, quotaPct: qPct, quotaDetail: qDetailStr });
                  }
                }
                return JSON.stringify({ auth: true, loggedOut: false, typed, email: '', avatar: av, quotaText: qText, quotaPct: qPct, quotaDetail: qDetailStr });
              } catch (_) {
                return JSON.stringify({ auth: false, loggedOut: false, typed: '', email: '' });
              }
            })()
        """
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccountSessionLanguage.init(this)
        AccountSessionTheme.init(this)
        // Latar web ikut gelap/terang Zevu: tema activity DayNight + night
        // mode lokal sebelum onCreate, supaya prefers-color-scheme situs
        // dan algorithmic darkening WebView benar-benar berganti.
        delegate.localNightMode =
            if (AccountSessionTheme.dark) AppCompatDelegate.MODE_NIGHT_YES
            else AppCompatDelegate.MODE_NIGHT_NO
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 0.2.5: bukan putih/hitam bawaan selagi activity lahir/mati
        // (kedip putih 108ms + hitam 136ms video Owner).
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(
            android.graphics.Color.parseColor(if (AccountSessionTheme.dark) "#0C1810" else "#EDF3DD")))
        // QC 0.2.3: tanpa animasi activity sistem. Slide HyperOS membuat
        // layar Zevu di belakang kelihatan bareng halaman akun (ghost
        // t=4,75s video Owner); layar memuat native kita yang bicara.
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        // 0.2.2: layar akun (rumah pop up native + WebView) minta 120Hz juga.
        RefreshRate.requestHighest(this)
        AccountSessionCoordinator.attachActivity(this)
        buildNativeHierarchy()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !AccountSessionTheme.dark
            isAppearanceLightNavigationBars = !AccountSessionTheme.dark
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    // 0.2.6: Back menutup keyboard DULU, tidak pernah ikut
                    // memundurkan halaman. Jendela 350ms sesudah IME hilang
                    // karena di HP Owner Back yang menutup keyboard ikut
                    // sampai ke activity (video 13:26); sekali ditelan,
                    // jendelanya dibersihkan supaya Back berikutnya normal.
                    val sekarang = SystemClock.elapsedRealtime()
                    if (imeKelihatan || (imeHilangMs > 0L && sekarang - imeHilangMs <= 350L)) {
                        imeDitutupBack = imeKelihatan
                        imeHilangMs = 0L
                        tutupKeyboardSaja()
                        return
                    }
                    if (this@AccountWebActivity::ipPopup.isInitialized && ipPopup.isOpen) {
                        // Back menutup pop up-nya saja (cek IP / penahanan
                        // login), bukan mengeluarkan Owner dari akun.
                        // Untuk penahanan login, Back = Batal.
                        ipPopup.close()
                        return
                    }
                    if (switcherSheet?.isOpen == true) {
                        // Back selalu menutup lembar, sibuk pun: layar tidak
                        // boleh beku menelan Back (HP Owner 19 Des 2026).
                        // Pindah yang lagi jalan tetap sah; kalau sampai,
                        // akun barunya terikat seperti biasa.
                        switcherSheet?.close()
                        return
                    }
                    if (kunciJalurAktif()) {
                        // Halaman terkunci: Back sama dengan tombol
                        // Kembali di kartunya, bukan mengutak-atik
                        // halaman yang sedang ditahan. Lembar Pindah
                        // Akun dan pop up Cek IP di atasnya sudah
                        // ditutup lebih dulu di atas.
                        returnToAccountList()
                        return
                    }
                    if (customView != null) {
                        hideFullscreenCustomView()
                        return
                    }
                    if (layarPenuh) {
                        setLayarPenuh(false)
                        return
                    }
                    if (popupWebView != null) {
                        destroyPopupWebView()
                        return
                    }
                    if (currentSpec?.groupTurn == true) {
                        if (!guardGroupTurnBack()) returnToAccountList()
                        return
                    }
                    // Penampil gambar/video situs ditutup dulu; tidak ada
                    // penampil (keadaan biasa) = Back lama persis.
                    tutupPenampilMedia { tertutup ->
                        if (!tertutup && !isFinishing) returnToAccountList()
                    }
                }
            },
        )

        val resolvedSpec = if (savedInstanceState != null) {
            AccountSessionCoordinator.recoverSpecOnActivityRecreate()
        } else {
            AccountSessionCoordinator.currentActiveSpec()
        }

        if (resolvedSpec == null) {
            closingFromManager = true
            finish()
            return
        }

        bindSessionSpec(resolvedSpec)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(Bundle())
    }

    override fun onResume() {
        super.onResume()
        AccountSessionTheme.init(this)
        val dark = AccountSessionTheme.dark
        val spec = currentSpec
        if (spec != null) {
            mainWebView?.let { wv ->
                if ((wv.tag as? Boolean) != dark) {
                    configureAccountWebView(wv, spec, supportMultipleWindows = true, applyInitialSettings = false, isPopup = false)
                    if (!wv.url.isNullOrBlank()) wv.reload()
                }
            }
            popupWebView?.let { wv ->
                if ((wv.tag as? Boolean) != dark) {
                    configureAccountWebView(wv, spec, supportMultipleWindows = false, applyInitialSettings = false, isPopup = true)
                    if (!wv.url.isNullOrBlank()) wv.reload()
                }
            }
        }
        mainWebView?.onResume()
        popupWebView?.onResume()
        if (mainInputEnabled || currentSpec?.groupTurn == true) currentSpec?.let(::startIdentityProbeLoop)
    }

    override fun onPause() {
        berhentikanGulir()
        stopIdentityProbeLoop()
        mainWebView?.onPause()
        popupWebView?.onPause()
        super.onPause()
    }

    /** Keyboard perangkat keras pun tidak sampai ke halaman yang
     *  terkunci. Fokus WebView sudah dilepas dan WebView-nya tidak
     *  focusable selama kunci terpasang, jadi ini jaring terakhirnya;
     *  tombol bilah atas dan kartu kunci tetap menerima tombolnya. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (kunciJalurAktif() && currentFocus is WebView) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        kunciJalur?.hentikan()
        kunciJalur = null
        keyboardDiizinkan = false
        penjagaKeyboardMati = false
        val spec = currentSpec
        cancelDownloadBannerTimer()
        cancelPendingWebPermissionRequest()
        releaseSessionViews(keepPage = simpanHalamanSaatHancur)
        clearAndroidProxyOverride()
        downloadExecutor.shutdownNow()
        probeExecutor.shutdownNow()
        AccountSessionCoordinator.detachActivity(this)
        if (!closingFromManager && isFinishing && spec != null) {
            AccountSessionCoordinator.emitActivityClosed(spec.switchSeq, spec.viewInstanceId)
        }
        super.onDestroy()
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()
    }

    private fun buildNativeHierarchy() {
        val dark = AccountSessionTheme.dark
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(if (dark) "#111315" else "#F7F8F5"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        rootFrame = root
        ipPopup = IpPopup(this, root)
        ipPopup.onClosed = {
            // Kartu ditutup jalan apa pun = cek IP yang masih jalan
            // dibatalkan; hasilnya tidak memunculkan kartu lagi sendiri.
            ipCheckSeq.incrementAndGet()
            ipCheckRunning.set(false)
            if (::routeBar.isInitialized) refreshRouteMarker()
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        accountTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor(if (dark) "#1C1F21" else "#EDEDED"))
            setPadding(dp(10), 0, dp(12), dp(2))
            minimumHeight = dp(40)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        backBtn = Button(this).apply {
            // QC 0.4.7: cuma panah, tulisan Akun hilang; ruangnya
            // buat nama akun biar kelihatan penuh tidak kepotong.
            // QC 0.4.9: pill kegedean/lonjong (minHeight bawaan Button
            // 48dp) -> lingkaran rapat 36dp, panah presisi tengah.
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            includeFontPadding = false
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            background = pillButtonBackground(dark)
            setTextColor(Color.parseColor(if (dark) "#F4F6F2" else "#191919"))
            stateListAnimator = null
            textSize = 13f
            isAllCaps = false
            setOnClickListener {
                if (popupWebView != null) {
                    destroyPopupWebView()
                } else if (!guardGroupTurnBack()) {
                    returnToAccountList()
                }
            }
        }

        headerTitleView = TextView(this).apply {
            setTextColor(Color.parseColor(if (dark) "#F4F6F2" else "#191919"))
            textSize = 15f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(2), 0)
            maxWidth = (resources.displayMetrics.widthPixels - dp(272)).coerceAtLeast(dp(70))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        // Panah Pindah Akun digambar, bukan glyph teks: "▾" 13sp cuma
        // ~8dp lebar dan redup, di HP Owner tidak kelihatan (21 Des
        // 2026). Versi 26dp/17dp lalu kata Owner di HP jelek terlalu
        // gede, dikecilkan ke 14,5dp masih kegedean di HP Owner, lalu
        // Owner minta persis 10dp (21 Des 2026 malam WIB): kotak
        // 18dp, panah 10dp, garis 1,9dp, tengah optik tetap 52%
        // sejajar huruf nama 15sp. Jarak nama ke garis panah praktis
        // sama (padding nama 2dp + sisipan 4dp). Tidak bisa diklik
        // sendiri: ketukannya tetap milik nama+panah di bawah ini,
        // area ketuknya selebar sisa header, jadi kotak lebih kecil
        // tidak mengurangi sasaran jari sama sekali.
        headerChevView = android.widget.ImageView(this).apply {
            isClickable = false
            isFocusable = false
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setImageDrawable(panahPindahDrawable(
                Color.parseColor(if (dark) "#D6DDD1" else "#333D30")))
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
        }
        // Nama + panah = Pindah Akun (0.2.3), area ketuk selebar sisa header.
        val headerNameWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = AccountSessionLanguage.text("Pindah Akun", "Switch Account")
            minimumHeight = dp(44)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val spec = currentSpec ?: return@setOnClickListener
                if (spec.groupTurn) {
                    Toast.makeText(this@AccountWebActivity,
                        "Mohon tunggu hingga jawaban Room Chat selesai.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (switcherSheet?.isOpen == true) switcherSheet?.close()
                else switcherSheet?.show(
                    tujuanPindah?.providerId ?: spec.providerId,
                    tujuanPindah?.uuid ?: spec.uuid)
            }
            addView(headerTitleView)
            addView(headerChevView)
            // Lebar judul dihitung dari sisa bilah yang ASLI terukur,
            // bukan tebakan lebar tombol: tombol Akun/keyboard/layar
            // penuh/Segarkan tidak pernah geser, panah 18dp selalu utuh
            // tidak ketiban, nama panjang yang mengalah dengan "…".
            // Berlaku di lebar sempit, bahasa Inggris, dan font sistem
            // besar sekaligus, karena yang dibaca hasil layout-nya.
            addOnLayoutChangeListener { _, l, _, r, _, ol, _, orr, _ ->
                if (r - l != orr - ol) segarkanLebarJudulHeader()
            }
        }

        refreshBtn = Button(this).apply {
            // QC 0.4.9: pill Segarkan dikecilkan rapat setinggi tombol
            // ikon 36dp, tidak lonjong, teks presisi tengah.
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            includeFontPadding = false
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36),
            ).apply { marginStart = dp(6) }
            background = pillButtonBackground(dark)
            setTextColor(Color.parseColor(if (dark) "#F4F6F2" else "#191919"))
            stateListAnimator = null
            textSize = 13f
            isAllCaps = false
            setOnClickListener {
                if (currentSpec?.groupTurn == true) {
                    Toast.makeText(this@AccountWebActivity, "Mohon tunggu hingga jawaban Room Chat selesai.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (kunciJalurAktif()) {
                    // Segarkan selagi terkunci bukan memuat ulang:
                    // permintaan itu akan keluar lewat jalur yang
                    // belum terbukti, persis jendela yang ditutup
                    // kunci ini. Ketukannya jadi percobaan sambung
                    // ulang sekarang juga.
                    kunciJalur?.sambungkanUlangSekarang()
                    return@setOnClickListener
                }
                // Ketukan Owner sendiri = anggaran pemulihan otomatis
                // mulai dari nol lagi.
                tunnelRecoverCycles = 0; tunnelGiveUpShown = false
                val target = popupWebView ?: mainWebView
                if (target != null) {
                    if (target.url.isNullOrBlank()) {
                        currentSpec?.let { target.loadUrl(it.entryUrl) }
                    } else {
                        target.reload()
                    }
                }
            }
        }

        // 0.2.6: keyboard hanya kalau Owner memang mau ngetik (kanvas
        // remote tidak bisa menaikkannya sendiri), dan layar penuh
        // kayak F12 biar halaman tidak kepotong header/bar.
        keyboardBtn = tombolIkon(
            AccountSessionLanguage.text("Keyboard Untuk Mengetik Di Halaman Ini", "Keyboard For Typing On This Page"),
        ) { setKeyboardDiizinkan(!keyboardDiizinkan) }
        layarPenuhBtn = tombolIkon(
            AccountSessionLanguage.text("Layar Penuh", "Full Screen"),
        ) { setLayarPenuh(true) }
        layarPenuhBtn.setImageDrawable(layarPenuhDrawable(
            Color.parseColor(if (dark) "#F4F6F2" else "#191919"), keluar = false))
        layarPenuhBtn.background = pillButtonBackground(dark)

        accountTopBar.addView(backBtn)
        accountTopBar.addView(headerNameWrap)
        accountTopBar.addView(keyboardBtn)
        accountTopBar.addView(layarPenuhBtn)
        accountTopBar.addView(refreshBtn)

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }

        loadingView = ProgressBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }
        // Muat akun ada kabarnya (video HP Owner: ~10 detik layar hitam
        // spinner doang). Tahapnya dari kejadian asli: menyiapkan koneksi,
        // lalu memuat halaman sesudah gerbang rute mengonfirmasi.
        loadingTitle = TextView(this).apply {
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            setTextColor(Color.parseColor(if (dark) "#F2F6EE" else "#172012"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(18) }
        }
        loadingSub = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Color.parseColor(if (dark) "#A7B3A2" else "#5D6B58"))
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.4f)
            layoutParams = LinearLayout.LayoutParams(dp(290), ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(7) }
        }
        loadingPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
            addView(loadingView)
            addView(loadingTitle)
            addView(loadingSub)
            // Kerangka halaman, bukan layar hitam kosong: tiga batang
            // tenang sewarna permukaan tema di bawah kabar memuat.
            // Halaman tujuan memuat INVISIBLE di belakang kerangka
            // ini (atau di belakang halaman lama yang masih tampil)
            // sampai commit + visual state, baru swap sekali --
            // tidak ada lagi reveal-dini transparan yang membuat
            // chat datang bertahap tumpang tindih.
            listOf(250 to 14, 290 to 14, 190 to 14).forEachIndexed { i, (w, h) ->
                addView(View(this@AccountWebActivity).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(7).toFloat()
                        setColor(Color.parseColor(if (dark) "#262B2E" else "#E3E7DF"))
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(w), dp(h)).apply {
                        topMargin = dp(if (i == 0) 26 else 10)
                    }
                })
            }
        }

        mainWebContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        // Penanda jalur SELALU kelihatan saat akun terbuka/SEDANG LOGIN
        // (perintah Owner 17 Des): logo perisai + nama profil + IP keluar
        // + titik hijau nyala/merah putus; akun direct bertanda Langsung.
        // Baris sendiri di bawah header, tidak menutupi tombol/konten.
        routeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Siklus 3 (zoom HP 23 Des jam 8:23 pagi WIB): pill tombol
            // dobel garis karena tinggi tombol = tinggi banner. Banner
            // 36dp, tombol 28dp di tengah, celah bersih 4dp atas/bawah
            // dan 6dp kanan, satu garis tepian tiap tombol.
            setPadding(dp(14), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36),
            ).apply { setMargins(dp(12), dp(1), dp(12), dp(1)) }
        }
        routeShield = android.widget.ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
        }
        routeDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginStart = dp(7); marginEnd = dp(7)
            }
        }
        routeText = TextView(this).apply {
            textSize = 12.5f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            // Satu baris tipis (mockup Owner): nama + IP, status dari
            // warna dan titiknya. Detail lengkapnya di pop up Cek IP.
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        // Tombol Cek IP (0.1.6): membuktikan IP keluar akun ini SAAT ITU
        // JUGA, lewat tunnel profilnya sendiri. Ukuran tetap supaya teks
        // "Mengecek…" tidak menggeser apa pun.
        routeCheckIpBtn = Button(this).apply {
            text = "Cek IP"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12.5f)
            isAllCaps = false
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(dp(10), 0, dp(10), 0)
            maxLines = 1
            minWidth = 0; minimumWidth = dp(64); minHeight = 0; minimumHeight = 0
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)).apply { marginStart = dp(6) }
            setOnClickListener { runRouteIpCheck() }
        }
        // Tombol Cek Zona (Hermes 23 Des 2026) sejajar Cek IP: membaca
        // zona waktu runtime halaman akun ini sendiri, tanpa keluar.
        routeCheckTzBtn = Button(this).apply {
            text = "Cek Zona"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12.5f)
            isAllCaps = false
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(dp(10), 0, dp(10), 0)
            maxLines = 1
            minWidth = 0; minimumWidth = dp(72); minHeight = 0; minimumHeight = 0
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)).apply { marginStart = dp(6) }
            setOnClickListener { runRouteTimezoneCheck() }
        }
        routeBar.addView(routeShield); routeBar.addView(routeDot); routeBar.addView(routeText)
        routeBar.addView(routeCheckIpBtn); routeBar.addView(routeCheckTzBtn)
        contentFrame.addView(loadingPanel)
        contentFrame.addView(mainWebContainer)
        column.addView(accountTopBar)
        column.addView(routeBar)
        column.addView(contentFrame)

        popupOverlayRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.parseColor(if (dark) "#111315" else "#FFFFFF"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val popupHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor(if (dark) "#1C1F21" else "#F2F5FA"))
            setPadding(dp(12), dp(6), dp(10), dp(6))
            minimumHeight = dp(48)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        popupDomainLabel = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor(if (dark) "#F4F6F2" else "#111827"))
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            )
        }

        closePopupBtn = Button(this).apply {
            background = pillButtonBackground(dark)
            setTextColor(Color.parseColor(if (dark) "#F4F6F2" else "#191919"))
            stateListAnimator = null
            textSize = 12f
            isAllCaps = false
            // Tinggi minimum bawaan Android dinolkan (pola tombol Cek IP):
            // tanpa ini pilnya 48dp lebih dan header pop up jadi tebal.
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = dp(36)
            maxLines = 1
            setPadding(dp(14), 0, dp(14), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(10) }
            setOnClickListener {
                destroyPopupWebView()
            }
        }

        popupHeader.addView(popupDomainLabel)
        popupHeader.addView(closePopupBtn)

        popupWebContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }

        popupOverlayRoot.addView(popupHeader)
        popupOverlayRoot.addView(popupWebContainer)

        // Bilah unduhan (QC HP 1.0.47: "ketebelan gitu ga presisi lagi
        // saling tabrak"). Akarnya: Button bawaan Android yang tinggi
        // minimumnya tidak pernah dinolkan (pil 48dp lebih, padding yang
        // ditulis di kode tidak berpengaruh), dua label teks panjang +
        // X tanpa jarak antar tombol, dan teks status cuma sisa ruang
        // sampai kepotong dua baris sempit. Bentuk sekarang satu baris
        // ramping sekeluarga kapsul Zevu: penanda keadaan 24dp, judul +
        // nama berkas bertumpuk (nama dipotong di tengah, ekstensi tetap
        // terbaca), Buka sebagai pil aksen, folder cukup ikon, X polos.
        // Semua jarak tetap dan teks yang mengalah (bobot 1 + elipsis),
        // jadi nama sepanjang apa pun dan skala font berapa pun tidak
        // pernah ada yang bertabrakan. Murni tampilan: jalur unduhan
        // (blob, jembatan, MediaStore, watchdog, fail-closed) tidak
        // disentuh sama sekali.
        downloadBannerRoot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(8), dp(6), dp(8))
            elevation = dp(6).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply {
                setMargins(dp(12), 0, dp(12), dp(12))
            }
        }

        downloadStatusIcon = android.widget.ImageView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        downloadSpinner = ProgressBar(
            this, null, android.R.attr.progressBarStyleSmall,
        ).apply {
            isIndeterminate = true
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
        }
        downloadStatusSlot = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                marginEnd = dp(9)
            }
            addView(downloadStatusIcon)
            addView(downloadSpinner)
        }

        downloadBannerText = TextView(this).apply {
            text = ""
            textSize = 12.5f
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        downloadBannerDetail = TextView(this).apply {
            text = ""
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(2) }
        }
        downloadTextColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
            addView(downloadBannerText)
            addView(downloadBannerDetail)
        }

        downloadOpenBtn = Button(this).apply {
            textSize = 12.5f
            isAllCaps = false
            visibility = View.GONE
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = dp(36)
            maxLines = 1
            stateListAnimator = null
            setPadding(dp(15), 0, dp(15), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(10) }
            setOnClickListener { openLastDownloadedFile() }
        }

        downloadDirBtn = tombolIkon(
            AccountSessionLanguage.text("Folder Unduhan", "Downloads Folder"),
            ukuran = 36, jarak = 6,
        ) { openDownloadsFolder() }.apply {
            visibility = View.GONE
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }

        downloadCloseBtn = tombolIkon(
            AccountSessionLanguage.text("Tutup Pemberitahuan Unduhan", "Close Download Notice"),
            ukuran = 30, jarak = 2,
        ) { hideDownloadBanner() }.apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        downloadBannerRoot.addView(downloadStatusSlot)
        downloadBannerRoot.addView(downloadTextColumn)
        downloadBannerRoot.addView(downloadOpenBtn)
        downloadBannerRoot.addView(downloadDirBtn)
        downloadBannerRoot.addView(downloadCloseBtn)

        fullscreenContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        // QC HP 0.2.6 (video 14:20): chip kanan BAWAH niban navigasi
        // bawah Muse (ikon menu persis di situ), mau ketuk keyboard
        // malah kena menu lain. Sekarang pil tegak kecil di TEPI kanan
        // tengah-atas (navigasi situs mana pun ada di atas/bawah, bukan
        // di situ), bisa DIGESER Owner ke mana pun lalu nempel tepi
        // terdekat, posisinya diingat. Tombol 42dp terpisah jelas:
        // titik jalur di atas, keyboard, keluar. Geser baru mulai
        // sesudah jari jalan 10dp, ketukan biasa tidak pernah dicuri.
        chipRouteDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply {
                topMargin = dp(7); bottomMargin = dp(3)
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        chipKeyboardBtn = tombolIkon(
            AccountSessionLanguage.text("Keyboard Untuk Mengetik Di Halaman Ini", "Keyboard For Typing On This Page"),
            ukuran = 42, jarak = 0,
        ) { setKeyboardDiizinkan(!keyboardDiizinkan) }
        val chipKeluarBtn = tombolIkon(
            AccountSessionLanguage.text("Keluar Layar Penuh", "Exit Full Screen"),
            ukuran = 42, jarak = 0,
        ) { setLayarPenuh(false) }
        chipKeluarBtn.setImageDrawable(layarPenuhDrawable(
            Color.parseColor(if (dark) "#F4F6F2" else "#191919"), keluar = true))
        chipKanvasBtn = tombolIkon(
            AccountSessionLanguage.text("Kanvas Utuh", "Whole Canvas"),
            ukuran = 42, jarak = 0,
        ) { gantiModeKanvas() }
        layarPenuhChip = object : LinearLayout(this) {
            private var turunX = 0f; private var turunY = 0f
            private var asalX = 0f; private var asalY = 0f
            private var geser = false
            override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        turunX = ev.rawX; turunY = ev.rawY; asalX = x; asalY = y; geser = false
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (!geser && kotlin.math.hypot(ev.rawX - turunX, ev.rawY - turunY) > dp(10)) {
                            geser = true; return true
                        }
                    }
                }
                return false
            }
            @android.annotation.SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
                if (!geser) return super.onTouchEvent(ev)
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val induk = parent as? View
                        val maksX = ((induk?.width ?: width) - width).toFloat()
                        val maksY = ((induk?.height ?: height) - height - chipBawahPx).toFloat()
                        x = (asalX + ev.rawX - turunX).coerceIn(0f, maxOf(0f, maksX))
                        y = (asalY + ev.rawY - turunY).coerceIn(0f, maxOf(0f, maksY))
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        geser = false; simpanPosisiChip()
                    }
                }
                return true
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            // QC HP 18 Des: jangan terlalu transparan, jangan terlalu
            // tebal, tetap jelas di halaman putih maupun gelap. Latar
            // 92% (dulu 86%) dan digeser dari putih/hitam murni, jadi
            // chip terang tidak lagi persis sewarna halaman putih dan
            // chip gelap terangkat dari halaman gelap; tepi 1dp
            // ditegaskan secukupnya (terang 22% hitam, gelap 30% putih)
            // dan bayangan dirapatkan (4dp, tidak bleber). Ikon tetap
            // kontras penuh terhadap latar chip.
            elevation = dp(4).toFloat()
            setPadding(dp(3), dp(3), dp(3), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor(if (dark) "#EB262B2E" else "#EBF3F5F1"))
                setStroke(dp(1), Color.parseColor(if (dark) "#4DFFFFFF" else "#38000000"))
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            )
            addView(chipRouteDot)
            addView(chipKeyboardBtn)
            addView(chipKanvasBtn)
            addView(chipKeluarBtn)
        }
        // QC 0.3.1: chip gulir naik/turun, chip KECIL SENDIRI, bukan
        // menumpang chip layar penuh. Alasannya dari kode: chip layar
        // penuh cuma tampil saat layar penuh (setLayarPenuh), jadi
        // menumpang di situ berarti tombol gulir hilang di halaman
        // biasa (padahal di situ Owner menggulir chat panjang) atau
        // chip layar penuh dipaksa selalu tampil lengkap dengan tombol
        // keyboard/keluar yang tidak masuk akal di halaman biasa.
        // Chip ini pil tegak dua tombol 40dp di tepi kanan 56% dari
        // atas (chip layar penuh bawaannya 34%, jadi keduanya tidak
        // bertumpuk saat layar penuh), bisa digeser lalu nempel tepi
        // terdekat dan posisinya diingat, persis pelajaran chip lama.
        // Geserannya DIBATASI supaya tidak mengulang chip kanan bawah
        // yang dulu meniban menu Muse: tidak bisa naik ke header/bar
        // jalur dan tidak bisa turun ke 112dp terbawah (kolom chat +
        // navigasi bawah situs) atau 76dp di atas keyboard (kolom
        // chat yang naik bersama keyboard).
        val gulirAtasBtn = tombolGulir(-1, AccountSessionLanguage.text(
            "Gulir Ke Atas, Tahan Untuk Menggulir Terus",
            "Scroll Up, Hold To Keep Scrolling"))
        val gulirBawahBtn = tombolGulir(1, AccountSessionLanguage.text(
            "Gulir Ke Bawah, Tahan Untuk Menggulir Terus",
            "Scroll Down, Hold To Keep Scrolling"))
        val gulirPemisah = View(this).apply {
            setBackgroundColor(Color.parseColor(if (dark) "#33FFFFFF" else "#26000000"))
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(1)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        gulirChip = object : LinearLayout(this) {
            private var turunX = 0f; private var turunY = 0f
            private var asalX = 0f; private var asalY = 0f
            private var geser = false
            override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        turunX = ev.rawX; turunY = ev.rawY; asalX = x; asalY = y; geser = false
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        // 10dp sama seperti chip layar penuh: ketuk dan
                        // tahan diam tidak pernah dicuri jadi geseran,
                        // dan begitu geseran mulai tombol menerima
                        // ACTION_CANCEL sehingga guliran tahan berhenti.
                        if (!geser && kotlin.math.hypot(ev.rawX - turunX, ev.rawY - turunY) > dp(10)) {
                            geser = true; return true
                        }
                    }
                }
                return false
            }
            @android.annotation.SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
                if (!geser) return super.onTouchEvent(ev)
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val induk = parent as? View ?: return true
                        val (minY, maksY) = batasYGulir(induk)
                        x = (asalX + ev.rawX - turunX)
                            .coerceIn(0f, maxOf(0f, (induk.width - width).toFloat()))
                        y = (asalY + ev.rawY - turunY).coerceIn(minY, maksY)
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        geser = false; simpanPosisiChipGulir()
                    }
                }
                return true
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            // Latar/tepi/bayangan sama persis chip layar penuh yang
            // sudah lolos QC HP Owner (jelas di halaman putih maupun
            // gelap, tidak tebal, bayangan tidak bleber).
            elevation = dp(4).toFloat()
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor(if (dark) "#EB262B2E" else "#EBF3F5F1"))
                setStroke(dp(1), Color.parseColor(if (dark) "#4DFFFFFF" else "#38000000"))
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            )
            addView(gulirAtasBtn)
            addView(gulirPemisah)
            addView(gulirBawahBtn)
        }

        refreshKeyboardButtons()

        root.addView(column)
        root.addView(popupOverlayRoot)
        root.addView(downloadBannerRoot)
        root.addView(layarPenuhChip)
        root.addView(gulirChip)
        // Video layar penuh situs tetap paling atas; chip gulir juga
        // disembunyikan selama video itu tampil (perbaruiChipGulir).
        root.addView(fullscreenContainer)
        switcherSheet = AccountSwitcherSheet(this, root,
            onPick = { acc ->
                val spec = currentSpec
                if (spec != null && !acc.ringan) {
                    // Web-ke-web: activity ini ditahan sampai akun baru
                    // diikat, jadi tidak ada kedip tutup-buka.
                    AccountSwitcherState.beginPendingWebSwitch(spec.switchSeq)
                    tampilkanTujuanPindah(acc)
                }
                AccountSessionCoordinator.emitSwitchRequested("switch", acc.providerId, acc.uuid)
            },
            onAdd = {
                AccountSwitcherState.clearPending()
                AccountSessionCoordinator.emitSwitchRequested("add", currentSpec?.providerId ?: "", "")
                returnToAccountList()
            })
        // QC HP 0.3.4 (video tombol Hentikan Owner, dibedah 1.291 frame):
        // inset keyboard yang sampai ke listener ini adalah nilai AKHIR,
        // jadi padding dulu melompat setinggi keyboard dalam satu frame
        // sebelum keyboard-nya sendiri naik — bidang putih latar root
        // setinggi keyboard (frame 126/341/665), dan saat keyboard turun
        // viewport halaman melompat penuh dalam satu frame di tengah modal
        // Muse membuka (frame 594, modalnya lalu hilang sendiri).
        // Sekarang padding bawah mengikuti animasi IME sistem persis
        // (WindowInsetsAnimationCompat, jalur resmi Android): tepi bawah
        // WebView selalu menempel tepi atas keyboard, nol bidang kosong,
        // nol lompatan viewport. Keadaan akhir naik/turun persis sama
        // seperti sebelumnya — yang berubah cuma perjalanannya. Tanpa
        // animasi (perangkat lama, ganti orientasi) listener biasa yang
        // memasang nilainya, persis perilaku lama. Ini bukan tambalan
        // keyboard frontend yang dicabut: tidak ada transform, tidak ada
        // sumber kedua, satu-satunya yang bergerak padding yang memang
        // sudah dipasang di sini.
        var sysBarsTerakhir = androidx.core.graphics.Insets.NONE
        var imeTampilPx = 0
        var imeAnimasiJalan = false
        fun terapkanInsetBawah() {
            // Layar penuh: konten full HP, bawah cuma keyboard kalau nyala.
            val bars = if (layarPenuh) androidx.core.graphics.Insets.NONE else sysBarsTerakhir
            val bottomInset = maxOf(bars.bottom, imeTampilPx)
            contentFrame.setPadding(bars.left, 0, bars.right, bottomInset)
            popupWebContainer.setPadding(bars.left, 0, bars.right, bottomInset)
            val lp = downloadBannerRoot.layoutParams as FrameLayout.LayoutParams
            lp.setMargins(bars.left + dp(10), 0, bars.right + dp(10), bottomInset + dp(10))
            downloadBannerRoot.layoutParams = lp
            chipBawahPx = bottomInset
            if (layarPenuh) layarPenuhChip.post { pasangPosisiChip() }
            if (gulirChip.visibility == View.VISIBLE) gulirChip.post { pasangPosisiChipGulir() }
        }
        ViewCompat.setWindowInsetsAnimationCallback(root,
            object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_STOP) {
                override fun onPrepare(animation: WindowInsetsAnimationCompat) {
                    if (animation.typeMask and WindowInsetsCompat.Type.ime() != 0) {
                        imeAnimasiJalan = true
                    }
                }
                override fun onProgress(
                    insets: WindowInsetsCompat,
                    runningAnimations: MutableList<WindowInsetsAnimationCompat>,
                ): WindowInsetsCompat {
                    if (imeAnimasiJalan) {
                        imeTampilPx = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
                        terapkanInsetBawah()
                    }
                    return insets
                }
                override fun onEnd(animation: WindowInsetsAnimationCompat) {
                    if (animation.typeMask and WindowInsetsCompat.Type.ime() != 0) {
                        imeAnimasiJalan = false
                        // Nilai akhir dipasang listener biasa, bukan tebakan
                        // frame terakhir animasi.
                        ViewCompat.requestApplyInsets(root)
                    }
                }
            })
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sysBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            sysBarsTerakhir = sysBars
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeOn = ime.bottom > 0
            if (imeOn != imeKelihatan) {
                imeKelihatan = imeOn
                if (!imeOn) {
                    imeHilangMs = if (imeDitutupBack) 0L else SystemClock.elapsedRealtime()
                    imeDitutupBack = false
                }
            }
            // Selama animasi IME jalan, tinggi keyboard yang tampil
            // dipegang callback animasi; nilai akhir dari sini tidak
            // boleh melompatkan padding duluan.
            if (!imeAnimasiJalan) imeTampilPx = ime.bottom
            val bars = if (layarPenuh) androidx.core.graphics.Insets.NONE else sysBars
            AccountSwitcherState.bottomInsetPx = sysBars.bottom
            // Siklus 3 (QC HP 23 Des jam 8:21 pagi WIB): space kosong
            // segaris di paling atas dirapatkan lagi. Padding vertikal
            // bilah 6+6 -> 0+2, tinggi minimum 44 -> 40 (tombol tetap
            // 36dp, area ketuk nama tetap selebar header).
            accountTopBar.minimumHeight = dp(40) + bars.top
            accountTopBar.setPadding(
                dp(10) + bars.left,
                bars.top,
                dp(12) + bars.right,
                dp(2),
            )
            popupHeader.minimumHeight = dp(42) + bars.top
            popupHeader.setPadding(
                dp(12) + bars.left,
                bars.top,
                dp(10) + bars.right,
                dp(2),
            )
            terapkanInsetBawah()
            // Crosscheck WebView Chromium (19 Des, pertanyaan Owner):
            // dulu di sini CONSUMED, jadi pemberitahuan inset berhenti
            // di root dan WebView tidak pernah menerima kabar apa pun.
            // Jalur resmi Android/Chromium untuk aplikasi yang sudah
            // memasang padding-nya sendiri adalah menolkan jenis yang
            // sudah ditangani lalu tetap meneruskannya, supaya keadaan
            // dalam WebView (safe-area CSS, visual viewport) selalu
            // ter-reset ke ukuran halaman yang sebenarnya dan tidak
            // menyimpan padding hantu dari keadaan sebelumnya, termasuk
            // WebView parkir yang dipasang ulang. Nilainya nol semua,
            // jadi tidak ada padding ganda dan halaman tidak berubah
            // ukuran: keyboard tetap dipegang padding di atas, persis
            // seperti sebelumnya. IME sengaja TIDAK diteruskan apa
            // adanya ke WebView: di WebView, interactive-widget milik
            // situs tidak berlaku, jadi keyboard cuma mengecilkan
            // visual viewport dan kolom chat tetap di bawah yang
            // mengandalkan resizes-content bisa tenggelam di balik
            // keyboard di semua penyedia. Membalik arsitektur itu tanpa
            // bukti HP adalah judi, bukan perbaikan.
            WindowInsetsCompat.Builder(insets)
                .setInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout() or
                        WindowInsetsCompat.Type.ime(),
                    androidx.core.graphics.Insets.NONE,
                )
                .setVisible(WindowInsetsCompat.Type.ime(), false)
                .build()
        }
        // Kunci halaman berjalur (0.4.2): pemberitahuan jelas lalu
        // halaman mati sampai jalurnya terbukti lagi, bilah atas
        // tetap hidup buat pindah akun. Seluruh keputusannya di
        // RouteLock.kt; di sini hanya bagian yang memang milik
        // activity ini (fokus, keyboard, chip, muat ulang).
        kunciJalur = RouteLockController(
            context = this,
            handler = uiHandler,
            specKini = { currentSpec },
            wadah = {
                if (popupOverlayRoot.visibility == View.VISIBLE) popupWebContainer
                else contentFrame
            },
            namaTunnel = { vpsDisplayName(it.vpsName) },
            halamanPerluMuatUlang = { committedAuthority == null },
            saatKunci = {
                berhentikanGulir()
                hideFullscreenCustomView()
                tutupKeyboardSaja()
                listOfNotNull(mainWebView, popupWebView).forEach { wv ->
                    wv.clearFocus()
                    wv.isFocusable = false
                    wv.isFocusableInTouchMode = false
                }
                perbaruiChipGulir()
            },
            saatBuka = { muatUlang ->
                mainWebView?.let { wv ->
                    wv.isFocusable = mainInputEnabled
                    wv.isFocusableInTouchMode = mainInputEnabled
                }
                popupWebView?.let { wv ->
                    wv.isFocusable = popupInputEnabled
                    wv.isFocusableInTouchMode = popupInputEnabled
                }
                tunnelRecoverCycles = 0; tunnelGiveUpShown = false
                refreshRouteMarker()
                perbaruiChipGulir()
                // Halaman utuh yang cuma ditahan tidak dimuat ulang:
                // ketikan Owner di dalamnya tetap di tempatnya. Yang
                // gagal atau belum utuh dimuat sekali, sekarang lewat
                // jalur yang sudah terbukti.
                if (muatUlang) (if (popupOverlayRoot.visibility == View.VISIBLE) popupWebView
                    else mainWebView)?.let { wv ->
                    if (wv.url.isNullOrBlank() || wv.url == "about:blank") {
                        currentSpec?.let { wv.loadUrl(it.entryUrl) }
                    } else wv.reload()
                }
            },
            kembali = { returnToAccountList() },
            hidup = {
                !isDestroyed && !isFinishing &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            },
        ).also { it.mulai() }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun shieldDrawable(color: Int): android.graphics.drawable.Drawable {
        return object : android.graphics.drawable.Drawable() {
            override fun draw(c: android.graphics.Canvas) {
                val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color; style = android.graphics.Paint.Style.FILL
                }
                val path = android.graphics.Path().apply {
                    moveTo(w * .5f, h * .04f)
                    lineTo(w * .88f, h * .16f); lineTo(w * .88f, h * .48f)
                    cubicTo(w * .88f, h * .76f, w * .72f, h * .90f, w * .5f, h * .98f)
                    cubicTo(w * .28f, h * .90f, w * .12f, h * .76f, w * .12f, h * .48f)
                    lineTo(w * .12f, h * .16f); close()
                }
                c.drawPath(path, paint)
                paint.color = Color.WHITE
                paint.style = android.graphics.Paint.Style.STROKE
                paint.strokeWidth = w * .11f
                paint.strokeCap = android.graphics.Paint.Cap.ROUND
                paint.strokeJoin = android.graphics.Paint.Join.ROUND
                val check = android.graphics.Path().apply {
                    moveTo(w * .32f, h * .52f); lineTo(w * .46f, h * .66f); lineTo(w * .70f, h * .36f)
                }
                c.drawPath(check, paint)
            }
            override fun setAlpha(a: Int) {}
            override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
            @Deprecated("deprecated") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
    }

    private fun routePill(fill: IntArray, stroke: Int) = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT, fill,
    ).apply {
        cornerRadius = dp(20).toFloat()
        setStroke(dp(1), stroke)
    }

    private fun vpsDisplayName(raw: String?): String {
        val name = raw?.trim().orEmpty()
        return when {
            name.isEmpty() -> "VPS"
            name.startsWith("vps", ignoreCase = true) -> name
            else -> "VPS $name"
        }
    }

    /** Error mentah tidak pernah ke layar: nama host, path file, kode
     *  SOCKS, dan teks exception Android/Jaringan bukan kabar yang
     *  bisa ditindaklanjuti Owner (dan URL di dalamnya bisa membawa
     *  token). Hanya pesan yang kita tulis sendiri untuk Owner
     *  (IllegalState/IllegalArgument dari gerbang unduhan di berkas
     *  ini) yang diteruskan; sisanya jadi kalimat cadangannya. */
    private fun pesanAman(t: Throwable, cadangan: String): String =
        if (t is IllegalStateException || t is IllegalArgumentException) {
            t.message?.takeIf { it.isNotBlank() && !it.contains("://") } ?: cadangan
        } else cadangan

    private fun setLoadingStage(spec: AndroidAccountSessionSpec, page: Boolean) {
        val dark = AccountSessionTheme.dark
        loadingTitle.setTextColor(Color.parseColor(if (dark) "#F2F6EE" else "#172012"))
        loadingSub.setTextColor(Color.parseColor(if (dark) "#A7B3A2" else "#5D6B58"))
        val vps = spec.vpsSocksPort > 0
        val name = vpsDisplayName(spec.vpsName)
        if (page) {
            loadingTitle.text = AccountSessionLanguage.text(
                "Memuat ${spec.providerName}…", "Loading ${spec.providerName}…")
            loadingSub.text = if (vps) AccountSessionLanguage.text(
                "Melalui tunnel $name. Halaman dimuat setelah jalur terverifikasi.",
                "Through the $name tunnel. The page loads only after the route is proven.")
            else AccountSessionLanguage.text(
                "Sesi akun ini terpisah dari akun lain.",
                "This account's session is separate from the others.")
        } else {
            loadingTitle.text = if (vps) AccountSessionLanguage.text(
                "Menyiapkan Koneksi $name…", "Preparing The $name Connection…")
            else AccountSessionLanguage.text("Menyiapkan Akun…", "Preparing The Account…")
            loadingSub.text = if (vps) AccountSessionLanguage.text(
                "Koneksi tunnel diverifikasi terlebih dahulu. Apabila gagal, akun ditahan dan IP perangkat Anda tidak terungkap.",
                "The tunnel is proven first. If it fails, the account is held and your phone IP does not leak.")
            else AccountSessionLanguage.text(
                "Sesi akun ini terpisah dari akun lain.",
                "This account's session is separate from the others.")
        }
    }

    private fun refreshRouteMarker() {
        val spec = currentSpec ?: return
        val dark = AccountSessionTheme.dark
        fun dot(color: Int) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(color)
        }.also {
            chipRouteDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(color)
            }
        }
        routeCheckIpBtn.text = AccountSessionLanguage.text("Cek IP", "Check IP")
        routeCheckTzBtn.text = AccountSessionLanguage.text("Cek Zona", "Check Zone")
        if (spec.vpsSocksPort > 0) {
            // 0.4.1: hijau HANYA terbukti <=5 menit; jalan-tapi-belum-
            // dicek = kuning jujur; mati = merah ditahan.
            val jalan = VpsProfileManager.isConnectedByPort(this, spec.vpsSocksPort)
            val on = jalan && VpsProfileManager.isVerifiedByPort(this, spec.vpsSocksPort)
            val display = vpsDisplayName(spec.vpsName)
            val accent = Color.parseColor(
                if (on) "#16A34A" else if (jalan) "#D97706" else "#DC2626")
            routeBar.background = when {
                on -> routePill(
                    intArrayOf(Color.parseColor(if (dark) "#3822C55E" else "#2E22C55E"),
                        Color.parseColor(if (dark) "#1FB5F500" else "#1A84CC16")),
                    Color.parseColor("#594ADE80"),
                )
                jalan -> routePill(
                    intArrayOf(Color.parseColor("#38F59E0B"), Color.parseColor("#14F59E0B")),
                    Color.parseColor("#66FBBF24"),
                )
                else -> routePill(
                    intArrayOf(Color.parseColor("#38EF4444"), Color.parseColor("#14EF4444")),
                    Color.parseColor("#66F87171"),
                )
            }
            routeShield.setImageDrawable(shieldDrawable(accent))
            routeDot.background = dot(Color.parseColor(
                if (on) "#22C55E" else if (jalan) "#F59E0B" else "#EF4444"))
            routeText.setTextColor(Color.parseColor(when {
                on -> if (dark) "#86EFAC" else "#166534"
                jalan -> if (dark) "#FCD34D" else "#92400E"
                else -> if (dark) "#FCA5A5" else "#991B1B"
            }))
            routeText.text = when {
                on -> display + (spec.vpsEgressIp?.takeIf { it.isNotBlank() }?.let { " · $it" }
                    ?: AccountSessionLanguage.text(" · Terhubung", " · Up"))
                jalan -> display + AccountSessionLanguage.text(
                    " · Jalan, Belum Dicek Lagi", " · Running, Not Rechecked Yet")
                else -> display + AccountSessionLanguage.text(" · Akun Ditahan", " · Account Held")
            }
        } else if (!spec.proxyUrl.isNullOrBlank()) {
            routeBar.background = routePill(
                intArrayOf(Color.parseColor(if (dark) "#3822C55E" else "#2E22C55E"),
                    Color.parseColor(if (dark) "#1FB5F500" else "#1A84CC16")),
                Color.parseColor("#594ADE80"))
            // Proxy bukan profil tunnel tidak punya verifikator di sini:
            // kuning jujur, bukan hijau tanpa bukti.
            routeShield.setImageDrawable(shieldDrawable(Color.parseColor("#D97706")))
            routeDot.background = dot(Color.parseColor("#F59E0B"))
            routeText.setTextColor(Color.parseColor(if (dark) "#FCD34D" else "#92400E"))
            routeText.text = AccountSessionLanguage.text(
                "Melalui Proxy Akun · Belum Dicek", "Through The Account Proxy · Not Checked")
        } else {
            routeBar.background = routePill(
                intArrayOf(Color.parseColor(if (dark) "#1FFFFFFF" else "#14000000"),
                    Color.parseColor(if (dark) "#14FFFFFF" else "#0D000000")),
                Color.parseColor(if (dark) "#2EFFFFFF" else "#1F000000"))
            routeShield.setImageDrawable(shieldDrawable(Color.parseColor(if (dark) "#9CA3AF" else "#6B7280")))
            routeDot.background = dot(Color.parseColor("#9CA3AF"))
            routeText.setTextColor(Color.parseColor(if (dark) "#C3C8CF" else "#4B5563"))
            routeText.text = AccountSessionLanguage.text(
                "Langsung · IP WiFi/Data Anda", "Direct · Your WiFi/Data IP")
        }
        for (btn in listOf(routeCheckIpBtn, routeCheckTzBtn)) {
            btn.setTextColor(routeText.currentTextColor)
            btn.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), routeText.currentTextColor)
            }
        }
        routeCheckIpBtn.alpha = if (ipCheckRunning.get()) 0.55f else 1f
    }

    private fun ipCheckTimeLabel(ms: Long): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val english = AccountSessionLanguage.english
        val part = when {
            hour < 11 -> if (english) "in the morning" else "pagi"
            hour < 15 -> if (english) "midday" else "siang"
            hour < 19 -> if (english) "in the afternoon" else "sore"
            else -> if (english) "at night" else "malam"
        }
        val clock = String.format(java.util.Locale.US, "%02d:%02d", hour, cal.get(java.util.Calendar.MINUTE))
        return if (english) "Checked $clock $part" else "Diperiksa pukul $clock $part"
    }

    /** Probe zona waktu halaman foreground ini (dipakai tombol Cek
     *  Zona dan perintah probeAccountTimezone dari Mode Ringan). */
    fun probeTimezone(expectedTz: String, uuid: String, done: (TimezoneProbe.Result?) -> Unit) {
        val spec = currentSpec
        val wv = mainWebView
        if (spec == null || wv == null || (uuid.isNotBlank() && spec.uuid != uuid)) {
            done(null); return
        }
        // Zona jalur semua negara: spec kosong (sinkronisasi frontend
        // belum sampai, mis. Los Angeles) diturunkan dari profil rute
        // port SOCKS, lalu script zona disuntikkan sebelum probe.
        val expected = expectedTz.ifBlank { spec.timezone ?: "" }
            .ifBlank {
                if (spec.vpsSocksPort > 0) VpsProfileManager.zonaJalur(this, spec.vpsSocksPort)
                // QC 0.4.10: jalur Langsung WiFi/Data zonanya memang
                // zona perangkat. Kosong dulu terbaca merah Zona
                // Tidak Cocok padahal halaman+iframe sudah sama.
                else if (spec.proxyUrl.isNullOrBlank())
                    java.util.TimeZone.getDefault().id ?: ""
                else ""
            }
        val probe = {
            wv.evaluateJavascript(TimezoneProbe.PROBE_JS) { raw ->
                done(TimezoneProbe.parse(raw, expected))
            }
        }
        if (expected.isNotBlank() && spec.timezone.isNullOrBlank()) {
            wv.evaluateJavascript(TimezoneProbe.tzScript(expected)) { probe() }
        } else probe()
    }

    private fun runRouteTimezoneCheck() {
        val spec = currentSpec ?: return
        val routeLabel = if (spec.vpsSocksPort > 0) vpsDisplayName(spec.vpsName)
            else AccountSessionLanguage.text("Langsung", "Direct")
        probeTimezone(spec.timezone ?: "", spec.uuid) { r ->
            if (isDestroyed || currentSpec !== spec) return@probeTimezone
            if (r == null) {
                ipPopup.failed(null, AccountSessionLanguage.text(
                    "Halaman akun belum siap dibaca zona waktunya. Tunggu halaman selesai dimuat, lalu ketuk Cek Zona lagi.",
                    "The account page is not ready to read its time zone yet. Wait for it to finish loading, then tap Check Zone again."),
                ) { runRouteTimezoneCheck() }
            } else {
                ipPopup.timezoneResult(r, routeLabel) {
                    val wv = mainWebView
                    val tzJalur = if (spec.vpsSocksPort > 0)
                        VpsProfileManager.zonaJalur(this, spec.vpsSocksPort) else ""
                    if (wv != null && tzJalur.isNotBlank() && spec.timezone.isNullOrBlank()) {
                        wv.evaluateJavascript(TimezoneProbe.tzScript(tzJalur)) { wv.reload() }
                    } else wv?.reload()
                }
            }
        }
    }

    /** Cek IP akun yang sedang terbuka. Akun VPS HANYA lewat SOCKS tunnel
     *  profilnya — tunnel mati pop up-nya ditahan merah dan tidak ada cek
     *  apa pun yang jalan, IP HP tidak pernah tampil seolah IP VPS. Akun
     *  Langsung dicek direct dan dilabeli IP WiFi/Data HP. */
    private fun runRouteIpCheck() {
        val spec = currentSpec ?: return
        if (!ipCheckRunning.compareAndSet(false, true)) return
        val seq = ipCheckSeq.incrementAndGet()
        val vps = spec.vpsSocksPort > 0
        val display = vpsDisplayName(spec.vpsName)
        refreshRouteMarker()
        if (vps && !VpsProfileManager.isConnectedByPort(this, spec.vpsSocksPort)) {
            ipCheckRunning.set(false)
            refreshRouteMarker()
            ipPopup.held(display) { reconnectThenCheck(spec) }
            return
        }
        if (!vps && !spec.proxyUrl.isNullOrBlank()) {
            ipCheckRunning.set(false)
            refreshRouteMarker()
            ipPopup.failed(null, AccountSessionLanguage.text(
                "Akun ini menggunakan proxy lain, bukan profil VPS, sehingga pemeriksaan IP tunnel tidak tersedia. Pemeriksaan langsung tidak dilakukan agar IP perangkat Anda tidak tampil sebagai IP proxy.",
                "This account uses another proxy, not a VPS profile, so the tunnel IP check is not available here. It is not checked directly, so your phone IP never shows up as the proxy IP."),
            ) { runRouteIpCheck() }
            return
        }
        ipPopup.checking(if (vps) display else null) {
            // Batalkan: hasil yang datang belakangan dibuang.
            ipCheckSeq.incrementAndGet()
            ipCheckRunning.set(false)
            refreshRouteMarker()
        }
        Thread({
            var show: (() -> Unit)? = null
            try {
                if (vps) {
                    val (profile, r) = VpsProfileManager.checkIpByPort(this, spec.vpsSocksPort)
                    val expected = profile.egressIp?.takeIf { it.isNotBlank() }
                        ?: spec.vpsEgressIp?.takeIf { it.isNotBlank() }
                    val place = listOfNotNull(r.city ?: r.region, r.country)
                        .joinToString(", ").takeIf { it.isNotBlank() }
                    val kind = when {
                        expected == null -> "nobase"
                        r.ip == expected -> "ok"
                        else -> "mismatch"
                    }
                    show = {
                        ipPopup.result(kind, display, r.ip, place, expected,
                            ipCheckTimeLabel(r.checkedAtMs)) { runRouteIpCheck() }
                    }
                } else {
                    val r = IpCheck.checkDirect()
                    val place = listOfNotNull(r.city ?: r.region, r.country)
                        .joinToString(", ").takeIf { it.isNotBlank() }
                    show = {
                        ipPopup.result("direct", null, r.ip, place, null,
                            ipCheckTimeLabel(r.checkedAtMs)) { runRouteIpCheck() }
                    }
                }
            } catch (e: Exception) {
                val detail = AccountSessionLanguage.text(
                    "Pemeriksaan IP tidak mendapat jawaban. Akun ini tetap ditahan pada jalurnya dan tidak diperiksa melalui WiFi/Data Anda; periksa server atau jaringan, lalu cek ulang.",
                    "The IP check got no answer. This account stays on its own route and was not checked over your WiFi/Data; check the server or network, then try again.")
                show = {
                    if (vps && !VpsProfileManager.isConnectedByPort(this, spec.vpsSocksPort)) {
                        ipPopup.held(display) { reconnectThenCheck(spec) }
                    } else {
                        ipPopup.failed(if (vps) display else null, detail) { runRouteIpCheck() }
                    }
                }
            }
            uiHandler.post {
                if (seq != ipCheckSeq.get()) return@post
                ipCheckRunning.set(false)
                if (!isDestroyed && currentSpec === spec) {
                    show?.invoke()
                    refreshRouteMarker()
                }
            }
        }, "route-ip-check").apply { isDaemon = true; start() }
    }

    private fun reconnectThenCheck(spec: AndroidAccountSessionSpec) {
        val display = vpsDisplayName(spec.vpsName)
        ipPopup.checking(display, tunnelUp = false) { ipCheckSeq.incrementAndGet() }
        val seq = ipCheckSeq.incrementAndGet()
        Thread({
            val ok = try {
                VpsProfileManager.ensureByPort(this, spec.vpsSocksPort); true
            } catch (_: Exception) { false }
            uiHandler.post {
                if (isDestroyed || currentSpec !== spec || seq != ipCheckSeq.get()) return@post
                refreshRouteMarker()
                if (kunciJalurAktif()) {
                    // Kunci yang memutuskan layar dibuka atau tidak,
                    // dari bukti manajer yang sama. Kartu Cek IP tidak
                    // memuat ulang halaman di belakang kunci.
                    ipPopup.close(instant = true)
                    kunciJalur?.nilai()
                    return@post
                }
                if (ok) {
                    // Tunnel nyala lagi: halaman yang tadi ditahan dimuat
                    // ulang LEWAT tunnel, lalu IP-nya dibuktikan.
                    tunnelRecoverCycles = 0; tunnelGiveUpShown = false
                    mainWebView?.reload()
                    runRouteIpCheck()
                } else {
                    ipPopup.held(display) { reconnectThenCheck(spec) }
                }
            }
        }, "route-ip-reconnect").apply { isDaemon = true; start() }
    }

    private val routeMarkerLoop = object : Runnable {
        override fun run() {
            if (isDestroyed) return
            refreshRouteMarker()
            uiHandler.postDelayed(this, 4_000)
        }
    }

    /** Tunnel putus tengah halaman/login: halaman ditahan fail-closed
     *  (proxy tetap terpasang, tidak pernah reload direct), tunnel
     *  disambung ulang dengan backoff, sesudah nyala halaman dimuat ulang
     *  LEWAT tunnel. */
    private fun recoverTunnelAndReload(spec: AndroidAccountSessionSpec) {
        if (spec.vpsSocksPort <= 0) return
        // Terkunci = kunci yang menyambung ulang, melaporkan
        // percobaannya, dan memuat ulang sesudah terbukti. Dua
        // pemulihan yang sama-sama memuat ulang hanya menumpuk toast
        // dan membuka jendela yang tidak perlu.
        if (kunciJalurAktif()) return
        // Anggaran putaran (lihat tunnelRecoverCycles): habis = berhenti
        // mencoba sendiri, kabari sekali, halaman tetap ditahan di bawah
        // proxy-nya. Segarkan/Cek IP ketukan Owner menghidupkan lagi.
        if (tunnelRecoverCycles >= 3) {
            if (!tunnelGiveUpShown) {
                tunnelGiveUpShown = true
                Toast.makeText(
                    this,
                    AccountSessionLanguage.text(
                        "Tunnel belum kembali sesudah dicoba beberapa kali, jadi Zevu berhenti memuat ulang sendiri. Akun ini tetap ditahan; ketuk Cek IP atau Segarkan untuk mencoba lagi.",
                        "The tunnel did not come back after a few tries, so Zevu stopped reloading on its own. This account stays held; tap Check IP or Refresh to try again."),
                    Toast.LENGTH_LONG,
                ).show()
                refreshRouteMarker()
            }
            return
        }
        if (!tunnelRecovering.compareAndSet(false, true)) return
        val cycle = tunnelRecoverCycles++
        Thread({
            try {
                // Jeda ANTAR putaran, bukan cuma antar percobaan sambung:
                // putaran yang "sukses" menyambung listener lokal lalu
                // halamannya gagal lagi tidak boleh berputar seketika.
                val jedaMs = longArrayOf(0L, 15_000L, 45_000L)[cycle.coerceIn(0, 2)]
                if (jedaMs > 0) Thread.sleep(jedaMs)
                for (delaySec in longArrayOf(0, 2, 5, 10, 20)) {
                    if (delaySec > 0) Thread.sleep(delaySec * 1000)
                    if (isDestroyed || currentSpec !== spec) return@Thread
                    try {
                        VpsProfileManager.ensureByPort(this, spec.vpsSocksPort)
                        uiHandler.post {
                            refreshRouteMarker()
                            if (kunciJalurAktif()) {
                                kunciJalur?.nilai()
                            } else if (!isDestroyed && currentSpec === spec) {
                                Toast.makeText(this, "Tunnel VPS terhubung kembali. Halaman dimuat ulang melalui VPS.", Toast.LENGTH_SHORT).show()
                                mainWebView?.reload()
                            }
                        }
                        return@Thread
                    } catch (_: Exception) { /* coba lagi backoff berikut */ }
                }
                uiHandler.post { refreshRouteMarker() }
            } catch (_: InterruptedException) {
            } finally { tunnelRecovering.set(false) }
        }, "vps-page-recover").apply { isDaemon = true; start() }
    }

    /** Ketuk akun = nama tujuan langsung naik ke header (QC HP
     *  19 Des 2026), tapi halaman lama TETAP tampil padat sampai
     *  halaman tujuan commit (swap atomik 1.0.65): menyembunyikan
     *  halaman lama di ketukan cuma mengganti chat yang sedang
     *  dibaca dengan kerangka memuat, lalu chat tujuan datang
     *  bertahap di atasnya. Kerangka memuat hanya tampil kalau
     *  memang belum ada halaman yang tampil. Header tetap hidup:
     *  lembar bisa dibuka lagi dan akun lain diketuk selagi yang
     *  ini memuat, ketukan terbaru menang. Jaring 15 detik hanya
     *  menilai ketukannya sendiri. */
    private fun tampilkanTujuanPindah(acc: SwitcherAccount) {
        // Ganti akun dari halaman terkunci memang harus bisa: kartu
        // kunci akun lama minggir, kerangka tujuan yang tampil.
        kunciJalur?.tunda()
        if (tujuanPindah == null) judulSebelumPindah = headerTitleView.text
        tujuanPindah = acc
        val gen = ++pindahGen
        val penyedia = acc.status.substringBefore(" ·").ifBlank { acc.providerId }
        headerTitleView.text = "$penyedia · ${acc.alias}"
        val dark = AccountSessionTheme.dark
        loadingTitle.setTextColor(Color.parseColor(if (dark) "#F2F6EE" else "#172012"))
        loadingSub.setTextColor(Color.parseColor(if (dark) "#A7B3A2" else "#5D6B58"))
        loadingTitle.text = AccountSessionLanguage.text(
            "Memuat ${acc.alias}…", "Loading ${acc.alias}…")
        loadingSub.text = AccountSessionLanguage.text(
            "Halaman akun ini dimuat di sini. Anda dapat berpindah lagi kapan pun.",
            "This account's page loads here. You can switch again at any time.")
        // Halaman lama tidak di-INVISIBLE-kan dan kerangka memuat
        // tidak menutupinya: yang Owner lihat tetap chat lama
        // utuh sampai swap atomik ke tujuan yang sudah commit.
        if (mainWebView?.visibility != View.VISIBLE) {
            loadingPanel.animate().cancel(); loadingPanel.alpha = 1f
            loadingPanel.visibility = View.VISIBLE
            loadingPanel.bringToFront()
        } else {
            loadingPanel.visibility = View.GONE
        }
        uiHandler.postDelayed({
            if (gen == pindahGen && tujuanPindah === acc) {
                AccountSwitcherState.clearPending()
                switcherHeld()
            }
        }, 15_000)
    }

    private fun pulihkanSebelumPindah() {
        if (tujuanPindah == null) return
        tujuanPindah = null
        pindahGen++
        headerTitleView.text = judulSebelumPindah
        loadingPanel.visibility = View.GONE
        mainWebView?.visibility = View.VISIBLE
        // Pindah gagal = halaman lama kembali dengan kuncinya, kalau
        // jalurnya memang masih belum terbukti.
        kunciJalur?.lanjut()
    }

    /** Lepas halaman lama sesudah swap (atau saat bind gagal /
     *  activity hancur): diparkir hangat kalau direct + reusable,
     *  selain itu dihancurkan. Listener/jembatan dilepas dulu
     *  supaya halaman parkir tidak menunjuk activity ini. */
    private fun lepasHalamanLama(parkir: Boolean) {
        val lama = halamanLama ?: return
        val specLama = halamanLamaSpec
        halamanLama = null
        halamanLamaSpec = null
        lama.clearFocus()
        lama.setOnTouchListener(null)
        lama.setDownloadListener(null)
        lama.removeJavascriptInterface(ANDROID_DOWNLOAD_BRIDGE_NAME)
        lama.removeJavascriptInterface("__zevuKanvasBridge")
        lama.webChromeClient = null
        lama.visibility = View.INVISIBLE
        (lama.parent as? ViewGroup)?.removeView(lama)
        if (parkir && specLama != null && specLama.proxyUrl.isNullOrBlank() &&
            specLama.vpsSocksPort <= 0 && RecentAccountPages.isReusable(lama, specLama)
        ) {
            RecentAccountPages.park(lama, specLama)
        } else {
            runCatching { lama.stopLoading() }
            lama.destroy()
        }
    }

    /** Swap atomik sekali jalan: halaman tujuan yang sudah siap
     *  tampil padat, kerangka memuat hilang, halaman lama
     *  diparkir -- semua di frame yang sama, tanpa fade dan tanpa
     *  dua permukaan kelihatan bergantian. Dipanggil dari commit
     *  + visual state, dari halaman hangat yang langsung siap,
     *  dan dari revealCommittedSession Rust; yang kedua dan
     *  seterusnya tidak mengubah apa pun. */
    private fun tampilkanHalamanSiap(wv: WebView, spec: AndroidAccountSessionSpec) {
        if (mainWebView !== wv || currentSpec !== spec) return
        val sudahTampil = wv.visibility == View.VISIBLE && halamanLama == null &&
            loadingPanel.visibility != View.VISIBLE
        // Latar padat sewarna tema, tidak pernah TRANSPARENT:
        // reveal-dini transparan lama adalah akar layar hitam +
        // chat bertahap tumpang tindih (dibuang 1.0.65).
        wv.setBackgroundColor(
            if (AccountSessionTheme.dark) Color.rgb(17, 19, 21) else Color.WHITE)
        wv.visibility = View.VISIBLE
        loadingPanel.animate().cancel()
        loadingPanel.visibility = View.GONE
        loadingPanel.alpha = 1f
        lepasHalamanLama(parkir = true)
        if (!spec.groupTurn) {
            wv.isFocusable = !kunciJalurAktif()
            wv.isFocusableInTouchMode = !kunciJalurAktif()
            mainInputEnabled = true
        }
        // Halaman yang baru datang tidak boleh menimpa kartu kunci.
        kunciJalur?.segarkanWadah()
        perbaruiChipGulir()
        if (!sudahTampil && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            startIdentityProbeLoop(spec)
        }
    }

    /** Muatan dingin/reload tema: WebView tetap INVISIBLE di
     *  belakang kerangka memuat (atau halaman lama yang masih
     *  tampil) sampai onPageCommitVisible, lalu postVisualState
     *  Callback memastikan cat pertamanya benar-benar sampai
     *  layar sebelum swap sekali. Jaring 600 ms hanya kalau
     *  callback visual ditahan sistem untuk view INVISIBLE --
     *  swap-nya tetap sekali, dijaga tampilGen + keadaan tampil. */
    private fun jadwalTampilSesudahCommit(
        wv: WebView, spec: AndroidAccountSessionSpec, gen: Int,
    ) {
        if (spec.groupTurn) return
        var sudah = false
        fun swapSekali() {
            if (sudah || gen != tampilGen) return
            sudah = true
            tampilkanHalamanSiap(wv, spec)
        }
        uiHandler.postDelayed({ swapSekali() }, 600L)
        runCatching {
            wv.postVisualStateCallback(gen.toLong(),
                object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) {
                        uiHandler.post { swapSekali() }
                    }
                })
        }.onFailure { swapSekali() }
    }

    /** Pilihan Kanvas Utuh (bawaan) / Kanvas Besar, diingat antar
     *  sesi. Utuh = seluruh jendela browser cloud masuk ke ruangnya
     *  (sedikit lebih kecil, nol kepotong); Besar = ukuran asli Muse
     *  persis, bagian bawahnya dapat tertutup bilah Muse. Satu tombol
     *  di chip layar penuh, nyala aksen saat Utuh. */
    private fun kanvasUtuhDipilih(): Boolean =
        getSharedPreferences("zevu-chip", android.content.Context.MODE_PRIVATE)
            .getBoolean("kanvasUtuh", true)

    private fun refreshKanvasButton() {
        if (!::chipKanvasBtn.isInitialized) return
        val utuh = kanvasUtuhDipilih()
        val dark = AccountSessionTheme.dark
        val fg = if (utuh) AccountSwitcherState.onAccent
            else Color.parseColor(if (dark) "#F4F6F2" else "#191919")
        chipKanvasBtn.background = if (utuh) GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(AccountSwitcherState.accent)
        } else null
        chipKanvasBtn.setImageDrawable(garisDrawable(fg) { c, p, w, h ->
            p.strokeWidth = w * .085f
            // Bingkai layar; Utuh = jendela kecil utuh di dalamnya,
            // Besar = jendela meluber melewati bingkai bawah.
            c.drawRoundRect(w * .14f, h * .10f, w * .86f, h * .90f, w * .10f, w * .10f, p)
            if (utuh) c.drawRoundRect(w * .30f, h * .24f, w * .70f, h * .76f, w * .06f, w * .06f, p)
            else {
                c.drawLine(w * .30f, h * .24f, w * .70f, h * .24f, p)
                c.drawLine(w * .30f, h * .24f, w * .30f, h * .98f, p)
                c.drawLine(w * .70f, h * .24f, w * .70f, h * .98f, p)
            }
        })
        chipKanvasBtn.contentDescription = if (utuh)
            AccountSessionLanguage.text("Kanvas Utuh Aktif, Ketuk Untuk Kanvas Besar", "Whole Canvas On, Tap For Large Canvas")
        else
            AccountSessionLanguage.text("Kanvas Besar Aktif, Ketuk Untuk Kanvas Utuh", "Large Canvas On, Tap For Whole Canvas")
    }

    // ---- Ketukan kanvas asli manusia (perintah Owner 19 Des sore) ----
    // Kanvas Utuh mengecilkan kanvas remote, klien Muse memetakan
    // ketukan ke ruang ukuran lamanya. Obat kemarin mencegat event di
    // JavaScript lalu mengirim event buatan (isTrusted false); Owner
    // menolak ketukan yang kelihatan bukan manusia. Sekarang yang
    // diubah hanya POSISI MotionEvent sistem yang sama, di listener
    // sentuh WebView (dipanggil View.dispatchTouchEvent sebelum
    // onTouchEvent WebView), lewat MotionEvent.transform(Matrix) --
    // semua jari + titik riwayat gerakannya ikut, tekanan/ukuran/
    // waktu/jenis jari utuh dari layar Owner. Event yang lahir di
    // halaman dibuat mesin input Chromium sendiri, jadi tepercaya
    // (isTrusted true) persis ketukan biasa; tidak ada event buatan.
    // Listener, bukan subclass WebView: WebView akun diparkir dan
    // dipakai lagi antar activity (RecentAccountPages), listener
    // dipasang ulang tiap bind jadi tidak pernah menunjuk activity
    // lama. Satu gestur diputuskan sekali di jari pertama: halaman
    // ditanya dulu (gerbang di KANVAS_FIT_SCRIPT -- titik di dalam
    // kotak tampil, yang teratas bukan modal Muse, fit masih utuh,
    // lapisan input diperluas sementara ke kotak asli supaya
    // ketukan menu tidak jatuh di bilah Muse), event yang datang
    // selagi menunggu diantre persis urutannya, lalu matriks yang
    // sama dipakai seluruh gestur (jari kedua, cubit, geser keluar
    // kotak -- sasaran sentuh memang terkunci sejak jari turun).
    // Di luar kotak, mode Besar, pop up, roda gulir chip, keyboard:
    // nol sentuhan. Gerbang lambat/gagal = gestur jalan normal tanpa
    // diubah, tidak pernah hilang.
    private data class KotakKanvas(
        val tjL: Double, val tjT: Double, val tjW: Double, val tjH: Double,
        val aL: Double, val aT: Double, val aW: Double, val aH: Double,
        val vvW: Double, val vvH: Double, val vvX: Double, val vvY: Double,
    )

    private var kanvasPetunjuk: KotakKanvas? = null
    private var sentuhMatriks: android.graphics.Matrix? = null
    private var sentuhGeserX = 0f
    private var sentuhGeserY = 0f
    private var sentuhMenunggu = false
    private var sentuhLewati = false
    private var sentuhGen = 0
    private val sentuhAntre = ArrayList<android.view.MotionEvent>()

    inner class KanvasBridge {
        @JavascriptInterface
        fun lapor(s: String) {
            val k = parseKotakKanvas(s) ?: return
            uiHandler.post { kanvasPetunjuk = k }
        }

        @JavascriptInterface
        fun mati() {
            uiHandler.post { kanvasPetunjuk = null }
        }
    }

    private val kanvasBridge = KanvasBridge()

    private fun parseKotakKanvas(s: String?): KotakKanvas? = runCatching {
        val o = JSONObject(s ?: return null)
        val tj = o.getJSONObject("tujuan"); val a = o.getJSONObject("asal")
        val vv = o.getJSONObject("vv")
        val k = KotakKanvas(
            tj.getDouble("left"), tj.getDouble("top"),
            tj.getDouble("width"), tj.getDouble("height"),
            a.getDouble("left"), a.getDouble("top"),
            a.getDouble("width"), a.getDouble("height"),
            vv.getDouble("w"), vv.getDouble("h"),
            vv.getDouble("ox"), vv.getDouble("oy"),
        )
        // Angka tidak masuk akal tidak pernah dipakai.
        if (k.tjW < 80 || k.tjH < 80 || k.aW < k.tjW * 0.9 || k.aH < k.tjH * 0.9 ||
            k.aW > k.tjW * 2.5 || k.aH > k.tjH * 2.5 || k.vvW < 80 || k.vvH < 80
        ) null else k
    }.getOrNull()

    /** Piksel CSS halaman -> piksel Android WebView. visualViewport
     *  yang menjembatani density + zoom halaman: lebar viewport
     *  kelihatan dalam CSS selalu terbentang persis selebar WebView,
     *  offsetnya titik awalnya di ruang klien. Tanpa zoom (keadaan
     *  biasa) ini sama persis dengan kali density. */
    private fun cssKeAndroidX(k: KotakKanvas, wv: WebView, x: Double): Double =
        (x - k.vvX) / k.vvW * wv.width

    private fun cssKeAndroidY(k: KotakKanvas, wv: WebView, y: Double): Double =
        (y - k.vvY) / k.vvH * wv.height

    private fun matriksKanvas(k: KotakKanvas, wv: WebView): android.graphics.Matrix {
        val sx = k.aW / k.tjW; val sy = k.aH / k.tjH
        val tjL = cssKeAndroidX(k, wv, k.tjL); val tjT = cssKeAndroidY(k, wv, k.tjT)
        val aL = cssKeAndroidX(k, wv, k.aL); val aT = cssKeAndroidY(k, wv, k.aT)
        return android.graphics.Matrix().apply {
            setScale(sx.toFloat(), sy.toFloat())
            postTranslate((aL - tjL * sx).toFloat(), (aT - tjT * sy).toFloat())
        }
    }

    private fun sentuhSelesai(wv: WebView) {
        sentuhMatriks = null; sentuhGeserX = 0f; sentuhGeserY = 0f
        runCatching {
            wv.evaluateJavascript(
                "window.__zevuFitSentuhSelesai && __zevuFitSentuhSelesai()", null,
            )
        }
    }

    /** Lepas antrean gestur yang ditahan gerbang, urut persis.
     *  [m] null = jalan normal tanpa diubah sama sekali. */
    private fun lepasAntreSentuh(wv: WebView, m: android.graphics.Matrix?) {
        sentuhMenunggu = false
        val antre = ArrayList(sentuhAntre); sentuhAntre.clear()
        var berakhir = false
        sentuhMatriks = m
        sentuhLewati = true
        try {
            for ((i, e) in antre.withIndex()) {
                m?.let {
                    e.transform(it)
                    if (i == 0) {
                        // Tepi paling bawah kotak asli bisa di luar
                        // layar (kanvas Muse memang meluber): jari
                        // turun dijepit masuk 1px supaya ketukannya
                        // tidak hilang, geseran yang sama untuk
                        // seluruh gestur. Menu bawah tetap kena.
                        sentuhGeserX = e.x.coerceIn(0f, (wv.width - 1).toFloat()) - e.x
                        sentuhGeserY = e.y.coerceIn(0f, (wv.height - 1).toFloat()) - e.y
                    }
                    if (sentuhGeserX != 0f || sentuhGeserY != 0f)
                        e.offsetLocation(sentuhGeserX, sentuhGeserY)
                }
                val aksi = e.actionMasked
                if (aksi == android.view.MotionEvent.ACTION_UP ||
                    aksi == android.view.MotionEvent.ACTION_CANCEL
                ) berakhir = true
                runCatching { wv.dispatchTouchEvent(e) }
                e.recycle()
            }
        } finally {
            sentuhLewati = false
        }
        if (berakhir && m != null) sentuhSelesai(wv)
        if (berakhir) { sentuhMatriks = null; sentuhGeserX = 0f; sentuhGeserY = 0f }
    }

    private fun tanganiSentuhUtama(wv: WebView, ev: android.view.MotionEvent): Boolean {
        // Lapis kedua sesudah kartu kunci yang menutup area web:
        // gestur yang entah bagaimana sampai ke WebView tetap mati
        // di sini, sebelum gerbang kanvas atau halaman melihatnya.
        if (kunciJalurAktif()) return true
        if (!mainInputEnabled) return true
        if (sentuhLewati) return false
        if (ev.source and android.view.InputDevice.SOURCE_TOUCHSCREEN == 0) return false
        if (sentuhMenunggu) {
            sentuhAntre.add(android.view.MotionEvent.obtain(ev))
            return true
        }
        sentuhMatriks?.let { m ->
            ev.transform(m)
            if (sentuhGeserX != 0f || sentuhGeserY != 0f)
                ev.offsetLocation(sentuhGeserX, sentuhGeserY)
            val aksi = ev.actionMasked
            if (aksi == android.view.MotionEvent.ACTION_UP ||
                aksi == android.view.MotionEvent.ACTION_CANCEL
            ) sentuhSelesai(wv)
            return false // event sistem yang sama, lanjut ke WebView
        }
        if (ev.actionMasked != android.view.MotionEvent.ACTION_DOWN) return false
        val k = kanvasPetunjuk ?: return false
        if (wv !== mainWebView || !layarPenuh || customView != null ||
            popupOverlayRoot.visibility == View.VISIBLE || !kanvasUtuhDipilih() ||
            wv.width <= 0 || wv.height <= 0
        ) return false
        // Titik jari dalam CSS; yang ditahan hanya yang di dalam kotak
        // tampil atau kotak asli (kotak asli ikut supaya ketukan bilah
        // Muse sesudah gestur kanvas memulihkan lapisan input dulu).
        val x = k.vvX + ev.x / wv.width * k.vvW
        val y = k.vvY + ev.y / wv.height * k.vvH
        fun diDalam(l: Double, t: Double, w: Double, h: Double) =
            x >= l && x <= l + w && y >= t && y <= t + h
        if (!diDalam(k.tjL, k.tjT, k.tjW, k.tjH) &&
            !diDalam(k.aL, k.aT, k.aW, k.aH)
        ) return false
        sentuhMenunggu = true
        sentuhAntre.add(android.view.MotionEvent.obtain(ev))
        val gen = ++sentuhGen
        // Jaring: gerbang tidak menjawab = gestur normal, tidak hilang.
        uiHandler.postDelayed({
            if (sentuhMenunggu && gen == sentuhGen) {
                sentuhGen++
                lepasAntreSentuh(wv, null)
                sentuhSelesai(wv)
            }
        }, 700L)
        runCatching {
            wv.evaluateJavascript(
                "window.__zevuFitSentuh ? __zevuFitSentuh($x,$y) : null",
            ) { hasil ->
                if (!sentuhMenunggu || gen != sentuhGen) {
                    // Sudah dilepas jaring: lapisan yang sempat
                    // diperluas gerbang dipulihkan lagi.
                    if (gen < sentuhGen && sentuhMatriks == null) sentuhSelesai(wv)
                    return@evaluateJavascript
                }
                if (wv !== mainWebView) {
                    sentuhMenunggu = false
                    sentuhAntre.forEach { it.recycle() }; sentuhAntre.clear()
                    return@evaluateJavascript
                }
                val teks = runCatching {
                    JSONObject("{\"s\":$hasil}").optString("s")
                }.getOrNull()
                val segar = teks?.takeIf { it.isNotBlank() }?.let { parseKotakKanvas(it) }
                if (segar != null) kanvasPetunjuk = segar
                if (segar == null) {
                    lepasAntreSentuh(wv, null)
                    return@evaluateJavascript
                }
                // Style gerbang (lapisan diperluas, bilah yang menumpang
                // dimatikan sentuhnya) wajib sudah ke-commit ke
                // compositor sebelum jari dilepas dari antrean: uji
                // sasaran sentuh WebView memakai data compositor, dan
                // callback evaluateJavascript datang sebelum commit
                // itu. postVisualStateCallback memang API Android buat
                // "keadaan visual ini sudah sampai layar"; jaring 300ms
                // supaya gestur tidak pernah menggantung.
                var dilepas = false
                fun lepasSekali() {
                    if (dilepas || !sentuhMenunggu || gen != sentuhGen) return
                    dilepas = true
                    lepasAntreSentuh(wv, matriksKanvas(segar, wv))
                }
                uiHandler.postDelayed({ lepasSekali() }, 300L)
                runCatching {
                    wv.postVisualStateCallback(gen.toLong(),
                        object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                uiHandler.post { lepasSekali() }
                            }
                        })
                }.onFailure { lepasSekali() }
            }
        }.onFailure {
            if (sentuhMenunggu && gen == sentuhGen) lepasAntreSentuh(wv, null)
        }
        return true
    }

    private fun terapkanKanvas(mode: String, diam: Boolean = false) {
        // Nol toast/notifikasi kanvas (QC HP 1.0.46: toast besar
        // menutupi area bawah beberapa detik dan mengganggu klik).
        // Keadaan tombol chip sendiri yang menunjukkan mode aktif.
        val wv = mainWebView ?: return
        runCatching {
            wv.evaluateJavascript(KANVAS_FIT_SCRIPT.replace("__MODE__", mode), null)
        }
    }

    private fun gantiModeKanvas() {
        val utuh = !kanvasUtuhDipilih()
        getSharedPreferences("zevu-chip", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("kanvasUtuh", utuh).apply()
        refreshKanvasButton()
        terapkanKanvas(if (utuh) "utuh" else "besar")
    }

    /** Masuk layar penuh dengan pilihan Utuh: kanvas dipaskan sendiri
     *  sesudah tata letak layar penuh selesai, dicoba beberapa kali
     *  karena kanvas Muse bisa datang belakangan. Diam-diam (nol
     *  toast), berhenti sendiri kalau layar penuh/akun sudah berganti,
     *  dan skripnya tidak menyentuh apa pun kalau tidak ada kanvas
     *  besar atau kanvasnya sudah utuh. */
    private fun jadwalKanvasUtuh() {
        if (!kanvasUtuhDipilih()) return
        val wv = mainWebView ?: return
        for (tunda in longArrayOf(350L, 1_000L, 2_200L, 4_000L, 7_000L, 12_000L)) {
            uiHandler.postDelayed({
                if (layarPenuh && mainWebView === wv && mainInputEnabled &&
                    currentSpec?.groupTurn != true && customView == null &&
                    popupOverlayRoot.visibility != View.VISIBLE && kanvasUtuhDipilih()) {
                    terapkanKanvas("utuh", diam = true)
                }
            }, tunda)
        }
    }

    fun bindSessionSpec(spec: AndroidAccountSessionSpec) {
        kunciJalur?.akunBerganti()
        tujuanPindah = null
        pindahGen++
        val gen = ++tampilGen
        // Parkir diambil SEBELUM panel Memuat diputuskan (1.0.65):
        // halaman hangat + tema sama = nol Memuat, langsung tampil
        // swap atomik. Jalur proxy/VPS/WireGuard fail-closed:
        // parkir direct dibuang semua dan halaman lama tidak
        // dipertahankan tampil di bawah proxy akun lain.
        val langsung = spec.proxyUrl.isNullOrBlank() && spec.vpsSocksPort <= 0
        if (!langsung) RecentAccountPages.discardAll()
        AccountSessionTheme.init(this)
        val cached = if (langsung) RecentAccountPages.take(this, spec) else null
        val hangatSiap = cached != null && !cached.url.isNullOrBlank() &&
            (cached.tag as? Boolean) == AccountSessionTheme.dark
        val specLama = currentSpec
        val pertahankanLama = langsung && !spec.groupTurn &&
            specLama != null && !specLama.groupTurn &&
            specLama.proxyUrl.isNullOrBlank() && specLama.vpsSocksPort <= 0 &&
            mainWebView?.visibility == View.VISIBLE && !kunciJalurAktif()
        releaseSessionViews(keepPage = true, pertahankanTampil = pertahankanLama)

        currentSpec = spec
        tunnelRecoverCycles = 0; tunnelGiveUpShown = false
        activeSessionGeneration.incrementAndGet()
        mainInputEnabled = false
        backBtn.text = "←"
        backBtn.contentDescription = if (spec.groupTurn) "Room Chat"
            else AccountSessionLanguage.text("Akun", "Accounts")
        refreshBtn.text = AccountSessionLanguage.text("Segarkan", "Refresh")
        closePopupBtn.text = AccountSessionLanguage.text("Matikan Autentikasi", "Close")
        downloadOpenBtn.text = AccountSessionLanguage.text("Buka", "Open")
        downloadDirBtn.contentDescription = AccountSessionLanguage.text("Folder Unduhan", "Downloads Folder")
        // Nama akun langsung tampil (panel muat yang menjelaskan tahapnya),
        // jadi panah Pindah Akun selalu menempel di nama yang benar.
        headerTitleView.text = if (spec.groupTurn) "Room Chat · ${spec.alias}" else "${spec.providerName} · ${spec.alias}"
        // Kerangka memuat hanya kalau tidak ada yang tampil:
        // halaman hangat siap = nol Memuat; halaman lama yang
        // dipertahankan tetap yang kelihatan sampai swap atomik.
        loadingPanel.animate().cancel(); loadingPanel.alpha = 1f
        loadingPanel.visibility =
            if (hangatSiap || halamanLama != null) View.GONE else View.VISIBLE
        if (loadingPanel.visibility == View.VISIBLE) loadingPanel.bringToFront()
        // Pop up akun sebelumnya tidak boleh ikut ke akun ini.
        ipPopup.close(instant = true)
        switcherSheet?.close(instant = true)
        AccountSwitcherState.clearPending()
        headerChevView.visibility = if (spec.groupTurn) View.GONE else View.VISIBLE
        headerTitleView.post { segarkanLebarJudulHeader() }
        // 0.2.6: tiap akun dibuka keyboard mati dan bukan layar penuh.
        // Giliran Room Chat jalurnya tidak disentuh: penjaga mati dan
        // kedua tombolnya tidak ditampilkan.
        keyboardDiizinkan = false
        penjagaKeyboardMati = spec.groupTurn
        imeHilangMs = 0L
        if (layarPenuh) setLayarPenuh(false)
        keyboardBtn.visibility = if (spec.groupTurn) View.GONE else View.VISIBLE
        layarPenuhBtn.visibility = if (spec.groupTurn) View.GONE else View.VISIBLE
        perbaruiChipGulir()
        refreshKeyboardButtons()
        setLoadingStage(spec, page = false)
        refreshRouteMarker()
        uiHandler.removeCallbacks(routeMarkerLoop)
        uiHandler.postDelayed(routeMarkerLoop, 4_000)

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            AccountSessionCoordinator.emitSessionFailed(
                spec.switchSeq,
                spec.viewInstanceId,
                AccountSessionLanguage.text(
                    "WebView sistem tidak mendukung sesi terpisah per akun. Perbarui Android System WebView.",
                    "System WebView does not support MULTI_PROFILE",
                ),
            )
            cached?.destroy()
            lepasHalamanLama(parkir = true)
            closingFromManager = true
            finish()
            return
        }

        var wv: WebView? = cached
        try {
            val previousDark = cached?.tag as? Boolean
            val created = wv ?: WebView(MutableContextWrapper(themedWebContext()))
            wv = created
            if (cached == null) WebViewCompat.setProfile(created, spec.uuid)
            val actualProfile = WebViewCompat.getProfile(created).name
            if (actualProfile != spec.uuid) {
                created.destroy()
                AccountSessionCoordinator.emitSessionFailed(
                    spec.switchSeq,
                    spec.viewInstanceId,
                    AccountSessionLanguage.text(
                        "Profil WebView akun tidak sesuai, sehingga halaman tidak dimuat.",
                        "Android WebView profile verification failed",
                    ),
                )
                lepasHalamanLama(parkir = true)
                closingFromManager = true
                finish()
                return
            }

            (created.context as? MutableContextWrapper)?.baseContext = themedWebContext()
            created.visibility = View.INVISIBLE
            created.isFocusable = false
            created.isFocusableInTouchMode = false
            created.setOnTouchListener { _, ev -> tanganiSentuhUtama(created, ev) }

            configureAccountWebView(
                wv = created,
                spec = spec,
                supportMultipleWindows = true,
                applyInitialSettings = cached == null,
                isPopup = false,
            )

            var mainLoadFailed = false
            created.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    if (view !== mainWebView || currentSpec !== spec) return
                    mainLoadFailed = false
                    committedAuthority = null
                    spec.timezoneInitScript?.takeIf { it.isNotBlank() }?.let { tzScript ->
                        view.evaluateJavascript(tzScript, null)
                    }
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (view === mainWebView && currentSpec === spec && request.isForMainFrame) {
                        mainLoadFailed = true
                        committedAuthority = null
                        if (kunciJalur?.halamanGagal(spec) == true) {
                            // Kartu kunci sudah bicara dan menyambung
                            // ulang; toast dan muat ulang lama tidak
                            // jalan di belakangnya.
                        } else if (!spec.proxyUrl.isNullOrBlank()) {
                            // Toast putus hanya putaran pertama; putaran
                            // berikutnya diam sampai kembali/menyerah.
                            if (tunnelRecoverCycles == 0) Toast.makeText(
                                this@AccountWebActivity,
                                "Jalur akun ini terputus. Akun ini ditahan dan tidak dialihkan ke IP WiFi/Data Anda; periksa server, lalu coba lagi.",
                                Toast.LENGTH_LONG,
                            ).show()
                            // Proxy biasa tidak punya tunnel untuk
                            // disambung ulang: cukup dikabari sekali
                            // per halaman, bukan tiap error.
                            if (spec.vpsSocksPort <= 0) tunnelRecoverCycles = 1
                            recoverTunnelAndReload(spec)
                        }
                    }
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                    if (view === mainWebView && currentSpec === spec && request.isForMainFrame) {
                        mainLoadFailed = true
                        committedAuthority = null
                    }
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val scheme = request.url?.scheme?.lowercase() ?: ""
                    if (scheme !in setOf("http", "https", "about", "blob", "data")) {
                        return true
                    }
                    if (!request.isForMainFrame) {
                        return false
                    }
                    if (!ownsMainView(view, spec)) return true
                    return decideMainFrameOverride(view, spec, request, isPopup = false)
                }

                override fun onPageCommitVisible(view: WebView, url: String) {
                    if (!ownsMainView(view, spec)) return
                    val boundName = try {
                        WebViewCompat.getProfile(view).name
                    } catch (ignored: Throwable) {
                        ""
                    }
                    val uri = Uri.parse(url)
                    if (boundName != spec.uuid ||
                        !AccountSessionCoordinator.hostMatchesAllowed(uri, spec.allowedHosts)
                    ) {
                        AccountSessionCoordinator.emitSessionFailed(
                            spec.switchSeq,
                            spec.viewInstanceId,
                            AccountSessionLanguage.text(
                                "Verifikasi halaman atau profil akun gagal. Anda dikembalikan ke daftar akun.",
                                "Top-level page origin or profile ownership check failed",
                            ),
                        )
                        closeAndFinishFromManager()
                        return
                    }

                    committedAuthority = if (mainLoadFailed) null else uri.encodedAuthority
                    // Halaman benar-benar sampai: anggaran pemulihan
                    // tunnel penuh lagi untuk putus yang lain nanti.
                    if (!mainLoadFailed) { tunnelRecoverCycles = 0; tunnelGiveUpShown = false }
                    // Chat terakhir akun ini disimpan saat commit:
                    // muatan dingin berikutnya membuka URL ini,
                    // bukan entry akar.
                    if (!mainLoadFailed) {
                        RecentAccountPages.simpanUrlTerakhir(
                            this@AccountWebActivity, spec, url)
                    }
                    // Swap atomik hanya sesudah commit + visual
                    // state; navigasi di dalam akun yang sudah
                    // tampil tidak menyembunyikan apa pun.
                    if (view.visibility != View.VISIBLE || halamanLama != null) {
                        jadwalTampilSesudahCommit(view, spec, gen)
                    }
                    AccountSessionCoordinator.emitPageCommitVisible(spec, url)
                }

                override fun doUpdateVisitedHistory(
                    view: WebView, url: String?, isReload: Boolean,
                ) {
                    // Chat SPA berganti tanpa commit navigasi baru;
                    // riwayatnya tetap URL chat terakhir akun ini.
                    if (ownsMainView(view, spec)) {
                        RecentAccountPages.simpanUrlTerakhir(
                            this@AccountWebActivity, spec, url)
                    }
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (!ownsMainView(view, spec)) return
                    view.evaluateJavascript(KEYBOARD_GUARD_SCRIPT, null)
                    // Cadangan Sesi Browser rapat kalau document-start
                    // tidak didukung WebView-nya; skripnya idempoten.
                    view.evaluateJavascript(SESI_BROWSER_SCRIPT, null)
                    val runnable = identityProbeRunnable
                    if (runnable != null && (mainInputEnabled || spec.groupTurn) &&
                        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        !probeAwaitingConfirm
                    ) {
                        uiHandler.removeCallbacks(runnable)
                        uiHandler.post(runnable)
                    }
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (view === mainWebView && currentSpec === spec) {
                        AccountSessionCoordinator.emitSessionFailed(
                            spec.switchSeq,
                            spec.viewInstanceId,
                            AccountSessionLanguage.text(
                                "Halaman akun ditutup oleh sistem. Silakan buka kembali.",
                                "Account page was reclaimed by the system. Please reopen.",
                            ),
                        )
                        closeAndFinishFromManager()
                    }
                    return true
                }
            }

            created.webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?,
                ): Boolean {
                    if (!isUserGesture || resultMsg == null || popupWebView != null) {
                        return false
                    }
                    if (!ownsMainView(view, spec)) return false
                    return createBoundAuthPopup(spec, resultMsg)
                }

                override fun onPermissionRequest(request: PermissionRequest) {
                    uiHandler.post { handleWebPermissionRequest(request) }
                }

                override fun onPermissionRequestCanceled(request: PermissionRequest) {
                    if (pendingWebPermissionRequest === request) {
                        pendingWebPermissionRequest = null
                        pendingWebPermissionAllowedResources = null
                    }
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    // Halaman terkunci tidak boleh menaikkan video layar
                    // penuh di atas kartu kuncinya sendiri.
                    if (view == null || kunciJalurAktif()) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    hideFullscreenCustomView()
                    customView = view
                    customViewCallback = callback
                    fullscreenContainer.removeAllViews()
                    fullscreenContainer.addView(
                        view,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        ),
                    )
                    fullscreenContainer.visibility = View.VISIBLE
                    perbaruiChipGulir()
                }

                override fun onHideCustomView() {
                    hideFullscreenCustomView()
                }

                override fun onShowFileChooser(
                    webView: WebView,
                    filePathCallback: ValueCallback<Array<Uri>>,
                    fileChooserParams: FileChooserParams?,
                ): Boolean {
                    if (!ownsMainView(webView, spec)) {
                        filePathCallback.onReceiveValue(null)
                        return true
                    }
                    cancelPendingFileChooser()
                    pendingFilePathCallback = filePathCallback
                    val allowMultiple = fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                    val primaryIntent = runCatching {
                        fileChooserParams?.createIntent()?.apply {
                            if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                        }
                    }.getOrNull()
                    if (primaryIntent != null && runCatching { fileChooserLauncher.launch(primaryIntent) }.isSuccess) {
                        return true
                    }
                    val fallbackIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                        if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    if (runCatching { fileChooserLauncher.launch(fallbackIntent) }.isSuccess) {
                        return true
                    }
                    cancelPendingFileChooser()
                    return false
                }
            }

            mainWebView = created
            mainWebContainer.addView(
                created,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            val restoredUrl = cached?.url
            applyAndroidProxyIfNeeded(spec) {
                if (isDestroyed || isFinishing || !ownsMainView(created, spec)) return@applyAndroidProxyIfNeeded
                // Jalur yang putus di antara pemeriksaan plugin dan
                // halaman ini dikunci sekarang, bukan menunggu poll.
                // Muatannya sendiri tetap fail-closed di bawah proxy.
                kunciJalur?.nilai()
                setLoadingStage(spec, page = true)
                if (restoredUrl == null) {
                    // Dingin: chat terakhir akun ini bila tersimpan,
                    // bukan entry akar. WebView tetap INVISIBLE di
                    // belakang kerangka/halaman lama sampai commit
                    // + visual state (jadwalTampilSesudahCommit).
                    created.loadUrl(
                        RecentAccountPages.urlTerakhir(this, spec) ?: spec.entryUrl)
                } else if (previousDark != null && previousDark != AccountSessionTheme.dark) {
                    // Tema beda: reload tetap INVISIBLE, swap
                    // sesudah commit -- bukan reveal-dini.
                    created.onResume()
                    created.reload()
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        created.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                    }
                    created.onResume()
                    spec.timezoneInitScript?.takeIf { it.isNotBlank() }?.let { tzScript ->
                        created.evaluateJavascript(tzScript, null)
                    }
                    created.evaluateJavascript(KEYBOARD_GUARD_SCRIPT, null)
                    created.evaluateJavascript(SESI_BROWSER_SCRIPT, null)
                    committedAuthority = Uri.parse(restoredUrl).encodedAuthority
                    // Halaman hangat + tema sama tampil seketika
                    // swap atomik, nol panel Memuat, tidak menunggu
                    // Rust menulis store lalu memanggil plugin judul.
                    tampilkanHalamanSiap(created, spec)
                    AccountSessionCoordinator.emitPageCommitVisible(spec, restoredUrl)
                }
            }
        } catch (t: Throwable) {
            mainWebView = null
            wv?.let { mainWebContainer.removeView(it) }
            lepasHalamanLama(parkir = true)
            runCatching { wv?.destroy() }
            AccountSessionCoordinator.emitSessionFailed(
                spec.switchSeq,
                spec.viewInstanceId,
                AccountSessionLanguage.text(
                    "Halaman akun tidak dapat dibuka di WebView perangkat ini. Perbarui Android System WebView, lalu buka kembali akun ini.",
                    "The account page could not be opened in this phone's WebView. Update Android System WebView, then open the account again.",
                ),
            )
            closingFromManager = true
            finish()
            return
        }
    }

    private fun applyAndroidProxyIfNeeded(spec: AndroidAccountSessionSpec, onReady: () -> Unit) {
        // Satu gerbang rute untuk foreground + latar Room Chat (0.1.5):
        // halaman latar sudah dihancurkan plugin sebelum activity ini
        // dibuka, halaman parkir direct dihancurkan bindSessionSpec kalau
        // rute ini berproxy, dan halaman hanya dimuat sesudah callback.
        // Berjalur tapi proxy kosong/rusak = ditahan di sini juga,
        // bukan route "" yang berarti langsung (lapis kedua sesudah
        // plugin menolaknya sebelum activity disentuh).
        WebViewRouteGate.missingRouteReason(spec.proxyUrl, spec.vpsSocksPort)?.let { reason ->
            AccountSessionCoordinator.emitSessionFailed(spec.switchSeq, spec.viewInstanceId, reason)
            closeAndFinishFromManager()
            return
        }
        val route = WebViewRouteGate.routeOf(spec.proxyUrl)
        proxyOwner = if (route.isEmpty()) null else java.lang.ref.WeakReference(this)
        WebViewRouteGate.apply(
            route,
            onReady = onReady,
            onFail = { reason ->
                AccountSessionCoordinator.emitSessionFailed(
                    spec.switchSeq, spec.viewInstanceId, reason,
                )
                closeAndFinishFromManager()
            },
        )
    }

    private fun clearAndroidProxyOverride() {
        if (proxyOwner?.get() !== this) return
        proxyOwner = null
        // Halaman berproxy activity ini sudah dihancurkan releaseSessionViews
        // (tidak pernah diparkir) sebelum proxy dilepas di sini.
        WebViewRouteGate.clear()
    }

    private fun ownsMainView(view: WebView, spec: AndroidAccountSessionSpec) =
        view === mainWebView && currentSpec === spec &&
            AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createBoundAuthPopup(
        spec: AndroidAccountSessionSpec,
        resultMsg: Message,
    ): Boolean {
        val popup = WebView(MutableContextWrapper(themedWebContext()))
        try {
            WebViewCompat.setProfile(popup, spec.uuid)
            if (WebViewCompat.getProfile(popup).name != spec.uuid) {
                popup.destroy()
                return false
            }
        } catch (ignored: Throwable) {
            popup.destroy()
            return false
        }

        popupInputEnabled = false
        popup.visibility = View.INVISIBLE
        popup.isFocusable = false
        popup.isFocusableInTouchMode = false
        popup.setOnTouchListener { _, _ -> kunciJalurAktif() || !popupInputEnabled }

        configureAccountWebView(
            wv = popup,
            spec = spec,
            supportMultipleWindows = false,
            applyInitialSettings = true,
            isPopup = true,
        )

        popup.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                val scheme = request.url?.scheme?.lowercase() ?: ""
                if (scheme !in setOf("http", "https", "about", "blob", "data")) {
                    return true
                }
                if (!request.isForMainFrame) {
                    return false
                }
                if (view !== popupWebView || !AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)) {
                    return true
                }
                return decideMainFrameOverride(view, spec, request, isPopup = true)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (view !== popupWebView || !AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)) {
                    return
                }
                spec.timezoneInitScript?.takeIf { it.isNotBlank() }?.let { tzScript ->
                    view.evaluateJavascript(tzScript, null)
                }
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (view !== popupWebView || !AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)) {
                    return
                }
                if (url == "about:blank") {
                    return
                }
                val boundName = try {
                    WebViewCompat.getProfile(view).name
                } catch (ignored: Throwable) {
                    ""
                }
                val uri = Uri.parse(url)
                if (boundName != spec.uuid ||
                    !AccountSessionCoordinator.hostMatchesAllowed(uri, spec.allowedHosts)
                ) {
                    destroyPopupWebView()
                    return
                }
                val host = uri.host ?: ""
                popupDomainLabel.text = AccountSessionLanguage.text("Domain Autentikasi · $host", "Sign-In Domain · $host")
                popupOverlayRoot.visibility = View.VISIBLE
                view.visibility = View.VISIBLE
                view.isFocusable = !kunciJalurAktif()
                view.isFocusableInTouchMode = !kunciJalurAktif()
                popupInputEnabled = true
                perbaruiChipGulir()
                kunciJalur?.segarkanWadah()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                // Login di pop up sama berjalurnya dengan halaman
                // utama: gagal di bawah proxy = kunci yang menilai.
                if (view === popupWebView && currentSpec === spec && request.isForMainFrame) {
                    kunciJalur?.halamanGagal(spec)
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (view === popupWebView) view.evaluateJavascript(KEYBOARD_GUARD_SCRIPT, null)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (view === popupWebView) destroyPopupWebView()
                return true
            }
        }

        popup.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView?) {
                if (window === popupWebView) destroyPopupWebView()
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                uiHandler.post { handleWebPermissionRequest(request) }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingWebPermissionRequest === request) {
                    pendingWebPermissionRequest = null
                    pendingWebPermissionAllowedResources = null
                }
            }
        }

        popupWebView = popup
        popupDomainLabel.text = ""
        popupOverlayRoot.visibility = View.GONE
        popupWebContainer.removeAllViews()
        popupWebContainer.addView(
            popup,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val transport = resultMsg.obj as? WebView.WebViewTransport ?: run {
            destroyPopupWebView()
            return false
        }
        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }

    /**
     * Room Chat foreground queue: run [script] only in the page bound to
     * [switchSeq] + profile [uuid]. Returns false (script never runs) when
     * the activity/spec/profile no longer matches.
     */
    fun evaluateGroupScript(
        switchSeq: Long,
        uuid: String,
        script: String,
        onResult: (String?, String?) -> Unit,
    ): Boolean {
        val spec = currentSpec ?: return false
        val wv = mainWebView ?: return false
        if (spec.switchSeq != switchSeq || spec.uuid != uuid) return false
        if (!AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)) return false
        val profileName = try {
            WebViewCompat.getProfile(wv).name
        } catch (ignored: Throwable) {
            ""
        }
        if (profileName != uuid) return false
        wv.evaluateJavascript(script) { raw ->
            onResult(raw, wv.url)
        }
        return true
    }

    /** True = back consumed (first press warns, second cancels the turn). */
    private fun guardGroupTurnBack(): Boolean {
        if (currentSpec?.groupTurn != true) return false
        val now = SystemClock.elapsedRealtime()
        if (lastGroupBackMs > 0L && now - lastGroupBackMs <= 2500L) {
            lastGroupBackMs = 0L
            return false
        }
        lastGroupBackMs = now
        Toast.makeText(
            this,
            "Sedang menunggu jawaban Room Chat. Tekan kembali sekali lagi untuk membatalkan.",
            Toast.LENGTH_SHORT,
        ).show()
        return true
    }

    fun revealCommittedSession(switchSeq: Long, viewInstanceId: Long, title: String) {
        val spec = currentSpec ?: return
        if (spec.switchSeq != switchSeq || spec.viewInstanceId != viewInstanceId) {
            return
        }
        val wv = mainWebView ?: return
        headerTitleView.text = AccountSessionLanguage.localizeTitle(title)
        // Satu permukaan saja, swap atomik yang sama dengan jalur
        // commit+visual: siapa pun yang sampai duluan menukar
        // sekali, yang berikutnya tidak mengubah apa pun.
        if (spec.groupTurn) {
            loadingPanel.animate().cancel()
            loadingPanel.visibility = View.GONE
            loadingPanel.alpha = 1f
            wv.visibility = View.VISIBLE
            lepasHalamanLama(parkir = true)
            // Room Chat foreground queue: page stays visible so the site
            // renders/streams, but touch is locked until the turn ends.
            wv.isFocusable = false
            wv.isFocusableInTouchMode = false
            mainInputEnabled = false
            headerTitleView.text = AccountSessionLanguage.localizeTitle(title)
            perbaruiChipGulir()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                startIdentityProbeLoop(spec)
            }
        } else {
            tampilkanHalamanSiap(wv, spec)
        }
    }

    private fun stopIdentityProbeLoop() {
        identityProbeRunnable?.let { uiHandler.removeCallbacks(it) }
        identityProbeRunnable = null
        probeAwaitingConfirm = false
    }

    private data class ProbeData(
        val auth: Boolean,
        val loggedOut: Boolean,
        val typed: String,
        val email: String,
        val avatar: String,
        val quotaText: String,
        val quotaPct: Int?,
        val quotaDetailJson: String,
    )

    private fun buildProbeScript(spec: AndroidAccountSessionSpec): String {
        val isCustom = spec.providerId != "muse" && spec.providerId != "hark"
        if (!isCustom) return IDENTITY_PROBE_SCRIPT
        val customHost = runCatching { Uri.parse(spec.entryUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        return "window.__maamIsCustom = true; window.__maamCustomHost = ${JSONObject.quote(customHost)};\n$IDENTITY_PROBE_SCRIPT"
    }

    private fun startIdentityProbeLoop(spec: AndroidAccountSessionSpec) {
        stopIdentityProbeLoop()
        val probeScript = buildProbeScript(spec)
        var consecutiveLoggedOut = 0
        var loggedOutReported = false
        val task = object : Runnable {
            override fun run() {
                if (!AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)) {
                    stopIdentityProbeLoop()
                    return
                }
                val popup = popupWebView
                popup?.evaluateJavascript(probeScript) { raw ->
                    if (identityProbeRunnable !== this || popup !== popupWebView ||
                        !AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)) return@evaluateJavascript
                    parseProbeOutput(raw)?.let { parsed ->
                        if (parsed.typed.isNotEmpty()) {
                            capturedIdentityHint = parsed.typed
                        }
                    }
                }
                mainWebView?.evaluateJavascript(probeScript) { raw ->
                    if (identityProbeRunnable !== this ||
                        !AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)) return@evaluateJavascript
                    val parsed = parseProbeOutput(raw)
                    if (parsed != null) {
                        if (parsed.typed.isNotEmpty()) {
                            capturedIdentityHint = parsed.typed
                        }
                        if (parsed.auth) {
                            consecutiveLoggedOut = 0
                            probeAwaitingConfirm = false
                            loggedOutReported = false
                            val resolved = parsed.email.ifEmpty { capturedIdentityHint.orEmpty() }
                            AccountSessionCoordinator.emitIdentityDetected(
                                spec,
                                resolved,
                                parsed.avatar.ifEmpty { null },
                                parsed.quotaText.ifEmpty { null },
                                parsed.quotaPct,
                                parsed.quotaDetailJson.ifEmpty { null },
                            )
                        } else if (parsed.loggedOut) {
                            consecutiveLoggedOut += 1
                            if (consecutiveLoggedOut == 1) {
                                probeAwaitingConfirm = true
                                uiHandler.removeCallbacks(this)
                                uiHandler.postDelayed(this, 350L)
                            } else if (consecutiveLoggedOut >= 2 && !loggedOutReported) {
                                probeAwaitingConfirm = false
                                loggedOutReported = true
                                AccountSessionCoordinator.emitSessionLoggedOut(spec)
                            } else {
                                probeAwaitingConfirm = false
                            }
                        } else {
                            consecutiveLoggedOut = 0
                            probeAwaitingConfirm = false
                        }
                    }
                }
                uiHandler.postDelayed(this, 4500L)
            }
        }
        identityProbeRunnable = task
        uiHandler.postDelayed(task, 250L)
    }

    private fun parseProbeOutput(raw: String?): ProbeData? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val decoded = org.json.JSONTokener(raw).nextValue() as? String ?: return null
            val obj = JSONObject(decoded)
            val pctRaw = obj.optInt("quotaPct", -1)
            ProbeData(
                auth = obj.optBoolean("auth", false),
                loggedOut = obj.optBoolean("loggedOut", false),
                typed = obj.optString("typed", ""),
                email = obj.optString("email", ""),
                avatar = obj.optString("avatar", ""),
                quotaText = obj.optString("quotaText", ""),
                quotaPct = if (pctRaw in 0..100) pctRaw else null,
                quotaDetailJson = obj.optString("quotaDetail", ""),
            )
        } catch (ignored: Throwable) {
            null
        }
    }

    fun switcherProblem(message: String) {
        if (isFinishing || isDestroyed) return
        pulihkanSebelumPindah()
        if (switcherSheet?.isOpen == true) switcherSheet?.showProblem(message)
        else Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /** QC 0.4.10: pindah akun gagal koneksi TIDAK mental balik akun
     *  sebelumnya. Tetap di akun tujuan (nama di bilah atas, halaman
     *  lama tetap tersembunyi di belakang), kartu Akun Ditahan
     *  Sambung Lagi tampil, pindah akun lain/back tetap bisa karena
     *  bilah atas hidup. Toast persis kata Owner, pendek tidak
     *  kepotong. Universal semua jalur. */
    fun switcherHeld() {
        if (isFinishing || isDestroyed) return
        val acc = tujuanPindah
        if (acc == null) {
            Toast.makeText(this, AccountSessionLanguage.text(
                "Akun tujuan ditahan, koneksinya belum terhubung.",
                "The target account is held, its connection is not connected yet."),
                Toast.LENGTH_LONG).show()
            return
        }
        loadingPanel.visibility = View.GONE
        mainWebView?.visibility = View.INVISIBLE
        Toast.makeText(this, AccountSessionLanguage.text(
            "Akun tujuan ditahan, koneksinya belum terhubung.",
            "The target account is held, its connection is not connected yet."),
            Toast.LENGTH_LONG).show()
        ipPopup.heldSwitch(acc.alias,
            onReconnect = {
                if (!isFinishing && !isDestroyed && tujuanPindah === acc) {
                    AccountSwitcherState.beginPendingWebSwitch(currentSpec?.switchSeq ?: 0L)
                    tampilkanTujuanPindah(acc)
                    AccountSessionCoordinator.emitSwitchRequested("switch", acc.providerId, acc.uuid)
                }
            },
            onBack = { pulihkanSebelumPindah() })
    }

    fun closeAndFinishFromManager(keepPage: Boolean = false) {
        // Urutan bersih QC 0.2.9: finish dulu selagi halaman masih
        // padat, lepas halaman + proxy di onDestroy. Proxy tidak
        // pernah dilepas selagi halaman hidup di layar.
        closingFromManager = true
        simpanHalamanSaatHancur = keepPage
        if (!isFinishing) {
            finish()
        }
    }

    /** Back buat penampil gambar/video di dalam halaman. Tahap 0
     *  mencari penampilnya dan menutup lewat jalan situs sendiri
     *  (tombol tutup/Escape); masih terbuka sesudah 300ms = tahap 1
     *  menyembunyikan lapisannya dan membuka kunci halaman. Tidak ada
     *  penampil, halaman tidak menjawab dalam 700ms, atau WebView
     *  berganti = false, Back lama jalan seperti biasa. */
    private fun tutupPenampilMedia(selesai: (Boolean) -> Unit) {
        val wv = mainWebView
        if (wv == null || !mainInputEnabled) { selesai(false); return }
        var dijawab = false
        val batas = Runnable { if (!dijawab) { dijawab = true; selesai(false) } }
        uiHandler.postDelayed(batas, 700L)
        wv.evaluateJavascript(PENAMPIL_MEDIA_SCRIPT.replace("__TAHAP__", "0")) { mentah ->
            if (dijawab) return@evaluateJavascript
            dijawab = true
            uiHandler.removeCallbacks(batas)
            val hasil = mentah?.trim('"').orEmpty()
            if (hasil != "tombol" && hasil != "escape") { selesai(false); return@evaluateJavascript }
            uiHandler.postDelayed({
                if (mainWebView === wv && !isFinishing && !isDestroyed) {
                    wv.evaluateJavascript(
                        PENAMPIL_MEDIA_SCRIPT.replace("__TAHAP__", "1"), null)
                }
            }, 300L)
            selesai(true)
        }
    }

    private fun returnToAccountList() {
        if (isFinishing) return
        val spec = currentSpec
        closingFromManager = true
        simpanHalamanSaatHancur = true
        // Kabar tutup dulu supaya frontend di belakang memulihkan
        // ruangan asal selagi halaman web ini masih menutupinya padat,
        // lalu activity hilang seketika tanpa animasi. Nol badan
        // kosong, nol dua permukaan kelihatan bareng (video 4a).
        if (spec != null) {
            AccountSessionCoordinator.emitActivityClosed(spec.switchSeq, spec.viewInstanceId)
        }
        finish()
    }

    private fun cancelPendingFileChooser() {
        pendingFilePathCallback?.onReceiveValue(null)
        pendingFilePathCallback = null
    }

    private fun cancelPendingWebPermissionRequest() {
        pendingWebPermissionRequest?.let { req ->
            runCatching { req.deny() }
        }
        pendingWebPermissionRequest = null
        pendingWebPermissionAllowedResources = null
    }

    private fun hideFullscreenCustomView() {
        val view = customView ?: return
        val cb = customViewCallback
        customView = null
        customViewCallback = null
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        runCatching { cb?.onCustomViewHidden() }
        perbaruiChipGulir()
    }

    private fun destroyPopupWebView() {
        val popup = popupWebView
        popupWebView = null
        popupInputEnabled = false
        popupOverlayRoot.visibility = View.GONE
        popupDomainLabel.text = ""
        popupWebContainer.removeAllViews()
        popup?.setDownloadListener(null)
        popup?.removeJavascriptInterface(ANDROID_DOWNLOAD_BRIDGE_NAME)
        popup?.destroy()
        perbaruiChipGulir()
        // Kartu kunci yang tadi di area pop up pulang ke area utama,
        // tidak hilang bersama wadah yang dikosongkan.
        kunciJalur?.segarkanWadah()
    }

    private fun releaseSessionViews(
        keepPage: Boolean = false,
        pertahankanTampil: Boolean = false,
    ) {
        // Halaman lama dari swap yang belum selesai tidak pernah
        // bocor: bind berikutnya / activity hancur melepasnya
        // (parkir kalau direct + reusable) sebelum sesi ini.
        lepasHalamanLama(parkir = keepPage)
        val spec = currentSpec
        val view = mainWebView
        // Syarat parkir 1.0.65 cuma RAP.isReusable (host izin +
        // profil uuid) di luar pengecualian jalur fail-closed.
        // Syarat lama committedAuthority/mainInputEnabled/
        // popup==null dibuang: ketiganya membuang halaman hangat
        // sah (baru commit, input belum dibuka, pop up auth baru
        // ditutup) jadi dingin tanpa alasan keamanan.
        val retain = keepPage && spec != null && view != null &&
            spec.proxyUrl.isNullOrBlank() && spec.vpsSocksPort <= 0 &&
            RecentAccountPages.isReusable(view, spec)
        activeSessionGeneration.incrementAndGet()
        cancelAllBlobTransfers()
        mainWebView = null
        currentSpec = null
        committedAuthority = null
        stopIdentityProbeLoop()
        cancelPendingFileChooser()
        cancelPendingWebPermissionRequest()
        hideFullscreenCustomView()
        capturedIdentityHint = null
        mainInputEnabled = false
        destroyPopupWebView()
        kanvasPetunjuk = null; sentuhMatriks = null; sentuhMenunggu = false
        sentuhGen++; sentuhAntre.forEach { it.recycle() }; sentuhAntre.clear()
        if (view == null) {
            mainWebContainer.removeAllViews()
            return
        }
        if (pertahankanTampil && retain && spec != null) {
            // Swap atomik: halaman lama tetap tampil padat (input
            // mati, sentuhan ditelan) sampai tujuan commit; ia
            // diparkir di tampilkanHalamanSiap, bukan sekarang.
            // Anak wadah lain dibersihkan, halaman lama tinggal.
            for (i in mainWebContainer.childCount - 1 downTo 0) {
                val anak = mainWebContainer.getChildAt(i)
                if (anak !== view) mainWebContainer.removeViewAt(i)
            }
            view.clearFocus()
            view.isFocusable = false
            view.isFocusableInTouchMode = false
            view.setOnTouchListener { _, _ -> true }
            view.setDownloadListener(null)
            halamanLama = view
            halamanLamaSpec = spec
            return
        }
        mainWebContainer.removeAllViews()
        view.setDownloadListener(null)
        view.removeJavascriptInterface(ANDROID_DOWNLOAD_BRIDGE_NAME)
        view.removeJavascriptInterface("__zevuKanvasBridge")
        if (retain && spec != null) {
            view.visibility = View.INVISIBLE
            view.clearFocus()
            view.setOnTouchListener(null)
            view.webChromeClient = null
            RecentAccountPages.park(view, spec)
        } else {
            // Belum selesai / berproxy: muatannya dibatalkan beneran
            // sebelum dibuang, bukan cuma hasilnya diabaikan sambil
            // berebut CPU dan jaringan dengan akun tujuan.
            runCatching { view.stopLoading() }
            view.destroy()
        }
    }


    /** Konteks dengan uiMode gelap/terang sesuai tema Zevu. */
    private fun themedWebContext(): Context {
        AccountSessionTheme.init(this)
        val config = Configuration(resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (AccountSessionTheme.dark) Configuration.UI_MODE_NIGHT_YES
            else Configuration.UI_MODE_NIGHT_NO
        return createConfigurationContext(config)
    }

    /** Judul header selebar sisa wrap-nya sesudah panah 18dp dipotong.
     *  Panah sembunyi (giliran Room Chat) = judul boleh selebar wrap. */
    private fun segarkanLebarJudulHeader() {
        val wrap = headerTitleView.parent as? View ?: return
        if (wrap.width <= 0) return
        val panah = if (headerChevView.visibility == View.VISIBLE) dp(18) else 0
        val baru = (wrap.width - panah).coerceAtLeast(dp(28))
        if (headerTitleView.maxWidth != baru) headerTitleView.maxWidth = baru
    }

    /** Chevron ke bawah Pindah Akun: di kotak 18dp, garisnya persis
     *  10dp lebar x 5dp tinggi (minta Owner 21 Des 2026 malam WIB),
     *  tebal 1,9dp, ujung bulat. Nisbah lebar:tinggi tetap 2:1 dan
     *  tengahnya tetap di 52% tinggi kotak (9,36dp) supaya sejajar
     *  optik dengan huruf nama, bukan dengan kotak teksnya yang punya
     *  ruang kosong di atas. Sisipan kiri dan kanan sama persis 4dp,
     *  ujung bawah tepat di tengah. */
    private fun panahPindahDrawable(color: Int) = garisDrawable(color) { c, p, w, h ->
        p.strokeWidth = w * (1.9f / 18f)
        val x0 = w * (4f / 18f); val x1 = w * (14f / 18f)
        val yAtas = h * (6.86f / 18f); val yBawah = h * (11.86f / 18f)
        c.drawPath(android.graphics.Path().apply {
            moveTo(x0, yAtas); lineTo(w / 2f, yBawah); lineTo(x1, yAtas)
        }, p)
    }

    private fun pillButtonBackground(dark: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(999).toFloat()
            setColor(Color.parseColor(if (dark) "#2A2E31" else "#E4E4E7"))
        }

    private fun garisDrawable(
        color: Int,
        gambar: (android.graphics.Canvas, android.graphics.Paint, Float, Float) -> Unit,
    ): android.graphics.drawable.Drawable = object : android.graphics.drawable.Drawable() {
        override fun draw(c: android.graphics.Canvas) {
            val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
            if (w <= 0f || h <= 0f) return
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = android.graphics.Paint.Style.STROKE
                strokeCap = android.graphics.Paint.Cap.ROUND
                strokeJoin = android.graphics.Paint.Join.ROUND
            }
            c.save(); c.translate(bounds.left.toFloat(), bounds.top.toFloat())
            gambar(c, paint, w, h); c.restore()
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("deprecated") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun keyboardDrawable(color: Int) = garisDrawable(color) { c, p, w, h ->
        p.strokeWidth = w * .075f
        c.drawRoundRect(w * .05f, h * .23f, w * .95f, h * .77f, w * .11f, w * .11f, p)
        p.strokeWidth = w * .09f
        for (y in floatArrayOf(.395f, .535f)) {
            for (x in floatArrayOf(.20f, .40f, .60f, .80f)) {
                c.drawLine(w * (x - .045f), h * y, w * (x + .045f), h * y, p)
            }
        }
        c.drawLine(w * .155f, h * .675f, w * .245f, h * .675f, p)
        c.drawLine(w * .36f, h * .675f, w * .64f, h * .675f, p)
        c.drawLine(w * .755f, h * .675f, w * .845f, h * .675f, p)
    }

    private fun layarPenuhDrawable(color: Int, keluar: Boolean) = garisDrawable(color) { c, p, w, h ->
        p.strokeWidth = w * .09f
        // Masuk: empat sudut menghadap keluar. Keluar: sudut yang sama
        // dilipat ke dalam, jadi bentuknya terbaca sebagai kebalikannya.
        val a = if (keluar) .40f else .15f   // titik siku
        val b = if (keluar) .15f else .40f   // ujung lengan
        fun sudut(sx: Float, sy: Float) {
            val path = android.graphics.Path().apply {
                moveTo(w * (if (sx < .5f) a else 1f - a), h * (if (sy < .5f) b else 1f - b))
                lineTo(w * (if (sx < .5f) a else 1f - a), h * (if (sy < .5f) a else 1f - a))
                lineTo(w * (if (sx < .5f) b else 1f - b), h * (if (sy < .5f) a else 1f - a))
            }
            c.drawPath(path, p)
        }
        sudut(0f, 0f); sudut(1f, 0f); sudut(0f, 1f); sudut(1f, 1f)
    }

    private fun tombolIkon(
        desc: String, ukuran: Int = 36, jarak: Int = 6, onClick: () -> Unit,
    ): android.widget.ImageView = android.widget.ImageView(this).apply {
        isClickable = true
        isFocusable = true
        contentDescription = desc
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        setPadding(dp(8), dp(8), dp(8), dp(8))
        layoutParams = LinearLayout.LayoutParams(dp(ukuran), dp(ukuran)).apply {
            marginStart = dp(jarak)
        }
        setOnClickListener { onClick() }
    }

    private fun refreshKeyboardButtons() {
        val dark = AccountSessionTheme.dark
        val fg = Color.parseColor(if (dark) "#F4F6F2" else "#191919")
        fun nyala() = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(AccountSwitcherState.accent)
        }
        if (keyboardDiizinkan) {
            keyboardBtn.background = nyala()
            keyboardBtn.setImageDrawable(keyboardDrawable(AccountSwitcherState.onAccent))
            chipKeyboardBtn.background = nyala()
            chipKeyboardBtn.setImageDrawable(keyboardDrawable(AccountSwitcherState.onAccent))
        } else {
            keyboardBtn.background = pillButtonBackground(dark)
            keyboardBtn.setImageDrawable(keyboardDrawable(fg))
            chipKeyboardBtn.background = null
            chipKeyboardBtn.setImageDrawable(keyboardDrawable(fg))
        }
        val desc = if (keyboardDiizinkan)
            AccountSessionLanguage.text("Keyboard Aktif, Ketuk Untuk Menonaktifkan", "Keyboard On, Tap To Turn It Off")
        else
            AccountSessionLanguage.text("Keyboard Untuk Mengetik Di Halaman Ini", "Keyboard For Typing On This Page")
        keyboardBtn.contentDescription = desc
        chipKeyboardBtn.contentDescription = desc
    }

    /** Izin keyboard dari Owner. Nyala: input tersembunyi halaman boleh
     *  fokus lagi dan langsung difokuskan supaya keyboard naik buat
     *  ngetik di browser remote. Mati: blur + keyboard diturunkan. */
    private fun setKeyboardDiizinkan(on: Boolean) {
        // Bilah atas hidup selagi terkunci, tetapi tombol keyboardnya
        // tidak boleh menaikkan keyboard ke halaman yang ditahan.
        if (on && kunciJalurAktif()) return
        keyboardDiizinkan = on
        refreshKeyboardButtons()
        val wv = popupWebView ?: mainWebView ?: return
        if (!on) {
            tutupKeyboardSaja()
            return
        }
        wv.requestFocus()
        wv.evaluateJavascript(
            "(window.__zevuKbFocus && window.__zevuKbFocus()) || false",
        ) { raw ->
            if (isDestroyed || !keyboardDiizinkan) return@evaluateJavascript
            if (raw == "true") {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager
                wv.postDelayed({ imm.showSoftInput(wv, 0) }, 60)
            } else {
                // Inputnya mungkin di frame lain atau belum ada: izinnya
                // tetap nyala, ketukan Owner berikutnya yang menaikkan.
                Toast.makeText(
                    this,
                    AccountSessionLanguage.text(
                        "Keyboard aktif. Ketuk halaman untuk mulai mengetik.",
                        "Keyboard on. Tap the page to start typing.",
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /** Turunkan keyboard saja: izin mati, fokus halaman dilepas, halaman
     *  dan posisi scroll tidak disentuh. */
    private fun tutupKeyboardSaja() {
        keyboardDiizinkan = false
        refreshKeyboardButtons()
        listOfNotNull(mainWebView, popupWebView).forEach { wv ->
            runCatching {
                wv.evaluateJavascript("window.__zevuKbBlur && window.__zevuKbBlur()", null)
            }
        }
        WindowCompat.getInsetsController(window, window.decorView)
            .hide(WindowInsetsCompat.Type.ime())
    }

    /** Layar penuh permintaan Owner: header + bar jalur + bar sistem
     *  sembunyi, konten full HP. Geser tepi memunculkan bar sistem
     *  sebentar; chip kecil tetap ada buat keyboard/keluar, lengkap
     *  dengan titik jalur VPS-nya. */
    /** Posisi chip: tepi (kiri/kanan) + tinggi sebagai pecahan layar,
     *  diingat di SharedPreferences. Bawaan tepi kanan 34% dari atas:
     *  jauh dari bar atas, kolom chat, dan navigasi bawah situs mana
     *  pun. Keyboard naik cuma menahan chip di atasnya sementara,
     *  posisi simpanan Owner tidak diubah. */
    private fun pasangPosisiChip() {
        val induk = layarPenuhChip.parent as? View ?: return
        if (induk.width == 0 || layarPenuhChip.width == 0) return
        val pref = getSharedPreferences("zevu-chip", android.content.Context.MODE_PRIVATE)
        val kanan = pref.getBoolean("kanan", true)
        val pecah = pref.getFloat("y", 0.34f)
        layarPenuhChip.x = if (kanan) (induk.width - layarPenuhChip.width - dp(6)).toFloat() else dp(6).toFloat()
        val maksY = (induk.height - layarPenuhChip.height - chipBawahPx).toFloat()
        layarPenuhChip.y = (pecah * induk.height).coerceIn(dp(8).toFloat(), maxOf(dp(8).toFloat(), maksY))
    }
    private fun simpanPosisiChip() {
        val induk = layarPenuhChip.parent as? View ?: return
        if (induk.width == 0 || induk.height == 0) return
        val kanan = layarPenuhChip.x + layarPenuhChip.width / 2f >= induk.width / 2f
        getSharedPreferences("zevu-chip", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("kanan", kanan)
            .putFloat("y", (layarPenuhChip.y / induk.height).coerceIn(0f, 0.9f))
            .apply()
        val tujuan = if (kanan) (induk.width - layarPenuhChip.width - dp(6)).toFloat() else dp(6).toFloat()
        layarPenuhChip.animate().x(tujuan).setDuration(180)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    /** Panah gulir: satu chevron garis, gaya dan ketebalan sama ikon
     *  chip lain (garisDrawable). */
    private fun panahGulirDrawable(color: Int, atas: Boolean) = garisDrawable(color) { c, p, w, h ->
        p.strokeWidth = w * .11f
        val ujung = if (atas) .66f else .34f
        val puncak = if (atas) .34f else .66f
        val path = android.graphics.Path().apply {
            moveTo(w * .20f, h * ujung)
            lineTo(w * .50f, h * puncak)
            lineTo(w * .80f, h * ujung)
        }
        c.drawPath(path, p)
    }

    /** Tombol gulir: ketuk sekali satu layar, tahan sesudah 350ms
     *  menggulir terus sampai jari lepas. Tidak focusable, jadi
     *  ketukan tidak mencuri fokus WebView/kolom chat dan tidak
     *  menaikkan keyboard; klik aksesibilitas (TalkBack) tetap jalan
     *  lewat onClick tombolIkon, sentuhan biasa ditelan di sini
     *  sehingga tidak pernah dobel. Satu tombol saja yang boleh aktif,
     *  jari kedua diabaikan. */
    @SuppressLint("ClickableViewAccessibility")
    private fun tombolGulir(arah: Int, desc: String): android.widget.ImageView {
        val dark = AccountSessionTheme.dark
        val btn = tombolIkon(desc, ukuran = 40, jarak = 0) { perintahGulir(arah, tahan = false) }
        btn.isFocusable = false
        btn.isFocusableInTouchMode = false
        btn.setImageDrawable(panahGulirDrawable(
            Color.parseColor(if (dark) "#F4F6F2" else "#191919"), atas = arah < 0))
        btn.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    if (gulirAktifArah == 0) {
                        gulirAktifArah = arah
                        gulirTahanJalan = false
                        gulirBtnAktif = btn
                        btn.background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.parseColor(
                                if (AccountSessionTheme.dark) "#33FFFFFF" else "#1A000000"))
                        }
                        val mulai = Runnable {
                            if (gulirAktifArah == arah) {
                                gulirTahanJalan = true
                                btn.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.LONG_PRESS)
                                perintahGulir(arah, tahan = true)
                            }
                        }
                        gulirTahanRunnable = mulai
                        uiHandler.postDelayed(mulai, 350)
                    }
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (gulirAktifArah == arah) {
                        val tadiTahan = gulirTahanJalan
                        // Ketukan: animasi halaman sebelumnya jangan
                        // dibunuh dari sini, skrip halaman yang
                        // meneruskan tujuannya (ketuk cepat menumpuk
                        // jarak, bukan mengulang dari tengah jalan).
                        berhentikanGulir(keHalaman = tadiTahan)
                        // Lepas sesudah tahan TIDAK ditambah satu layar
                        // lagi: berhenti ya berhenti di situ.
                        if (!tadiTahan) perintahGulir(arah, tahan = false)
                    }
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    // Geseran chip mengambil alih, atau sentuhan
                    // dibatalkan sistem: guliran berhenti, nol ketukan.
                    if (gulirAktifArah == arah) berhentikanGulir()
                }
            }
            true
        }
        return btn
    }

    /** Pintu masuk chip gulir 0.3.2. Permukaan tengah layar ditanya
     *  dulu ke halaman (KANVAS_GULIR_SCRIPT): kanvas/video/iframe besar
     *  seperti Kontrol browser Muse digulir roda mouse sungguhan dari
     *  Kotlin; selain itu -- termasuk deteksi gagal/kosong -- jalur
     *  skrip lama yang sudah lolos QC jalan persis seperti sebelumnya.
     *  Keadaan diperiksa ULANG sesudah jawaban halaman datang: halaman
     *  bisa berganti, ditahan fail-closed, atau jari Owner sudah lepas
     *  selama menunggu, dan guliran basi tidak boleh tetap jalan. */
    private fun perintahGulir(arah: Int, tahan: Boolean) {
        val wv = mainWebView ?: return
        if (!mainInputEnabled || currentSpec?.groupTurn == true || customView != null) return
        val jalurLama = { kirimGulir(if (tahan) "mulai($arah)" else "halaman($arah)") }
        val terkirim = runCatching {
            wv.evaluateJavascript(KANVAS_GULIR_SCRIPT) { mentah ->
                if (mainWebView !== wv || !mainInputEnabled ||
                    currentSpec?.groupTurn == true || customView != null) {
                    return@evaluateJavascript
                }
                // Tahan yang jarinya sudah lepas/batal: jangan mulai.
                if (tahan && (gulirAktifArah != arah || !gulirTahanJalan)) {
                    return@evaluateJavascript
                }
                val titik = titikKanvas(mentah)
                if (titik == null) jalurLama()
                else gulirKanvas(wv, arah, tahan, titik.first, titik.second, titik.third)
            }
        }
        if (terkirim.isFailure) jalurLama()
    }

    /** Jawaban deteksi kanvas -> titik roda sebagai pecahan layar, atau
     *  null kalau bukan kanvas / jawabannya tidak masuk akal. Pecahan
     *  dijepit jauh dari tepi: roda tidak pernah mendarat di bilah
     *  gulir, pegangan ubah ukuran, atau luar WebView. */
    private fun titikKanvas(mentah: String?): Triple<Float, Float, Float>? {
        if (mentah.isNullOrBlank() || mentah == "null") return null
        return runCatching {
            val dalam = org.json.JSONTokener(mentah).nextValue() as? String
                ?: return@runCatching null
            val o = JSONObject(dalam)
            val x = o.getDouble("x").toFloat()
            val y = o.getDouble("y").toFloat()
            val hPx = o.optDouble("hPx", 0.0).toFloat()
            if (!x.isFinite() || !y.isFinite()) return@runCatching null
            Triple(x.coerceIn(0.08f, 0.92f), y.coerceIn(0.08f, 0.92f),
                if (hPx.isFinite() && hPx > 0f) hPx else 0f)
        }.getOrNull()
    }

    /** Gulir kanvas remote dengan roda mouse SUNGGUHAN (ACTION_SCROLL,
     *  sumber mouse), dikirim ke WebView di titik kanvasnya. Chromium
     *  meneruskannya sebagai event wheel tepercaya ke elemen di titik
     *  itu -- termasuk ke dalam iframe lintas asal -- dan klien browser
     *  cloud yang memang melayani mouse desktop meneruskannya lagi ke
     *  browser remote-nya. Sengaja BUKAN sentuhan sintetis: geseran
     *  sentuh di browser desktop remote bisa terdaftar sebagai tekan-
     *  seret (memilih teks -- kelihatan di video Owner sendiri --,
     *  menyeret link, atau menekan tombol yang kebetulan di tengah
     *  layar), sedangkan roda tidak pernah bisa mengklik, menekan
     *  tombol/link, atau menyetujui izin apa pun. Ini scroll, titik.
     *  Ketuk = kira-kira 30% tinggi kanvas YANG TAMPIL (QC HP 19 Des
     *  2026: Owner menetapkan 30%, 45% masih kejauhan buat
     *  dibaca). Satu putaran roda Chromium kira-kira 100px CSS, jadi
     *  jumlah putarannya dihitung dari tinggi tampil sebenarnya --
     *  sesudah Kanvas Utuh kanvasnya lebih pendek dan langkahnya ikut
     *  mengecil sendiri -- dijepit 1-4 putaran supaya klien yang
     *  menghitung klik roda per event pun tetap waras. Ketuk cepat
     *  berulang menambah sisa yang sama, dibatasi, bukan mengantre
     *  tanpa batas; tahan = kira-kira 0,7 layar/detik naik ke 1,1,
     *  berhenti seketika saat
     *  jari lepas karena tiap putaran memeriksa jarinya masih menahan.
     *  Tiap putaran juga memeriksa halaman masih boleh disentuh, jadi
     *  fail-closed/pop up/video layar penuh menghentikan sisanya
     *  sendiri. Fokus dan keyboard tidak disentuh: roda mouse bukan
     *  ketukan dan tidak memfokuskan apa pun. */
    private fun gulirKanvas(wv: WebView, arah: Int, tahan: Boolean,
                            pecahX: Float, pecahY: Float, tinggiCss: Float = 0f) {
        val tinggi = if (tinggiCss > 0f) tinggiCss else 660f
        val putaranKetuk = Math.round(tinggi * 0.30f / 100f).coerceIn(1, 4)
        if (!tahan && gulirKanvasRunnable != null && !gulirKanvasTahan &&
            gulirKanvasArah == arah) {
            // Ketukan berikutnya searah: tambah jarak, jangan mulai ulang.
            gulirKanvasSisa = minOf(putaranKetuk * 3, gulirKanvasSisa + putaranKetuk)
            return
        }
        hentikanKanvasGulir()
        gulirKanvasArah = arah
        gulirKanvasTahan = tahan
        gulirKanvasSisa = if (tahan) 0 else putaranKetuk
        val mulaiMs = SystemClock.uptimeMillis()
        var pertama = true
        lateinit var langkah: Runnable
        langkah = Runnable {
            val boleh = mainWebView === wv && mainInputEnabled &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                currentSpec?.groupTurn != true && customView == null &&
                popupOverlayRoot.visibility != View.VISIBLE &&
                (!tahan || (gulirAktifArah == arah && gulirTahanJalan))
            if (!boleh || gulirKanvasRunnable !== langkah) {
                if (gulirKanvasRunnable === langkah) hentikanKanvasGulir()
                return@Runnable
            }
            if (!tahan && gulirKanvasSisa <= 0) {
                hentikanKanvasGulir()
                return@Runnable
            }
            if (!tahan) gulirKanvasSisa--
            kirimRodaKanvas(wv, pecahX * wv.width, pecahY * wv.height,
                arah, gerakkanDulu = pertama)
            pertama = false
            val jarak = if (!tahan) 45L else {
                // 100px CSS per putaran: jarak dari tinggi tampil,
                // 0,7 layar/detik di awal naik ke 1,1 dalam 1,2 detik.
                val umur = minOf(1f, (SystemClock.uptimeMillis() - mulaiMs) / 1200f)
                val layarPerDetik = 0.7f + 0.4f * umur
                (100_000f / (tinggi * layarPerDetik)).toLong().coerceIn(90L, 320L)
            }
            uiHandler.postDelayed(langkah, jarak)
        }
        gulirKanvasRunnable = langkah
        uiHandler.post(langkah)
    }

    private fun hentikanKanvasGulir() {
        gulirKanvasRunnable?.let { uiHandler.removeCallbacks(it) }
        gulirKanvasRunnable = null
        gulirKanvasSisa = 0
        gulirKanvasArah = 0
        gulirKanvasTahan = false
    }

    /** Satu putaran roda mouse di titik kanvas. AXIS_VSCROLL positif =
     *  roda ke atas (dokumentasi Android: -1.0 bawah, 1.0 atas), jadi
     *  arah chip dibalik tandanya di sini dan hanya di sini. Putaran
     *  pertama didahului gerak hover ke titik yang sama, karena klien
     *  remote ada yang menggulir di posisi mouse terakhir yang dia
     *  tahu, bukan di koordinat event rodanya; akibat kelihatannya
     *  kursor remote pindah ke tengah kanvas, itu disengaja supaya
     *  yang bergulir memang isi halamannya. Nol tombol mouse ditekan
     *  (buttonState 0) di semua event. */
    private fun kirimRodaKanvas(wv: WebView, x: Float, y: Float,
                                arah: Int, gerakkanDulu: Boolean) {
        if (wv.width == 0 || wv.height == 0) return
        fun event(aksi: Int, roda: Float): android.view.MotionEvent {
            val kini = SystemClock.uptimeMillis()
            val sifat = android.view.MotionEvent.PointerProperties().apply {
                id = 0
                toolType = android.view.MotionEvent.TOOL_TYPE_MOUSE
            }
            val titik = android.view.MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                setAxisValue(android.view.MotionEvent.AXIS_VSCROLL, roda)
            }
            return android.view.MotionEvent.obtain(
                kini, kini, aksi, 1, arrayOf(sifat), arrayOf(titik),
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0)
        }
        runCatching {
            if (gerakkanDulu) {
                val hover = event(android.view.MotionEvent.ACTION_HOVER_MOVE, 0f)
                wv.dispatchGenericMotionEvent(hover)
                hover.recycle()
            }
            val roda = event(android.view.MotionEvent.ACTION_SCROLL, -arah.toFloat())
            wv.dispatchGenericMotionEvent(roda)
            roda.recycle()
        }
    }

    private fun kirimGulir(perintah: String) {
        val wv = mainWebView ?: return
        if (!mainInputEnabled || currentSpec?.groupTurn == true || customView != null) return
        runCatching {
            wv.evaluateJavascript(
                GULIR_SCRIPT + "\n;window.__zevuGulir && window.__zevuGulir." + perintah, null)
        }
    }

    /** Berhentikan guliran apa pun yang jalan, di Kotlin dan di
     *  halaman. Aman dipanggil kapan pun, termasuk halaman belum ada
     *  atau skripnya belum pernah dipasang. */
    private fun berhentikanGulir(keHalaman: Boolean = true) {
        gulirTahanRunnable?.let { uiHandler.removeCallbacks(it) }
        gulirTahanRunnable = null
        gulirAktifArah = 0
        gulirTahanJalan = false
        gulirBtnAktif?.background = null
        gulirBtnAktif = null
        // 0.3.2: tahan di kanvas berhenti seketika juga. Sisa ketukan
        // kanvas tidak dibunuh dari sini -- ketuk cepat berulang memang
        // menambah jaraknya -- tapi tiap putaran memeriksa halaman
        // masih boleh disentuh, jadi fail-closed/pop up tetap memutusnya.
        if (gulirKanvasTahan) hentikanKanvasGulir()
        if (keHalaman) runCatching {
            mainWebView?.evaluateJavascript(
                "window.__zevuGulir && window.__zevuGulir.berhenti()", null)
        }
    }

    /** Chip gulir hanya ada di halaman akun yang benar-benar tampil
     *  dan bisa disentuh. Ditahan fail-closed, masih memuat, giliran
     *  Room Chat, pop up autentikasi, dan video layar penuh situs:
     *  chip tidak tampil dan guliran yang jalan dihentikan. */
    private fun perbaruiChipGulir() {
        if (!::gulirChip.isInitialized) return
        val tampil = mainInputEnabled && mainWebView != null && !kunciJalurAktif() &&
            currentSpec?.groupTurn != true &&
            popupOverlayRoot.visibility != View.VISIBLE && customView == null
        if (!tampil) {
            berhentikanGulir()
            gulirChip.visibility = View.GONE
            return
        }
        gulirChip.visibility = View.VISIBLE
        gulirChip.post { pasangPosisiChipGulir() }
    }

    /** Batas tegak chip gulir. Atas: di bawah header + bar jalur
     *  (layar penuh: tepi atas). Bawah: 112dp terbawah disisakan buat
     *  kolom chat + navigasi bawah situs; keyboard naik, chip ditahan
     *  di atas keyboard dengan sisa 76dp buat kolom chat yang ikut
     *  naik. Layar pendek (miring) batas bawah tidak pernah melewati
     *  batas atas. */
    private fun batasYGulir(induk: View): Pair<Float, Float> {
        val minY = if (layarPenuh || routeBar.bottom <= 0) dp(8).toFloat()
            else (routeBar.bottom + dp(6)).toFloat()
        val sisa = if (imeKelihatan) dp(76) else dp(112)
        val maksY = (induk.height - gulirChip.height - chipBawahPx - sisa).toFloat()
        return minY to maxOf(minY, maksY)
    }

    private fun pasangPosisiChipGulir() {
        val induk = gulirChip.parent as? View ?: return
        if (induk.width == 0 || gulirChip.width == 0) {
            // Pertama kali tampil chip belum diukur. Pasang posisinya
            // di layout yang sama (sebelum digambar), jadi chip tidak
            // sempat kedip di pojok kiri atas.
            if (!gulirTungguLayout) {
                gulirTungguLayout = true
                gulirChip.addOnLayoutChangeListener(
                    object : View.OnLayoutChangeListener {
                        override fun onLayoutChange(
                            v: View, l: Int, t: Int, r: Int, b: Int,
                            ol: Int, ot: Int, or2: Int, ob: Int,
                        ) {
                            if (v.width == 0) return
                            v.removeOnLayoutChangeListener(this)
                            gulirTungguLayout = false
                            pasangPosisiChipGulir()
                        }
                    })
            }
            return
        }
        val pref = getSharedPreferences("zevu-chip", android.content.Context.MODE_PRIVATE)
        val kanan = pref.getBoolean("gulirKanan", true)
        val pecah = pref.getFloat("gulirY", 0.56f)
        gulirChip.x = if (kanan) (induk.width - gulirChip.width - dp(6)).toFloat()
            else dp(6).toFloat()
        val (minY, maksY) = batasYGulir(induk)
        // Keyboard naik cuma menahan chip sementara; posisi simpanan
        // Owner tidak diubah, keyboard turun chip balik sendiri.
        gulirChip.y = (pecah * induk.height).coerceIn(minY, maksY)
    }

    private fun simpanPosisiChipGulir() {
        val induk = gulirChip.parent as? View ?: return
        if (induk.width == 0 || induk.height == 0) return
        val kanan = gulirChip.x + gulirChip.width / 2f >= induk.width / 2f
        getSharedPreferences("zevu-chip", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("gulirKanan", kanan)
            .putFloat("gulirY", (gulirChip.y / induk.height).coerceIn(0f, 0.9f))
            .apply()
        val tujuan = if (kanan) (induk.width - gulirChip.width - dp(6)).toFloat()
            else dp(6).toFloat()
        gulirChip.animate().x(tujuan).setDuration(180)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    private fun setLayarPenuh(on: Boolean) {
        layarPenuh = on
        accountTopBar.visibility = if (on) View.GONE else View.VISIBLE
        routeBar.visibility = if (on) View.GONE else View.VISIBLE
        layarPenuhChip.visibility = if (on) View.VISIBLE else View.GONE
        if (on) layarPenuhChip.post { pasangPosisiChip() }
        refreshKanvasButton()
        // Utuh hanya di layar penuh: di sana ruangnya paling besar dan
        // kanvas memang yang sedang dilihat. Keluar layar penuh =
        // pulih persis seperti Muse membuatnya, halaman biasa dan
        // kepala akun tidak pernah ikut diubah.
        if (on) jadwalKanvasUtuh() else terapkanKanvas("besar", diam = true)
        if (gulirChip.visibility == View.VISIBLE) gulirChip.post { pasangPosisiChipGulir() }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            refreshRouteMarker()
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(rootFrame)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureAccountWebView(
        wv: WebView,
        spec: AndroidAccountSessionSpec,
        supportMultipleWindows: Boolean,
        applyInitialSettings: Boolean,
        isPopup: Boolean,
    ) {
        // WebView akun mengikuti mode gelap/terang Zevu: uiMode konteks
        // membuat situs pendukung (prefers-color-scheme) berganti tema,
        // algorithmic darkening membantu situs tanpa tema gelap.
        // Cookie/sesi/profile tidak disentuh.
        runCatching {
            AccountSessionTheme.init(this)
            val dark = AccountSessionTheme.dark
            (wv.context as? MutableContextWrapper)?.baseContext = themedWebContext()
            wv.tag = dark
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(wv.settings, dark)
            } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                @Suppress("DEPRECATION")
                WebSettingsCompat.setForceDark(
                    wv.settings,
                    if (dark) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF,
                )
            }
            wv.setBackgroundColor(if (dark) Color.rgb(17, 19, 21) else Color.WHITE)
        }
        runCatching {
            val cm = WebViewCompat.getProfile(wv).cookieManager
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(wv, true)
        }
        if (applyInitialSettings) {
            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                setSupportMultipleWindows(supportMultipleWindows)
                javaScriptCanOpenWindowsAutomatically = false
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = false
                useWideViewPort = true
                loadWithOverviewMode = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                val cleanUa = sanitizeAndroidUserAgent(userAgentString)
                if (cleanUa != userAgentString) {
                    userAgentString = cleanUa
                }
            }
            if (!isPopup && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(
                        wv,
                        QUOTA_HOOK_INIT_SCRIPT,
                        setOf(
                            "https://muse.ai",
                            "https://*.muse.ai",
                            "https://app.hark.com",
                            "https://*.hark.com",
                            "https://cue.im",
                            "https://*.cue.im",
                            "https://manus.im",
                            "https://*.manus.im",
                        ),
                    )
                }
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(wv, BLOB_DOWNLOAD_INIT_SCRIPT, setOf("*"))
                }
                // 0.2.6: semua frame, termasuk kanvas remote di iframe.
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(wv, KEYBOARD_GUARD_SCRIPT, setOf("*"))
                }
                // Sesi Browser rapat: halaman utama saja (pop up
                // autentikasi tidak pernah memuat kartu itu), skripnya
                // sendiri membatasi ke frame teratas + teks tombolnya.
                if (!isPopup) runCatching {
                    WebViewCompat.addDocumentStartJavaScript(wv, SESI_BROWSER_SCRIPT, setOf("*"))
                }
            }
            if (!spec.proxyUrl.isNullOrBlank() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(
                        wv, WebViewRouteGate.BLOCK_WEBRTC_SCRIPT, setOf("*"))
                }
            }
            spec.timezoneInitScript?.takeIf { it.isNotBlank() }?.let { tzScript ->
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    runCatching {
                        WebViewCompat.addDocumentStartJavaScript(
                            wv,
                            tzScript,
                            setOf("*"),
                        )
                    }
                }
            }
        }
        wv.addJavascriptInterface(blobBridge, ANDROID_DOWNLOAD_BRIDGE_NAME)
        wv.addJavascriptInterface(KEYBOARD_BRIDGE, "__zevuKbBridge")
        if (!isPopup) wv.addJavascriptInterface(kanvasBridge, "__zevuKanvasBridge")
        wv.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownloadRequest(wv, spec, url, userAgent, contentDisposition, mimeType, isPopup)
        })
    }

    private fun handleWebPermissionRequest(request: PermissionRequest) {
        val spec = currentSpec
        if (spec == null || isFinishing || isDestroyed) {
            runCatching { request.deny() }
            return
        }
        val originTrusted = AccountSessionCoordinator.hostMatchesAllowed(request.origin, spec.allowedHosts)
        val requested = request.resources ?: emptyArray()
        val targetResources = ArrayList<String>()
        for (res in requested) {
            when (res) {
                PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> targetResources.add(res)
                PermissionRequest.RESOURCE_AUDIO_CAPTURE,
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                    if (originTrusted) targetResources.add(res)
                }
            }
        }
        if (targetResources.isEmpty()) {
            runCatching { request.deny() }
            return
        }
        val missingPerms = ArrayList<String>()
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in targetResources &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            missingPerms.add(Manifest.permission.RECORD_AUDIO)
        }
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in targetResources &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) {
            missingPerms.add(Manifest.permission.CAMERA)
        }
        if (missingPerms.isEmpty()) {
            runCatching { request.grant(targetResources.toTypedArray()) }
                .onFailure { runCatching { request.deny() } }
            return
        }
        cancelPendingWebPermissionRequest()
        pendingWebPermissionRequest = request
        pendingWebPermissionAllowedResources = targetResources.toTypedArray()
        mediaPermissionLauncher.launch(missingPerms.toTypedArray())
    }

    private fun decideMainFrameOverride(
        view: WebView,
        spec: AndroidAccountSessionSpec,
        request: WebResourceRequest,
        isPopup: Boolean,
    ): Boolean {
        val uri = request.url
        val raw = uri.toString()
        if (isPopup && raw == "about:blank") {
            return false
        }
        if (raw == "about:srcdoc") {
            return false
        }
        if (raw.startsWith("blob:", ignoreCase = true)) {
            val innerUri = runCatching { Uri.parse(raw.substring(5)) }.getOrNull()
            val allowed = AccountSessionCoordinator.hostMatchesAllowed(innerUri, spec.allowedHosts)
            if (allowed) {
                handleDownloadRequest(view, spec, raw, null, null, null, isPopup)
            } else if (isPopup) {
                destroyPopupWebView()
            }
            return true
        }
        if (AccountSessionCoordinator.isGoogleOAuthHost(uri) && !spec.allowedHosts.any { it == "*" }) {
            if (isPopup) destroyPopupWebView()
            // Event ini di Rust langsung membuka login di browser
            // sistem/Custom Tab, di luar proxy WebView. Untuk akun
            // langsung itu memang jalurnya. Untuk akun BERJALUR event
            // tidak dikirim sebelum Owner memilih sadar di kartu
            // penahanan: tidak ada IP asli yang bocor karena satu
            // ketukan "Login dengan Google" di dalam halaman.
            val kirim = {
                if (currentSpec === spec && !isDestroyed && !isFinishing) {
                    AccountSessionCoordinator.emitExternalAuthUnavailable(
                        spec.switchSeq,
                        spec.viewInstanceId,
                        AccountSessionLanguage.text(
                            "Sesuai kebijakan Google, masuk harus dilakukan melalui browser sistem. Gunakan email atau nomor telepon, atau impor sesi melalui “Impor Cookie” pada pengaturan akun.",
                            "Google OAuth requires the system browser. Sign in with email/phone or import cookies in Account Settings.",
                        ),
                        raw,
                    )
                }
            }
            if (spec.proxyUrl.isNullOrBlank() && spec.vpsSocksPort <= 0) {
                kirim()
            } else {
                // Kartu penahanan tidak boleh ditimpa hasil cek IP yang
                // kebetulan masih jalan di kartu yang sama.
                ipCheckSeq.incrementAndGet(); ipCheckRunning.set(false)
                ipPopup.externalAuthWarning(
                    if (spec.vpsSocksPort > 0) vpsDisplayName(spec.vpsName)
                    else AccountSessionLanguage.text("proxy akun", "the account proxy"),
                ) { kirim() }
            }
            return true
        }
        val allowed = AccountSessionCoordinator.hostMatchesAllowed(uri, spec.allowedHosts)
        val downloadHint = shouldInterceptUrlAsDownload(uri, checkExtension = request.isRedirect || !allowed)
        val sourceUrl = if (isPopup && popupOverlayRoot.visibility != View.VISIBLE) mainWebView?.url else view.url
        val probeAttachment = !allowed && !downloadHint && uri.scheme.equals("https", ignoreCase = true) &&
            request.method == "GET" && (request.hasGesture() || request.isRedirect || isPopup) &&
            AccountSessionCoordinator.hostMatchesAllowed(sourceUrl?.let(Uri::parse), spec.allowedHosts)
        if (downloadHint || probeAttachment) {
            handleDownloadRequest(
                view = view,
                spec = spec,
                url = raw,
                userAgent = view.settings.userAgentString,
                contentDisposition = null,
                mimeType = null,
                isPopup = isPopup,
                probeAttachment = probeAttachment,
            )
            return true
        }
        if (!allowed && isPopup) {
            destroyPopupWebView()
        }
        return !allowed
    }

    private fun handleDownloadRequest(
        view: WebView,
        spec: AndroidAccountSessionSpec,
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        isPopup: Boolean,
        probeAttachment: Boolean = false,
    ) {
        if (url.isNullOrBlank()) return
        if (currentSpec !== spec || !AccountSessionCoordinator.isCurrent(spec.switchSeq, spec.viewInstanceId)) {
            return
        }
        val gen = activeSessionGeneration.get()
        val hiddenPopup = isPopup && popupOverlayRoot.visibility != View.VISIBLE
        when {
            url.startsWith("blob:", ignoreCase = true) -> {
                val defaultName = sanitizeDownloadFilename(
                    parseContentDispositionFilename(contentDisposition),
                    mimeType,
                )
                val source = if (hiddenPopup) mainWebView ?: view else view
                startBlobDownload(source, gen, url, defaultName, mimeType, hiddenPopup && source === view)
            }
            url.startsWith("data:", ignoreCase = true) -> {
                startDataDownload(gen, url, contentDisposition, mimeType)
            }
            url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true) -> {
                val guessed = parseContentDispositionFilename(contentDisposition)
                    ?: runCatching { URLUtil.guessFileName(url, contentDisposition, mimeType) }.getOrNull()
                val initialName = sanitizeDownloadFilename(guessed, mimeType)
                val profileCookies = runCatching {
                    WebViewCompat.getProfile(view).cookieManager
                }.getOrNull()
                val refererUrl = view.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                    ?: mainWebView?.url
                val effectiveUa = userAgent?.takeIf { it.isNotBlank() } ?: view.settings.userAgentString
                startHttpDownload(
                    sessionGen = gen,
                    spec = spec,
                    rawUrl = url,
                    initialName = initialName,
                    declaredMime = mimeType,
                    userAgent = effectiveUa,
                    refererUrl = refererUrl,
                    profileCookieManager = profileCookies,
                    probeAttachment = probeAttachment,
                )
            }
            else -> {
                showDownloadStatus(
                    AccountSessionLanguage.text("Protokol tautan unduhan ini belum didukung", "Unsupported download link protocol"),
                    canOpen = false, showDir = false, isError = true, autoHide = true,
                )
            }
        }
        if (hiddenPopup && (!url.startsWith("blob:", ignoreCase = true) || mainWebView != null)) {
            uiHandler.post {
                if (view === popupWebView && popupOverlayRoot.visibility != View.VISIBLE) destroyPopupWebView()
            }
        }
    }

    private fun resolveJavaNetProxy(proxyUrl: String?): Proxy? {
        val cleaned = proxyUrl?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        return runCatching {
            val u = Uri.parse(cleaned)
            val scheme = u.scheme?.lowercase().orEmpty()
            val host = u.host?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val port = if (u.port > 0) u.port else return@runCatching null
            when (scheme) {
                "http", "https" -> Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
                "socks", "socks4", "socks5" -> Proxy(Proxy.Type.SOCKS, InetSocketAddress(host, port))
                else -> null
            }
        }.getOrNull()
    }

    private fun startHttpDownload(
        sessionGen: Long,
        spec: AndroidAccountSessionSpec,
        rawUrl: String,
        initialName: String,
        declaredMime: String?,
        userAgent: String,
        refererUrl: String?,
        profileCookieManager: android.webkit.CookieManager?,
        probeAttachment: Boolean,
    ) {
        if (!probeAttachment) {
            showDownloadStatus(
                AccountSessionLanguage.text("Mengunduh…", "Downloading…"), detail = initialName,
                canOpen = false, showDir = false, isError = false, autoHide = false,
            )
        }
        val executor = if (probeAttachment) probeExecutor else downloadExecutor
        executor.execute {
            if (sessionGen != activeSessionGeneration.get()) return@execute
            var conn: HttpURLConnection? = null
            var confirmedDownload = !probeAttachment
            try {
                val downloadProxy = resolveJavaNetProxy(spec.proxyUrl)
                check(spec.proxyUrl.isNullOrBlank() || downloadProxy != null) {
                    AccountSessionLanguage.text("Tidak bisa memakai proxy akun untuk unduhan", "Could not apply the account proxy to the download")
                }
                val initialParsed = URL(rawUrl)
                var currentUrl = initialParsed
                for (hop in 0 until 10) {
                    if (sessionGen != activeSessionGeneration.get()) return@execute
                    val scheme = currentUrl.protocol.lowercase()
                    if (scheme != "https" && (probeAttachment || scheme != "http")) {
                        throw IllegalArgumentException(AccountSessionLanguage.text("Protokol tautan unduhan tidak didukung", "Unsupported download URL protocol"))
                    }
                    val rawConn = if (downloadProxy != null) {
                        currentUrl.openConnection(downloadProxy)
                    } else {
                        currentUrl.openConnection()
                    }
                    val connection = (rawConn as HttpURLConnection).apply {
                        connectTimeout = if (probeAttachment) 8_000 else 20_000
                        readTimeout = 60_000
                        requestMethod = "GET"
                        instanceFollowRedirects = false
                        if (userAgent.isNotEmpty()) setRequestProperty("User-Agent", userAgent)
                        if (!probeAttachment && isSameSiteOrAllowedHost(initialParsed.host, currentUrl.host, spec.allowedHosts)) {
                            profileCookieManager?.getCookie(currentUrl.toString())
                                ?.takeIf { it.isNotEmpty() }
                                ?.let { setRequestProperty("Cookie", it) }
                            if (!refererUrl.isNullOrBlank() &&
                                isSameSiteOrAllowedHost(initialParsed.host, Uri.parse(refererUrl).host, spec.allowedHosts)
                            ) {
                                setRequestProperty("Referer", refererUrl)
                            }
                        }
                    }
                    conn = connection
                    val code = connection.responseCode
                    if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                        code == HttpURLConnection.HTTP_MOVED_TEMP ||
                        code == HttpURLConnection.HTTP_SEE_OTHER ||
                        code == 307 ||
                        code == 308
                    ) {
                        val loc = connection.getHeaderField("Location")
                        connection.disconnect()
                        conn = null
                        if (loc.isNullOrBlank()) throw IllegalStateException(AccountSessionLanguage.text("Pengalihan unduhan tidak memiliki alamat tujuan", "Download redirect missing target URL"))
                        currentUrl = URL(currentUrl, loc)
                        continue
                    }
                    break
                }
                if (sessionGen != activeSessionGeneration.get()) return@execute
                val response = conn ?: throw IllegalStateException(AccountSessionLanguage.text("Terlalu banyak pengalihan unduhan", "Too many download redirects"))
                val status = response.responseCode
                if (status !in 200..299) {
                    throw IllegalStateException(AccountSessionLanguage.text("Server mengembalikan status error (HTTP $status)", "Server error (HTTP $status)"))
                }
                val contentDisp = response.getHeaderField("Content-Disposition")
                val serverMime = response.contentType ?: declaredMime
                if (probeAttachment &&
                    !contentDisp?.substringBefore(';')?.trim().equals("attachment", ignoreCase = true) &&
                    !serverMime?.substringBefore(';')?.trim().equals("application/octet-stream", ignoreCase = true)
                ) {
                    return@execute
                }
                val rawName = parseContentDispositionFilename(contentDisp)
                    ?: runCatching { URLUtil.guessFileName(currentUrl.toString(), contentDisp, serverMime) }.getOrNull()
                    ?: initialName
                val finalName = sanitizeDownloadFilename(rawName, serverMime)
                val finalMime = resolveMimeType(finalName, serverMime)
                confirmedDownload = true
                if (probeAttachment) {
                    uiHandler.post {
                        if (activeSessionGeneration.get() == sessionGen) {
                            showDownloadStatus(
                                AccountSessionLanguage.text("Mengunduh…", "Downloading…"), detail = finalName,
                                canOpen = false, showDir = false, isError = false, autoHide = false,
                            )
                        }
                    }
                }
                val saved = response.inputStream.use { input ->
                    AndroidDownloads.save(applicationContext, finalName, finalMime) { out ->
                        copyStreamWithCheck(input, out, sessionGen)
                    }
                }
                onDownloadCompleted(sessionGen, saved)
            } catch (t: Throwable) {
                if (confirmedDownload) {
                    onDownloadFailed(sessionGen, pesanAman(t, AccountSessionLanguage.text("Unduhan jaringan gagal", "Network download failed")))
                }
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun startDataDownload(
        sessionGen: Long,
        dataUrl: String,
        contentDisposition: String?,
        declaredMime: String?,
    ) {
        val commaIdx = dataUrl.indexOf(',')
        if (commaIdx <= 5) {
            showDownloadStatus(
                AccountSessionLanguage.text("Tautan unduhan data tidak valid", "Invalid data download link"),
                canOpen = false, showDir = false, isError = true, autoHide = true,
            )
            return
        }
        val meta = dataUrl.substring(5, commaIdx)
        val payload = dataUrl.substring(commaIdx + 1)
        val isBase64 = meta.split(';').any { it.trim().equals("base64", ignoreCase = true) }
        val dataMime = meta.substringBefore(';').trim().ifEmpty { declaredMime ?: "application/octet-stream" }
        val fileName = sanitizeDownloadFilename(parseContentDispositionFilename(contentDisposition), dataMime)
        showDownloadStatus(
            AccountSessionLanguage.text("Menyimpan…", "Saving…"), detail = fileName,
            canOpen = false, showDir = false, isError = false, autoHide = false,
        )
        downloadExecutor.execute {
            try {
                val bytes = if (isBase64) {
                    Base64.decode(payload, Base64.DEFAULT)
                } else {
                    URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
                }
                val finalMime = resolveMimeType(fileName, dataMime)
                val saved = AndroidDownloads.save(applicationContext, fileName, finalMime) { out ->
                    out.write(bytes)
                }
                onDownloadCompleted(sessionGen, saved)
            } catch (t: Throwable) {
                onDownloadFailed(sessionGen, pesanAman(t, AccountSessionLanguage.text("Gagal menyimpan data", "Failed to save data")))
            }
        }
    }

    private fun startBlobDownload(
        view: WebView,
        sessionGen: Long,
        blobUrl: String,
        defaultName: String,
        mimeType: String?,
        isPopup: Boolean,
    ) {
        val token = UUID.randomUUID().toString()
        synchronized(blobLock) {
            pendingBlobTokens[token] = BlobInitMeta(
                generation = sessionGen,
                defaultName = defaultName,
                fallbackMime = mimeType?.trim().orEmpty(),
            )
        }
        showDownloadStatus(
            AccountSessionLanguage.text("Mengunduh…", "Downloading…"), detail = defaultName,
            canOpen = false, showDir = false, isError = false, autoHide = false,
        )
        val quotedToken = JSONObject.quote(token)
        val quotedUrl = JSONObject.quote(blobUrl)
        val js = """
            (() => {
              const token = $quotedToken;
              const blobUrl = $quotedUrl;
              const bridge = window.$ANDROID_DOWNLOAD_BRIDGE_NAME;
              if (!bridge) return;
              (async () => {
                try {
                  const pending = window.__maamBlobDownloads;
                  const request = pending?.get(blobUrl);
                  pending?.delete(blobUrl);
                  const hintName = request?.name || '';
                  let blob = request?.blob || window.__maamObjectUrls?.get(blobUrl);
                  if (!blob) {
                    const response = await fetch(blobUrl);
                    if (!response.ok) throw new Error('HTTP ' + response.status);
                    blob = await response.blob();
                  }
                  if (blob.size > $MAX_BLOB_DOWNLOAD_BYTES) {
                    throw new Error(${JSONObject.quote(AccountSessionLanguage.text("Ukuran berkas melebihi batas 256 MB", "File exceeds 256MB limit"))});
                  }
                  const mime = blob.type || '';
                  bridge.beginBlobDownload(token, hintName, mime);
                  const chunkSize = 384 * 1024;
                  let offset = 0;
                  while (offset < blob.size) {
                    const slice = blob.slice(offset, offset + chunkSize);
                    const buf = await slice.arrayBuffer();
                    const bytes = new Uint8Array(buf);
                    let binary = '';
                    const step = 0x8000;
                    for (let i = 0; i < bytes.length; i += step) {
                      binary += String.fromCharCode.apply(null, bytes.subarray(i, i + step));
                    }
                    bridge.appendBlobChunk(token, btoa(binary));
                    offset += chunkSize;
                  }
                  bridge.finishBlobDownload(token, ${if (isPopup) "true" else "false"});
                } catch (e) {
                  try {
                    bridge.failBlobDownload(token, ${JSONObject.quote(AccountSessionLanguage.text("Gagal membaca file Blob", "Failed to read blob file"))}, ${if (isPopup) "true" else "false"});
                  } catch (_) {}
                }
              })();
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
        uiHandler.postDelayed({
            val macet = synchronized(blobLock) { pendingBlobTokens.remove(token) }
            if (macet != null) onDownloadFailed(
                macet.generation,
                AccountSessionLanguage.text(
                    "Halaman tidak menyerahkan berkasnya. Coba unduh sekali lagi.",
                    "The page did not hand over the file. Please try again.",
                ),
            )
        }, 20_000L)
    }

    inner class AndroidBlobDownloadBridge {
        @JavascriptInterface
        fun beginBlobDownload(token: String, hintName: String, mimeType: String) {
            val meta = synchronized(blobLock) {
                val m = pendingBlobTokens.remove(token) ?: return
                if (m.generation != activeSessionGeneration.get()) return
                m
            }
            val effectiveMime = mimeType.trim().ifEmpty { meta.fallbackMime }
            val resolvedName = sanitizeDownloadFilename(
                hintName.trim().ifEmpty { meta.defaultName },
                effectiveMime,
            )
            val tmpDir = File(applicationContext.cacheDir, "dl_tmp").apply { mkdirs() }
            val tempFile = File(tmpDir, "blob_${UUID.randomUUID()}.part")
            try {
                val fos = FileOutputStream(tempFile)
                val session = BlobTransferSession(
                    token = token,
                    generation = meta.generation,
                    defaultName = resolvedName,
                    tempFile = tempFile,
                    stream = fos,
                    mimeType = effectiveMime,
                    hintName = hintName.trim(),
                )
                synchronized(blobLock) {
                    if (meta.generation != activeSessionGeneration.get()) {
                        runCatching { fos.close() }
                        tempFile.delete()
                        return
                    }
                    activeBlobSessions[token] = session
                }
                uiHandler.post {
                    if (activeSessionGeneration.get() == meta.generation) {
                        showDownloadStatus(
                            AccountSessionLanguage.text("Mengunduh…", "Downloading…"), detail = resolvedName,
                            canOpen = false, showDir = false, isError = false, autoHide = false,
                        )
                    }
                }
            } catch (t: Throwable) {
                tempFile.delete()
                onDownloadFailed(meta.generation, pesanAman(t, AccountSessionLanguage.text("Gagal membuat file unduhan sementara", "Failed to create temporary download file")))
            }
        }

        @JavascriptInterface
        fun appendBlobChunk(token: String, base64Chunk: String) {
            val session = synchronized(blobLock) { activeBlobSessions[token] } ?: return
            if (session.generation != activeSessionGeneration.get()) {
                abortBlobSession(token)
                return
            }
            try {
                val bytes = Base64.decode(base64Chunk, Base64.DEFAULT)
                synchronized(blobLock) {
                    val active = activeBlobSessions[token] ?: return
                    if (active.generation != activeSessionGeneration.get()) {
                        activeBlobSessions.remove(token)
                        runCatching { active.stream.close() }
                        active.tempFile.delete()
                        return
                    }
                    if (active.totalBytes + bytes.size > MAX_BLOB_DOWNLOAD_BYTES) {
                        activeBlobSessions.remove(token)
                        runCatching { active.stream.close() }
                        active.tempFile.delete()
                        onDownloadFailed(active.generation, AccountSessionLanguage.text("Ukuran berkas melebihi batas 256 MB", "File exceeds 256MB limit"))
                        return
                    }
                    active.stream.write(bytes)
                    active.totalBytes += bytes.size
                }
            } catch (t: Throwable) {
                abortBlobSession(token)
                onDownloadFailed(session.generation, pesanAman(t, AccountSessionLanguage.text("Gagal menulis bagian unduhan", "Failed to write download chunk")))
            }
        }

        @JavascriptInterface
        fun finishBlobDownload(token: String, closeHiddenPopup: Boolean) {
            val session = synchronized(blobLock) { activeBlobSessions.remove(token) }
            if (closeHiddenPopup) {
                uiHandler.post {
                    if ((session == null || session.generation == activeSessionGeneration.get()) &&
                        popupOverlayRoot.visibility != View.VISIBLE
                    ) {
                        destroyPopupWebView()
                    }
                }
            }
            if (session == null) return
            runCatching {
                session.stream.flush()
                session.stream.close()
            }
            if (closeHiddenPopup) {
                uiHandler.post {
                    if (session.generation == activeSessionGeneration.get() && popupOverlayRoot.visibility != View.VISIBLE) {
                        destroyPopupWebView()
                    }
                }
            }
            if (session.generation != activeSessionGeneration.get()) {
                session.tempFile.delete()
                return
            }
            val finalName = sanitizeDownloadFilename(
                session.hintName.ifEmpty { session.defaultName },
                session.mimeType,
            )
            val finalMime = resolveMimeType(finalName, session.mimeType)
            downloadExecutor.execute {
                try {
                    val saved = FileInputStream(session.tempFile).use { input ->
                        AndroidDownloads.save(applicationContext, finalName, finalMime) { out ->
                            copyStreamWithCheck(input, out, session.generation)
                        }
                    }
                    onDownloadCompleted(session.generation, saved)
                } catch (t: Throwable) {
                    onDownloadFailed(session.generation, pesanAman(t, AccountSessionLanguage.text("Gagal mengekspor file", "Failed to export file")))
                } finally {
                    session.tempFile.delete()
                }
            }
        }

        @JavascriptInterface
        fun failBlobDownload(token: String, reason: String, closeHiddenPopup: Boolean) {
            val gen = abortBlobSession(token) ?: synchronized(blobLock) {
                pendingBlobTokens.remove(token)?.generation
            }
            if (closeHiddenPopup) {
                uiHandler.post {
                    if ((gen == null || gen == activeSessionGeneration.get()) && popupOverlayRoot.visibility != View.VISIBLE) {
                        destroyPopupWebView()
                    }
                }
            }
            if (gen != null) {
                onDownloadFailed(gen, reason.ifBlank { AccountSessionLanguage.text("Unduhan gagal", "Download failed") })
            }
        }
    }

    private fun abortBlobSession(token: String): Long? {
        val session = synchronized(blobLock) { activeBlobSessions.remove(token) } ?: return null
        runCatching { session.stream.close() }
        session.tempFile.delete()
        return session.generation
    }

    private fun cancelAllBlobTransfers() {
        val sessions = synchronized(blobLock) {
            pendingBlobTokens.clear()
            activeBlobSessions.values.toList().also { activeBlobSessions.clear() }
        }
        for (s in sessions) {
            runCatching { s.stream.close() }
            s.tempFile.delete()
        }
    }

    private fun copyStreamWithCheck(input: InputStream, output: OutputStream, sessionGen: Long) {
        val buf = ByteArray(16 * 1024)
        while (true) {
            if (Thread.currentThread().isInterrupted || sessionGen != activeSessionGeneration.get()) {
                throw InterruptedException(AccountSessionLanguage.text("Sesi Diganti", "Session switched"))
            }
            val n = input.read(buf)
            if (n <= 0) break
            output.write(buf, 0, n)
        }
        output.flush()
    }

    private fun onDownloadCompleted(sessionGen: Long, saved: AndroidDownloads.Saved) {
        uiHandler.post {
            if (isFinishing || isDestroyed || sessionGen != activeSessionGeneration.get()) return@post
            lastDownloadedUri = saved.openUri
            lastDownloadedMime = saved.mimeType
            lastDownloadedFallbackDir = saved.directory
            val prefix = if (saved.publicDownloads) {
                AccountSessionLanguage.text("Tersimpan di Unduhan", "Saved to Downloads")
            } else {
                AccountSessionLanguage.text("Tersimpan di Folder Aplikasi", "Saved to App Downloads")
            }
            showDownloadStatus(
                text = prefix, detail = saved.filename,
                canOpen = saved.openUri != null,
                showDir = saved.publicDownloads,
                isError = false,
                autoHide = true,
            )
        }
    }

    private fun onDownloadFailed(sessionGen: Long, reason: String) {
        uiHandler.post {
            if (isFinishing || isDestroyed || sessionGen != activeSessionGeneration.get()) return@post
            lastDownloadedUri = null
            showDownloadStatus(
                text = AccountSessionLanguage.text("Unduhan gagal", "Download failed"), detail = reason,
                canOpen = false,
                showDir = false,
                isError = true,
                autoHide = true,
            )
        }
    }

    private fun showDownloadStatus(
        text: String,
        canOpen: Boolean,
        showDir: Boolean,
        isError: Boolean,
        autoHide: Boolean,
        detail: String? = null,
    ) {
        cancelDownloadBannerTimer()
        val dark = AccountSessionTheme.dark
        val fg = Color.parseColor(if (dark) "#F4F6F2" else "#191919")
        val sub = Color.parseColor(if (dark) "#A7B3A2" else "#5D6B58")
        val berjalan = !autoHide && !isError
        downloadBannerRoot.background = GradientDrawable().apply {
            setColor(Color.parseColor(if (dark) "#22262A" else "#FFFFFF"))
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.parseColor(if (dark) "#3A4046" else "#DDDDE2"))
        }
        // Penanda keadaan: putaran saat mengunduh, centang aksen saat
        // tersimpan, tanda seru merah saat gagal. Pesan penjelasan
        // tanpa nama berkas tidak memakai penanda, teksnya dapat ruang
        // penuh dan boleh dua baris yang memang dirancang.
        downloadSpinner.visibility = if (berjalan) View.VISIBLE else View.GONE
        downloadSpinner.indeterminateTintList =
            android.content.res.ColorStateList.valueOf(AccountSwitcherState.accent)
        downloadStatusIcon.visibility = if (berjalan) View.GONE else View.VISIBLE
        downloadStatusSlot.visibility =
            if (berjalan || isError || detail != null) View.VISIBLE else View.GONE
        if (isError) {
            val merah = Color.parseColor(if (dark) "#FF9B8A" else "#B91C1C")
            downloadStatusIcon.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(if (dark) "#3A2422" else "#FDECEA"))
            }
            downloadStatusIcon.setPadding(dp(6), dp(6), dp(6), dp(6))
            downloadStatusIcon.setImageDrawable(garisDrawable(merah) { c, pt, w, h ->
                pt.strokeWidth = w * .14f
                c.drawLine(w * .5f, h * .14f, w * .5f, h * .62f, pt)
                c.drawLine(w * .5f, h * .86f, w * .5f, h * .87f, pt)
            })
        } else {
            downloadStatusIcon.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(AccountSwitcherState.accent)
            }
            downloadStatusIcon.setPadding(dp(6), dp(6), dp(6), dp(6))
            downloadStatusIcon.setImageDrawable(
                garisDrawable(AccountSwitcherState.onAccent) { c, pt, w, h ->
                    pt.strokeWidth = w * .15f
                    val path = android.graphics.Path().apply {
                        moveTo(w * .10f, h * .55f)
                        lineTo(w * .40f, h * .84f)
                        lineTo(w * .92f, h * .18f)
                    }
                    c.drawPath(path, pt)
                })
        }
        downloadOpenBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(999).toFloat()
            setColor(AccountSwitcherState.accent)
        }
        downloadOpenBtn.setTextColor(AccountSwitcherState.onAccent)
        downloadDirBtn.background = pillButtonBackground(dark)
        downloadDirBtn.setImageDrawable(garisDrawable(fg) { c, pt, w, h ->
            pt.strokeWidth = w * .085f
            val path = android.graphics.Path().apply {
                moveTo(w * .06f, h * .86f)
                lineTo(w * .06f, h * .22f)
                quadTo(w * .06f, h * .13f, w * .15f, h * .13f)
                lineTo(w * .36f, h * .13f)
                lineTo(w * .47f, h * .27f)
                lineTo(w * .85f, h * .27f)
                quadTo(w * .94f, h * .27f, w * .94f, h * .36f)
                lineTo(w * .94f, h * .86f)
                close()
            }
            c.drawPath(path, pt)
        })
        downloadCloseBtn.background = null
        downloadCloseBtn.setImageDrawable(garisDrawable(sub) { c, pt, w, h ->
            pt.strokeWidth = w * .11f
            c.drawLine(w * .18f, h * .18f, w * .82f, h * .82f, pt)
            c.drawLine(w * .82f, h * .18f, w * .18f, h * .82f, pt)
        })
        downloadTextColumn.setOnClickListener(
            if (canOpen) View.OnClickListener { openLastDownloadedFile() } else null)
        downloadBannerText.text = text
        downloadBannerText.maxLines =
            if (detail == null) 3
            else if (resources.configuration.fontScale > 1.15f) 2 else 1
        downloadBannerText.setTextColor(
            Color.parseColor(if (isError) (if (dark) "#FF9B8A" else "#B91C1C")
                else if (dark) "#F4F6F2" else "#191919")
        )
        // Nama berkas dipotong di tengah supaya awal nama dan
        // ekstensinya sama-sama terbaca; sebab gagal boleh dua baris
        // karena itu keterangan yang memang perlu dibaca.
        downloadBannerDetail.visibility = if (detail.isNullOrBlank()) View.GONE else View.VISIBLE
        downloadBannerDetail.text = detail.orEmpty()
        downloadBannerDetail.setTextColor(sub)
        downloadBannerDetail.maxLines = if (isError) 3 else 1
        downloadBannerDetail.ellipsize =
            if (isError) TextUtils.TruncateAt.END else TextUtils.TruncateAt.MIDDLE
        downloadOpenBtn.visibility = if (canOpen) View.VISIBLE else View.GONE
        downloadDirBtn.visibility = if (showDir) View.VISIBLE else View.GONE
        downloadBannerRoot.visibility = View.VISIBLE
        if (autoHide) {
            val task = Runnable { hideDownloadBanner() }
            downloadBannerHideRunnable = task
            uiHandler.postDelayed(task, 10_000L)
        }
    }

    private fun cancelDownloadBannerTimer() {
        downloadBannerHideRunnable?.let { uiHandler.removeCallbacks(it) }
        downloadBannerHideRunnable = null
    }

    private fun hideDownloadBanner() {
        cancelDownloadBannerTimer()
        downloadBannerRoot.visibility = View.GONE
    }

    private fun openLastDownloadedFile() {
        val uri = lastDownloadedUri ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, lastDownloadedMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            val generic = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (runCatching { startActivity(generic) }.isFailure) {
                showDownloadStatus(
                    text = AccountSessionLanguage.text(
                        "Format berkas ini tidak dapat dibuka. Berkas ada di Folder Unduhan.",
                        "This file type cannot be opened. The file is in Downloads.",
                    ),
                    canOpen = false,
                    showDir = true,
                    isError = false,
                    autoHide = true,
                )
            }
        } catch (_: Throwable) {
            openDownloadsFolder()
        }
    }

    private fun openDownloadsFolder() {
        val openedDownloads = runCatching {
            startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
        }.isSuccess
        if (openedDownloads) return

        val openedDoc = runCatching {
            val docIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivity(docIntent)
        }.isSuccess
        if (!openedDoc) {
            val hint = lastDownloadedFallbackDir?.absolutePath
                ?: AccountSessionLanguage.text("Berkas → Unduhan", "Files → Downloads")
            showDownloadStatus(
                text = AccountSessionLanguage.text("Buka $hint untuk melihat berkas yang telah diunduh.", "Find downloaded files in $hint"),
                canOpen = lastDownloadedUri != null,
                showDir = false,
                isError = false,
                autoHide = true,
            )
        }
    }
}
