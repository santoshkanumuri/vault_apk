package com.privatevault.app

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType

/*
 * Choosing what Home and the bottom bar show: the Settings page and the first run's question. The rules are in
 * HomeLayoutRules; Home, the bar, the side rail and More (HomeUi, VaultUi, AuthenticatorUi) read [HomeLayoutStore].
 */

/** The layout on this device. Section names only, nothing from the vault, in a preferences file of its own; never synced. */
internal object HomeLayoutStore {
    private const val HIDDEN = "hidden_from_home"
    private const val BAR = "bottom_bar"
    private const val QUICK_ACTIONS = "quick_actions"
    private const val MOST_USED = "most_used"
    private var state by mutableStateOf<HomeLayout?>(null)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("home_layout", Context.MODE_PRIVATE)

    fun layout(context: Context): HomeLayout = state ?: prefs(context).run {
        HomeLayoutRules.read(getString(HIDDEN, null), getString(BAR, null), getBoolean(QUICK_ACTIONS, true),
            getBoolean(MOST_USED, true))
    }.also { state = it }

    fun set(context: Context, layout: HomeLayout) {
        val edit = prefs(context).edit()
        // The standard layout keeps nothing, so a later version's standard applies.
        val saved = if (layout.isStandard) edit.clear() else edit.putString(HIDDEN, HomeLayoutRules.encode(layout.hidden))
            .putString(BAR, HomeLayoutRules.encode(layout.bar)).putBoolean(QUICK_ACTIONS, layout.quickActions)
            .putBoolean(MOST_USED, layout.mostUsed)
        if (saved.commit()) state = layout
    }
}

/** The list a section opens, or null for one that opens over the app (Passkeys, Groups, Sign-ins). */
internal val HomePlace.tab: VaultTab? get() = when (this) {
    HomePlace.PASSWORDS -> VaultTab.PASSWORDS
    HomePlace.CARDS -> VaultTab.CARDS
    HomePlace.CODES -> VaultTab.AUTHENTICATOR
    HomePlace.NOTES -> VaultTab.NOTES
    HomePlace.PINS -> VaultTab.PINS
    HomePlace.QUESTIONS -> VaultTab.QUESTIONS
    HomePlace.AUTOFILL -> VaultTab.AUTOFILL
    HomePlace.PASSKEYS, HomePlace.GROUPS, HomePlace.SIGN_INS -> null
}

/** The section's item type, the same three aside. */
internal val HomePlace.type: EntryType? get() = tab?.type

/** The same short names as Home's tiles. */
@Composable
internal fun HomePlace.label(): String = when (this) {
    HomePlace.PASSKEYS -> stringResource(R.string.passkeys)
    HomePlace.GROUPS -> stringResource(R.string.groups_title)
    HomePlace.SIGN_INS -> stringResource(R.string.sign_ins)
    else -> type!!.sectionLabel
}

internal val HomePlace.icon: ImageVector get() = when (this) {
    HomePlace.PASSKEYS -> NuvoriIcons.Passkey
    HomePlace.GROUPS -> NuvoriIcons.Layers
    HomePlace.SIGN_INS -> NuvoriIcons.LogIn
    else -> type!!.icon
}

/** The section's color on Home; null for the three that have the neutral one. */
internal val HomePlace.tintIndex: Int? get() = type?.tintIndex

