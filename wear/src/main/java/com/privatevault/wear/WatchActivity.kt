package com.privatevault.wear

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import android.text.format.DateUtils
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Wearable
import com.privatevault.app.security.CodeToCopy
import com.privatevault.app.watch.WatchAccount
import com.privatevault.app.watch.WatchDisplay
import com.privatevault.app.watch.WatchFreshness
import com.privatevault.app.watch.WatchItem
import com.privatevault.app.watch.WatchItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class WatchActivity : ComponentActivity() {
    private lateinit var store: WatchStore
    private var ui by mutableStateOf(WatchUi(WatchLock.LOCKED))
    private var colors by mutableStateOf<Pair<String?, String?>>(null to null)
    /** The code a tap on the Tile asked for, until the list has loaded. */
    private var startId by mutableStateOf<String?>(null)
    /** Whether the paired phone is in reach; null until this opening of the app has asked. */
    private var phoneNear: Boolean? = null
    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { reload() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        store = WatchStore.get(this)
        if (savedInstanceState == null) startId = intent?.getStringExtra(EXTRA_CODE_ID)
        val actions = WatchActions(opened = ::markUsed, copy = ::copyCode, unlock = ::unlock, openLockSettings = ::openLockSettings,
            openPhone = { toConnect -> PhoneLink.open(this, store.pairedNode(), toConnect) })
        setContent {
            WatchTheme(colors.first, colors.second) { WatchApp(ui, actions, startId, onStarted = { startId = null }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startId = intent.getStringExtra(EXTRA_CODE_ID)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(WatchSyncService.ACTION_UPDATED)
        ContextCompat.registerReceiver(this, updateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        reload()
        lifecycleScope.launch {
            val near = withContext(Dispatchers.IO) {
                runCatching {
                    val items = Tasks.await(Wearable.getDataClient(this@WatchActivity).dataItems, 10, TimeUnit.SECONDS)
                    try {
                        val waiting = items.map { WatchItem(it.uri.host, it.uri.path, it.data) }
                        val paired = store.pairedNode()
                        WatchItems.applySnapshots(waiting, paired, store::apply)
                        store.setStatus(WatchItems.status(waiting, paired))
                        // A queued appearance item. No item means the phone removed it, so the defaults apply.
                        store.setAppearance(WatchItems.accent(waiting, paired), WatchItems.surface(waiting, paired))
                    } finally { items.release() }
                }
                PhoneLink.confirm(this@WatchActivity)
                WatchTile.update(this@WatchActivity)
                PhoneLink.isNear(this@WatchActivity, store.pairedNode())
            }
            phoneNear = near
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) reload()
        }
    }

    override fun onStop() {
        unregisterReceiver(updateReceiver)
        ui = WatchUi(WatchLock.LOCKED)
        phoneNear = null
        super.onStop()
    }

    private fun reload() {
        val guard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val lock = when {
            !store.isSecure() -> WatchLock.NO_SCREEN_LOCK
            guard.isKeyguardLocked -> WatchLock.LOCKED
            else -> WatchLock.OPEN
        }
        colors = store.accent() to store.surface()
        ui = if (lock != WatchLock.OPEN) WatchUi(lock) else {
            val now = System.currentTimeMillis()
            val status = store.status()
            WatchUi(lock, store.read(), store.recentIds(), WatchFreshness.of(now, status, store.digest(), phoneNear),
                made = status?.let { madeAt(now, it.made) }.orEmpty(), arrived = WatchDisplay.syncedLabel(now, store.syncedAt()).orEmpty())
        }
    }

    /** "9:12 AM" for today, else "Dec 12". */
    private fun madeAt(now: Long, made: Long): String = DateUtils.formatDateTime(this, made,
        if (DateUtils.isToday(made) || made > now) DateUtils.FORMAT_SHOW_TIME
        else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)

    private fun markUsed(account: WatchAccount) {
        if (ui.lock != WatchLock.OPEN) return
        // Kept for the next opening: the list doesn't move under the finger now.
        store.markUsed(account.id)
    }

    /** Copies the code, or the next one just before a change (CodeToCopy). Returns which, or null when the watch locked. */
    private fun copyCode(account: WatchAccount): Boolean? {
        val guard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (ui.lock != WatchLock.OPEN || guard.isKeyguardLocked) { reload(); return null }
        val copied = CodeToCopy.at(account.secret, account.algorithm, account.digits, account.period)
        val code = copied.value
        val clip = ClipData.newPlainText("Authenticator code", code)
        if (Build.VERSION.SDK_INT >= 33)
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        val clipboard = applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(clip)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ clearCopiedCode(clipboard, code) }, CLIP_CLEAR_MILLIS)
        return copied.isNext
    }

    /** Asks for the watch's PIN or pattern. The codes load once it is right. */
    private fun unlock() {
        val guard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        guard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { reload() }
        })
    }

    private fun openLockSettings() {
        // Some watches have no page of their own for security settings.
        runCatching { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
            .recoverCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    companion object {
        /** The id of the code to open, from the Tile. It opens nothing on a locked watch, and an unknown id is ignored. */
        const val EXTRA_CODE_ID = "code"
    }
}

/** How long a copied code stays on the watch clipboard (security review M-02). */
private const val CLIP_CLEAR_MILLIS = 30_000L

/**
 * Clears a copied code unless something else was copied since. A clipboard this app can't read (it is not in front)
 * is cleared too: on a watch that costs little, and a second factor shouldn't linger.
 */
private fun clearCopiedCode(clipboard: ClipboardManager, code: String) {
    runCatching {
        val current = clipboard.primaryClip
        val text = current?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.text?.toString()
        if (current != null && text != code) return
        clipboard.clearPrimaryClip()
    }
}
