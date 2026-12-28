package com.ldjx.accountmanager

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class OAuthCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleCallbackIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleCallbackIntent(intent)
    }

    private fun handleCallbackIntent(intent: Intent?) {
        runCatching {
            // Activity ini exported: aplikasi lain bisa mengirim intent
            // eksplisit dengan data apa pun, bukan cuma skema di manifest.
            // Hanya callback login yang memang didaftarkan yang diteruskan
            // ke Rust, dan ukurannya dibatasi.
            val callbackUrl = intent?.dataString?.trim().orEmpty()
            val scheme = intent?.data?.scheme?.lowercase().orEmpty()
            if (callbackUrl.isNotEmpty() && callbackUrl.length <= 65_536 &&
                scheme in setOf("hark-desktop", "cue", "cuedev")
            ) {
                AccountSessionCoordinator.emitOAuthCallback(callbackUrl)
            }
            packageManager.getLaunchIntentForPackage(packageName)?.apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NEW_TASK,
                )
                startActivity(this)
            }
        }
        finish()
    }
}
