package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
 * Autofill and codes, while Nuvori is Android's Autofill service: the status banner, then one line per installed
 * Chrome, Chrome Beta, Brave or Edge saying whether it sends its forms to Nuvori, with a Turn on button that opens
 * the browser's own setting. The banner is green only when the main browser uses Nuvori, can't tell, or needs no
 * switch (see [autofillReadiness]). Checked again every time the screen resumes, so it updates after the user
 * comes back from the browser's settings.
 */
@Composable
internal fun BrowserAutofillStatusSection() {
    val check = rememberBrowserAutofillCheck()
    val title = stringResource(R.string.browser_autofill_service_title)
    if (check == null) {
        StatusBanner(kind = StatusKind.PROGRESS, title = title, message = stringResource(R.string.browser_autofill_checking))
        return
    }
    val main = mainCheckedBrowser(check.reports, check.defaultBrowser)
        ?.let { report -> check.browsers.firstOrNull { it.browser.packageName == report.packageName } }
    if (main != null && autofillReadiness(true, check.reports, check.defaultBrowser) == AutofillReadiness.MAIN_BROWSER_OFF) {
        StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.browser_autofill_main_off_title, main.label),
            message = stringResource(if (main.browser.googleAutofill) R.string.browser_autofill_main_off_google
                else R.string.browser_autofill_main_off_own, main.label))
    } else {
        StatusBanner(kind = StatusKind.SUCCESS, title = title, message = stringResource(R.string.browser_autofill_ready_message))
    }
    check.browsers.forEach { key(it.browser.packageName) { BrowserAutofillRow(it) } }
    if (check.browsers.any { it.mode == BrowserAutofillMode.BROWSER_OWN && it.canOpenSetting }) {
        Text(stringResource(R.string.browser_autofill_restart_note), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BrowserAutofillRow(status: BrowserAutofillStatus) {
    val context = LocalContext.current
    val label = status.label
    // Set when the browser's settings page didn't open after all; the written steps take its place.
    var openFailed by rememberSaveable { mutableStateOf(false) }
    val line = status.line
    val kind = when (line) {
        BrowserLine.USES_NUVORI -> StatusKind.SUCCESS
        BrowserLine.USES_NUVORI_UNVERIFIED -> StatusKind.INFO
        BrowserLine.USES_GOOGLE, BrowserLine.USES_OWN -> StatusKind.WARNING
        BrowserLine.CANT_TELL -> StatusKind.NEUTRAL
    }
    val text = stringResource(when (line) {
        BrowserLine.USES_NUVORI -> R.string.browser_autofill_uses_nuvori
        BrowserLine.USES_NUVORI_UNVERIFIED -> R.string.browser_autofill_uses_nuvori_unverified
        BrowserLine.USES_GOOGLE -> R.string.browser_autofill_uses_google
        BrowserLine.USES_OWN -> R.string.browser_autofill_uses_own
        BrowserLine.CANT_TELL -> R.string.browser_autofill_cant_tell
    }, label)
    val button = when {
        !status.canOpenSetting || openFailed -> null
        status.mode == BrowserAutofillMode.BROWSER_OWN ->
            stringResource(R.string.browser_autofill_turn_on) to stringResource(R.string.browser_autofill_turn_on_description, label)
        status.mode == BrowserAutofillMode.UNKNOWN ->
            stringResource(R.string.browser_autofill_open_setting) to stringResource(R.string.browser_autofill_open_setting_description, label)
        else -> null
    }
    // A browser that answered has the setting; one that didn't may not, so its steps say "if".
    val note = when {
        line == BrowserLine.USES_NUVORI_UNVERIFIED -> R.string.browser_autofill_unverified_note
        status.mode == BrowserAutofillMode.UNKNOWN -> R.string.browser_autofill_steps_cant_tell
        status.mode == BrowserAutofillMode.BROWSER_OWN && (!status.canOpenSetting || openFailed) -> R.string.browser_autofill_steps
        else -> null
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusIcon(kind, statusColors(kind).accent)
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (button != null) {
                val (buttonLabel, description) = button
                SettingsSecondaryButton(buttonLabel, fill = false,
                    modifier = Modifier.semantics { contentDescription = description },
                    onClick = { if (!openBrowserAutofillSetting(context, status.browser.packageName)) openFailed = true })
            }
        }
        if (note != null) Text(stringResource(note, label), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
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
