package com.ldjx.accountmanager

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Kunci halaman akun berjalur (0.4.2).
 *
 * Yang mati HANYA halaman web-nya. Kunci ini tinggal di area isi
 * WebView, di bawah bilah atas dan bilah jalur, jadi nama + panah
 * Pindah Akun, Kembali, Cek IP, dan menu lain tetap bisa dipakai
 * selagi halaman terkunci (perintah Owner 21 Des 2026 jam 8:43 malam
 * WIB: wajib ada pemberitahuan lalu mengunci, tetapi tetap bisa
 * ganti akun). Di layar penuh chip-nya tetap di atas area isi, jadi
 * keluar layar penuh juga tetap jalan, dan kartu kunci membawa
 * tombol Kembali-nya sendiri.
 *
 * Kapan naik: secepat putusnya terlihat, dari tiga jalan sekaligus —
 * kabar manajer tunnel saat tunnel ditutup/terputus, kabar jaringan
 * Android saat jaringan hilang, dan poll 400 milidetik atas status
 * yang sama dengan penanda merah/hijau. Poll penanda sendiri tetap
 * empat detik buat gambarnya; yang rapat hanya pembacaan status
 * kunci, dan itu peta di memori, bukan baca profil dari disk.
 * Kejadian putus memasang kait, jadi tunnel yang putus lalu jalan
 * lagi di antara dua poll tetap terkunci sampai terbukti: listener
 * SOCKS yang sudah terbuka sebelum verifikasi selesai bukan jendela
 * ketuk.
 *
 * Kapan turun: hanya sesudah jalur terbukti tembus lagi. Profil
 * VPS/WireGuard/SSH/SOCKS/HTTPS dari verifikator bersama manajer
 * (bukti segar yang sama dengan hijau), proxy biasa dari probe lewat
 * proxy itu sendiri. Turunnya seketika tanpa animasi menutup, sama
 * seperti semua kartu Zevu.
 *
 * Sambung ulang jalan di latar selama terkunci, dengan nomor
 * percobaan dan hitungan mundur yang tampil di kartu. Tanpa jaringan
 * tidak ada percobaan yang dibakar: kartunya bilang menunggu
 * jaringan, dan jaringan kembali langsung memicu percobaan.
 * Sambung ulang latar manajer tunnel tidak diganti; keduanya
 * diserialkan kunci sambung profil yang sama.
 *
 * Akun Langsung WiFi/Data tidak pernah dikunci. Giliran Room Chat
 * juga tidak: halamannya memang sudah tidak bisa disentuh sejak awal
 * dan izin otomatisnya tidak boleh diganggu kartu.
 */
