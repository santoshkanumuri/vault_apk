package com.privatevault.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton

/** Asked before a site's setup link replaces what was typed in Add code. Back or a tap outside keeps what was typed. */
@Composable
internal fun UseSetupLinkDialog(use: () -> Unit, keep: () -> Unit) {
    AlertDialog(onDismissRequest = keep,
        title = { Text(stringResource(R.string.setup_link_replace_title)) },
        text = { Text(stringResource(R.string.setup_link_replace_text)) },
        confirmButton = { Button(onClick = use) { Text(stringResource(R.string.setup_link_replace_use)) } },
        dismissButton = { TextButton(onClick = keep) { Text(stringResource(R.string.keep_editing)) } })
}
