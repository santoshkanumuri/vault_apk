package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.privatevault.app.autofill.AutofillReadiness
import com.privatevault.app.autofill.BrowserAutofillCheck
import com.privatevault.app.autofill.BrowserAutofillMode
import com.privatevault.app.autofill.BrowserAutofillStatus
import com.privatevault.app.autofill.BrowserLine
import com.privatevault.app.autofill.autofillReadiness
import com.privatevault.app.autofill.checkBrowserAutofill
import com.privatevault.app.autofill.mainCheckedBrowser
import com.privatevault.app.autofill.openBrowserAutofillSetting
import com.privatevault.app.security.appSigningIdentity
import com.privatevault.app.security.trustedBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings > Autofill, while Nuvori is Android's Autofill service: a status row (or a warning when the main browser
 * doesn't use Nuvori), then the Browsers group with one row per installed Chrome, Chrome Beta, Brave or Edge saying
 * whether it sends its forms to Nuvori. A browser that doesn't yet is a row that opens its own setting; the steps are
 * behind its (i). The status is green only when the main browser uses Nuvori, can't tell, or needs no switch (see
 * [autofillReadiness]). Checked again every time the screen resumes, so it updates after the user comes back from the
 * browser's settings. [browsersInfo] and [trailingRow] (Browser autofill settings) belong to the Browsers group.
 */
@Composable
internal fun BrowserAutofillStatusSection(browsersInfo: SettingsInfo, trailingRow: @Composable () -> Unit) {
    val check = rememberBrowserAutofillCheck()
    val title = stringResource(R.string.browser_autofill_service_title)
    val main = check?.let { checked ->
        mainCheckedBrowser(checked.reports, checked.defaultBrowser)
            ?.let { report -> checked.browsers.firstOrNull { it.browser.packageName == report.packageName } }
    }
    when {
        check == null -> StatusBanner(kind = StatusKind.PROGRESS, title = title, message = stringResource(R.string.browser_autofill_checking))
        main != null && check != null && autofillReadiness(true, check.reports, check.defaultBrowser) == AutofillReadiness.MAIN_BROWSER_OFF ->
            StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.browser_autofill_main_off_title, main.label),
                message = stringResource(if (main.browser.googleAutofill) R.string.browser_autofill_main_off_google
                    else R.string.browser_autofill_main_off_own, main.label))
        else -> SettingsGroup(null) {
            SettingsRow(title, onClick = null, icon = NuvoriIcons.Password,
                end = RowEnd.Chip(StatusKind.SUCCESS, stringResource(R.string.settings_value_on), chevron = false),
                info = SettingsInfo(title, stringResource(R.string.browser_autofill_ready_message)))
        }
    }
    SettingsGroup(stringResource(R.string.pages_autofill_browsers), info = browsersInfo) {
        check?.browsers?.forEach { status ->
            key(status.browser.packageName) { BrowserAutofillRow(status) }
            SettingsRowDivider()
        }
        trailingRow()
    }
}

@Composable
private fun BrowserAutofillRow(status: BrowserAutofillStatus) {
    val context = LocalContext.current
    val label = status.label
    // Set when the browser's settings page didn't open after all; the written steps (behind (i)) take its place.
    var openFailed by rememberSaveable { mutableStateOf(false) }
    val line = status.line
    val kind = when (line) {
        BrowserLine.USES_NUVORI -> StatusKind.SUCCESS
        BrowserLine.USES_NUVORI_UNVERIFIED -> StatusKind.INFO
        BrowserLine.USES_GOOGLE, BrowserLine.USES_OWN -> StatusKind.WARNING
        BrowserLine.CANT_TELL -> StatusKind.NEUTRAL
    }
    val state = stringResource(when (line) {
        BrowserLine.USES_NUVORI -> R.string.pages_browser_state_nuvori
        BrowserLine.USES_NUVORI_UNVERIFIED -> R.string.pages_browser_state_unverified
        BrowserLine.USES_GOOGLE -> R.string.pages_browser_state_google
        BrowserLine.USES_OWN -> R.string.pages_browser_state_own
        BrowserLine.CANT_TELL -> R.string.pages_browser_state_cant_tell
    })
    // The whole sentence, for the (i) sheet and screen readers.
    val sentence = stringResource(when (line) {
        BrowserLine.USES_NUVORI -> R.string.browser_autofill_uses_nuvori
        BrowserLine.USES_NUVORI_UNVERIFIED -> R.string.browser_autofill_uses_nuvori_unverified
        BrowserLine.USES_GOOGLE -> R.string.browser_autofill_uses_google
        BrowserLine.USES_OWN -> R.string.browser_autofill_uses_own
        BrowserLine.CANT_TELL -> R.string.browser_autofill_cant_tell
    }, label)
    val canOpen = status.canOpenSetting && !openFailed &&
        (status.mode == BrowserAutofillMode.BROWSER_OWN || status.mode == BrowserAutofillMode.UNKNOWN)
    val hint = when {
        !canOpen -> null
        status.mode == BrowserAutofillMode.BROWSER_OWN -> stringResource(R.string.pages_browser_tap_turn_on)
        else -> stringResource(R.string.pages_browser_tap_open)
    }
    // A browser that answered has the setting; one that didn't may not, so its steps say "if".
    val note = when {
        line == BrowserLine.USES_NUVORI_UNVERIFIED -> R.string.browser_autofill_unverified_note
        status.mode == BrowserAutofillMode.UNKNOWN -> R.string.browser_autofill_steps_cant_tell
        status.mode == BrowserAutofillMode.BROWSER_OWN && (!status.canOpenSetting || openFailed) -> R.string.browser_autofill_steps
        else -> null
    }
    val restart = if (status.mode == BrowserAutofillMode.BROWSER_OWN && status.canOpenSetting)
        stringResource(R.string.browser_autofill_restart_note) else ""
    val info = if (note == null && restart.isEmpty()) null
        else SettingsInfo(label, infoText(sentence, note?.let { stringResource(it, label) } ?: "", restart))
    val openSetting: () -> Unit = { if (!openBrowserAutofillSetting(context, status.browser.packageName)) openFailed = true }
    SettingsRow(label, onClick = openSetting.takeIf { canOpen },
        icon = Icons.Outlined.Language, supporting = hint, end = RowEnd.Chip(kind, state, chevron = false), info = info)
}

/** Null until the first check finishes. Rechecked on every resume, keeping the last answer meanwhile. */
@Composable
private fun rememberBrowserAutofillCheck(): BrowserAutofillCheck? {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumes by remember { mutableIntStateOf(0) }
    var check by remember { mutableStateOf<BrowserAutofillCheck?>(null) }
    DisposableEffect(lifecycle) {
        // Adding the observer to a resumed screen delivers ON_RESUME at once, which runs the first check.
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumes++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(resumes) {
        if (resumes == 0) return@LaunchedEffect
        val app = context.applicationContext
        // Verified exactly as the Autofill service decides (VaultAutofillService): by the installed signing certificate.
        val verified = { pkg: String -> appSigningIdentity(app, pkg)?.let { trustedBrowser(pkg, it) } == true }
        // A browser that doesn't answer within a few seconds reads as "can't tell". If the whole check fails, no browser
        // line shows and the banner says ready: can't tell is never off.
        check = withContext(Dispatchers.IO) { runCatching { checkBrowserAutofill(app, verified) }.getOrNull() }
            ?: BrowserAutofillCheck(emptyList(), null)
    }
    return check
}
