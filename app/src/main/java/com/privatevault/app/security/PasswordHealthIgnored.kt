package com.privatevault.app.security

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The logins Password health ignores on this phone: login ids only, newest last, one per line. It never syncs and
 * never enters a backup (app backup is off), and it holds no title, site or password, so it is kept as a plain
 * preference. An id whose login is gone stays harmlessly until it ages out ([PasswordHealth.MAX_IGNORED]).
 */
internal object PasswordHealthIgnored {
    private const val FILE = "password_health"
    private const val KEY = "ignored_login_ids"
    private val state = MutableStateFlow<List<String>>(emptyList())
    private var loaded = false

    /** The ignored login ids, read once from this phone and updated by [set]. */
    fun ids(context: Context): StateFlow<List<String>> {
        load(context)
        return state.asStateFlow()
    }

    /** Ignores [id] or stops ignoring it. */
    @Synchronized fun set(context: Context, id: String, ignore: Boolean) {
        load(context)
        val updated = PasswordHealth.withIgnored(state.value, id, ignore)
        prefs(context).edit().putString(KEY, updated.joinToString("\n")).apply()
        state.value = updated
    }

    @Synchronized private fun load(context: Context) {
        if (loaded) return
        state.value = prefs(context).getString(KEY, null).orEmpty().lineSequence().map(String::trim)
            .filter(String::isNotEmpty).distinct().toList()
        loaded = true
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
