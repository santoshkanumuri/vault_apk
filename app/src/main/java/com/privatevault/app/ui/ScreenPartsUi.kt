package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/*
 * Small pieces shared by the screens outside Settings (lock, forgot password, setup): a fold-away row for text that
 * helps but isn't needed to act, and a line of text with an (i) beside it.
 */

/**
 * A 48 dp row that opens and closes [content] under it. [danger] colours the title red, for a section that
 * explains a destructive step (its text stays one tap away and is never hidden behind (i)).
 */
@Composable
internal fun ExpandableSection(title: String, modifier: Modifier = Modifier, danger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val state = stringResource(if (open) R.string.sc_expanded else R.string.sc_collapsed)
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .tappable(onClickLabel = stringResource(if (open) R.string.sc_hide else R.string.sc_show), pressedScale = .99f) { open = !open }
            .semantics { stateDescription = state }
            .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified)
            Icon(if (open) NuvoriIcons.ChevronUp else NuvoriIcons.ChevronDown, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        FoldBody(open, reduceMotion) { content() }
    }
}

/** A short line of supporting text with an (i) at its end for the rest. */
@Composable
internal fun TextWithInfo(text: String, info: SettingsInfo, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        InfoButton(info)
    }
}
