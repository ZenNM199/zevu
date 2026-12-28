package com.ldjx.accountmanager

import android.app.Activity
import android.os.Build

/** 0.2.2: permintaan refresh tertinggi pada resolusi persis sama, sama
 *  seperti MainActivity (modul beda, jadi helper-nya tinggal di sini
 *  untuk layar akun). Tetap permintaan: battery saver/thermal/setting
 *  HP bisa menahan. Gagal = diam, perilaku lama. */
internal object RefreshRate {
    fun requestHighest(activity: Activity) {
        try {
            val display = if (Build.VERSION.SDK_INT >= 30) activity.display
                else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
            val current = display?.mode
            if (display != null && current != null) {
                val best = display.supportedModes
                    .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                    .maxByOrNull { it.refreshRate }
                if (best != null && best.refreshRate > current.refreshRate + 1f) {
                    activity.window.attributes = activity.window.attributes.apply {
                        preferredDisplayModeId = best.modeId
                        preferredRefreshRate = best.refreshRate
                    }
                }
            }
        } catch (_: Throwable) { }
    }
}
