package com.privatevault.app

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import android.content.Context
import android.view.autofill.AutofillManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

// Shared building blocks for the Settings hub and its pages.

/** Labels for the "after leaving the app" lock choices. The hub shows the selected one. */
internal val backgroundLockChoices = listOf(
    0L to "Immediately", 10_000L to "10 seconds", 30_000L to "30 seconds", 60_000L to "1 minute", 300_000L to "5 minutes"
)

@Composable
private fun autoLockStatus(backgroundTimeoutMs: Long): String = when {
    backgroundTimeoutMs <= 0L -> stringResource(R.string.settings_lock_at_once)
    backgroundTimeoutMs < 60_000L -> stringResource(R.string.settings_lock_seconds, (backgroundTimeoutMs / 1000L).toInt())
    else -> stringResource(R.string.settings_lock_minutes, (backgroundTimeoutMs / 60_000L).toInt())
}

private fun autofillServiceEnabled(context: Context): Boolean =
    context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true

/** True while Nuvori is the selected Android Autofill service. Checked again every time the screen resumes. */
@Composable
internal fun rememberAutofillServiceEnabled(): Boolean {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(autofillServiceEnabled(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) enabled = autofillServiceEnabled(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return enabled
}

/** Facts the hub shows beside each row. Nothing here is secret. */
internal data class SettingsHubSummary(
    val backgroundTimeoutMs: Long,
    val watchSyncEnabled: Boolean,
    val passkeys: Int,
    val lightMode: Boolean,
    val nfcEnabled: Boolean,
    val nfcSupported: Boolean,
    /** Null while unknown or when this phone can't hold a Recovery Kit. */
    val recoveryKitOn: Boolean? = null,
    /** Paired devices that are still active, or null while unknown. */
    val pairedDevices: Int? = null,
    /** Whether the lock code is on; null while no code is known here. */
    val lockCodeOn: Boolean? = null,
)

/**
 * The Settings list: five groups of short rows. Each row opens one page by its
 * stable page name (see [SettingsPages]); the value at the end shows its state.
 */
@Composable
internal fun SettingsHub(summary: SettingsHubSummary, open: (String) -> Unit) {
    val autofillEnabled = rememberAutofillServiceEnabled()
    val on = stringResource(R.string.settings_value_on)
    val off = stringResource(R.string.settings_value_off)
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SettingsGroup(stringResource(R.string.security)) {
            SettingsRow(stringResource(R.string.wbi_title), { open(SettingsPages.WAYS_BACK_IN) }, icon = NuvoriIcons.LogIn)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.settings_page_lock), { open(SettingsPages.SECURITY) }, icon = NuvoriIcons.Lock,
                end = RowEnd.Value(autoLockStatus(summary.backgroundTimeoutMs)))
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.lock_settings_title), { open(SettingsPages.LOCK_CODE) }, icon = PinGlyphs.Padlock,
                end = when (summary.lockCodeOn) {
                    true -> RowEnd.Value(on)
                    false -> RowEnd.Value(off)
                    null -> RowEnd.Chevron
                })
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.recovery_kit_title), { open(SettingsPages.RECOVERY_KIT) }, icon = NuvoriIcons.Shield,
                end = when (summary.recoveryKitOn) {
                    true -> RowEnd.Value(on)
                    false -> RowEnd.Value(off)
                    null -> RowEnd.Chevron
                })
        }
        SettingsGroup(stringResource(R.string.settings_group_autofill)) {
            SettingsRow(stringResource(R.string.settings_page_autofill), { open(SettingsPages.AUTOFILL) }, icon = NuvoriIcons.Password,
                end = if (autofillEnabled) RowEnd.Value(on) else RowEnd.Chip(StatusKind.WARNING, off))
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.passkeys), { open(SettingsPages.PASSKEYS) }, icon = NuvoriIcons.Passkey,
                end = RowEnd.Value(if (summary.passkeys == 0) stringResource(R.string.settings_value_none)
                    else pluralStringResource(R.plurals.settings_value_saved, summary.passkeys, summary.passkeys)))
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.settings_page_quick_copy), { open(SettingsPages.QUICK_COPY) }, icon = NuvoriIcons.Copy)
        }
        SettingsGroup(stringResource(R.string.settings_group_devices)) {
            SettingsRow(stringResource(R.string.devices_sync), { open(SettingsPages.DEVICES) }, icon = NuvoriIcons.Devices,
                end = summary.pairedDevices.let { n ->
                    when {
                        n == null -> RowEnd.Chevron
                        n == 0 -> RowEnd.Value(stringResource(R.string.settings_value_not_paired))
                        else -> RowEnd.Value(pluralStringResource(R.plurals.settings_value_paired, n, n))
                    }
                })
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.watch), { open(SettingsPages.WATCH) }, icon = NuvoriIcons.Watch,
                end = RowEnd.Value(if (summary.watchSyncEnabled) on else off))
        }
        SettingsGroup(stringResource(R.string.settings_group_data)) {
            SettingsRow(stringResource(R.string.settings_page_backup), { open(SettingsPages.BACKUP) }, icon = NuvoriIcons.Cloud)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.settings_page_import), { open(SettingsPages.IMPORT) }, icon = NuvoriIcons.Import)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.settings_page_export), { open(SettingsPages.EXPORT) }, icon = NuvoriIcons.Upload)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.settings_page_password_tools), { open(SettingsPages.PASSWORD_TOOLS) }, icon = NuvoriIcons.Wrench)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.recently_deleted), { open(SettingsPages.RECENTLY_DELETED) }, icon = NuvoriIcons.Delete)
        }
        SettingsGroup(stringResource(R.string.app)) {
            SettingsRow(stringResource(R.string.widget_title), { open(SettingsPages.WIDGET) }, icon = NuvoriIcons.Phone)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.appearance), { open(SettingsPages.APPEARANCE) },
                icon = if (summary.lightMode) NuvoriIcons.Sun else NuvoriIcons.Moon,
                end = RowEnd.Value(stringResource(if (summary.lightMode) R.string.settings_value_light else R.string.settings_value_dark)))
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.hl_title), { open(SettingsPages.HOME_LAYOUT) }, icon = NuvoriIcons.Home)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.help), { open(SettingsPages.HELP) }, icon = NuvoriIcons.Question)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.about), { open(SettingsPages.ABOUT) }, icon = NuvoriIcons.Info,
                end = RowEnd.Value(stringResource(R.string.settings_value_version, BuildConfig.VERSION_NAME)))
        }
    }
}

