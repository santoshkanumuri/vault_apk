package com.privatevault.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.backup.BackupHealthRules
import com.privatevault.app.backup.BackupNudgeStore
import com.privatevault.app.backup.DriveBackupCheck
import com.privatevault.app.sync.MemberStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * Settings > Security > Ways back in (CARE-1): a read-only page in two short groups. Each row is a fact, the proof
 * behind it, and a chevron to the page that changes it. The rules are in [WaysBackInRules]. A missing safety net is
 * a neutral row with an action; only the existing backup warning keeps its warning tone. Nothing is sent.
 */

@Composable
internal fun WaysBackInPage(viewModel: VaultViewModel, open: (String) -> Unit) {
    val context = LocalContext.current
    val paired by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val drive by viewModel.driveBackupStatus.collectAsStateWithLifecycle()
    val checkFacts by DriveBackupCheck.facts.collectAsStateWithLifecycle()
    val fileFacts by BackupNudgeStore.facts.collectAsStateWithLifecycle()
    val kit by viewModel.recoveryKit.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var forgot by remember { mutableStateOf<ForgotPasswordCheck?>(null) }
    var seen by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    val devices = paired.filter { it.status == MemberStatus.ACTIVE.name }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            DriveBackupCheck.load(context.applicationContext)
            BackupNudgeStore.load(context.applicationContext)
        }
    }
    // The same check Forgot it? and Change master password use; asked again when the devices change.
    LaunchedEffect(devices.map { it.deviceId }) { forgot = viewModel.forgotPasswordCheck() }
    LaunchedEffect(devices.map { it.deviceId }) {
        while (true) {
            now = System.currentTimeMillis()
            seen = withContext(Dispatchers.IO) {
                // The last finished exchange (Wi-Fi, or the device's signed Google Drive report), as Devices & sync shows it;
                // a contact that didn't finish isn't a sync.
                devices.associate { device -> device.deviceId to viewModel.deviceSyncContact(device.deviceId).second }
            }
            delay(30_000)
        }
    }
    val unnamed = stringResource(R.string.wbi_unnamed)
    SettingsNote(stringResource(R.string.wbi_note))

    val loseTitle = stringResource(R.string.wbi_lose_group)
    SettingsGroup(loseTitle, info = SettingsInfo(loseTitle, stringResource(R.string.wbi_lose_info))) {
        if (devices.isEmpty()) {
            SettingsRow(stringResource(R.string.wbi_no_devices), { open(SettingsPages.DEVICES) }, icon = NuvoriIcons.Devices,
                end = RowEnd.Value(stringResource(R.string.wbi_add_device)))
        } else devices.sortedBy { it.displayName.lowercase() }.forEachIndexed { index, device ->
            if (index > 0) SettingsRowDivider()
            val last = seen[device.deviceId] ?: 0L
            SettingsRow(stringResource(R.string.wbi_device_on, device.displayName.ifBlank { unnamed }), { open(SettingsPages.DEVICES) },
                icon = NuvoriIcons.Devices,
                supporting = if (last > 0L) stringResource(R.string.wbi_device_synced, relativeTime(last, now))
                    else stringResource(R.string.wbi_device_not_checked))
        }
        SettingsRowDivider()
        val warning = BackupHealthRules.warning(drive.enabled, now, drive.lastBackupAt, drive.enabledAt, drive.interval, drive.failedInARow) != null
        when (WaysBackInRules.driveRow(drive.enabled, drive.lastBackupAt, warning, drive.needsSignIn)) {
            WaysBackInRules.DriveRow.OFF -> SettingsRow(stringResource(R.string.wbi_no_drive), { open(SettingsPages.BACKUP) },
                icon = NuvoriIcons.Cloud, end = RowEnd.Value(stringResource(R.string.wbi_turn_on)))
            WaysBackInRules.DriveRow.NO_BACKUP_YET -> SettingsRow(stringResource(R.string.wbi_drive), { open(SettingsPages.BACKUP) },
                icon = NuvoriIcons.Cloud, supporting = stringResource(R.string.wbi_drive_none_yet))
            WaysBackInRules.DriveRow.BACKED_UP, WaysBackInRules.DriveRow.NEEDS_ATTENTION -> {
                val lastBackup = if (drive.lastBackupAt > 0L) relativeTime(drive.lastBackupAt, now) else null
                SettingsRow(stringResource(R.string.wbi_drive), { open(SettingsPages.BACKUP) }, icon = NuvoriIcons.Cloud,
                    supporting = when {
                        lastBackup == null -> stringResource(R.string.wbi_drive_none_yet)
                        checkFacts.lastCheckedAt > 0L -> stringResource(R.string.wbi_drive_checked, lastBackup, recoveryKitDate(checkFacts.lastCheckedAt))
                        else -> stringResource(R.string.wbi_drive_unchecked, lastBackup)
                    },
                    // The backup health warning keeps its own tone here; nothing else on this page is coloured.
                    end = if (warning || drive.needsSignIn) RowEnd.Chip(StatusKind.WARNING, stringResource(R.string.wbi_drive_attention))
                        else RowEnd.Chevron)
            }
        }
        SettingsRowDivider()
        val exportedAt = fileFacts.lastExportAt
        if (exportedAt > 0L) SettingsRow(stringResource(R.string.wbi_file), { open(SettingsPages.BACKUP) }, icon = NuvoriIcons.Upload,
            supporting = stringResource(R.string.wbi_file_exported, recoveryKitDate(exportedAt)))
        else SettingsRow(stringResource(R.string.wbi_no_file), { open(SettingsPages.BACKUP) }, icon = NuvoriIcons.Upload,
            end = RowEnd.Value(stringResource(R.string.wbi_export)))
    }

    val forgetTitle = stringResource(R.string.wbi_forget_group)
    SettingsGroup(forgetTitle, info = SettingsInfo(forgetTitle, stringResource(R.string.wbi_forget_info))) {
        val check = forgot
        when (WaysBackInRules.forgotRoute(check)) {
            WaysBackInRules.ForgotRoute.MANAGING_DEVICE -> SettingsRow(stringResource(R.string.wbi_managing), { open(SettingsPages.DEVICES) },
                icon = NuvoriIcons.Phone, supporting = listOfNotNull(
                    // Not once it is marked as lost: then only the way out is true.
                    if (managerMarkedLost(viewModel)) null else check?.detail?.let { stringResource(R.string.wbi_managing_can, it) }
                        ?: stringResource(R.string.wbi_managing_can_unnamed),
                    lostManagerLine(viewModel)).joinToString("\n"))
            else -> SettingsRow(stringResource(R.string.wbi_biometric), { open(SettingsPages.SECURITY) }, icon = NuvoriIcons.Lock,
                supporting = when (WaysBackInRules.forgotRoute(check)) {
                    WaysBackInRules.ForgotRoute.THIS_DEVICE -> stringResource(R.string.wbi_biometric_here)
                    WaysBackInRules.ForgotRoute.ALL_DEVICES -> stringResource(R.string.wbi_biometric_all)
                    WaysBackInRules.ForgotRoute.WAITING -> check?.detail ?: stringResource(R.string.forgot_password_check_failed)
                    WaysBackInRules.ForgotRoute.CHECKING -> stringResource(R.string.forgot_password_checking)
                    else -> stringResource(R.string.wbi_biometric_not_now)
                })
        }
        SettingsRowDivider()
        when (val current = kit) {
            is RecoveryKitInfo.On -> SettingsRow(stringResource(R.string.wbi_kit, current.kitId), { open(SettingsPages.RECOVERY_KIT) },
                icon = NuvoriIcons.Shield, supporting = if (current.checkedAt > 0L)
                    stringResource(R.string.wbi_kit_checked, recoveryKitDate(current.createdAt), recoveryKitDate(current.checkedAt))
                    else stringResource(R.string.wbi_kit_unchecked, recoveryKitDate(current.createdAt)))
            RecoveryKitInfo.Unsupported -> SettingsRow(stringResource(R.string.recovery_kit_title), { open(SettingsPages.RECOVERY_KIT) },
                icon = NuvoriIcons.Shield, supporting = stringResource(R.string.wbi_kit_newer))
            RecoveryKitInfo.None, null -> SettingsRow(stringResource(R.string.wbi_no_kit), { open(SettingsPages.RECOVERY_KIT) },
                icon = NuvoriIcons.Shield, end = RowEnd.Value(stringResource(R.string.wbi_make_kit)))
        }
    }
}

/**
 * On the Recovery Kit page, after about a year without a check: "Last checked 14 months ago" with Check my kit, the
 * way the Drive backup card suggests a check after about six months. Nothing before that, and never a notification.
 */
@Composable
internal fun KitCheckDueLine(kit: RecoveryKitInfo.On, onCheck: () -> Unit) {
    val now = remember { System.currentTimeMillis() }
    if (!WaysBackInRules.kitCheckDue(kit.createdAt, kit.checkedAt, now)) return
    val months = WaysBackInRules.months(if (kit.checkedAt > 0L) kit.checkedAt else kit.createdAt, now)
    StatusBanner(kind = StatusKind.INFO,
        message = if (kit.checkedAt > 0L) pluralStringResource(R.plurals.wbi_kit_due_checked, months, months)
            else pluralStringResource(R.plurals.wbi_kit_due_never, months, months),
        actionLabel = stringResource(R.string.recovery_kit_check), onAction = onCheck)
}
