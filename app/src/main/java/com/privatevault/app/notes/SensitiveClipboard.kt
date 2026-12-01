package com.privatevault.app.notes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.privatevault.app.copySensitive

/**
 * A clipboard for text fields: text copied or cut goes through [com.privatevault.app.security.ClipboardGuard], so it is
 * marked sensitive (Android hides it from clipboard previews and history) and cleared after 30 seconds like other vault
 * values. Paste reads the clipboard as usual. Used by the note editor ([label] "Note") and around the whole main app.
 */
@Composable
internal fun rememberSensitiveClipboard(label: String = "Note"): ClipboardManager {
    val platform = LocalClipboardManager.current
    val context = LocalContext.current
    return remember(platform, context, label) {
        object : ClipboardManager by platform {
            override fun setText(annotatedString: AnnotatedString) {
                runCatching { copySensitive(context, label, annotatedString.text) }
            }
        }
    }
}