internal class RouteLockController(
    private val context: Context,
    private val handler: Handler,
    private val specKini: () -> AndroidAccountSessionSpec?,
    /** Area web yang sedang tampil: isi utama, atau isi pop up
     *  autentikasi kalau pop up itu yang sedang terbuka. */
    private val wadah: () -> FrameLayout,
    private val namaTunnel: (AndroidAccountSessionSpec) -> String,
    private val halamanPerluMuatUlang: () -> Boolean,
    /** Halaman dibuat tidak bisa disentuh/diketik oleh activity:
     *  keyboard turun, fokus WebView dilepas, guliran berhenti. */
    private val saatKunci: () -> Unit,
    /** Fokus dipulihkan; true = halaman tadi gagal/belum utuh dan
     *  dimuat ulang sekali lewat jalur yang sudah terbukti. */
    private val saatBuka: (Boolean) -> Unit,
    private val kembali: () -> Unit,
    private val hidup: () -> Boolean,
) {
    @Volatile
    var aktif: Boolean = false
        private set

    private val overlay = RouteLockOverlay(
        context,
        onReconnect = { sambungkanUlangSekarang() },
        onBack = { kembali() },
    )

    private var jalan = false
    private var specTerkunci: AndroidAccountSessionSpec? = null
    private var ditunda = false
    private var generasi = 0L
    private var percobaan = 0
    private val sedangMencoba = AtomicBoolean(false)
    private var cobaBerikutnyaMs = 0L
    private var muatUlang = false
    private var putusBelumTerbukti = false
    private var errorBelumPulih = false
    private var proxyTerbukti = false
    private var jaringanTerakhir = true
    private var tunnelJalanTerakhir: Boolean? = null
    private var sebabTerakhir: String? = null
    private var jaringanCallback: ConnectivityManager.NetworkCallback? = null

    private val tunnelPutus: (String) -> Unit = { id ->
        // Dipanggil dari thread mana pun, kadang di bawah kunci
        // sambung profil: di sini hanya menitip ke layar, tidak
        // pernah mengerjakan apa pun di tempat.
        handler.post {
            val spec = specKini() ?: return@post
            if (spec.vpsSocksPort <= 0) return@post
            if (VpsProfileManager.statusByPort(context, spec.vpsSocksPort).id != id) return@post
            putusBelumTerbukti = true
            nilai()
        }
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!jalan) return
            if (hidup()) {
                nilai()
                if (aktif) {
                    // Halaman, panel memuat, atau pop up yang datang
                    // belakangan tidak pernah tinggal di atas kunci.
                    if (!ditunda) overlay.pastikanDiDepan()
                    urusPercobaan()
                    perbaruiStatus()
                }
            }
            if (jalan) handler.postDelayed(this, POLL_MS)
        }
    }

    fun mulai() {
        if (jalan) return
        jalan = true
        VpsProfileManager.addTunnelDownListener(tunnelPutus)
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm != null) {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    handler.post {
                        // Jaringan bawaan hilang = kait putus untuk akun
                        // berjalur apa pun, termasuk proxy biasa yang
                        // tidak punya tunnel untuk mengabari. Keadaan
                        // aslinya tetap dibaca ulang di nilai(), jadi
                        // pindah WiFi ke data yang mulus tidak dikunci
                        // oleh kabar lama.
                        if (berjalur(specKini()) && !jaringanAda()) {
                            putusBelumTerbukti = true
                        }
                        nilai()
                    }
                }

                override fun onAvailable(network: Network) {
                    handler.post {
                        nilai()
                        if (aktif) {
                            urusPercobaan()
                            perbaruiStatus()
                        }
                    }
                }
            }
            jaringanCallback = callback
            runCatching { cm.registerDefaultNetworkCallback(callback) }
                .onFailure { jaringanCallback = null }
        }
        handler.post(loop)
    }

    fun hentikan() {
        jalan = false
        handler.removeCallbacks(loop)
        VpsProfileManager.removeTunnelDownListener(tunnelPutus)
        val callback = jaringanCallback
        jaringanCallback = null
        if (callback != null) {
            val cm = context.applicationContext
                .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            runCatching { cm?.unregisterNetworkCallback(callback) }
        }
        lepas()
    }

    /** Akun lain diikat: kunci akun lama tidak ikut, kaitnya tidak
     *  ikut, percobaan yang masih jalan hasilnya dibuang. Akun baru
     *  dinilai dari keadaannya sendiri pada poll berikutnya. */
    fun akunBerganti() = lepas()

    /** Ketukan Pindah Akun: nama tujuan dan kerangka memuatnya yang
     *  bicara, bukan kartu kunci akun lama. Keadaan kuncinya disimpan,
     *  jadi pindah yang gagal memulihkan kunci yang sama persis,
     *  termasuk proxy biasa yang errornya belum pulih. */
    fun tunda() {
        ditunda = true
        overlay.sembunyikanSeketika()
    }

    fun lanjut() {
        ditunda = false
        nilai()
        if (aktif) {
            tampilkan()
            perbaruiStatus()
        }
    }

    /** Area web yang tampil berganti (pop up autentikasi dibuka atau
     *  ditutup): kartu pindah ke area yang benar, tidak tertinggal di
     *  wadah yang sudah disembunyikan. */
    fun segarkanWadah() {
        if (aktif && !ditunda) tampilkan()
    }

    /**
     * Halaman utama gagal dimuat di bawah jalurnya. True = kunci yang
     * mengurus (sudah terkunci atau baru saja mengunci), jadi activity
     * tidak menumpuk toast dan tidak memuat ulang sendiri lewat jalur
     * yang belum terbukti. False = tunnelnya masih jalan menurut
     * manajer, jadi pemulihan lama yang membuktikan tunnel itu tetap
     * yang bekerja; kalau buktinya gagal tunnel ditutup dan kabar
     * manajer mengunci layar saat itu juga.
     */
    fun halamanGagal(spec: AndroidAccountSessionSpec): Boolean {
        if (!berjalur(spec) || specKini() !== spec) return false
        muatUlang = true
        if (spec.vpsSocksPort <= 0) errorBelumPulih = true
        nilai()
        return aktif
    }

    fun sambungkanUlangSekarang() {
        if (!aktif || sedangMencoba.get()) return
        cobaBerikutnyaMs = 0L
        urusPercobaan()
        perbaruiStatus()
    }

    fun nilai() {
        val spec = specKini()
        if (spec == null) {
            if (aktif) lepas()
            return
        }
        if (aktif && specTerkunci !== spec) lepas()
        val profil = spec.vpsSocksPort > 0
        val status = if (profil) {
            VpsProfileManager.statusByPort(context, spec.vpsSocksPort)
        } else null
        val jaringan = jaringanAda()
        jaringanTerakhir = jaringan
        tunnelJalanTerakhir = status?.jalan
        val terbukti = if (profil) status?.terbukti == true else proxyTerbukti
        if (terbukti && jaringan) putusBelumTerbukti = false
        val keputusan = RouteLockLogic.putuskan(
            RouteLockLogic.Keadaan(
                berjalur = berjalur(spec),
                terkunci = aktif,
                jaringanAda = jaringan,
                tunnelJalan = status?.jalan,
                terbukti = terbukti,
                putusBelumTerbukti = putusBelumTerbukti,
                errorBelumPulih = errorBelumPulih,
            ),
        )
        when (keputusan) {
            RouteLockLogic.Keputusan.KUNCI -> kunci(spec)
            RouteLockLogic.Keputusan.BUKA -> buka()
            RouteLockLogic.Keputusan.TETAP -> Unit
        }
    }

    private fun berjalur(spec: AndroidAccountSessionSpec?): Boolean =
        spec != null && !spec.groupTurn &&
            (spec.vpsSocksPort > 0 || !spec.proxyUrl.isNullOrBlank())

    private fun jaringanAda(): Boolean {
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        return runCatching { cm.activeNetwork != null }.getOrDefault(true)
    }

    private fun kunci(spec: AndroidAccountSessionSpec) {
        aktif = true
        specTerkunci = spec
        generasi++
        percobaan = 0
        sedangMencoba.set(false)
        cobaBerikutnyaMs = 0L
        sebabTerakhir = null
        proxyTerbukti = false
        if (halamanPerluMuatUlang()) muatUlang = true
        // Sentuhan dan keyboard dimatikan DULU, kartunya menyusul di
        // frame yang sama: tidak ada celah ketuk di antara keduanya.
        saatKunci()
        if (!ditunda) tampilkan()
        perbaruiStatus()
        urusPercobaan()
        perbaruiStatus()
    }

    private fun buka() {
        if (!aktif) return
        val perluMuatUlang = muatUlang
        lepas()
        saatBuka(perluMuatUlang)
    }

    private fun lepas() {
        aktif = false
        specTerkunci = null
        ditunda = false
        generasi++
        percobaan = 0
        sedangMencoba.set(false)
        cobaBerikutnyaMs = 0L
        muatUlang = false
        putusBelumTerbukti = false
        errorBelumPulih = false
        proxyTerbukti = false
        sebabTerakhir = null
        overlay.sembunyikanSeketika()
    }

    private fun tampilkan() {
        val spec = specTerkunci ?: return
        overlay.tampilkan(wadah(), judulBawah(spec))
    }

    private fun judulBawah(spec: AndroidAccountSessionSpec): String = when {
        !jaringanTerakhir -> AccountSessionLanguage.text(
            "Jaringan Perangkat Putus", "The Phone Network Is Down")
        spec.vpsSocksPort > 0 -> AccountSessionLanguage.text(
            "Tunnel ${namaTunnel(spec)} Putus", "${namaTunnel(spec)} Tunnel Is Down")
        else -> AccountSessionLanguage.text(
            "Jalur Proxy Akun Ini Terputus", "This Account's Proxy Route Is Down")
    }

    private fun urusPercobaan() {
        val spec = specTerkunci ?: return
        if (!aktif || sedangMencoba.get()) return
        if (!jaringanTerakhir) {
            // Menunggu jaringan, bukan membakar percobaan. Jaringan
            // kembali = percobaan berikutnya seketika.
            cobaBerikutnyaMs = 0L
            return
        }
        if (SystemClock.elapsedRealtime() < cobaBerikutnyaMs) return
        if (!sedangMencoba.compareAndSet(false, true)) return
        percobaan++
        val gen = generasi
        val nomor = percobaan
        Thread({
            var sebab: String? = null
            val berhasil = try {
                if (spec.vpsSocksPort > 0) {
                    // Nyala DAN terbukti, atau melempar pesan manusia.
                    // Listener yang terbuka saja tidak pernah dihitung
                    // berhasil di sini.
                    VpsProfileManager.ensureByPort(context, spec.vpsSocksPort)
                    true
                } else {
                    RouteLockProbe.terbuktiLewatProxy(spec.proxyUrl)
                }
            } catch (e: Exception) {
                // Pesan manajer tunnel sudah bahasa manusia dan sudah
                // dibersihkan dari sebab mentah di pintunya sendiri.
                sebab = e.message?.takeIf { it.isNotBlank() && !it.contains("://") }
                false
            }
            handler.post {
                if (gen != generasi || !aktif || specTerkunci !== spec) return@post
                sedangMencoba.set(false)
                if (berhasil) {
                    if (spec.vpsSocksPort <= 0) {
                        proxyTerbukti = true
                        errorBelumPulih = false
                    }
                    sebabTerakhir = null
                    // Profil tunnel tetap dinilai dari bukti manajer,
                    // bukan dari kata thread ini.
                    nilai()
                } else {
                    sebabTerakhir = sebab
                    cobaBerikutnyaMs = SystemClock.elapsedRealtime() +
                        RouteLockLogic.jedaDetik(nomor) * 1000L
                    nilai()
                }
                if (aktif) perbaruiStatus()
            }
        }, "zevu-route-lock").apply { isDaemon = true; start() }
    }

    private fun perbaruiStatus() {
        val spec = specTerkunci ?: return
        if (!aktif || ditunda) return
        val sisaDetik = ((cobaBerikutnyaMs - SystemClock.elapsedRealtime()) + 999L) / 1000L
        val status = when {
            !jaringanTerakhir -> AccountSessionLanguage.text(
                "Tidak Ada Jaringan · Menunggu Jaringan Kembali",
                "No Network · Waiting For The Network To Return")
            sedangMencoba.get() -> AccountSessionLanguage.text(
                "Menyambung Ulang dan Membuktikan Koneksi Internet Terhubung ke VPN/VPS",
                "Reconnecting And Proving The Route · Attempt $percobaan")
            tunnelJalanTerakhir == true -> AccountSessionLanguage.text(
                "Tunnel Jalan · Menunggu Bukti Tembus",
                "Tunnel Is Running · Waiting For Proof It Gets Through")
            percobaan > 0 && sisaDetik > 0 -> AccountSessionLanguage.text(
                "Percobaan Ke-$percobaan Belum Berhasil · Mencoba Lagi Dalam $sisaDetik Detik",
                "Attempt $percobaan Did Not Get Through · Trying Again In $sisaDetik Seconds")
            else -> AccountSessionLanguage.text(
                "Menyambung Ulang Di Latar…", "Reconnecting In The Background…")
        }
        overlay.perbarui(
            judulBawah(spec),
            status,
            sebabTerakhir,
            mencoba = sedangMencoba.get(),
            adaJaringan = jaringanTerakhir,
        )
    }

    private companion object {
        /** Penanda merah/hijau digambar ulang empat detik sekali;
         *  kunci tidak boleh selambat itu. Statusnya peta memori
         *  manajer, jadi 400 milidetik tidak membaca disk. */
        const val POLL_MS = 400L
    }
}