/** Settings > Home & bottom bar. Every change applies at once. */
@Composable
internal fun HomeLayoutPage(layout: HomeLayout, onReset: () -> Unit, onChange: (HomeLayout) -> Unit) {
    val title = stringResource(R.string.hl_title)
    SettingsGroup(stringResource(R.string.hl_home), info = SettingsInfo(title, stringResource(R.string.hl_info))) {
        PlaceTiles(HomePlace.entries, HomeLayoutRules.onHome(layout), Modifier.padding(12.dp)) { place, on ->
            onChange(HomeLayoutRules.show(layout, place, on))
        }
        SettingsRowDivider(inset = false)
        SettingsToggleRow(stringResource(R.string.most_used), layout.mostUsed, { onChange(layout.copy(mostUsed = it)) },
            supporting = stringResource(R.string.hl_most_used_text))
        SettingsRowDivider(inset = false)
        SettingsToggleRow(stringResource(R.string.quick_actions), layout.quickActions, { onChange(layout.copy(quickActions = it)) },
            supporting = stringResource(R.string.hl_quick_actions_text))
    }
    val barTitle = stringResource(R.string.hl_bar)
    SettingsGroup(barTitle, info = SettingsInfo(barTitle, stringResource(R.string.hl_bar_info))) {
        BarPreview(layout.bar)
        BarEditor(layout.bar, HomePlace.entries) { onChange(layout.copy(bar = it)) }
    }
    if (!layout.isStandard) SettingsGroup(null) {
        SettingsRow(stringResource(R.string.hl_reset), onReset, icon = NuvoriIcons.History, end = RowEnd.Action)
    }
}

