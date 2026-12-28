package com.ldjx.accountmanager

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** 0.2.3 Pindah Akun di halaman web native.
 *
 * Daftar akun dikirim frontend (nama/status/foto data-URI saja, TIDAK ada
 * kredensial dan TIDAK ada URL foto jarak jauh: foto remote tidak pernah
 * diambil native, karena itu bisa membocorkan IP HP untuk akun VPS).
 * Lembar ini hanya MEMINTA pindah; yang membuka akun tetap jalur lama
 * frontend -> switch_account -> gerbang rute Kotlin, jadi fail-closed
 * VPS, profil WebView per akun, dan asal navigasi tidak punya jalan baru.
 */
data class SwitcherAccount(
    val providerId: String,
    val uuid: String,
    val alias: String,
    val status: String,
    val avatarData: String,
    val chatDot: Boolean,
    val ringan: Boolean,
)

object AccountSwitcherState {
    // QC 1.0.52: avatar hasil decode+lingkaran disimpan. Dulu tiap
    // lembar dibuka semua avatar di-Base64+decode ulang di utas UI
    // (hentakan pas mau ganti akun) dan clipToOutline oval dibayar
    // tiap frame scroll. Sekarang decode sekali, lingkaran dibakar
    // ke bitmap, scroll tinggal menggambar bitmap jadi.
    val avatarCache = android.util.LruCache<String, Bitmap>(64)
    @Volatile var accounts: List<SwitcherAccount> = emptyList()
    @Volatile var accent: Int = Color.parseColor("#B5F500")
    @Volatile var bottomInsetPx: Int = 0
    @Volatile var onAccent: Int = Color.parseColor("#101408")

    // Pindah web-ke-web yang lagi jalan: tutup-sesi-lama dari Rust tidak
    // boleh mematikan activity yang sebentar lagi diikat ke akun baru
    // (lomba close(nextSeq) lawan open(nextSeq) di kode lama). Hanya
    // untuk target halaman web, kedaluwarsa sendiri.
    @Volatile private var pendingOldSeq: Long = -1L
    @Volatile private var pendingUntilMs: Long = 0L

    fun beginPendingWebSwitch(oldSeq: Long) {
        pendingOldSeq = oldSeq
        pendingUntilMs = SystemClock.elapsedRealtime() + 25_000L
    }

    fun clearPending() {
        pendingOldSeq = -1L
        pendingUntilMs = 0L
    }

    fun holdsActivityFor(oldSeq: Long): Boolean =
        pendingOldSeq == oldSeq && SystemClock.elapsedRealtime() < pendingUntilMs
}

