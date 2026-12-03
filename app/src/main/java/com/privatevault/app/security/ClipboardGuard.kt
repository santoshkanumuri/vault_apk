package com.privatevault.app.security

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock

/**
 * Nuvori's copies go through here (security review SEC-2): the copy buttons for passwords, codes, card fields and
 * answers, Quick copy and its notification, the codes picker, and text copied or cut in the main app's text fields
 * and the note editor ([com.privatevault.app.notes.rememberSensitiveClipboard]). Not yet: the codes picker's own text
 * fields and the watch app.
 *
 * A copy is marked sensitive, so Android 13+ hides it from the clipboard preview and keyboards keep it out of their
 * clipboard history. [CLIPBOARD_CLEAR_MS] after the last copy Nuvori clears the clipboard, whatever is on it: an app
 * in the background can't read the clipboard (Android 10+), so it can't tell whether its value is still there.
 * Something copied in another app within those 30 seconds is cleared too; that is the accepted cost.
 *
 * Two timers do the clear. A main-thread timer is on time while Nuvori runs. An inexact alarm survives Android
 * stopping Nuvori; it needs no exact-alarm permission, so Android may deliver it at the end of its window, about 52
 * seconds after the copy (for example while Android 12+ keeps Nuvori frozen in the background). Writing to the
 * clipboard, unlike reading it, works from the background. The screen turning off and a vault lock (except the lock
 * that follows leaving Nuvori to paste, see [lockClearsClipboard]) clear at once.
 */
internal object ClipboardGuard {
    internal const val ACTION_CLEAR = "com.privatevault.app.clipboard.CLEAR"
    internal const val EXTRA_DUE_AT = "clipboard_clear_due_at"
    private const val REQUEST_CODE = 7401
    // ClipDescription.EXTRA_IS_SENSITIVE (API 33). Keyboards on older Android read the same key.
    private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

    private val schedule = ClipboardClearSchedule(SystemClock::elapsedRealtime)
    private val handler = Handler(Looper.getMainLooper())
    private var screenOff: BroadcastReceiver? = null

    /** Copies [value] as a sensitive clip and schedules its clear. Throws when Android refuses the copy. */
    @Synchronized
    fun copy(context: Context, label: String, value: String) {
        val app = context.applicationContext
        val clipboard = checkNotNull(app.getSystemService(ClipboardManager::class.java)) { "No clipboard" }
        val clip = ClipData.newPlainText(label, value)
        clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
        clipboard.setPrimaryClip(clip)
        val dueAt = schedule.copied()
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ timerFired(app, dueAt) }, schedule.timeoutMs)
        // Replaces the alarm of an earlier copy: the same intent with a new time.
        val alarms = app.getSystemService(AlarmManager::class.java)
        val alarm = alarm(app, dueAt, create = true)
        if (alarms != null && alarm != null)
            runCatching { alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, dueAt, alarm) }
        if (screenOff == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) = clearIfPending(app)
            }
            if (runCatching { app.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF)) }.isSuccess) screenOff = receiver
        }
    }

    /** A vault lock or the screen turning off: clears now when a copied value still waits to be cleared. */
    @Synchronized
    fun clearIfPending(context: Context) {
        val app = context.applicationContext
        if (schedule.pending || alarm(app, 0L, create = false) != null) clear(app)
    }

    /** The main-thread timer or the alarm went off for the copy due at [dueAt]. */
    @Synchronized
    fun timerFired(context: Context, dueAt: Long) {
        if (schedule.timerFired(dueAt)) clear(context.applicationContext)
    }

    private fun clear(app: Context) {
        runCatching { app.getSystemService(ClipboardManager::class.java)?.clearPrimaryClip() }
        schedule.cleared()
        handler.removeCallbacksAndMessages(null)
        alarm(app, 0L, create = false)?.let { pending ->
            runCatching { app.getSystemService(AlarmManager::class.java)?.cancel(pending) }
            pending.cancel()
        }
        screenOff?.let { runCatching { app.unregisterReceiver(it) } }
        screenOff = null
    }

    /** The alarm's intent. Without [create], null when no clear is scheduled, even after Android stopped Nuvori. */
    private fun alarm(app: Context, dueAt: Long, create: Boolean): PendingIntent? = PendingIntent.getBroadcast(app, REQUEST_CODE,
        Intent(app, ClipboardClearReceiver::class.java).setAction(ACTION_CLEAR).putExtra(EXTRA_DUE_AT, dueAt),
        PendingIntent.FLAG_IMMUTABLE or (if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE))
}

/** Receives the clipboard clear alarm. Not exported: only Nuvori's own alarm reaches it. */
class ClipboardClearReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ClipboardGuard.ACTION_CLEAR)
            ClipboardGuard.timerFired(context, intent.getLongExtra(ClipboardGuard.EXTRA_DUE_AT, 0L))
    }
}