/**
 * Kartu kuncinya sendiri: pemberitahuan yang jelas di atas area web,
 * bukan banner tipis yang bisa dilewati jari. Seluruh area web
 * tertutup permukaan pekat yang bisa diklik dan menerima fokus, jadi
 * ketukan, geseran, dan ketikan tidak pernah sampai ke halaman di
 * bawahnya; bilah di luar area itu tidak disentuh sama sekali.
 * Membuka beranimasi mulus seperti kartu Zevu lain, menutup hilang
 * seketika tanpa animasi.
 */
internal class RouteLockOverlay(
    private val context: Context,
    private val onReconnect: () -> Unit,
    private val onBack: () -> Unit,
) {
    private var scrim: FrameLayout? = null
    private var kartu: LinearLayout? = null
    private var subView: TextView? = null
    private var statusView: TextView? = null
    private var sebabView: TextView? = null
    private var titikView: View? = null
    private var putarView: ProgressBar? = null
    private var sambungBtn: Button? = null
    private var statusTerakhir: String = ""

    private fun dp(v: Int): Int =
        (v * context.resources.displayMetrics.density + 0.5f).toInt()

    private val dark get() = AccountSessionTheme.dark
    private fun c(darkHex: String, lightHex: String) =
        Color.parseColor(if (dark) darkHex else lightHex)
    private val textMain get() = c("#F2F6EE", "#172012")
    private val textSub get() = c("#A7B3A2", "#5D6B58")
    private val lime get() = c("#B5F500", "#84CC16")
    private fun t(id: String, en: String) = AccountSessionLanguage.text(id, en)
    private fun medium() = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private fun bold() = Typeface.create("sans-serif", Typeface.BOLD)

    private fun label(
        text: String, size: Float, color: Int, face: Typeface = medium(),
    ) = TextView(context).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = face
        includeFontPadding = false
    }

    /** Perisai ditahan yang sama dengan pop up Cek IP, supaya keadaan
     *  yang sama tidak punya dua bahasa gambar. */
    private fun perisai(): ImageView = ImageView(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#29EF4444"))
            setStroke(dp(1), Color.parseColor("#57F87171"))
        }
        setPadding(dp(14), dp(14), dp(14), dp(14))
        setImageDrawable(object : android.graphics.drawable.Drawable() {
            override fun draw(cv: android.graphics.Canvas) {
                val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#EF4444")
                    style = android.graphics.Paint.Style.FILL
                }
                cv.drawPath(android.graphics.Path().apply {
                    moveTo(w * .5f, h * .04f)
                    lineTo(w * .88f, h * .16f); lineTo(w * .88f, h * .48f)
                    cubicTo(w * .88f, h * .76f, w * .72f, h * .90f, w * .5f, h * .98f)
                    cubicTo(w * .28f, h * .90f, w * .12f, h * .76f, w * .12f, h * .48f)
                    lineTo(w * .12f, h * .16f); close()
                }, paint)
                paint.color = Color.WHITE
                paint.style = android.graphics.Paint.Style.STROKE
                paint.strokeWidth = w * .11f
                paint.strokeCap = android.graphics.Paint.Cap.ROUND
                cv.drawLine(w * .40f, h * .38f, w * .40f, h * .64f, paint)
                cv.drawLine(w * .60f, h * .38f, w * .60f, h * .64f, paint)
            }
            override fun setAlpha(a: Int) {}
            override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
            @Deprecated("deprecated")
            override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        })
    }

    private fun pill(text: String, utama: Boolean, onClick: () -> Unit) = Button(context).apply {
        this.text = text
        textSize = 15f
        isAllCaps = false
        typeface = bold()
        stateListAnimator = null
        setPadding(dp(8), 0, dp(8), 0)
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        maxLines = 1
        setTextColor(if (utama) Color.parseColor("#101408") else textMain)
        background = if (utama) GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(c("#CDFB5E", "#A3E635"), lime),
        ).apply { cornerRadius = dp(18).toFloat() }
        else GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(dp(1), c("#40B5F500", "#2E65A30D"))
        }
        // QC 0.4.9: bayangan tombol kartu dihilangkan (elevation 0).
        setOnClickListener { onClick() }
    }

    fun tampilkan(wadah: FrameLayout, sub: String) {
        val ada = scrim
        if (ada != null) {
            if (ada.parent !== wadah) {
                (ada.parent as? ViewGroup)?.removeView(ada)
                wadah.addView(ada)
            }
            ada.bringToFront()
            subView?.text = sub
            ada.requestFocus()
            return
        }

        val judul = t("Akun Ditahan", "Account Held")
        val permukaan = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            // Pekat, bukan kaca: halaman di bawahnya tidak terbaca,
            // tidak kelihatan bisa diketuk, dan memang tidak bisa.
            setBackgroundColor(c("#0C120E", "#EDF3DD"))
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            elevation = dp(12).toFloat()
            contentDescription = judul
        }

        val subTeks = label(sub, 13f, textSub).apply {
            setLineSpacing(0f, 1.25f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
        }
        subView = subTeks

        val titik = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#EF4444"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(9) }
        }
        titikView = titik
        val putar = ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(Color.parseColor("#F59E0B"))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(9) }
        }
        putarView = putar
        val status = label("", 13.5f, textMain, bold()).apply {
            setLineSpacing(0f, 1.3f)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        statusView = status
        val sebab = label("", 12f, textSub).apply {
            setLineSpacing(0f, 1.4f)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(9) }
        }
        sebabView = sebab

        val kotakStatus = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#1FEF4444"))
                setStroke(dp(1), Color.parseColor("#57F87171"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(16) }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(titik)
                addView(putar)
                addView(status)
            })
            addView(sebab)
        }

        val sambung = pill(t("Sambungkan Ulang", "Reconnect"), utama = true) { onReconnect() }
        sambungBtn = sambung
        val tombol = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52),
            ).apply { topMargin = dp(18) }
            addView(pill(t("Kembali", "Back"), utama = false) { onBack() }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
            })
            addView(sambung.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(52), 1.6f)
                    .apply { marginStart = dp(10) }
            })
        }

        val isi = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(24), dp(24), dp(24), dp(20))
            background = GradientDrawable().apply {
                cornerRadius = dp(34).toFloat()
                setColor(c("#151B17", "#FCFDF8"))
                setStroke(dp(1), c("#57F87171", "#40EF4444"))
            }
            elevation = dp(18).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                minOf(dp(340), context.resources.displayMetrics.widthPixels - dp(36)),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(perisai())
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                    ).apply { marginStart = dp(13) }
                    addView(label(judul, 20f, textMain, bold()))
                    addView(subTeks)
                })
            })
            addView(label(
                t(
                    "Halaman ini dikunci dan tidak dapat diketuk atau diketik. " +
                        "Koneksi tidak dialihkan ke IP WiFi/Data Anda, jadi IP " +
                        "perangkat Anda tidak terungkap. Halaman Web akan Otomatis " +
                        "terbuka jika Koneksi sudah kembali Terhubung.",
                    "This page is locked and cannot be tapped or typed in. " +
                        "The connection never falls back to your WiFi/Data IP, so " +
                        "your phone IP does not leak. The Web Page will Automatically " +
                        "open if the Connection is back Connected.",
                ),
                13f, textSub,
            ).apply {
                setLineSpacing(0f, 1.5f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(16) }
            })
            addView(kotakStatus)
            addView(tombol)
            addView(label(
                t(
                    "Bilah atas tetap hidup: Anda dapat berpindah akun, mengecek IP, atau kembali kapan pun.",
                    "The top bar stays alive: you can switch accounts, check the IP, or go back at any time.",
                ),
                12f, textSub,
            ).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.4f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(13) }
            })
        }
        kartu = isi

        // Layar pendek atau miring: kartunya bisa digulir, tombolnya
        // tidak pernah terpotong di luar jangkauan jari.
        permukaan.addView(ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(18), dp(18), dp(18))
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                addView(isi)
            })
        })

        scrim = permukaan
        statusTerakhir = ""
        wadah.addView(permukaan)
        permukaan.bringToFront()
        permukaan.requestFocus()
        permukaan.announceForAccessibility("$judul. $sub")
        // Permukaannya sudah pekat dan menahan sentuhan sejak frame
        // pertama; yang beranimasi hanya kartunya naik.
        isi.alpha = 0f
        isi.translationY = dp(14).toFloat()
        isi.post {
            if (scrim === permukaan) {
                isi.animate().alpha(1f).translationY(0f).setDuration(260)
                    .setInterpolator(PathInterpolator(0.32f, 0.72f, 0f, 1f)).start()
            }
        }
    }

    fun pastikanDiDepan() {
        scrim?.bringToFront()
    }

    fun perbarui(
        sub: String, status: String, sebab: String?, mencoba: Boolean, adaJaringan: Boolean,
    ) {
        if (scrim == null) return
        if (subView?.text != sub) subView?.text = sub
        if (status != statusTerakhir) {
            statusTerakhir = status
            statusView?.text = status
        }
        sebabView?.apply {
            val tampil = !sebab.isNullOrBlank()
            visibility = if (tampil) View.VISIBLE else View.GONE
            if (tampil && text != sebab) text = sebab
        }
        putarView?.visibility = if (mencoba) View.VISIBLE else View.GONE
        titikView?.apply {
            visibility = if (mencoba) View.GONE else View.VISIBLE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(if (adaJaringan) "#F59E0B" else "#EF4444"))
            }
        }
        sambungBtn?.apply {
            isEnabled = !mencoba
            alpha = if (mencoba) 0.55f else 1f
        }
    }

    /** Menutup dihilangkan total, keputusan Owner untuk semua kartu:
     *  animasi membuka yang mungkin masih jalan dibatalkan, nodenya
     *  dilepas di frame yang sama, nol sisa bayangan atau kedip. */
    fun sembunyikanSeketika() {
        val o = scrim ?: return
        kartu?.animate()?.cancel()
        o.animate()?.cancel()
        scrim = null
        kartu = null
        subView = null
        statusView = null
        sebabView = null
        titikView = null
        putarView = null
        sambungBtn = null
        statusTerakhir = ""
        (o.parent as? ViewGroup)?.removeView(o)
    }
}
