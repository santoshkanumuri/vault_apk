package com.privatevault.app.updates

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.ktx.requestAppUpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Google Play's in-app updates library (com.google.android.play:app-update) for a copy Google Play installed. Every
 * call goes to the Play Store app on this phone, which answers from Google Play; Nuvori itself makes no network
 * request here and sends nothing of its own. A copy from anywhere else never creates the manager, so it asks nothing.
 *
 * Settings uses the flexible flow (Play downloads while Nuvori stays open, then a restart installs it). Only Update on
 * the reminder screen uses the immediate flow (Play's full-screen download and install).
 */
internal object PlayUpdates {
    val state: StateFlow<UpdateCheckState> get() = UpdateStore.state

    @Volatile private var manager: AppUpdateManager? = null
    @Volatile private var appContext: Context? = null
    private val checks = Mutex()

    /** True once a flexible update finished downloading while Nuvori was open, until the notice about it showed. */
    private val downloadedNotice = MutableStateFlow(false)
    val downloaded: StateFlow<Boolean> = downloadedNotice.asStateFlow()
    fun downloadedNoticeShown() { downloadedNotice.value = false }

    /** Progress of a flexible update, from Google Play. Runs on the main thread. */
    private val listener = InstallStateUpdatedListener { report ->
        val context = appContext ?: return@InstallStateUpdatedListener
        val before = UpdateStore.state.value.stage
        UpdateStore.update(context) {
            UpdateRules.installReport(it, installOf(report.installStatus()), report.bytesDownloaded(), report.totalBytesToDownload())
        }
        if (before != UpdateStage.DOWNLOADED && UpdateStore.state.value.stage == UpdateStage.DOWNLOADED) downloadedNotice.value = true
    }

    /** Google Play's manager, created once for a Google Play install and never for any other. */
    private fun manager(context: Context): AppUpdateManager? {
        if (UpdateStore.state.value.source != InstallSource.GOOGLE_PLAY) return null
        manager?.let { return it }
        return synchronized(this) {
            manager ?: runCatching {
                val app = context.applicationContext
                appContext = app
                AppUpdateManagerFactory.create(app).also { it.registerListener(listener) }
            }.getOrNull()?.also { manager = it }
        }
    }

    /** Reads the saved state once. Safe to call often. */
    suspend fun load(context: Context) {
        if (!UpdateStore.state.value.loaded) withContext(Dispatchers.IO) { UpdateStore.load(context.applicationContext) }
    }

    /**
     * Asks Google Play whether a newer version is available. [manual] is Check now: it always asks and reports a
     * problem. Otherwise it asks only when [UpdateRules.checkOnOpen] says so, and stays quiet when Play doesn't answer.
     */
    suspend fun check(context: Context, manual: Boolean) {
        load(context)
        val app = context.applicationContext
        if (!manual && !UpdateRules.checkOnOpen(UpdateStore.state.value, System.currentTimeMillis())) return
        val updates = manager(app) ?: return
        checks.withLock {
            UpdateStore.update(app) { it.copy(checking = true, problem = false) }
            var finished = false
            try {
                val info = updates.requestAppUpdateInfo()
                val now = System.currentTimeMillis()
                val stage = UpdateRules.stage(availabilityOf(info.updateAvailability()), installOf(info.installStatus()))
                UpdateStore.update(app) {
                    if (stage == null) UpdateRules.failed(it, now, manual)
                    else UpdateRules.answered(it, now, stage, info.availableVersionCode().toLong(),
                        UpdateRules.downloadFraction(info.bytesDownloaded(), info.totalBytesToDownload()))
                }
                finished = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Play Store missing, signed out, offline or this copy not owned by the account: no answer.
                UpdateStore.update(app) { UpdateRules.failed(it, System.currentTimeMillis(), manual) }
                finished = true
            } finally {
                if (!finished) UpdateStore.update(app) { it.copy(checking = false) }
            }
        }
    }

    /** What [startUpdate] did. */
    enum class StartResult { STARTED, UP_TO_DATE, NOT_STARTED }

    /**
     * Starts Google Play's update with [launcher]: the immediate (full-screen) flow when [immediate], otherwise the
     * flexible one. A full-screen update that was left before it finished resumes as one. [onLaunch] runs just before
     * Play's screen opens. [StartResult.NOT_STARTED] means Play couldn't start it; the caller then opens Nuvori's page
     * in the Play Store ([openPlayStore]).
     */
    suspend fun startUpdate(context: Context, launcher: ActivityResultLauncher<IntentSenderRequest>, immediate: Boolean,
        onLaunch: () -> Unit): StartResult {
        val app = context.applicationContext
        val updates = manager(app) ?: return StartResult.NOT_STARTED
        // Each answer from Play can start one update, so this asks again rather than reusing the last check's.
        val info: AppUpdateInfo = try { updates.requestAppUpdateInfo() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { return StartResult.NOT_STARTED }
        val availability = info.updateAvailability()
        if (availability == UpdateAvailability.UPDATE_NOT_AVAILABLE) {
            // Already installed meanwhile, or Play no longer offers it: bring the state up to date.
            val now = System.currentTimeMillis()
            UpdateStore.update(app) { UpdateRules.answered(it, now, UpdateStage.NONE, 0) }
            return StartResult.UP_TO_DATE
        }
        if (availability != UpdateAvailability.UPDATE_AVAILABLE &&
            availability != UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) return StartResult.NOT_STARTED
        val resume = availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
        val wanted = if (immediate || resume) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE
        val options = listOf(wanted, if (wanted == AppUpdateType.IMMEDIATE) AppUpdateType.FLEXIBLE else AppUpdateType.IMMEDIATE)
            // Resuming a full-screen update must stay full-screen.
            .take(if (resume) 1 else 2)
            .map { AppUpdateOptions.newBuilder(it).build() }
            .firstOrNull { info.isUpdateTypeAllowed(it) } ?: return StartResult.NOT_STARTED
        onLaunch()
        val started = runCatching { updates.startUpdateFlowForResult(info, launcher, options) }.getOrDefault(false)
        return if (started) StartResult.STARTED else StartResult.NOT_STARTED
    }

    /** What the update flow's activity result means. */
    enum class FlowResult { ACCEPTED, CANCELLED, FAILED }

    fun flowResult(context: Context, resultCode: Int): FlowResult = when (resultCode) {
        Activity.RESULT_OK -> {
            UpdateStore.update(context.applicationContext, UpdateRules::started)
            FlowResult.ACCEPTED
        }
        Activity.RESULT_CANCELED -> FlowResult.CANCELLED
        // ActivityResult.RESULT_IN_APP_UPDATE_FAILED and anything unexpected.
        else -> FlowResult.FAILED
    }

    /** Installs a downloaded flexible update. Google Play restarts Nuvori, which locks the vault. */
    fun completeUpdate(context: Context) {
        manager(context)?.completeUpdate()
    }

    /** Nuvori's page in the Play Store app, or on Google Play in the browser when the Play Store app doesn't open. */
    fun openPlayStore(context: Context): Boolean {
        val id = context.packageName
        val store = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).setPackage(PLAY_STORE_PACKAGE)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))
        for (intent in listOf(store, web)) {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { context.startActivity(intent); return true } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
        }
        return false
    }

    fun setAutoCheck(context: Context, on: Boolean) = UpdateStore.update(context.applicationContext) { it.copy(autoCheck = on) }

    fun skip(context: Context) = UpdateStore.update(context.applicationContext, UpdateRules::skipped)

    fun reminded(context: Context, code: Long) = UpdateStore.update(context.applicationContext) { UpdateRules.reminded(it, code) }

    private fun availabilityOf(value: Int): PlayAvailability = when (value) {
        UpdateAvailability.UPDATE_AVAILABLE -> PlayAvailability.AVAILABLE
        UpdateAvailability.UPDATE_NOT_AVAILABLE -> PlayAvailability.NOT_AVAILABLE
        UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> PlayAvailability.IN_PROGRESS
        else -> PlayAvailability.UNKNOWN
    }

    private fun installOf(value: Int): PlayInstall = when (value) {
        InstallStatus.PENDING -> PlayInstall.PENDING
        InstallStatus.DOWNLOADING -> PlayInstall.DOWNLOADING
        InstallStatus.DOWNLOADED -> PlayInstall.DOWNLOADED
        InstallStatus.INSTALLING -> PlayInstall.INSTALLING
        InstallStatus.UNKNOWN -> PlayInstall.NONE
        else -> PlayInstall.OTHER
    }
}
