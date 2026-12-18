package com.privatevault.app

import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.security.CodeTransferPages
import com.privatevault.app.security.PlainExportKind
import kotlinx.coroutines.launch

/*
 * Settings > Export: "Export logins (unencrypted CSV)" and "Export codes (unencrypted)". Each asks for the
 * master password every time, warns that the file is readable, and writes only to a file the user creates in the
 * system file picker. Codes can also be shown as Google Authenticator transfer QR codes. Cards and notes stay out.
 */

// Screenshots and screen recording stay off in these dialogs, as in the app's other dialogs with secrets.
private val exportDialogProperties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)
private val exportDialogModifier = Modifier.imePadding().widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp)

@Composable
internal fun PlainExportSection(viewModel: VaultViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportKind by remember { mutableStateOf<PlainExportKind?>(null) }
    var transferPages by remember { mutableStateOf<CodeTransferPages?>(null) }
    // A lock while the picker is open drops the export (PickerAction.OTHER never resumes): it starts again with the
    // master password. The empty file the picker created is removed then.
    val saved: (Uri?) -> Unit = { uri ->
        if (viewModel.pickerReturned(PickerAction.OTHER, uri) && uri != null) viewModel.writePlainExport(uri)
        else {
            viewModel.cancelPlainExport()
            if (uri != null) runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            viewModel.touch()
        }
    }
    val saveLogins = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv"), saved)
    val saveCodes = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain"), saved)

    // The files aren't encrypted: that warning stays in view; what's left out is behind (i).
    StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.pages_export_warning))
    val title = stringResource(R.string.plain_export_title)
    SettingsGroup(title, info = SettingsInfo(title, infoText(stringResource(R.string.plain_export_description),
        stringResource(R.string.plain_export_not_included)))) {
        SettingsRow(stringResource(R.string.plain_export_logins), { exportKind = PlainExportKind.LOGINS }, icon = NuvoriIcons.Password,
            end = RowEnd.Action)
        SettingsRowDivider()
        SettingsRow(stringResource(R.string.plain_export_codes), { exportKind = PlainExportKind.CODES }, icon = NuvoriIcons.Code,
            end = RowEnd.Action)
    }

    exportKind?.let { kind ->
        PlainExportDialog(kind, viewModel, onClose = { exportKind = null }) { asQrCodes ->
            exportKind = null
            when {
                asQrCodes -> scope.launch { transferPages = viewModel.codeTransferPages() }
                kind == PlainExportKind.LOGINS -> { viewModel.externalFlowActive = true; saveLogins.launch("nuvori-logins.csv") }
                else -> { viewModel.externalFlowActive = true; saveCodes.launch("nuvori-codes.txt") }
            }
        }
    }
    transferPages?.let { pages -> CodeTransferDialog(pages, onClose = { transferPages = null }) }
}

/** The master password, the warning and the choices. [onApproved] runs after the password is right. */
@Composable
private fun PlainExportDialog(kind: PlainExportKind, viewModel: VaultViewModel, onClose: () -> Unit, onApproved: (asQrCodes: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var includeCodes by remember { mutableStateOf(false) }
    var asQrCodes by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var wrongPassword by remember { mutableStateOf(false) }
    val logins = kind == PlainExportKind.LOGINS
    val close = { password = ""; onClose() }
    val confirm = {
        if (password.isNotEmpty() && !checking) {
            checking = true
            wrongPassword = false
            val typed = password.toCharArray()
            password = ""
            scope.launch {
                val approved = viewModel.approvePlainExport(kind, includeCodes, typed)
                checking = false
                when (approved) {
                    true -> onApproved(asQrCodes)
                    false -> wrongPassword = true
                    null -> onClose()
                }
            }
        }
    }
    AlertDialog(
        modifier = exportDialogModifier,
        properties = exportDialogProperties,
        onDismissRequest = close,
        title = { Text(stringResource(if (logins) R.string.plain_export_logins_title else R.string.plain_export_codes_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusBanner(kind = StatusKind.ERROR,
                message = stringResource(if (logins) R.string.plain_export_logins_warning else R.string.plain_export_codes_warning))
            if (logins) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = includeCodes, role = Role.Checkbox, onValueChange = { includeCodes = it }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeCodes, onCheckedChange = null)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(stringResource(R.string.plain_export_include_codes))
                        Text(stringResource(R.string.plain_export_include_codes_hint), style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().selectableGroup()) {
                    listOf(false to R.string.plain_export_codes_as_file, true to R.string.plain_export_codes_as_qr).forEach { (qr, label) ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = asQrCodes == qr, role = Role.RadioButton, onClick = { asQrCodes = qr }),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = asQrCodes == qr, onClick = null)
                            Text(stringResource(label), Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
            Text(stringResource(R.string.plain_export_password_only), style = MaterialTheme.typography.bodySmall)
            SecretField(stringResource(R.string.plain_export_master_password), password,
                error = if (wrongPassword) stringResource(R.string.plain_export_wrong_password) else null, onDone = confirm) {
                password = it
                wrongPassword = false
            }
        } },
        confirmButton = { Button(onClick = confirm, enabled = password.isNotEmpty() && !checking) {
            Text(stringResource(when {
                checking -> R.string.plain_export_checking
                !logins && asQrCodes -> R.string.plain_export_show_qr
                else -> R.string.plain_export_choose_location
            }))
        } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The transfer QR codes, one page at a time. They show only while this dialog is open. */
@Composable
private fun CodeTransferDialog(transfer: CodeTransferPages, onClose: () -> Unit) {
    var index by remember(transfer) { mutableIntStateOf(0) }
    val count = transfer.pages.size
    val last = index >= count - 1
    AlertDialog(
        modifier = exportDialogModifier,
        properties = exportDialogProperties,
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.code_transfer_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            StatusBanner(kind = StatusKind.ERROR, message = stringResource(R.string.code_transfer_warning))
            if (count == 0) Text(stringResource(if (transfer.notSupported + transfer.overLimit == 0) R.string.code_transfer_empty
                else R.string.code_transfer_none))
            else {
                Text(stringResource(R.string.code_transfer_how), style = MaterialTheme.typography.bodySmall)
                val page = stringResource(R.string.code_transfer_page, index + 1, count)
                Text(page, style = MaterialTheme.typography.titleSmall)
                val bitmap = remember(transfer, index) { transferQrBitmap(transfer.pages[index]) }
                Image(bitmap.asImageBitmap(), stringResource(R.string.code_transfer_qr_description, page),
                    Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f))
            }
            val resources = LocalContext.current.resources
            if (transfer.notSupported > 0) Text(resources.getQuantityString(R.plurals.code_transfer_not_supported,
                transfer.notSupported, transfer.notSupported), style = MaterialTheme.typography.bodySmall)
            if (transfer.overLimit > 0) Text(resources.getQuantityString(R.plurals.code_transfer_over_limit,
                transfer.overLimit, transfer.overLimit), style = MaterialTheme.typography.bodySmall)
        } },
        confirmButton = {
            if (last) Button(onClick = onClose) { Text(stringResource(R.string.code_transfer_done)) }
            else Button(onClick = { index++ }) { Text(stringResource(R.string.code_transfer_next)) }
        },
        dismissButton = {
            if (index > 0) TextButton(onClick = { index-- }) { Text(stringResource(R.string.code_transfer_previous)) }
            else TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** A QR code for [text], black on white with a small quiet zone. */
private fun transferQrBitmap(text: String): Bitmap {
    val size = 720
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
        setPixels(IntArray(size * size) { index ->
            if (matrix[index % size, index / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }, 0, size, 0, 0, size, size)
    }
}
