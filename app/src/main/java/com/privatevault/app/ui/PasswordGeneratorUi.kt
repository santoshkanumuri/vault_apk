@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.privatevault.app

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.privatevault.app.security.GeneratorMode
import com.privatevault.app.security.GeneratorSettings
import com.privatevault.app.security.GeneratorSettingsStore
import com.privatevault.app.security.PasswordGenerator
import com.privatevault.app.security.SymbolSets
import kotlin.math.roundToInt

private val separatorLabels = listOf("-" to "Hyphen", "." to "Period", "_" to "Underscore", " " to "Space")

/** Lucide "wand-sparkles" (ISC), drawn like the [NuvoriIcons] glyphs: Generate in the password field. */
internal val GeneratePasswordIcon by lazy { lucide("wand-sparkles") {
    path("m21.64 3.64-1.28-1.28a1.21 1.21 0 0 0-1.72 0L2.36 18.64a1.21 1.21 0 0 0 0 1.72l1.28 1.28a1.2 1.2 0 0 0 1.72 0L21.64 5.36a1.2 1.2 0 0 0 0-1.72")
    path("m14 7 3 3")
    path("M5 6v4")
    path("M19 14v4")
    path("M10 2v2")
    path("M7 8H3")
    path("M21 16h-4")
    path("M11 3H9")
} }

/** Display only: lets a long passphrase wrap after a separator instead of inside a word. */
private fun breakable(value: String, settings: GeneratorSettings): String =
    if (settings.mode == GeneratorMode.PASSPHRASE) value.replace(settings.separator, settings.separator + "\u200B") else value

/**
 * The generator as a bottom sheet: the result and Use at the top, the options below as rows (a type choice, sliders,
 * switches). The settings are saved on this device when the user picks the result, so the next one-tap generation
 * (for example during autofill) uses them. Swiping the sheet away, Back or Close changes nothing.
 */
@Composable
internal fun PasswordGeneratorDialog(onDismiss: () -> Unit, onUse: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { GeneratorSettingsStore(context) }
    var settings by remember { mutableStateOf(store.read()) }
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }
    val wordListError = stringResource(R.string.p2e_generator_word_list_error)
    LaunchedEffect(settings, round) {
        runCatching { PasswordGenerator.generate(context, settings) }
            .onSuccess { value = it; error = null }
            .onFailure { value = ""; error = wordListError }
    }
    fun change(next: GeneratorSettings) { settings = next.normalized() }
    val passphrase = settings.mode == GeneratorMode.PASSPHRASE
    val noun = if (passphrase) "passphrase" else "password"
    val bits = PasswordGenerator.entropyBits(settings)
    val setsOn = listOf(settings.uppercase, settings.lowercase, settings.digits, settings.symbols).count { it }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = NuvoriShapes.Sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().testTag("passwordGenerator").verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.generate_a_password), Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = onDismiss) { Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.close)) }
            }
            // The result, a new one, and how strong it is.
            Surface(shape = NuvoriShapes.Card, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 14.dp, end = 4.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(breakable(value, settings).ifEmpty { "…" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp).semantics {
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = "Generated $noun: $value"
                        })
                    IconButton(onClick = { round++ }, enabled = error == null) { Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.new_generated, noun.toString())) }
                }
            }
            Text(stringResource(R.string.about_bits_of_randomness, (PasswordGenerator.strengthLabel(bits)).toString(), bits.toString()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp)) }
            // The one main action, right under the result.
            SettingsPrimaryButton(stringResource(R.string.use, noun.toString()), { store.save(settings); onUse(value) },
                icon = NuvoriIcons.Check, enabled = value.isNotEmpty())
            // Kept in view: the new password isn't on the website until it's changed there too.
            SettingsNote(stringResource(R.string.sc_generator_note))

            SettingsGroup(stringResource(R.string.p2e_generator_options)) {
                SettingsChoiceRow(stringResource(R.string.p2e_generator_type), settings.mode, listOf(
                    SettingsChoice(GeneratorMode.PASSWORD, stringResource(R.string.password)),
                    SettingsChoice(GeneratorMode.PASSPHRASE, stringResource(R.string.passphrase)),
                ), onSelect = { change(settings.copy(mode = it)) })
                SettingsRowDivider(inset = false)
                if (!passphrase) {
                    CountSlider(stringResource(R.string.length), settings.length, PasswordGenerator.LENGTH_RANGE) { change(settings.copy(length = it)) }
                    SettingsRowDivider(inset = false)
                    SettingsToggleRow(stringResource(R.string.uppercase), settings.uppercase, { change(settings.copy(uppercase = it)) },
                        supporting = "A–Z", enabled = !(settings.uppercase && setsOn == 1))
                    SettingsRowDivider(inset = false)
                    SettingsToggleRow(stringResource(R.string.lowercase), settings.lowercase, { change(settings.copy(lowercase = it)) },
                        supporting = "a–z", enabled = !(settings.lowercase && setsOn == 1))
                    SettingsRowDivider(inset = false)
                    SettingsToggleRow(stringResource(R.string.numbers), settings.digits, { change(settings.copy(digits = it)) },
                        supporting = "0–9", enabled = !(settings.digits && setsOn == 1))
                    SettingsRowDivider(inset = false)
                    SettingsToggleRow(stringResource(R.string.symbols), settings.symbols, { change(settings.copy(symbols = it)) },
                        supporting = SymbolSets.spaced(settings.symbolSet), enabled = !(settings.symbols && setsOn == 1))
                    SettingsRowDivider(inset = false)
                    SettingsToggleRow(stringResource(R.string.avoid_similar_characters), settings.avoidSimilar,
                        { change(settings.copy(avoidSimilar = it)) }, supporting = stringResource(R.string.leaves_out_l_i_o_0_and_1))
                } else {
                    CountSlider(stringResource(R.string.words), settings.words, PasswordGenerator.WORDS_RANGE) { change(settings.copy(words = it)) }
                    SettingsRowDivider(inset = false)
                    SettingsChoiceRow(stringResource(R.string.separator), settings.separator,
                        separatorLabels.map { (separator, label) -> SettingsChoice(separator, label) },
                        onSelect = { change(settings.copy(separator = it)) })
                    SettingsRowDivider(inset = false)
                    SettingsToggleRow(stringResource(R.string.capitalize_words), settings.capitalize, { change(settings.copy(capitalize = it)) })
                    SettingsRowDivider(inset = false)
                    SettingsToggleRow(stringResource(R.string.include_a_number), settings.includeNumber, { change(settings.copy(includeNumber = it)) },
                        supporting = stringResource(R.string.many_websites_ask_for_one))
                }
            }
            if (!passphrase) SettingsGroup(stringResource(R.string.symbols)) {
                GeneratorSymbolOptions(settings, ::change)
            }
        }
    }
}

/** A number picked with a slider, as a row of a [SettingsGroup]: the label and value, the slider under them. */
@Composable
private fun CountSlider(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text("$value", style = MaterialTheme.typography.labelLarge)
        }
        Slider(value = value.toFloat(), onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(), steps = range.last - range.first - 1,
            modifier = Modifier.semantics { contentDescription = "$label: $value" })
    }
}
