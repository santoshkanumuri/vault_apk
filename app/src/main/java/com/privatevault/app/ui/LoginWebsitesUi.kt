package com.privatevault.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.AppWebsiteCheck
import com.privatevault.app.security.NewLinkedWebsite
import com.privatevault.app.security.androidPackage
import com.privatevault.app.security.linkedWebsites
import com.privatevault.app.security.newLinkedWebsite
import com.privatevault.app.security.websiteLabel
import com.privatevault.app.security.websiteToOpen
import com.privatevault.app.security.withLinkedWebsite
import com.privatevault.app.security.withoutLinkedWebsite

/*
 * PWD-2: the websites a login fills on. Its own website stays in the Website field; the linked websites ("Fill and
 * link" in the autofill picker, a password update on another page of the site, or Add a website here) were a
 * hidden grant until now. The detail page lists them with Open, the editor lists them with Remove and adds new
 * ones. Open hands an http or https address to the browser and nothing else.
 */

/** Lucide "external-link" (lucide 0.544.0, ISC), drawn like the [NuvoriIcons] glyphs. */
private val OpenWebsiteIcon by lazy { lucide("external-link") {
    path("M15 3h6v6")
    path("M10 14 21 3")
    path("M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6")
} }

/** Opens [website] in the browser through ACTION_VIEW, http and https only ([websiteToOpen]). False when it can't. */
internal fun openWebsite(context: Context, website: String): Boolean {
    val address = websiteToOpen(website) ?: return false
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)
    return runCatching { context.startActivity(intent) }.isSuccess
}

/** "Open website" in a login's actions menu: opens its own website. Nothing when that isn't a web address. */
@Composable
internal fun OpenWebsiteMenuItem(entry: VaultEntry, viewModel: VaultViewModel, onDone: () -> Unit) {
    if (entry.type != EntryType.PASSWORD || websiteToOpen(entry.tertiaryValue) == null) return
    val context = LocalContext.current
    val failed = stringResource(R.string.linked_websites_cannot_open)
    DropdownMenuItem(text = { Text(stringResource(R.string.linked_websites_open_website)) },
        onClick = { onDone(); if (!openWebsite(context, entry.tertiaryValue)) viewModel.notify(failed, StatusKind.WARNING) },
        leadingIcon = { Icon(OpenWebsiteIcon, null, Modifier.size(18.dp)) })
}

/**
 * Login detail: "Also fills on", the linked websites with Open each. Nothing when the login has none.
 * [sectionTitle] draws the detail page's own section heading.
 */