/** Tinted icon square used at the start of hub rows and device cards (Windows `row-icon`). */
@Composable
internal fun SettingsIconBadge(icon: ImageVector, modifier: Modifier = Modifier) {
    Box(modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer, NuvoriShapes.Control),
        contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(20.dp))
    }
}

/** A page card: heading, a short explanation, then the actions. */
@Composable
internal fun SettingsSection(title: String, modifier: Modifier = Modifier, description: String? = null,
    info: SettingsInfo? = null, content: @Composable ColumnScope.() -> Unit) {
    HairlineCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                if (info != null) InfoButton(info)
            }
            if (description != null) Text(description, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

/** A plain heading for a group of cards that are not wrapped in a card themselves. */
@Composable
internal fun SettingsHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

/** The whole row toggles, so the label is part of the switch for screen readers. */
@Composable
internal fun SettingsSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier, description: String? = null, enabled: Boolean = true, info: SettingsInfo? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(value = checked, enabled = enabled,
        role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (info != null) 4.dp else 16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) androidx.compose.ui.graphics.Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (info != null) InfoButton(info)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun SettingsButtonLabel(text: String, icon: ImageVector?) {
    if (icon != null) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    }
    Text(text)
}

private fun Modifier.settingsButtonSize(fill: Boolean): Modifier =
    (if (fill) fillMaxWidth() else this).heightIn(min = 48.dp)

/** The main action of a card. Filled. */
@Composable
internal fun SettingsPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    icon: ImageVector? = null, enabled: Boolean = true, fill: Boolean = true) {
    Button(onClick = onClick, modifier = modifier.settingsButtonSize(fill), enabled = enabled, shape = NuvoriShapes.Control) {
        SettingsButtonLabel(text, icon)
    }
}

/** A supporting action. Outlined. */
@Composable
internal fun SettingsSecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    icon: ImageVector? = null, enabled: Boolean = true, fill: Boolean = true) {
    OutlinedButton(onClick = onClick, modifier = modifier.settingsButtonSize(fill), enabled = enabled, shape = NuvoriShapes.Control) {
        SettingsButtonLabel(text, icon)
    }
}

/** An action that removes data or trust. Outlined and error-colored. */
@Composable
internal fun SettingsDangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    icon: ImageVector? = null, enabled: Boolean = true, fill: Boolean = true) {
    val error = MaterialTheme.colorScheme.error
    OutlinedButton(onClick = onClick, modifier = modifier.settingsButtonSize(fill), enabled = enabled, shape = NuvoriShapes.Control,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
        border = BorderStroke(1.dp, if (enabled) error else error.copy(alpha = .24f))) {
        SettingsButtonLabel(text, icon)
    }
}

/**
 * The confirm button of a dialog whose action deletes, removes, disconnects or turns something off: filled in the
 * theme's error colour, so it never looks like an ordinary accent-coloured confirm. Every destructive dialog uses it.
 */
@Composable
internal fun DangerConfirmButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick = onClick, modifier = modifier, enabled = enabled, colors = dangerButtonColors()) {
        Text(text)
    }
}

/** The filled red colours of [DangerConfirmButton], for a confirm whose content is more than a label. */
@Composable
internal fun dangerButtonColors(): ButtonColors =
    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)

/** A destructive text action beside other text buttons (Discard, Remove link, Clear): error-coloured text. */
@Composable
internal fun DangerTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick = onClick, modifier = modifier, enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
        Text(text)
    }
}
