package com.privatevault.app.security

import android.content.Context

/**
 * "Show use counts" on this device: whether the Passwords list shows how often each login was used. It only hides
 * the numbers. The "Most used" flame and the order stay. A setting of this device only: it never syncs.
 */
internal object UseCountsPreference {
    private const val PREFERENCES = "use_counts"
    private const val SHOW = "show"

    fun show(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(SHOW, true)

    fun setShow(context: Context, show: Boolean) =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(SHOW, show).apply()
}
