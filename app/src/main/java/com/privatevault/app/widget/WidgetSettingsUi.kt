package com.privatevault.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.privatevault.app.BackIcon
import com.privatevault.app.HairlineCard
import com.privatevault.app.NuvoriIcons
import com.privatevault.app.NuvoriTheme
import com.privatevault.app.R
import com.privatevault.app.RowEnd
import com.privatevault.app.SettingsGroup
import com.privatevault.app.SettingsInfo
import com.privatevault.app.SettingsNote
import com.privatevault.app.SettingsPrimaryButton
import com.privatevault.app.SettingsRow
import com.privatevault.app.SettingsRowDivider
import com.privatevault.app.SettingsToggleRow
import com.privatevault.app.TintedIcon
import com.privatevault.app.lucide
import com.privatevault.app.tint

/*
 * Choosing the home screen widget's buttons: in Settings, where the widget is then added, and in the page the launcher
 * opens for a widget. Neither reads the vault.
 */

private val WidgetButton.titleRes: Int get() = if (this == WidgetButton.QUICK_COPY) R.string.widget_copy_title else labelRes

private val WidgetButton.textRes: Int get() = when (this) {
    WidgetButton.NOTE -> R.string.widget_note_text
    WidgetButton.SEARCH -> R.string.widget_search_text
    WidgetButton.QUICK_COPY -> R.string.widget_copy_text
    WidgetButton.ADD -> R.string.widget_add_text
    WidgetButton.LOCK -> R.string.widget_lock_text
}

/** The same glyph as drawable/ic_widget_note.xml: a new note, not the Notes section. */
private val NewNoteIcon by lazy { lucide("file-plus") {
    path("M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z"); path("M14 2v4a2 2 0 0 0 2 2h4")
    path("M9 15h6"); path("M12 18v-6")
} }

private val WidgetButton.icon: ImageVector get() = when (this) {
    WidgetButton.NOTE -> NewNoteIcon
    WidgetButton.SEARCH -> NuvoriIcons.Search
    WidgetButton.QUICK_COPY -> NuvoriIcons.Copy
    WidgetButton.ADD -> NuvoriIcons.Add
    WidgetButton.LOCK -> NuvoriIcons.Lock
}

/** The tile colors of drawable/widget_tile_*.xml. */
private val WidgetButton.tintIndex: Int get() = when (this) {
    WidgetButton.NOTE -> 3
    WidgetButton.SEARCH -> 1
    WidgetButton.QUICK_COPY -> 5
    WidgetButton.ADD -> 0
    WidgetButton.LOCK -> 2
}

/** Settings > Home screen widget: choose the buttons, then let the launcher add it. */
@Composable
internal fun WidgetSettingsPage() {
    val context = LocalContext.current
    var chosen by rememberSaveable { mutableStateOf(WidgetRules.encode(WidgetRules.standard)) }
    val buttons = WidgetRules.decode(chosen)
    var refused by rememberSaveable { mutableStateOf(!ShortcutsWidget.canPin(context)) }
    WidgetButtonChoice(buttons) { chosen = WidgetRules.encode(it) }
    if (!refused) SettingsGroup(null) {
        SettingsRow(stringResource(R.string.widget_add_to_home), { refused = !ShortcutsWidget.pin(context, buttons) },
            icon = NuvoriIcons.Home, supporting = stringResource(R.string.widget_add_to_home_text), end = RowEnd.Action)
    }
    // A launcher that can't be asked: the way every launcher has.
    else SettingsNote(stringResource(R.string.widget_add_by_hand))
    SettingsNote(stringResource(R.string.widget_change_later))
}

/** The widget as it will look, and a switch for each button. The last button that is on can't be turned off. */
@Composable
internal fun WidgetButtonChoice(buttons: List<WidgetButton>, onChange: (List<WidgetButton>) -> Unit) {
    WidgetPicture(buttons)
    SettingsGroup(stringResource(R.string.widget_buttons),
        info = SettingsInfo(stringResource(R.string.widget_title), stringResource(R.string.widget_info))) {
        WidgetButton.entries.forEachIndexed { index, button ->
            if (index > 0) SettingsRowDivider()
            val on = button in buttons
            SettingsToggleRow(stringResource(button.titleRes), on, { onChange(WidgetRules.toggle(buttons, button, it)) },
                icon = button.icon, supporting = stringResource(button.textRes), enabled = !on || buttons.size > 1)
        }
    }
}

/** A picture of the widget, to see and not to press. Screen readers hear its buttons, again after each change. */
@Composable
private fun WidgetPicture(buttons: List<WidgetButton>) {
    val names = buttons.map { stringResource(it.titleRes) }
    val spoken = stringResource(R.string.widget_preview_spoken, names.joinToString())
    // Its names stay small with large text: the rows below have them in full.
    val style = MaterialTheme.typography.labelSmall.let {
        it.copy(fontSize = it.fontSize / LocalDensity.current.fontScale.coerceAtLeast(1f), letterSpacing = 0.sp)
    }
    HairlineCard(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken; liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp)) {
            buttons.forEach { button ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TintedIcon(button.icon, tint(button.tintIndex), size = 36.dp)
                    Text(stringResource(button.labelRes), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/**
 * The page the launcher opens when a widget is added, and later from the widget's own settings button. Leaving it
 * without "Add widget" or "Save" adds or changes nothing.
 */
class WidgetSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val widgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_CANCELED, result)
        if (!ShortcutsWidget.owns(this, widgetId)) { finish(); return }
        val isNew = !WidgetStore.has(this, widgetId)
        val light = getSharedPreferences("vault_preferences", MODE_PRIVATE).getBoolean("light_mode", false)
        setContent {
            var chosen by rememberSaveable { mutableStateOf(WidgetRules.encode(WidgetStore.buttons(this, widgetId))) }
            NuvoriTheme(dark = !light) {
                WidgetSettingsScreen(WidgetRules.decode(chosen), isNew, { chosen = WidgetRules.encode(it) }, ::finish) {
                    WidgetStore.save(this, widgetId, WidgetRules.decode(chosen))
                    ShortcutsWidget.update(this, widgetId)
                    setResult(RESULT_OK, result)
                    finish()
                }
            }
        }
    }
}

@Composable
internal fun WidgetSettingsScreen(buttons: List<WidgetButton>, isNew: Boolean, onChange: (List<WidgetButton>) -> Unit,
    onBack: () -> Unit, onDone: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackIcon(onBack)
                    Text(stringResource(R.string.widget_title), Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) { WidgetButtonChoice(buttons, onChange) }
                SettingsPrimaryButton(stringResource(if (isNew) R.string.widget_add_done else R.string.save), onDone,
                    Modifier.padding(16.dp))
            }
        }
    }
}
