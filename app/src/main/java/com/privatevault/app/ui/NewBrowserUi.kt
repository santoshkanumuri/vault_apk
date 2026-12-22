package com.privatevault.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.privatevault.app.autofill.NewBrowserCheck
import com.privatevault.app.autofill.NewBrowserPrompt
import com.privatevault.app.autofill.openBrowserAutofillSetting
import com.privatevault.app.controls.TextButton
import com.privatevault.app.security.appSigningIdentity
import com.privatevault.app.security.trustedBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Brave is new on this phone" (FILL-1): after each unlock, a supported browser installed since the last check whose
 * "Autofill using another service" is off gets one dismissible prompt. Turn on opens that browser's own setting.
 * Once per browser, whichever button is chosen; after that it is in Settings > Autofill > Browsers. [allowed] is false
 * while the update reminder or another task holds the screen: the prompt then waits for the next unlock, so it never
 * stacks on it or follows it.
 */
@Composable
internal fun NewBrowserPromptHost(unlocked: Boolean, allowed: Boolean) {
    val context = LocalContext.current
    var prompt by remember { mutableStateOf<NewBrowserPrompt?>(null) }
    LaunchedEffect(unlocked) {
        prompt = null
        if (!unlocked) return@LaunchedEffect
        val app = context.applicationContext
        // Verified as the Autofill service decides (VaultAutofillService): by the installed signing certificate.
        val verified = { pkg: String -> appSigningIdentity(app, pkg)?.let { trustedBrowser(pkg, it) } == true }
        prompt = withContext(Dispatchers.IO) { runCatching { NewBrowserCheck.check(app, verified) }.getOrNull() }
    }
    // When the update reminder or a task held the screen during this unlock, the prompt waits for the next unlock (it
    // isn't recorded until it shows), so two screens never follow each other.
    var heldBack by remember(unlocked) { mutableStateOf(false) }
    LaunchedEffect(unlocked, allowed) { if (unlocked && !allowed) heldBack = true }
    val shown = prompt?.takeIf { allowed && unlocked && !heldBack } ?: return
    LaunchedEffect(shown.packageName) { NewBrowserCheck.shown(context, shown.packageName) }
    // The browser's settings page didn't open after all: the written steps take its place.
    var openFailed by remember(shown.packageName) { mutableStateOf(false) }
    val close = { prompt = null }
    AlertDialog(onDismissRequest = close,
        title = { Text(stringResource(R.string.new_browser_title, shown.label)) },
        text = {
            Text(if (openFailed) stringResource(R.string.browser_autofill_steps, shown.label)
                else stringResource(R.string.new_browser_body, shown.label))
        },
        confirmButton = {
            if (openFailed) TextButton(onClick = close) { Text(stringResource(R.string.ok)) }
            else TextButton(onClick = {
                if (openBrowserAutofillSetting(context, shown.packageName)) close() else openFailed = true
            }) { Text(stringResource(R.string.new_browser_turn_on, shown.label)) }
        },
        dismissButton = { if (!openFailed) TextButton(onClick = close) { Text(stringResource(R.string.new_browser_not_now)) } })
}