internal fun LazyListScope.linkedWebsiteItems(entry: VaultEntry, viewModel: VaultViewModel, sectionTitle: @Composable (String) -> Unit) {
    if (entry.type != EntryType.PASSWORD) return
    // A login saved for an Android app: offer the app's own website ([AppWebsiteSuggestion]).
    androidPackage(entry.tertiaryValue)?.let { packageName ->
        item(key = "app-website-suggestion") { AppWebsiteSuggestion(entry, packageName, viewModel, sectionTitle) }
    }
    val websites = linkedWebsites(entry.autofillOrigins)
    if (websites.isEmpty()) return
    item(key = "linked-websites-title") {
        // What the list means, and how to change it, is behind (i).
        val title = stringResource(R.string.linked_websites_also_fills_on)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { sectionTitle(title) }
            InfoButton(SettingsInfo(title, stringResource(R.string.linked_websites_detail_hint)))
        }
    }
    item(key = "linked-websites") {
        val context = LocalContext.current
        val failed = stringResource(R.string.linked_websites_cannot_open)
        WebsiteList(websites) { website ->
            if (websiteToOpen(website) != null) IconButton(onClick = {
                if (!openWebsite(context, website)) viewModel.notify(failed, StatusKind.WARNING)
            }, modifier = Modifier.size(48.dp)) {
                Icon(OpenWebsiteIcon, contentDescription = stringResource(R.string.linked_websites_open_named, websiteLabel(website)),
                    modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * Login editor: "Also fills on" with Remove on each linked website, and Add a website. [website] is the editor's
 * Website field and [autofillOrigins] its linked websites as stored; [onChange] receives the new stored text,
 * which the editor saves with the login. Lines it doesn't touch stay exactly as they were.
 */
@Composable
internal fun LinkedWebsitesEditor(website: String, autofillOrigins: String, onChange: (String) -> Unit) {
    val websites = remember(autofillOrigins) { linkedWebsites(autofillOrigins) }
    var adding by remember { mutableStateOf(false) }
    // One card: the linked websites, each with Remove, then Add a website as its last row.
    val addTitle = stringResource(R.string.linked_websites_add)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (websites.isNotEmpty()) Text(stringResource(R.string.linked_websites_also_fills_on), style = MaterialTheme.typography.labelLarge)
        HairlineCard(Modifier.fillMaxWidth()) {
            Column {
                WebsiteRows(websites) { linked ->
                    IconButton(onClick = { onChange(withoutLinkedWebsite(autofillOrigins, linked)) }, modifier = Modifier.size(48.dp)) {
                        Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.linked_websites_remove_named, websiteLabel(linked)),
                            modifier = Modifier.size(20.dp))
                    }
                }
                if (websites.isNotEmpty()) HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
                SettingsRow(addTitle, { adding = true }, icon = NuvoriIcons.Add,
                    supporting = stringResource(R.string.sc_linked_websites_editor), end = RowEnd.Action,
                    info = SettingsInfo(addTitle, stringResource(R.string.linked_websites_editor_hint)))
            }
        }
    }
    if (adding) AddLinkedWebsiteDialog(website, autofillOrigins, onDismiss = { adding = false }) { origin ->
        onChange(withLinkedWebsite(autofillOrigins, origin))
        adding = false
    }
}

/**
 * "Also use on" for a login saved for an Android app ("android://…@com.hulu.plus/"): when the app's website lists the
 * app as its own ([AppWebsiteCheck], one request when the page opens), Link adds that website so the login fills
 * there too. Nothing changes until Link. A website already linked, or its "www." twin, offers nothing.
 */
@Composable
private fun AppWebsiteSuggestion(entry: VaultEntry, packageName: String, viewModel: VaultViewModel,
    sectionTitle: @Composable (String) -> Unit) {
    val origin by produceState<String?>(null, packageName) { value = AppWebsiteCheck.confirmedWebsite(packageName) }
    val found = origin ?: return
    val host = websiteLabel(found)
    val twin = if (host.startsWith("www.")) host.removePrefix("www.") else "www.$host"
    if (linkedWebsites(entry.autofillOrigins).any { websiteLabel(it) == host || websiteLabel(it) == twin }) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        sectionTitle(stringResource(R.string.app_logins_also_use_on))
        HairlineCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(host, style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.app_logins_suggest_note, host), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val linkLabel = stringResource(R.string.app_logins_link_named, host)
                OutlinedButton(onClick = { viewModel.linkAppWebsite(entry, found) },
                    modifier = Modifier.semantics { contentDescription = linkLabel }) { Text(stringResource(R.string.app_logins_link)) }
            }
        }
    }
}

/** Websites in one flat card, each with its [action]. Hosts are never cut short: the end names the site. */
@Composable
private fun WebsiteList(websites: List<String>, action: @Composable (String) -> Unit) {
    HairlineCard(Modifier.fillMaxWidth()) {
        Column { WebsiteRows(websites, action) }
    }
}

/** The rows of a [WebsiteList], with a line between them. */
@Composable
private fun WebsiteRows(websites: List<String>, action: @Composable (String) -> Unit) {
    websites.forEachIndexed { index, website ->
        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(websiteLabel(website), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            action(website)
        }
    }
}

/** Adding a website lets this login fill there, so the dialog shows the exact https origin before Add. */
@Composable
private fun AddLinkedWebsiteDialog(website: String, autofillOrigins: String, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val check = remember(input, website, autofillOrigins) { newLinkedWebsite(input, website, autofillOrigins) }
    val ready = check as? NewLinkedWebsite.Ready
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.linked_websites_add_title)) },
        text = {
            val helper = when (check) {
                null -> null
                is NewLinkedWebsite.Ready -> stringResource(R.string.linked_websites_add_ready, check.origin)
                NewLinkedWebsite.NotHttps -> stringResource(R.string.linked_websites_add_not_https)
                NewLinkedWebsite.MainWebsite -> stringResource(R.string.linked_websites_add_main)
                NewLinkedWebsite.AlreadyLinked -> stringResource(R.string.linked_websites_add_already)
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.sc_linked_websites_add_text))
                OutlinedTextField(input, { input = it.take(2048) }, label = { Text(stringResource(R.string.linked_websites_add_field)) },
                    placeholder = { Text(stringResource(R.string.linked_websites_add_placeholder)) }, singleLine = true,
                    isError = check != null && ready == null,
                    supportingText = if (helper != null) { { Text(helper) } } else null,
                    keyboardOptions = KeyboardOptions(autoCorrect = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { ready?.let { onAdd(it.origin) } }),
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = ready != null, onClick = { ready?.let { onAdd(it.origin) } }) {
            Text(stringResource(R.string.linked_websites_add_confirm))
        } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
