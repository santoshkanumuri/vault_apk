package com.privatevault.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.security.GeneratorRules
import com.privatevault.app.security.GeneratorSettings
import com.privatevault.app.security.SymbolSets

/**
 * Password mode of the generator, as rows of its Symbols group: which symbols to use (a preset or the user's own set)
 * and at least how many digits and symbols. "None" is the Symbols switch turned off, so the two always agree.
 * The same options as Nuvori for Windows (components/GeneratorRuleOptions.tsx).
 */
@Composable
internal fun GeneratorSymbolOptions(settings: GeneratorSettings, onChange: (GeneratorSettings) -> Unit) {
    // What the user typed. Only a text with at least one symbol changes the settings, so clearing the field to
    // retype it doesn't switch symbols off.
    var draft by remember { mutableStateOf(settings.symbolSet) }
    LaunchedEffect(settings.symbolSet) { if (SymbolSets.normalize(draft) != settings.symbolSet) draft = settings.symbolSet }
    val preset = SymbolSets.presetOf(settings.symbolSet, settings.symbols)
    val onlySymbols = settings.symbols && !settings.uppercase && !settings.lowercase && !settings.digits
    fun use(set: String) { draft = set; onChange(settings.copy(symbols = true, symbolSet = set)) }

    // A set the user typed shows as "Custom" (not one of the choices); picking a preset replaces it.
    val allLabel = stringResource(R.string.generator_symbols_all)
    val safeLabel = stringResource(R.string.generator_symbols_safe)
    val noneLabel = stringResource(R.string.generator_symbols_none)
    val presets = listOfNotNull(SettingsChoice("all", allLabel), SettingsChoice("safe", safeLabel),
        // With every other set off, symbols are the last set and stay on, as the Symbols switch does.
        if (onlySymbols) null else SettingsChoice("none", noneLabel))
    SettingsChoiceRow(stringResource(R.string.generator_symbols_to_use), preset, presets, onSelect = { chosen ->
        when (chosen) {
            "all" -> use(SymbolSets.ALL)
            "safe" -> use(SymbolSets.SAFE)
            "none" -> onChange(settings.copy(symbols = false))
        }
    })
    if (settings.symbols) {
        SettingsRowDivider(inset = false)
        val typed = SymbolSets.normalize(draft)
        OutlinedTextField(draft, { text ->
            draft = text
            SymbolSets.normalize(text).takeIf(String::isNotEmpty)?.let { onChange(settings.copy(symbols = true, symbolSet = it)) }
        }, label = { Text(stringResource(R.string.generator_symbols_field)) },
            supportingText = { Text(stringResource(if (typed.isEmpty()) R.string.generator_symbols_empty else R.string.generator_symbols_hint)) },
            isError = typed.isEmpty(), singleLine = true, textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
            shape = NuvoriShapes.Control,
            keyboardOptions = KeyboardOptions(autoCorrect = false, keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
    }
    // The "at least" counts can grow until the required characters fill the length.
    val room = settings.requiredCount < settings.length
    if (settings.digits) {
        SettingsRowDivider(inset = false)
        MinimumCount(stringResource(R.string.generator_minimum_numbers), settings.minDigits,
            stringResource(R.string.generator_fewer_numbers), stringResource(R.string.generator_more_numbers),
            canAdd = room && settings.minDigits < GeneratorRules.MINIMUM_RANGE.last) { onChange(settings.copy(minDigits = it)) }
    }
    if (settings.symbols) {
        SettingsRowDivider(inset = false)
        MinimumCount(stringResource(R.string.generator_minimum_symbols), settings.minSymbols,
            stringResource(R.string.generator_fewer_symbols), stringResource(R.string.generator_more_symbols),
            canAdd = room && settings.minSymbols < GeneratorRules.MINIMUM_RANGE.last) { onChange(settings.copy(minSymbols = it)) }
    }
}

/** "At least N": a row with fewer and more buttons around the number. */
@Composable
private fun MinimumCount(label: String, value: Int, fewer: String, more: String, canAdd: Boolean, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange(value - 1) }, enabled = value > GeneratorRules.MINIMUM_RANGE.first) {
            Icon(Icons.Outlined.Remove, contentDescription = fewer)
        }
        val spoken = stringResource(R.string.generator_minimum_value, label, value)
        Text("$value", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 24.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = spoken
            })
        IconButton(onClick = { onChange(value + 1) }, enabled = canAdd) {
            Icon(Icons.Outlined.Add, contentDescription = more)
        }
    }
}

/**
 * Autofill: a saved password is longer than the field it would go into. The field keeps only its first [fieldLimit]
 * characters, so the user decides whether to fill it anyway.
 */
@Composable
internal fun LongPasswordDialog(account: String, passwordLength: Int, fieldLimit: Int, busy: Boolean, onFill: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text(stringResource(R.string.generator_long_password_title)) },
        text = { Text(stringResource(R.string.sc_generator_long_password, fieldLimit, account, passwordLength)) },
        confirmButton = { Button(enabled = !busy, onClick = onFill) { Text(stringResource(R.string.generator_fill_anyway)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
