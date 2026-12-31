package com.privatevault.app.widget

import android.content.Context
import com.privatevault.app.QuickCopySession
import com.privatevault.app.autofill.RecentLoginFills
import com.privatevault.app.autofill.SignInUnlock
import com.privatevault.app.security.ClipboardGuard

/**
 * "Lock now" from outside the app: the widget's Lock button. The vault key is only in the open app's memory, so with no
 * vault open there is nothing to lock. What a manual lock also ends (the Quick copy notification, a copied value that
 * waits to be cleared, a remembered sign-in) can outlive the app's screen, so it goes either way. Main thread only.
 */
internal object VaultLocker {
    private val vaults = LinkedHashSet<() -> Unit>()

    /** An open app's own "Lock now", for as long as it lives. */
    fun register(lock: () -> Unit) { vaults += lock }
    fun unregister(lock: () -> Unit) { vaults -= lock }

    fun lockNow(context: Context) {
        vaults.toList().forEach { it() }
        // The sign-in window holds a sealed vault key in Autofill's memory, outside any open vault.
        SignInUnlock.end()
        RecentLoginFills.clear()
        QuickCopySession.end(context.applicationContext)
        ClipboardGuard.clearIfPending(context.applicationContext)
    }
}
