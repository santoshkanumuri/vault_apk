package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.security.PasswordCrypto

/*
 * First run (AND-5): one welcome page instead of three intro pages and a chooser, and "Join an
 * existing vault" asking for the master password once. The password belongs to the other device,
 * so there is nothing new to confirm: pairing checks it, and pairing uses it without asking again
 * (VaultViewModel.joinWithSetupPassword).
 */

/** The welcome: what Nuvori is, in one paragraph, and the ways to start. */
@Composable
internal fun WelcomeScreen(onStart: (FirstRunChoice) -> Unit, onPrivacy: () -> Unit) {
    var choice by rememberSaveable { mutableStateOf(FirstRunChoice.NEW) }
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Column(Modifier.align(Alignment.Center).widthIn(max = 560.dp).fillMaxSize().padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                NuvoriLogo(Modifier.size(38.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.nuvori), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.yours_by_design), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.sc_welcome_body), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.welcome_choose), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp).semantics { heading() })
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChoiceRow(FirstRunChoice.NEW, choice, NuvoriIcons.Password, stringResource(R.string.welcome_new_title),
                        stringResource(R.string.welcome_new_text)) { choice = it }
                    ChoiceRow(FirstRunChoice.JOIN, choice, NuvoriIcons.Devices, stringResource(R.string.welcome_join_title),
                        stringResource(R.string.welcome_join_text)) { choice = it }
                    ChoiceRow(FirstRunChoice.RESTORE, choice, NuvoriIcons.History, stringResource(R.string.welcome_restore_title),
                        stringResource(R.string.welcome_restore_text)) { choice = it }
                    ChoiceRow(FirstRunChoice.BROWSER_IMPORT, choice, NuvoriIcons.Import, stringResource(R.string.welcome_import_title),
                        stringResource(R.string.welcome_import_text)) { choice = it }
                    ChoiceRow(FirstRunChoice.LOST_PHONE, choice, NuvoriIcons.Phone, stringResource(R.string.welcome_gone_title),
                        stringResource(R.string.welcome_gone_text)) { choice = it }
                }
            }
            Button(onClick = { onStart(choice) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.welcome_continue))
            }
            // A footer link under Continue, instead of a button in the middle of the choices.
            TextButton(onClick = onPrivacy, modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.privacy_policy))
            }
        }
    }
}

/**
 * "Join an existing vault": one master password field. It creates this phone's empty vault with the
 * other device's password and keeps it for the first pairing, so the person types it once.
 */
@Composable
internal fun JoinSetupScreen(viewModel: VaultViewModel, onBack: () -> Unit) {
    var password by remember { mutableStateOf("") }
    val checking by viewModel.checkingPassword.collectAsStateWithLifecycle()
    val valid = password.length >= PasswordCrypto.MIN_PASSWORD_LENGTH
    BackHandler(onBack = onBack)
    CenteredAuthCard(stringResource(R.string.join_setup_title), stringResource(R.string.sc_join_text), onBack = onBack) {
        val create = { if (valid && !checking) { viewModel.setup(password.toCharArray(), keepForJoin = true); password = "" } }
        SecretField(stringResource(R.string.join_setup_password), password,
            supporting = if (password.isNotEmpty() && !valid)
                stringResource(R.string.join_setup_short, PasswordCrypto.MIN_PASSWORD_LENGTH) else null,
            onDone = create) { password = it }
        Button(onClick = create, enabled = valid && !checking, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            if (checking) PasswordCheckProgress(stringResource(R.string.join_setup_creating))
            else Text(stringResource(R.string.join_setup_continue))
        }
    }
}
