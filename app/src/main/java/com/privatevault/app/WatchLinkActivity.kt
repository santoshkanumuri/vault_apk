package com.privatevault.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** "Open on phone" on the watch, waiting until the unlocked vault can open the Watch page. */
internal object WatchSettingsRequest {
    private val pending = MutableStateFlow(false)
    val requested: StateFlow<Boolean> = pending.asStateFlow()
    private var askedAt = 0L

    fun request() { askedAt = SystemClock.elapsedRealtime(); pending.value = true }

    /** False for a request that waited over 5 minutes for the unlock: nobody expects the page then. */
    fun consume(): Boolean {
        pending.value = false
        return SystemClock.elapsedRealtime() - askedAt <= 5 * 60_000L
    }
}

/**
 * Answers the watch: nuvori://watch opens Nuvori on its Watch page, nuvori://open where it was. Any app or website can
 * open these links too, so they carry nothing and do nothing else: a locked vault still asks for its password.
 */
class WatchLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent?.action == Intent.ACTION_VIEW) when (intent?.data?.host) {
            "watch" -> { WatchSettingsRequest.request(); openNuvori() }
            "open" -> openNuvori()
        }
        finish()
    }

    // As the launcher does, so Nuvori keeps the page it shows and a later tap on its icon finds the same screen.
    private fun openNuvori() = startActivity(Intent(this, MainActivity::class.java)
        .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
}
