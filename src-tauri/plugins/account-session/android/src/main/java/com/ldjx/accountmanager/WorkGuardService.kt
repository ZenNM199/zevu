package com.ldjx.accountmanager

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat

/**
 * Zevu 0.2.3 penjaga latar. Hanya hidup selama ada pekerjaan yang Owner
 * sendiri mulai dari layar (giliran Room Chat / Sync Akun panjang), mati
 * sendiri begitu pekerjaan terakhir selesai. Sync diam tidak pernah
 * memulainya. Rust pegang kebenaran; service ini cuma menampilkan ringkasan
 * terakhir. Tidak menjanjikan HyperOS tidak akan membunuh — prioritas proses
 * naik jauh, sapuan recents/bersih memori tetap menang.
 */
class WorkGuardService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var startedAt = 0L
    private var lastSummary = ""
    private val handler = Handler(Looper.getMainLooper())
    private val hardLimit = Runnable {
        // Batas keras 90 menit: lease bocor tidak boleh menguras baterai.
        val en = AccountSessionLanguage.english
        notifyPlain(
            if (en) "Background Guard Stopped" else "Penjaga Latar Berhenti",
            if (en) "Stopped after 90 minutes to protect the battery. Unfinished work is no longer guarded."
            else "Dihentikan setelah 90 menit untuk menghemat baterai. Pekerjaan yang belum selesai tidak lagi dijaga."
        )
        stopClean()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val chatJobs = intent?.getIntExtra("chatJobs", 0) ?: 0
        val chatMembers = intent?.getIntExtra("chatMembers", 0) ?: 0
        val syncActive = intent?.getBooleanExtra("syncActive", false) ?: false
        val syncCurrent = intent?.getIntExtra("syncCurrent", 0) ?: 0
        val syncTotal = intent?.getIntExtra("syncTotal", 0) ?: 0
        if (chatJobs == 0 && !syncActive) { stopClean(); return START_NOT_STICKY }
        if (startedAt == 0L) {
            startedAt = SystemClock.elapsedRealtime()
            handler.postDelayed(hardLimit, HARD_LIMIT_MS)
        }
        val summary = "$chatJobs/$chatMembers/$syncActive/$syncCurrent/$syncTotal"
        // Wake lock parsial terbatas, diperpanjang hanya oleh progres nyata.
        if (summary != lastSummary) {
            lastSummary = summary
            acquireWakeLock()
        }
        val en = AccountSessionLanguage.english
        val title: String
        val body: String
        when {
            chatJobs > 0 && syncActive -> {
                title = if (en) "Room Chat And Sync Are Running" else "Room Chat Dan Sinkronisasi Sedang Berjalan"
                body = if (en) "Waiting for replies · account $syncCurrent of $syncTotal"
                       else "Menunggu jawaban · akun $syncCurrent dari $syncTotal"
            }
            chatJobs > 0 -> {
                title = if (en) "Room Chat Is Running" else "Room Chat Sedang Berjalan"
                body = if (chatMembers > 1)
                    (if (en) "Waiting for $chatMembers members to reply…" else "Menunggu jawaban $chatMembers anggota…")
                else (if (en) "Waiting for the reply…" else "Menunggu jawaban…")
            }
            else -> {
                title = if (en) "Syncing Accounts" else "Menyinkronkan Akun"
                body = if (en) "Account $syncCurrent of $syncTotal" else "Akun $syncCurrent dari $syncTotal"
            }
        }
        val notification = buildNotification(title, body, if (syncActive) syncTotal else 0, syncCurrent)
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                var type = 0
                if (chatJobs > 0) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                if (syncActive) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                startForeground(NOTIF_ID, notification, type)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Throwable) {
            // Gagal mulai tidak boleh menggagalkan pekerjaannya.
            stopClean()
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Owner menyapu aplikasi dari recents = memang mau berhenti.
        stopClean()
        super.onTaskRemoved(rootIntent)
    }

    // Android 15: kuota dataSync habis -> berhenti bersih, bukan dibunuh.
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopClean()
    }

    override fun onDestroy() {
        handler.removeCallbacks(hardLimit)
        releaseWakeLock()
        startedAt = 0L
        lastSummary = ""
        super.onDestroy()
    }

    private fun stopClean() {
        handler.removeCallbacks(hardLimit)
        releaseWakeLock()
        startedAt = 0L
        lastSummary = ""
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zevu:work-guard").also {
                it.setReferenceCounted(false)
                wakeLock = it
            }
            lock.acquire(WAKE_LOCK_MS)
        } catch (_: Throwable) {}
    }

    private fun releaseWakeLock() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Throwable) {}
    }

    private fun channel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                val en = AccountSessionLanguage.english
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL,
                        if (en) "Work In Progress" else "Pekerjaan Yang Sedang Berjalan",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply { setShowBadge(false); enableVibration(false); setSound(null, null) }
                )
            }
        }
    }

    private fun buildNotification(title: String, body: String, total: Int, current: Int): Notification {
        channel()
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val pending = launch?.let {
            PendingIntent.getActivity(
                this, 0, it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (pending != null) b.setContentIntent(pending)
        if (total > 0) b.setProgress(total, current.coerceIn(0, total), false)
        return b.build()
    }

    private fun notifyPlain(title: String, body: String) {
        try {
            channel()
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_ID + 1, NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(applicationInfo.icon)
                .setContentTitle(title).setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true).build())
        } catch (_: Throwable) {}
    }

    companion object {
        private const val CHANNEL = "zevu_work"
        private const val NOTIF_ID = 4101
        private const val WAKE_LOCK_MS = 45L * 60_000
        private const val HARD_LIMIT_MS = 90L * 60_000

        /** Kembalikan pesan error kalau gagal mulai, null kalau beres. */
        fun update(ctx: Context, chatJobs: Int, chatMembers: Int, syncActive: Boolean, syncCurrent: Int, syncTotal: Int): String? {
            val intent = Intent(ctx, WorkGuardService::class.java)
                .putExtra("chatJobs", chatJobs).putExtra("chatMembers", chatMembers)
                .putExtra("syncActive", syncActive).putExtra("syncCurrent", syncCurrent)
                .putExtra("syncTotal", syncTotal)
            if (chatJobs == 0 && !syncActive) {
                ctx.stopService(intent)
                return null
            }
            return try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent)
                else ctx.startService(intent)
                null
            } catch (t: Throwable) {
                t.message ?: t.javaClass.simpleName
            }
        }
    }
}
