package com.ldjx.accountmanager

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pop up Cek IP model B di layar akun native (0.2.0), kembaran pop up
 * frontend: kartu kaca, tiga keadaan (mengecek, berhasil, ditahan merah),
 * tutup lewat X, tombol, atau ketuk luar. Menggantikan baris hasil
 * persisten empat baris yang dulu menetap di bawah banner.
 */
internal class IpPopup(private val context: Context, private val root: FrameLayout) {
    private var overlay: FrameLayout? = null
    private var scrimView: View? = null
    private var holderView: FrameLayout? = null
    private var cardView: LinearLayout? = null
    private var closing = false
    val isOpen: Boolean get() = overlay != null
    /** Dipanggil tiap pop up yang memang terbuka ditutup, jalan mana
     *  pun. Activity memakainya membatalkan cek IP yang masih jalan:
     *  dulu X/ketuk luar saat "mengecek" cuma menyembunyikan kartu,
     *  lalu hasil yang datang belakangan memunculkannya lagi sendiri. */
    var onClosed: (() -> Unit)? = null
    private val easeIn = PathInterpolator(0.32f, 0.72f, 0f, 1f)
    private var spinner: ObjectAnimator? = null
    private var barAnim: ValueAnimator? = null
    private var heightAnim: ValueAnimator? = null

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
        spacing: Float = 0f,
    ) = TextView(context).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = face
        letterSpacing = spacing
        includeFontPadding = false
    }

    private fun shieldDrawable(mode: String): Drawable = object : Drawable() {
        override fun draw(cv: Canvas) {
            val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; style = Paint.Style.FILL
            }
            val path = Path().apply {
                moveTo(w * .5f, h * .06f)
                lineTo(w * .86f, h * .18f); lineTo(w * .86f, h * .48f)
                cubicTo(w * .86f, h * .75f, w * .71f, h * .89f, w * .5f, h * .97f)
                cubicTo(w * .29f, h * .89f, w * .14f, h * .75f, w * .14f, h * .48f)
                lineTo(w * .14f, h * .18f); close()
            }
            cv.drawPath(path, paint)
            paint.color = if (mode == "held") Color.parseColor("#991B1B") else Color.parseColor("#3F6212")
            paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
            when (mode) {
                "held" -> {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = w * .10f
                    cv.drawLine(w * .40f, h * .38f, w * .40f, h * .64f, paint)
                    cv.drawLine(w * .60f, h * .38f, w * .60f, h * .64f, paint)
                }
                "dots" -> {
                    for (x in floatArrayOf(.36f, .5f, .64f)) {
                        cv.drawCircle(w * x, h * .5f, w * .055f, paint)
                    }
                }
                else -> {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = w * .10f
                    cv.drawPath(Path().apply {
                        moveTo(w * .34f, h * .51f); lineTo(w * .46f, h * .63f)
                        lineTo(w * .68f, h * .37f)
                    }, paint)
                }
            }
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("deprecated") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun orb(mode: String): FrameLayout {
        val held = mode == "held"
        val wrap = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
        }
        val ring = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(1) + 1, if (held) Color.parseColor("#73F87171")
                    else Color.parseColor(if (dark) "#6BB5F500" else "#6684CC16"))
            }
            layoutParams = FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER)
        }
        val ball = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(46).toFloat()
                setGradientCenter(0.32f, 0.26f)
                colors = if (held) intArrayOf(
                    Color.parseColor("#FEE2E2"), Color.parseColor("#FCA5A5"),
                    Color.parseColor("#DC2626"), Color.parseColor("#7F1D1D"),
                ) else intArrayOf(
                    Color.parseColor("#ECFCCB"), Color.parseColor("#BEF264"),
                    Color.parseColor("#65A30D"), Color.parseColor("#365314"),
                )
            }
            elevation = dp(8).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(58), dp(58), Gravity.CENTER)
        }
        ball.addView(ImageView(context).apply {
            setImageDrawable(shieldDrawable(mode))
            layoutParams = FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)
        })
        wrap.addView(ring); wrap.addView(ball)
        return wrap
    }

    private fun pill(text: String, go: Boolean, onClick: () -> Unit) = Button(context).apply {
        this.text = text
        textSize = 15f
        isAllCaps = false
        typeface = bold()
        stateListAnimator = null
        setPadding(0, 0, 0, 0)
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setTextColor(if (go) Color.parseColor("#101408") else textMain)
        background = if (go) GradientDrawable(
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

    private fun ipBox(held: Boolean): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (held) intArrayOf(Color.parseColor("#29EF4444"), Color.parseColor("#0DEF4444"))
            else intArrayOf(
                Color.parseColor(if (dark) "#33B5F500" else "#3384CC16"),
                Color.parseColor(if (dark) "#0FB5F500" else "#0F84CC16"),
            ),
        ).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), if (held) Color.parseColor("#57F87171")
                else Color.parseColor(if (dark) "#52B5F500" else "#4D84CC16"))
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(20) }
        addView(label(t("IP YANG DILIHAT SITUS", "IP THE SITE SEES"), 10.5f, textSub, bold(), 0.16f))
    }

    private fun dot(color: String) = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(Color.parseColor(color))
        }
        layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(9) }
    }

    private fun head(mode: String, title: String, sub: String): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, dp(26), 0)
            addView(orb(mode))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(9) }
                addView(label(title, 19f, textMain, bold()))
                // QC 0.4.10: sub kosong tidak dirender sama sekali.
                if (sub.isNotBlank()) addView(label(sub, 12.5f, textSub).apply {
                    setLineSpacing(0f, 1.25f)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(4) }
                })
            })
        }

    private fun card(): LinearLayout {
        // 0.2.1 swap di kartu yang sama: scrim tetap penuh, kartu tidak
        // pernah hilang/nyaris tak terlihat, tinggi dijembatani.
        cardView?.let { existing ->
            if (overlay != null && !closing) {
                spinner?.cancel(); spinner = null
                barAnim?.cancel(); barAnim = null
                // 0.2.2: animator tinggi swap lama dibatalkan benar (Cek lagi
                // beruntun dulu snap), alpha dipasang SINKRON sebelum isi baru.
                heightAnim?.cancel(); heightAnim = null
                existing.animate().cancel()
                existing.alpha = .88f
                val prevH = existing.height
                existing.removeAllViews()
                if (prevH > 0) {
                    existing.layoutParams = existing.layoutParams.apply { height = prevH }
                    existing.post {
                        val w = existing.width
                        existing.measure(
                            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                        val nextH = existing.measuredHeight
                        if (!existing.isAttachedToWindow) return@post
                        existing.animate().alpha(1f).setDuration(220)
                            .setInterpolator(easeIn).start()
                        if (kotlin.math.abs(nextH - prevH) > 2) {
                            heightAnim = ValueAnimator.ofInt(prevH, nextH).apply {
                                duration = 220; interpolator = easeIn
                                addUpdateListener {
                                    existing.layoutParams = existing.layoutParams.apply {
                                        height = it.animatedValue as Int }
                                }
                                addListener(object : android.animation.AnimatorListenerAdapter() {
                                    override fun onAnimationEnd(x: android.animation.Animator) {
                                        existing.layoutParams = existing.layoutParams.apply {
                                            height = ViewGroup.LayoutParams.WRAP_CONTENT }
                                    }
                                })
                                start()
                            }
                        } else {
                            existing.layoutParams = existing.layoutParams.apply {
                                height = ViewGroup.LayoutParams.WRAP_CONTENT }
                        }
                    }
                }
                return existing
            }
        }
        close(instant = true)
        closing = false
        val scrim = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val bg = View(context).apply {
            setBackgroundColor(Color.parseColor(if (dark) "#94030704" else "#57142010"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            isClickable = true
            setOnClickListener { close() }
        }
        scrim.addView(bg)
        scrimView = bg
        val width = minOf(dp(322), context.resources.displayMetrics.widthPixels - dp(40))
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(24), dp(24), dp(24), dp(20))
            background = GradientDrawable().apply {
                cornerRadius = dp(34).toFloat()
                setColor(c("#F5111713", "#F5FCFDF8"))
                setStroke(dp(1), c("#57B5F500", "#F2FFFFFF"))
            }
            elevation = dp(18).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        val x = Button(context).apply {
            text = "✕"; textSize = 12f; isAllCaps = false; stateListAnimator = null
            setPadding(0, 0, 0, 0); minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setTextColor(textSub)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (dark) Color.parseColor("#1AFFFFFF") else Color.parseColor("#1465A30D"))
            }
            layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP or Gravity.END)
                .apply { topMargin = dp(14); marginEnd = dp(14) }
            setOnClickListener { close() }
        }
        val holder = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            addView(card.apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            addView(x)
        }
        scrim.addView(holder)
        overlay = scrim; holderView = holder; cardView = card
        root.addView(scrim)
        // 0.2.2: scrim memudar 220ms bersama kartu opak (tanpa blur).
        bg.alpha = 0f
        holder.alpha = 0f
        holder.translationY = dp(16).toFloat(); holder.scaleX = .98f; holder.scaleY = .98f
        holder.post {
            bg.animate().alpha(1f).setDuration(220).setInterpolator(easeIn).start()
            holder.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(300).setInterpolator(easeIn).start()
        }
        return card
    }

    /** Menutup DIHILANGKAN total (keputusan Owner 18 Des sore, berlaku
     *  semua kartu/popup/modal): pop up ini tertinggal masih memudar
     *  190ms tembus pandang. Membuka tetap beranimasi mulus, menutup
     *  hilang bersih di frame yang sama lewat jalan mana pun (X, ketuk
     *  luar, tombol, Back, ganti akun), diketuk cepat berulang tidak
     *  macet. [instant] dipertahankan hanya supaya pemanggil lama tidak
     *  berubah; sekarang semua jalan memang seketika. */
    fun close(instant: Boolean = false) {
        spinner?.cancel(); spinner = null
        barAnim?.cancel(); barAnim = null
        heightAnim?.cancel(); heightAnim = null
        val o = overlay ?: return
        // Animasi membuka yang mungkin masih jalan dibatalkan dulu,
        // jadi tidak ada sisa alpha/bayangan sesudah node dilepas.
        scrimView?.animate()?.cancel()
        holderView?.animate()?.cancel()
        cardView?.animate()?.cancel()
        overlay = null; scrimView = null; holderView = null; cardView = null
        closing = false
        root.removeView(o)
        onClosed?.invoke()
    }

    private fun actions(card: LinearLayout, vararg buttons: Pair<Button, Float>) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(18) }
        }
        buttons.forEachIndexed { i, (b, weight) ->
            b.layoutParams = LinearLayout.LayoutParams(0, dp(52), weight)
                .apply { if (i > 0) marginStart = dp(10) }
            row.addView(b)
        }
        card.addView(row)
    }

    private fun stepRow(kind: String, text: String): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            when (kind) {
                "done" -> addView(TextView(context).apply {
                    this.text = "✓"; textSize = 11f; gravity = Gravity.CENTER; typeface = bold()
                    setTextColor(c("#4ADE80", "#16A34A")); includeFontPadding = false
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL; setColor(Color.parseColor("#2E22C55E"))
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                })
                "now" -> {
                    val spin = View(context).apply {
                        background = object : Drawable() {
                            override fun draw(cv: Canvas) {
                                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    style = Paint.Style.STROKE; strokeWidth = dp(2) + 1f
                                    strokeCap = Paint.Cap.ROUND
                                    color = Color.parseColor(if (dark) "#3DB5F500" else "#3D84CC16")
                                }
                                val r = bounds.width() / 2f - paint.strokeWidth
                                cv.drawCircle(bounds.width() / 2f, bounds.height() / 2f, r, paint)
                                paint.color = lime
                                cv.drawArc(
                                    bounds.width() / 2f - r, bounds.height() / 2f - r,
                                    bounds.width() / 2f + r, bounds.height() / 2f + r,
                                    -90f, 110f, false, paint)
                            }
                            override fun setAlpha(a: Int) {}
                            override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
                            @Deprecated("deprecated") override fun getOpacity() = PixelFormat.TRANSLUCENT
                        }
                        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                    }
                    spinner = ObjectAnimator.ofFloat(spin, "rotation", 0f, 360f).apply {
                        duration = 800; repeatCount = ValueAnimator.INFINITE
                        interpolator = LinearInterpolator(); start()
                    }
                    addView(spin)
                }
                else -> addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (dark) Color.parseColor("#1AFFFFFF") else Color.parseColor("#1465A30D"))
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                })
            }
            addView(label(text, 13f, if (kind == "wait") textSub else textMain,
                if (kind == "now") bold() else medium()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = dp(11) }
            })
        }

    fun checking(vpsName: String?, tunnelUp: Boolean = true, onCancel: () -> Unit) {
        val card = card()
        card.addView(head("dots", t("Sedang Memeriksa…", "Checking…"),
            if (vpsName != null) t("Melalui tunnel akun ini, bukan IP perangkat", "Through this account's tunnel, not your phone IP")
            else t("IP WiFi/Data perangkat ini", "This phone's WiFi/Data IP")))
        val box = ipBox(held = false)
        box.addView(label("· · · ·", 25f, textSub, bold()).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(7) }
        })
        val track = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(if (dark) Color.parseColor("#1AFFFFFF") else Color.parseColor("#1765A30D"))
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(7))
                .apply { topMargin = dp(14) }
        }
        val fill = View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat(); setColor(lime)
            }
            layoutParams = FrameLayout.LayoutParams(dp(96), dp(7))
        }
        track.addView(fill); box.addView(track); card.addView(box)
        track.post {
            if (!track.isAttachedToWindow || closing) return@post
            val travel = (track.width - dp(96)).coerceAtLeast(0).toFloat()
            barAnim = ValueAnimator.ofFloat(-dp(70).toFloat(), travel + dp(70)).apply {
                duration = 1250; repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { fill.translationX = it.animatedValue as Float }
                start()
            }
        }
        val steps = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(14) }
        }
        if (vpsName != null) {
            if (tunnelUp) {
                steps.addView(stepRow("done", t("Tunnel $vpsName Terhubung", "$vpsName Tunnel Is Up")))
                steps.addView(stepRow("now", t("Memeriksa IP Keluar…", "Asking For The Exit IP…")))
            } else {
                steps.addView(stepRow("now", t("Menyambung Tunnel $vpsName…", "Connecting The $vpsName Tunnel…")))
                steps.addView(stepRow("wait", t("Memeriksa IP Keluar…", "Asking For The Exit IP…")))
            }
            steps.addView(stepRow("wait", t("Mencocokkan Dengan Profil", "Matching It With The Profile")))
        } else {
            steps.addView(stepRow("now", t("Memeriksa IP Perangkat Ini…", "Asking For This Phone's IP…")))
        }
        card.addView(steps)
        actions(card, pill(t("Batalkan", "Cancel"), go = false) { onCancel(); close() } to 1f)
    }

    fun held(vpsName: String, onReconnect: (() -> Unit)?) {
        val card = card()
        card.addView(head("held", t("Akun Ditahan", "Account Held"),
            t("Tunnel $vpsName putus", "$vpsName tunnel is down")))
        val box = ipBox(held = true)
        box.addView(label(t("Tidak Ada", "Nothing"), 23f, textMain, bold()).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(7) }
        })
        box.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(11) }
            addView(dot("#EF4444"))
            addView(label(t("IP Perangkat Anda Tidak Terungkap", "Your Phone IP Did Not Leak"), 13.5f, textMain, bold()))
        })
        card.addView(box)
        card.addView(label(
            t("Server tidak menjawab, sehingga halaman tidak dimuat. Koneksi tidak dialihkan ke WiFi/Data Anda.",
              "The server did not answer, so the page was not loaded at all. The connection never fell back to your WiFi or Data."),
            12.5f, textSub).apply {
            setLineSpacing(0f, 1.5f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(15) }
        })
        if (onReconnect != null) {
            actions(card,
                pill(t("Tutup", "Close"), go = false) { close() } to 1f,
                pill(t("Hubungkan Ulang", "Reconnect"), go = true) { onReconnect() } to 1.5f)
        } else {
            actions(card, pill(t("Tutup", "Close"), go = false) { close() } to 1f)
        }
    }

    /** QC 0.4.10: pindah akun yang koneksinya gagal tetap di akun
     *  tujuan dengan kartu ini, bukan mental balik akun sebelumnya.
     *  Sambung Lagi mencoba pindah yang sama; Kembali pilihan Owner
     *  sendiri memulihkan akun sebelumnya. Bilah atas tetap hidup,
     *  jadi pindah akun lain dan back tetap bisa. */
    fun heldSwitch(alias: String, onReconnect: () -> Unit, onBack: () -> Unit) {
        val card = card()
        card.addView(head("held", t("Akun Ditahan", "Account Held"), alias))
        val box = ipBox(held = true)
        box.addView(label(t("Tidak Ada", "Nothing"), 23f, textMain, bold()).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(7) }
        })
        box.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(11) }
            addView(dot("#EF4444"))
            addView(label(t("IP Perangkat Anda Tidak Terungkap", "Your Phone IP Did Not Leak"), 13.5f, textMain, bold()))
        })
        card.addView(box)
        card.addView(label(
            t("Akun tujuan ditahan, koneksinya belum terhubung.",
              "The target account is held, its connection is not connected yet."),
            12.5f, textSub).apply {
            setLineSpacing(0f, 1.5f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(15) }
        })
        actions(card,
            pill(t("Kembali", "Back"), go = false) { close(); onBack() } to 1f,
            pill(t("Sambung Lagi", "Reconnect"), go = true) { close(); onReconnect() } to 1.5f)
    }

    fun failed(vpsName: String?, detail: String, onRetry: () -> Unit) {
        val card = card()
        card.addView(head("held", t("Cek IP Gagal", "IP Check Failed"),
            vpsName ?: t("IP WiFi/Data perangkat ini", "This phone's WiFi/Data IP")))
        val box = ipBox(held = true)
        box.addView(label(t("Tidak Ada", "Nothing"), 23f, textMain, bold()).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(7) }
        })
        if (vpsName != null) {
            box.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(11) }
                addView(dot("#EF4444"))
                addView(label(t("IP Perangkat Anda Tidak Terungkap", "Your Phone IP Did Not Leak"), 13.5f, textMain, bold()))
            })
        }
        card.addView(box)
        card.addView(label(detail, 12.5f, textSub).apply {
            setLineSpacing(0f, 1.5f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(15) }
        })
        actions(card,
            pill(t("Tutup", "Close"), go = false) { close() } to 1f,
            pill(t("Cek Ulang", "Check Again"), go = true) { onRetry() } to 1.5f)
    }

    /** kind: ok | direct | mismatch | nobase */
    fun result(
        kind: String, vpsName: String?, ip: String, place: String?,
        expectedIp: String?, checkedLabel: String, onAgain: () -> Unit,
    ) {
        val bad = kind == "mismatch" || kind == "nobase"
        val card = card()
        val name = vpsName ?: "VPS"
        val title = when (kind) {
            "ok" -> t("IP Tersembunyi", "IP Hidden")
            "direct" -> t("IP Perangkat Anda", "Your Phone IP")
            "mismatch" -> t("IP Berbeda", "Different IP")
            else -> t("Belum Ada Pembanding", "Nothing To Compare Yet")
        }
        val sub = when (kind) {
            "direct" -> t("Akun langsung terlihat dari IP ini", "Direct accounts really do show up from here")
            "mismatch" -> t("Terhubung melalui $name, tetapi IP berbeda dari yang tersimpan", "Leaving through $name, but not the saved IP")
            else -> t("Koneksi melalui $name", "Traffic leaves through $name")
        }
        card.addView(head(if (bad) "held" else "ok", title, sub))
        val box = ipBox(held = bad)
        box.addView(label(ip, 25f, textMain, bold()).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(7) }
        })
        if (!place.isNullOrBlank() || kind == "ok") {
            box.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(11) }
                addView(dot(if (bad) "#EF4444" else "#22C55E"))
                addView(label(
                    (place.orEmpty()) + if (kind == "ok") " · " + t("Profil Sesuai", "Profile Matches") else "",
                    14f, textMain, bold()))
            })
        }
        card.addView(box)
        val note = when (kind) {
            "direct" -> t("Akun VPS harus menunjukkan IP yang berbeda dari IP ini.",
                "A VPS account must show a different IP than this.")
            "mismatch" -> t("IP profil ${expectedIp.orEmpty()}. Perbedaan ini dapat terjadi apabila VPS memiliki beberapa IP; apabila ragu, jangan masuk terlebih dahulu dan periksa kembali VPS tersebut.",
                "Profile IP ${expectedIp.orEmpty()}. That can be normal if the VPS has several IPs. If in doubt, do not sign in yet, test the VPS again.")
            "nobase" -> t("Koneksi melalui VPS, tetapi IP profil belum tersimpan. Ketuk Tes Dulu satu kali agar IP dapat dicocokkan.",
                "Leaving through the VPS, but the profile IP is not saved yet. Tap Test First once so it can be matched.")
            else -> ""
        }
        if (note.isNotEmpty()) {
            card.addView(label(note, 12.5f, textSub).apply {
                setLineSpacing(0f, 1.5f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(15) }
            })
        }
        val meta = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(14) }
            addView(label(checkedLabel, 12f, textSub).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Button(context).apply {
                text = t("Cek Ulang", "Check Again"); textSize = 12.5f; isAllCaps = false
                typeface = bold(); stateListAnimator = null; background = null
                setPadding(dp(6), dp(6), dp(2), dp(6))
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setTextColor(c("#B5F500", "#4D7C0F"))
                setOnClickListener { onAgain() }
            })
        }
        card.addView(meta)
        actions(card, pill(t("Selesai", "Done"), go = true) { close() } to 1f)
    }

    /** Hasil Cek Zona Waktu (Hermes 23 Des 2026): hijau terkunci,
     *  kuning bocor sebagian/perlu muat ulang, merah tidak cocok.
     *  Tutup instan tanpa animasi menutup (close() memang seketika). */
    fun timezoneResult(r: TimezoneProbe.Result, routeLabel: String, onReload: (() -> Unit)?) {
        val card = card()
        val title = when (r.status) {
            "hijau" -> t("Zona Waktu Terkunci", "Time Zone Locked")
            "kuning" -> t("Bocor Sebagian", "Partially Leaking")
            else -> t("Zona Tidak Cocok", "Time Zone Mismatch")
        }
        val sub = when (r.status) {
            // QC 0.4.10 Owner: subtitle hijau dihilangkan biar rapi.
            // Kemarin yang dihapus salinan frontend-nya; pop up akun
            // web ini native, jadi teksnya masih tampil di HP.
            "hijau" -> ""
            "kuning" -> t("Sebagian bacaan belum ikut zona jalur, muat ulang akun", "Part of the page is not on the route zone yet, reload the account")
            else -> t("Halaman akun belum membaca zona jalur", "The account page is not reading the route zone")
        }
        card.addView(head(if (r.status == "hijau") "ok" else "held", title, sub))
        val box = ipBox(held = r.status != "hijau")
        // ipBox label bawaannya IP; ganti jadi zona halaman.
        (box.getChildAt(0) as? TextView)?.text =
            t("ZONA HALAMAN AKUN", "ACCOUNT PAGE TIME ZONE")
        box.addView(label(r.intlTz.ifBlank { "-" }, 22f, textMain, bold()).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(7) }
        })
        box.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(11) }
            addView(dot(when (r.status) {
                "hijau" -> "#22C55E"; "kuning" -> "#F59E0B"; else -> "#EF4444"
            }))
            addView(label(
                listOf(r.localeTime, TimezoneProbe.offsetLabel(r.offsetMin))
                    .filter { it.isNotBlank() }.joinToString(" · "),
                14f, textMain, bold()))
        })
        card.addView(box)
        val rows = listOf(
            t("Offset Date", "Date Offset") to
                "${TimezoneProbe.offsetLabel(r.offsetMin)} (${r.offsetMin ?: "-"})",
            t("Iframe", "Iframe") to
                "${r.iframeTz.ifBlank { "-" }} · ${TimezoneProbe.offsetLabel(r.iframeOffset)}",
            t("Zona Jalur IP", "IP Route Zone") to
                "${r.expectedTz.ifBlank { "-" }} · ${TimezoneProbe.offsetLabel(r.expectedOffsetMin)}" +
                    if (routeLabel.isNotBlank()) " · $routeLabel" else "",
            t("Zona Perangkat", "Device Zone") to
                "${r.deviceTz} · ${TimezoneProbe.offsetLabel(r.deviceOffsetMin)}",
        )
        for ((k, v) in rows) {
            card.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(10) }
                // QC 0.4.6 poin 9: label lebar tetap supaya tidak
                // hilang/tertimpa nilai panjang; nilai mengambil sisa
                // lebar, bungkus rapi rata kanan, kartu tidak memanjang.
                addView(label(k, 12.5f, textSub).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                addView(label(v, 12.5f, textMain, bold()).apply {
                    gravity = Gravity.END
                    textAlignment = View.TEXT_ALIGNMENT_TEXT_END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginStart = dp(12) }
                })
            })
        }
        if (r.status != "hijau" && onReload != null) {
            actions(card,
                pill(t("Tutup", "Close"), go = false) { close() } to 1f,
                pill(t("Muat Ulang Akun", "Reload Account"), go = true) { close(); onReload() } to 1.3f)
        } else {
            actions(card, pill(t("Tutup", "Close"), go = true) { close() } to 1f)
        }
    }

    /** Login Google akun berjalur ditahan DI SINI, sebelum apa pun
     *  dibuka di browser sistem. Browser sistem berada di luar proxy
     *  WebView aplikasi ini, jadi meneruskannya diam-diam berarti
     *  Google dan situsnya melihat IP WiFi/Data asli akun yang
     *  sengaja disembunyikan. Pilihan aman yang utama (Batal); jalan
     *  direct hanya ada sebagai ketukan sadar kedua, bukan bawaan.
     *  X dan ketuk luar sama dengan Batal. */
    fun externalAuthWarning(routeName: String, onProceed: () -> Unit) {
        val card = card()
        card.addView(head("held", t("Login Ditahan", "Sign-In Held"),
            t("Akun ini melalui $routeName", "This account goes through $routeName")))
        card.addView(label(
            t("Login Google harus melalui browser sistem, dan browser sistem berada di luar jalur akun ini. Apabila dilanjutkan, Google dan situs tersebut akan melihat IP WiFi/Data asli Anda, sehingga akun ini dapat terhubung dengan IP tersebut.",
              "Google sign-in has to go through the system browser, and the system browser is outside this account's route. If you continue, Google and the site will see your real WiFi/Data IP, so this account can be linked to that IP."),
            12.5f, textSub).apply {
            setLineSpacing(0f, 1.5f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(16) }
        })
        card.addView(label(
            t("Yang tetap tersembunyi: masuk dengan email atau nomor telepon di halaman ini, atau impor sesi melalui \u201cImpor Cookie\u201d pada pengaturan akun.",
              "What stays hidden: sign in with email or phone on this page, or import the session through \u201cImport Cookies\u201d in the account settings."),
            12.5f, textSub).apply {
            setLineSpacing(0f, 1.5f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) }
        })
        actions(card,
            pill(t("Tetap Buka", "Open Anyway"), go = false) { close(); onProceed() } to 1.2f,
            pill(t("Batal", "Cancel"), go = true) { close() } to 1f)
    }
}
