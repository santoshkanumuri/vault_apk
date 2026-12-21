package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.privatevault.app.controls.TextButton
import com.privatevault.app.notes.NoteExpiry
import com.privatevault.app.notes.NoteTemplate
import com.privatevault.app.notes.NoteTemplateFile
import com.privatevault.app.notes.NoteTemplates

/*
 * Note templates in the editor of a new note, and a note's calm Expires line (spec note-templates.md). The same
 * templates, icons and wording as Nuvori for Windows.
 */

/** The templates' Lucide glyphs, the same names Windows maps (spec: note-templates.md). */
internal object TemplateIcons {
    val Template by lazy { lucide("layout-template") {
        rect(3f, 3f, 18f, 7f, 1f); rect(3f, 14f, 9f, 7f, 1f); rect(16f, 14f, 5f, 7f, 1f)
    } }
    val Untick by lazy { lucide("list-checks") {
        path("M13 5h8"); path("M13 12h8"); path("M13 19h8"); path("m3 17 2 2 4-4"); path("m3 7 2 2 4-4")
    } }
    val Expires by lazy { lucide("calendar-clock") {
        path("M16 14v2.2l1.6 1"); path("M16 2v4"); path("M21 7.5V6a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h3.5")
        path("M3 10h5"); path("M8 2v4"); circle(16f, 16f, 6f)
    } }
    private val Plane by lazy { lucide("plane") {
        path("M17.8 19.2 16 11l3.5-3.5C21 6 21.5 4 21 3c-1-.5-3 0-4.5 1.5L13 8 4.8 6.2c-.5-.1-.9.1-1.1.5l-.3.5c-.2.5-.1 1 .3 1.3L9 12l-2 3H4l-1 1 3 2 2 3 1-1v-3l3-2 3.5 5.3c.3.4.8.5 1.3.3l.5-.2c.4-.3.6-.7.5-1.2z")
    } }
    private val Car by lazy { lucide("car") {
        path("M19 17h2c.6 0 1-.4 1-1v-3c0-.9-.7-1.7-1.5-1.9C18.7 10.6 16 10 16 10s-1.3-1.4-2.2-2.3c-.5-.4-1.1-.7-1.8-.7H5c-.6 0-1.1.4-1.4.9l-1.4 2.9A3.7 3.7 0 0 0 2 12v4c0 .6.4 1 1 1h2")
        circle(7f, 17f, 2f); path("M9 17h6"); circle(17f, 17f, 2f)
    } }
    private val HeartPulse by lazy { lucide("heart-pulse") {
        path("M2 9.5a5.5 5.5 0 0 1 9.591-3.676.56.56 0 0 0 .818 0A5.49 5.49 0 0 1 22 9.5c0 2.29-1.5 4-3 5.5l-5.492 5.313a2 2 0 0 1-3 .019L5 15c-1.5-1.5-3-3.2-3-5.5")
        path("M3.22 13H9.5l.5-1 2 4.5 2-7 1.5 3.5h5.27")
    } }
    private val Package by lazy { lucide("package") {
        path("M11 21.73a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73z")
        path("M12 22V12"); path("M3.29 7L12 12L20.71 7"); path("m7.5 4.27 9 5.15")
    } }
    private val BookUser by lazy { lucide("book-user") {
        path("M15 13a3 3 0 1 0-6 0"); path("M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H19a1 1 0 0 1 1 1v18a1 1 0 0 1-1 1H6.5a1 1 0 0 1 0-5H20")
        circle(12f, 8f, 2f)
    } }
    private val IdCard by lazy { lucide("id-card") {
        path("M16 10h2"); path("M16 14h2"); path("M6.17 15a3 3 0 0 1 5.66 0"); circle(9f, 11f, 2f); rect(2f, 5f, 20f, 14f, 2f)
    } }
    private val ContactRound by lazy { lucide("contact-round") {
        path("M16 2v2"); path("M17.915 22a6 6 0 0 0-12 0"); path("M8 2v2"); circle(12f, 12f, 4f); rect(3f, 4f, 18f, 18f, 2f)
    } }
    private val Wifi by lazy { lucide("wifi") {
        path("M12 20h.01"); path("M2 8.82a15 15 0 0 1 20 0"); path("M5 12.859a10 10 0 0 1 14 0"); path("M8.5 16.429a5 5 0 0 1 7 0")
    } }

    fun of(name: String): ImageVector = when (name) {
        "plane" -> Plane
        "house" -> NuvoriIcons.Home
        "car" -> Car
        "heart-pulse" -> HeartPulse
        "package" -> Package
        "book-user" -> BookUser
        "id-card" -> IdCard
        "contact-round" -> ContactRound
        "shield-check" -> NuvoriIcons.Shield
        "wifi" -> Wifi
        "key-round" -> NuvoriIcons.Password
        else -> NuvoriIcons.Note
    }
}

/**
 * "Start from a template" in a new note's editor, with its (i). The sheet lists the templates in two groups; a pick
 * goes to [onPick].
 */
@Composable
internal fun NoteTemplateStart(onPick: (NoteTemplate) -> Unit) {
    val context = LocalContext.current
    val templates = remember { NoteTemplates.all(context) }
    if (templates.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { open = true }) {
            Icon(TemplateIcons.Template, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.nt_start_from))
        }
        InfoButton(SettingsInfo(stringResource(R.string.nt_templates), stringResource(R.string.nt_info)))
    }
    if (open) NuvoriSheet(stringResource(R.string.nt_start_from), onDismiss = { open = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            listOf(NoteTemplateFile.PLANS to R.string.nt_group_plans, NoteTemplateFile.DOCUMENTS to R.string.nt_group_documents)
                .forEach { (group, caption) ->
                    val rows = templates.filter { it.stored.group == group }
                    if (rows.isEmpty()) return@forEach
                    Text(stringResource(caption), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp).semantics { heading() })
                    rows.forEachIndexed { index, template ->
                        NuvoriSheetRow(TemplateIcons.of(template.stored.icon), tint(templates.indexOf(template)), template.stored.name,
                            template.stored.description, index, rows.size) { open = false; onPick(template) }
                    }
                    Spacer(Modifier.height(12.dp))
                }
        }
    }
}

/** A note's calm Expires line under its title, from an "Expires" row. Never red, and nowhere else. */
@Composable
internal fun NoteExpiryLine(plain: String) {
    // Worked out again when the note changes, or when the page is drawn again on another day.
    val today = java.time.LocalDate.now()
    val line = remember(plain, today) { NoteExpiry.forNote(plain, today) } ?: return
    val text = when (line.kind) {
        NoteExpiry.Kind.EXPIRED -> stringResource(R.string.nt_expired, line.label)
        NoteExpiry.Kind.TODAY -> stringResource(R.string.nt_expires_today)
        NoteExpiry.Kind.END_OF_MONTH -> stringResource(R.string.nt_expires_end_of_month)
        NoteExpiry.Kind.TOMORROW -> stringResource(R.string.nt_expires_tomorrow)
        NoteExpiry.Kind.DAYS -> pluralStringResource(R.plurals.nt_expires_in_days, line.count, line.count, line.label)
        NoteExpiry.Kind.MONTHS -> pluralStringResource(R.plurals.nt_expires_in_months, line.count, line.count, line.label)
        NoteExpiry.Kind.YEARS -> pluralStringResource(R.plurals.nt_expires_in_years, line.count, line.count, line.label)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(TemplateIcons.Expires, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