class AccountSwitcherSheet(
    private val activity: AccountWebActivity,
    private val root: FrameLayout,
    private val onPick: (SwitcherAccount) -> Unit,
    private val onAdd: () -> Unit,
) {
    private var overlay: FrameLayout? = null
    private var sheet: LinearLayout? = null
    private var banner: TextView? = null
    private var rowsBox: LinearLayout? = null
    private val statusViews = mutableListOf<Pair<TextView, String>>()
    private var closing = false
    // Jaring pengaman terikat KETUKANNYA sendiri (bug akun ke-7, HP Owner
    // 19 Des 2026): dulu tiap ketuk memasang postDelayed 30 detik yang
    // tidak pernah dibatalkan dan hanya mengecek `busy` saat bunyi.
    // Lembar ini satu objek untuk seumur activity, jadi jaring ketukan
    // pertama yang sudah berhasil bunyi 30 detik kemudian di tengah
    // pindah berikutnya (tempo +-5 detik/akun = persis pindah ketujuh)
    // dan memunculkan banner merah palsu + mencabut penahan activity.
    // Sekarang: satu jaring hidup, bernomor generasi, dibatalkan begitu
    // lembar tutup / kabar masalah / ketukan baru. Jaring yang bunyi
    // hanya boleh menilai ketukannya sendiri.
    private var pickGeneration = 0
    private var safetyNet: Runnable? = null
    private var safetyNetView: android.view.View? = null

    private fun cancelSafetyNet() {
        // Generasi ikut naik: andaikan antrean Android masih memegang
        // jaring lama (view sudah lepas), jaring itu tetap tidak sah.
        pickGeneration++
        safetyNet?.let { safetyNetView?.removeCallbacks(it) }
        safetyNet = null
        safetyNetView = null
    }
    var busy = false
        private set

    val isOpen: Boolean get() = overlay != null && !closing

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), activity.resources.displayMetrics,
    ).toInt()

    private fun rounded(fill: Int, radius: Int, stroke: Int = 0, topOnly: Boolean = false) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            if (topOnly) {
                val r = dp(radius).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            } else cornerRadius = dp(radius).toFloat()
            setColor(fill)
            if (stroke != 0) setStroke(dp(1), stroke)
        }

    fun show(currentProvider: String, currentUuid: String) {
        if (overlay != null) return
        closing = false
        busy = false
        statusViews.clear()
        val dark = AccountSessionTheme.dark
        val accent = AccountSwitcherState.accent
        val text = Color.parseColor(if (dark) "#F4F6F2" else "#191919")
        val muted = Color.parseColor(if (dark) "#A7B3A2" else "#5D6B58")
        val border = if (dark) Color.argb(46, 255, 255, 255) else Color.argb(30, 0, 0, 0)
        // Kaca Zevu: permukaan tembus sebagian + garis tipis. Blur
        // RenderEffect di atas WebView hidup tidak dipakai: di sebagian
        // WebView/HyperOS hasilnya kedip hitam, dan lembar ini harus
        // mulus di semua HP. Tembus + scrim memberi rasa kaca yang sama
        // tanpa risiko itu.
        val surface = if (dark) Color.rgb(27, 30, 33) else Color.rgb(250, 251, 248) // 0.2.5 opak penuh
        val soft = Color.argb(if (dark) 38 else 30, Color.red(accent), Color.green(accent), Color.blue(accent))

        val scrim = FrameLayout(activity).apply {
            // alpha wadah TIDAK dianimasikan: itu yang membuat
            // lembarnya tembus pandang selama naik (video Owner)
            setBackgroundColor(Color.argb(115, 0, 0, 0))
            isClickable = true
            setOnClickListener { close() } // sentuhan tidak pernah ditelan, sibuk pun
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(surface, 26, border, topOnly = true)
            setPadding(dp(16), dp(10), dp(16), dp(18) + AccountSwitcherState.bottomInsetPx)
            isClickable = true
            elevation = dp(8).toFloat() // bayangan 18dp di atas WebView hidup mahal di-raster ulang
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            )
        }
        box.addView(View(activity).apply {
            background = rounded(border, 99)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(5)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(10)
            }
        })
        box.addView(TextView(activity).apply {
            this.text = AccountSessionLanguage.text("Pindah Akun", "Switch Account")
            textSize = 16f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(text)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) }
        })
        banner = TextView(activity).apply {
            visibility = View.GONE
            textSize = 13f
            setLineSpacing(0f, 1.35f)
            setTextColor(Color.parseColor(if (dark) "#FFB4A2" else "#9C2B12"))
            background = rounded(
                if (dark) Color.argb(46, 255, 90, 60) else Color.argb(28, 200, 50, 20), 14,
                if (dark) Color.argb(90, 255, 110, 80) else Color.argb(70, 200, 50, 20),
            )
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(10) }
        }
        box.addView(banner)

        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        rowsBox = list
        val accounts = AccountSwitcherState.accounts
        if (accounts.isEmpty()) {
            list.addView(TextView(activity).apply {
                this.text = AccountSessionLanguage.text(
                    "Daftar akun belum siap. Silakan kembali, lalu buka kembali akun ini.",
                    "The account list is not ready yet. Go back, then open the account again.",
                )
                textSize = 13.5f; setTextColor(muted); setLineSpacing(0f, 1.4f)
                setPadding(dp(4), dp(8), dp(4), dp(12))
            })
        }
        for (acc in accounts) {
            val on = acc.providerId == currentProvider && acc.uuid == currentUuid
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (on) background = rounded(soft, 16)
                setPadding(dp(8), dp(9), dp(8), dp(9))
                isClickable = true
                isFocusable = true
                contentDescription = "${acc.alias}. ${acc.status}" +
                    if (on) AccountSessionLanguage.text(". Akun yang sedang dibuka", ". Currently open") else ""
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }
            // Avatar 46 + titik chat kiri-atas, sama dengan lembar frontend.
            val avaWrap = FrameLayout(activity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            }
            val bmp = decodeAvatar(acc.avatarData)
            if (bmp != null) {
                avaWrap.addView(ImageView(activity).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    // lingkaran sudah dibakar ke bitmap (decodeAvatar),
                    // nol clip per frame scroll
                    layoutParams = FrameLayout.LayoutParams(dp(46), dp(46))
                })
            } else {
                avaWrap.addView(TextView(activity).apply {
                    this.text = acc.alias.trim().firstOrNull()?.uppercase() ?: "Z"
                    gravity = Gravity.CENTER
                    textSize = 17f
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    setTextColor(text)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL; setColor(soft)
                    }
                    layoutParams = FrameLayout.LayoutParams(dp(46), dp(46))
                })
            }
            if (acc.chatDot) {
                avaWrap.addView(View(activity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#2F7BFF"))
                        setStroke(dp(2), surface)
                    }
                    layoutParams = FrameLayout.LayoutParams(dp(11), dp(11)).apply {
                        leftMargin = -dp(1); topMargin = -dp(1)
                    }
                })
            }
            row.addView(avaWrap)
            val txt = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(12); marginEnd = dp(8) }
            }
            txt.addView(TextView(activity).apply {
                this.text = acc.alias
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(text)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            val statusView = TextView(activity).apply {
                this.text = acc.status
                textSize = 12.5f
                setTextColor(muted)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            txt.addView(statusView)
            statusViews.add(statusView to acc.status)
            row.addView(txt)
            if (on) {
                row.addView(TextView(activity).apply {
                    tag = "zv-check"
                    this.text = "✓"
                    gravity = Gravity.CENTER
                    textSize = 14f
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    setTextColor(AccountSwitcherState.onAccent)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL; setColor(accent)
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                })
            }
            row.setOnClickListener {
                // Sibuk BUKAN alasan menelan ketukan: ketukan baru menyalip
                // pindah lama (generasi di sini + di frontend + seq Rust).
                if (closing) return@setOnClickListener
                if (on) { close(); return@setOnClickListener }
                // Rasa pindah tab (QC HP 19 Des 2026): lembar nutup
                // SEKETIKA di ketukan ini, halaman tujuan yang tampil
                // memuat. Dulu lembar tinggal terbuka dengan "Membuka…"
                // sampai akun baru ter-bind -- di video Owner itu 3,7
                // sampai 13 detik, status baris lama tidak pernah
                // dibersihkan jadi enam baris "Membuka…" barengan, dan
                // yang akhirnya terbuka ketukan lama. Sekarang tidak
                // ada keadaan sibuk di lembar sama sekali: ketuk,
                // nutup, tujuan tampil, ketuk lagi kapan pun.
                close(instant = true)
                onPick(acc)
            }
            list.addView(row)
        }
        // Lembar dikunci maks ~70% layar (QC HP Owner 23 Des 2026:
        // makin banyak akun lembarnya makin naik sampai penuh, 50 akun
        // bingung scroll-nya). Dulu cap 62% dipasang di post{} dengan
        // mengubah layoutParams.height tanpa requestLayout, jadi tidak
        // pernah berlaku. Sekarang cap-nya di onMeasure sejak frame
        // pertama: daftar digulir di dalam, judul + Tambah Akun tetap.
        // Sisa ~140dp = grip + judul + tombol Tambah Akun + padding.
        val screenH = activity.resources.displayMetrics.heightPixels
        val listMaxH = (screenH * 70 / 100 - dp(140) -
            AccountSwitcherState.bottomInsetPx).coerceAtLeast(dp(160))
        box.addView(object : ScrollView(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(
                    widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(listMaxH, MeasureSpec.AT_MOST),
                )
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(list)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        })
        box.addView(TextView(activity).apply {
            this.text = "+  " + AccountSessionLanguage.text("Tambah Akun", "Add Account")
            gravity = Gravity.CENTER
            textSize = 14.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(text)
            background = rounded(Color.TRANSPARENT, 16, border)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                if (closing) return@setOnClickListener
                cancelSafetyNet()
                busy = true
                onAdd()
            }
        })

        // QC 1.0.52 hentakan buka: dulu translationY dipasang di post{},
        // lembar sempat terlukis satu frame di posisi akhir lalu loncat
        // turun dan naik lagi. Sekarang alpha 0 sampai pre-draw pertama:
        // posisi awal dipasang sebelum frame pertama terlukis, lalu
        // meluncur naik dengan layer hardware selama animasi saja.
        box.alpha = 0f
        scrim.addView(box)
        root.addView(scrim)
        overlay = scrim
        sheet = box
        box.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                box.viewTreeObserver.removeOnPreDrawListener(this)
                box.translationY = box.height.toFloat()
                box.alpha = 1f
                box.animate().translationY(0f).setDuration(320)
                    .setInterpolator(DecelerateInterpolator(1.6f)).withLayer().start()
                return true
            }
        })
    }

    /** VPS mati / pindah gagal sebelum akun lama disentuh: lembar tetap
     *  terbuka, kabarnya jelas, semua baris bisa diketuk lagi. */
    fun showProblem(message: String) {
        cancelSafetyNet()
        busy = false
        rowsBox?.alpha = 1f
        statusViews.forEach { (v, original) -> v.text = original }
        val b = banner ?: return
        b.text = message
        b.visibility = View.VISIBLE
        rowsBox?.let { list ->
            for (i in 0 until list.childCount) list.getChildAt(i).isEnabled = true
        }
    }

    fun close(instant: Boolean = false) {
        val scrim = overlay ?: return
        val box = sheet
        if (closing && !instant) return
        cancelSafetyNet()
        closing = true
        val done = {
            root.removeView(scrim)
            if (overlay === scrim) { overlay = null; sheet = null; banner = null; rowsBox = null }
            closing = false
            busy = false
        }
        // Menutup DIHILANGKAN total (keputusan Owner 18 Des sore):
        // lembar native ini tertinggal masih meluncur turun 240ms.
        // Membuka tetap beranimasi mulus, menutup hilang di frame
        // yang sama, diketuk cepat berulang tidak macet.
        box?.animate()?.cancel()
        scrim.animate().cancel()
        done()
    }

    private fun decodeAvatar(data: String): Bitmap? {
        // Hanya data-URI lokal yang sudah dipegang frontend. URL jarak
        // jauh sengaja ditolak di sini juga (lapis kedua sesudah frontend).
        if (!data.startsWith("data:image/") || data.length > 400_000) return null
        val key = data.length.toString() + ":" + data.hashCode()
        AccountSwitcherState.avatarCache.get(key)?.let { return it }
        val comma = data.indexOf(',')
        if (comma < 0) return null
        val bmp = runCatching {
            val bytes = Base64.decode(data.substring(comma + 1), Base64.DEFAULT)
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            var sample = 1
            while (opts.outWidth / sample > 192 || opts.outHeight / sample > 192) sample *= 2
            val raw = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return@runCatching null
            // Bakar lingkaran + potong tengah persegi sekali di sini,
            // bukan clipToOutline tiap frame scroll.
            val size = minOf(raw.width, raw.height).coerceAtLeast(1)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            canvas.drawOval(RectF(0f, 0f, size.toFloat(), size.toFloat()), paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            val left = (raw.width - size) / 2
            val top = (raw.height - size) / 2
            canvas.drawBitmap(
                raw, Rect(left, top, left + size, top + size),
                RectF(0f, 0f, size.toFloat(), size.toFloat()), paint,
            )
            out
        }.getOrNull()
        if (bmp != null) AccountSwitcherState.avatarCache.put(key, bmp)
        return bmp
    }
}
