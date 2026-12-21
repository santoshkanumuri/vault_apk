package com.privatevault.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.privatevault.app.security.SetupLinks

/**
 * Answers a site's "Open in authenticator app" link (otpauth://totp/…). It shows nothing: it keeps the link in
 * memory ([SetupLinks]) and opens Nuvori in its own task, where Add code opens with the link's fields filled once
 * the vault is unlocked. Nothing is saved until the owner presses Save there. The link never travels on in an
 * intent, and this activity keeps no history.
 */
class SetupLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent?.action == Intent.ACTION_VIEW) {
            intent?.dataString?.let { SetupLinks.offer(it, SystemClock.elapsedRealtime()) }
            // Not taken within 5 minutes (the vault stayed locked): drop it from memory then, not at the next unlock.
            Handler(Looper.getMainLooper()).postDelayed({ SetupLinks.waiting(SystemClock.elapsedRealtime()) },
                SetupLinks.MAX_AGE_MS + 1_000)
            // The link holds the setup key: drop it from this intent now that it is in memory.
            intent?.data = null
            startActivity(Intent(this, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_SETUP_LINK)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
