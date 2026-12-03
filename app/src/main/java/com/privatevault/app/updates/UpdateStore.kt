package com.privatevault.app.updates

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the update check keeps on this phone: the automatic-check switch, the last answer from Google Play, and which
 * version the reminder showed and the user skipped. Plain numbers and one flag in their own preferences file, never
 * synced or backed up; nothing about the vault. Which installer put Nuvori here and its own version are read from
 * Android each time.
 */
internal object UpdateStore {
    private const val PREFERENCES = "update_check"
    private const val AUTO_CHECK = "auto_check"
    private const val LAST_ATTEMPT_AT = "last_attempt_at"
    private const val CHECKED_AT = "checked_at"
    private const val AVAILABLE_CODE = "available_code"
    private const val STAGE = "stage"
    private const val REMINDED = "reminded_code"
    private const val SKIPPED = "skipped_code"
    private const val STARTED = "started_code"

    private val mutableState = MutableStateFlow(UpdateCheckState())
    val state: StateFlow<UpdateCheckState> = mutableState.asStateFlow()

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    /** Reads the saved state and this copy's installer and version. Disk work; call it off the main thread, once. */
    fun load(context: Context) {
        if (mutableState.value.loaded) return
        val saved = preferences(context)
        // Without its own version, this copy can't tell what is newer, so it checks nothing.
        val version = installedVersion(context)
        // A download or install that was running when Nuvori closed is only known again after the next check.
        val stage = runCatching { UpdateStage.valueOf(saved.getString(STAGE, null) ?: UpdateStage.NONE.name) }
            .getOrDefault(UpdateStage.NONE)
            .let { if (it == UpdateStage.DOWNLOADING || it == UpdateStage.INSTALLING) UpdateStage.AVAILABLE else it }
        val loaded = UpdateCheckState(
            loaded = true,
            source = if (version == null) InstallSource.OTHER else installSource(installerPackage(context)),
            installedName = version?.first.orEmpty(),
            installedCode = version?.second ?: 0,
            autoCheck = saved.getBoolean(AUTO_CHECK, true),
            lastAttemptAt = saved.getLong(LAST_ATTEMPT_AT, 0),
            checkedAt = saved.getLong(CHECKED_AT, 0),
            availableCode = saved.getLong(AVAILABLE_CODE, 0),
            stage = stage,
            reminded = saved.getLong(REMINDED, 0),
            skipped = saved.getLong(SKIPPED, 0),
            startedCode = saved.getLong(STARTED, 0),
        )
        mutableState.compareAndSet(UpdateCheckState(), loaded)
    }

    /** Replaces the state with [change] of it and saves what changed. Main thread or any thread; preferences apply() asynchronously. */
    fun update(context: Context, change: (UpdateCheckState) -> UpdateCheckState) {
        var before: UpdateCheckState
        var after: UpdateCheckState
        do {
            before = mutableState.value
            if (!before.loaded) return
            after = change(before)
        } while (!mutableState.compareAndSet(before, after))
        if (!sameSaved(before, after)) save(context, after)
    }

    private fun sameSaved(a: UpdateCheckState, b: UpdateCheckState): Boolean =
        a.autoCheck == b.autoCheck && a.lastAttemptAt == b.lastAttemptAt && a.checkedAt == b.checkedAt &&
            a.availableCode == b.availableCode && a.stage == b.stage && a.reminded == b.reminded &&
            a.skipped == b.skipped && a.startedCode == b.startedCode

    private fun save(context: Context, state: UpdateCheckState) {
        preferences(context).edit()
            .putBoolean(AUTO_CHECK, state.autoCheck)
            .putLong(LAST_ATTEMPT_AT, state.lastAttemptAt)
            .putLong(CHECKED_AT, state.checkedAt)
            .putLong(AVAILABLE_CODE, state.availableCode)
            .putString(STAGE, state.stage.name)
            .putLong(REMINDED, state.reminded)
            .putLong(SKIPPED, state.skipped)
            .putLong(STARTED, state.startedCode)
            .apply()
    }

    /** The package that installed this copy (the Play Store's for a Google Play install), or null when Android doesn't say. */
    private fun installerPackage(context: Context): String? = runCatching {
        val packages = context.packageManager
        if (Build.VERSION.SDK_INT >= 30) packages.getInstallSourceInfo(context.packageName).installingPackageName
        else @Suppress("DEPRECATION") packages.getInstallerPackageName(context.packageName)
    }.getOrNull()

    private fun installedVersion(context: Context): Pair<String, Long>? = runCatching {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        (info.versionName ?: "") to info.longVersionCode
    }.getOrNull()?.takeIf { it.second > 0 }
}