/** The sections as tiles, as on Home: a tap shows or hides one. The tick, not only the color, says which are shown. */
@Composable
private fun PlaceTiles(places: List<HomePlace>, shown: Collection<HomePlace>, modifier: Modifier = Modifier,
    onToggle: (HomePlace, Boolean) -> Unit) {
    // Two columns with large text, so the longest name still fits.
    val columns = if (LocalDensity.current.fontScale > 1.3f) 2 else 3
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        places.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { place -> PlaceTile(place, place in shown, Modifier.weight(1f).fillMaxHeight()) { onToggle(place, it) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PlaceTile(place: HomePlace, on: Boolean, modifier: Modifier, onToggle: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier.clip(NuvoriShapes.Card).toggleable(on, role = Role.Checkbox, onValueChange = onToggle), shape = NuvoriShapes.Card,
        color = if (on) scheme.primary.copy(alpha = .16f) else Color.Transparent, contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, if (on) scheme.primary else scheme.outline)) {
        Box {
            Column(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 4.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                Icon(place.icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = if (on) scheme.primary else scheme.onSurfaceVariant)
                Text(place.label(), style = MaterialTheme.typography.labelLarge, color = if (on) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
            if (on) Icon(NuvoriIcons.Check, contentDescription = null, tint = scheme.primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp))
        }
    }
}

/** The bar as it will look, to see and not to press. Screen readers hear the whole order, again after each change. */
@Composable
private fun BarPreview(bar: List<HomePlace>) {
    val scheme = MaterialTheme.colorScheme
    val items = listOf(NuvoriIcons.Home to VaultTab.HOME.label) + bar.map { it.icon to it.label() } +
        listOf(NuvoriIcons.More to VaultTab.MORE.label)
    val spoken = stringResource(R.string.hl_bar_spoken, items.joinToString { it.second })
    // A picture of the bar: its names stay small with large text, as the rows and tiles around it have them in full.
    val style = MaterialTheme.typography.labelSmall.let { it.copy(fontSize = it.fontSize / LocalDensity.current.fontScale.coerceAtLeast(1f), letterSpacing = 0.sp) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 14.dp)
        .clearAndSetSemantics { contentDescription = spoken; liveRegion = LiveRegionMode.Polite }) {
        items.forEach { (icon, label) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Text(label, style = style, color = scheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * The bar's own sections, one row each with buttons to move or remove it (so nothing needs dragging), then a row that
 * adds one of [choices]. Goes inside a [SettingsGroup].
 */
@Composable
private fun BarEditor(bar: List<HomePlace>, choices: List<HomePlace>, onChange: (List<HomePlace>) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    bar.forEachIndexed { index, place ->
        // Keyed, so the pressed button keeps its focus as its row moves.
        key(place) {
            SettingsRowDivider(inset = false)
            BarRow(place, first = index == 0, last = index == bar.lastIndex,
                move = { onChange(HomeLayoutRules.move(bar, place, it)) }, remove = { onChange(bar - place) })
        }
    }
    val free = choices.filter { it.hasTab && it !in bar }
    if (free.isNotEmpty()) {
        val full = bar.size >= HomeLayoutRules.MAX_IN_BAR
        val title = stringResource(R.string.hl_bar_add)
        SettingsRowDivider(inset = false)
        SettingsRow(title, { adding = true }, icon = NuvoriIcons.Add, end = RowEnd.Action, enabled = !full,
            supporting = if (full) stringResource(R.string.hl_bar_full) else null)
        if (adding && !full) SettingsChoiceDialog<HomePlace?>(title, null, free.map { SettingsChoice(it, it.label()) },
            onDismiss = { adding = false }) { place ->
            adding = false
            if (place != null) onChange(HomeLayoutRules.add(bar, place))
        }
    }
}

@Composable
private fun BarRow(place: HomePlace, first: Boolean, last: Boolean, move: (Int) -> Unit, remove: () -> Unit) {
    val name = place.label()
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // Large text needs the badge's room for the name.
        if (LocalDensity.current.fontScale <= 1.3f) {
            SettingsIconBadge(place.icon)
            Spacer(Modifier.size(14.dp))
        }
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!first || !last) {
            BarButton(NuvoriIcons.ChevronUp, stringResource(R.string.hl_move_up, name), enabled = !first) { move(-1) }
            BarButton(NuvoriIcons.ChevronDown, stringResource(R.string.hl_move_down, name), enabled = !last) { move(1) }
        }
        BarButton(NuvoriIcons.Close, stringResource(R.string.hl_remove, name), onClick = remove)
    }
}

@Composable
private fun BarButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
    }
}

/**
 * The first run's question, after the way to start and before the master password: everything (chosen already, so
 * Continue is one tap), or only some sections, with the bar made from them and open to change.
 */
@Composable
internal fun HomeLayoutSetupScreen(saved: HomeLayout, onBack: () -> Unit, onContinue: (HomeLayout) -> Unit) {
    var onlySome by rememberSaveable { mutableStateOf(!saved.isStandard) }
    var pickedText by rememberSaveable { mutableStateOf(if (saved.isStandard) "" else
        HomeLayoutRules.encode(HomeLayoutRules.PICKABLE - saved.hidden)) }
    // The bar once it was changed by hand; until then it follows the picks.
    var barText by rememberSaveable { mutableStateOf(HomeLayoutRules.encode(saved.bar).takeIf {
        !saved.isStandard && saved.bar != HomeLayoutRules.barFor(HomeLayoutRules.onHome(saved).toSet())
    }) }
    var changingBar by rememberSaveable { mutableStateOf(false) }
    val picked = HomeLayoutRules.decode(pickedText).toSet()
    val bar = barText?.let { text -> HomeLayoutRules.decode(text).filter { it in picked } } ?: HomeLayoutRules.barFor(picked)
    val next = { onContinue(if (onlySome) HomeLayoutRules.only(picked, bar) else HomeLayout()) }
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Column(Modifier.align(Alignment.Center).widthIn(max = 560.dp).fillMaxSize().padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                BackIcon(onBack)
                Text(stringResource(R.string.hl_first_title), style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.hl_first_text), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChoiceRow(false, onlySome, NuvoriIcons.Home, stringResource(R.string.hl_first_all),
                        stringResource(R.string.hl_first_all_text)) { onlySome = it }
                    ChoiceRow(true, onlySome, NuvoriIcons.Check, stringResource(R.string.hl_first_only),
                        stringResource(R.string.hl_first_only_text)) { onlySome = it }
                }
                if (onlySome) {
                    PlaceTiles(HomeLayoutRules.PICKABLE, picked) { place, on ->
                        pickedText = HomeLayoutRules.encode(if (on) picked + place else picked - place)
                    }
                    if (picked.isEmpty()) Text(stringResource(R.string.hl_first_pick_one), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else SettingsGroup(stringResource(R.string.hl_bar)) {
                        BarPreview(bar)
                        if (changingBar) BarEditor(bar, HomeLayoutRules.PICKABLE.filter { it in picked }) { barText = HomeLayoutRules.encode(it) }
                    }
                    if (picked.any { it.hasTab } && !changingBar) TextButton(onClick = { changingBar = true },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.hl_first_change_bar)) }
                }
            }
            Button(onClick = next, enabled = !onlySome || picked.isNotEmpty(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.welcome_continue))
            }
        }
    }
}
