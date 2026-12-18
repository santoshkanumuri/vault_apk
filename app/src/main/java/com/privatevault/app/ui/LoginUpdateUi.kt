package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.browserUpdateLinks
import com.privatevault.app.security.sameSiteSavedWebsite
import com.privatevault.app.security.websiteLabel

/**
 * The body of the autofill "Update saved password?" dialog. The replaced password stays in Previous passwords on
 * this phone (the database keeps it on every update). When the update also links [origin] to the login, because it
 * is saved for another page of the same site or as a bare host, the dialog names both before the user confirms.
 */
@Composable
internal fun LoginUpdateMessage(entry: VaultEntry, destination: String, origin: String?) {
    val links = remember(entry, origin) { origin != null && browserUpdateLinks(entry, origin) }
    val savedFor = remember(entry, origin) { origin?.let { sameSiteSavedWebsite(entry, it) }?.let(::websiteLabel) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // The question and where the old password goes. Groups, photos and the linked code don't change, so that line is cut.
        Text(stringResource(R.string.p2m_login_update_replace, entry.primaryValue, destination, entry.title))
        if (origin != null && links) {
            val here = websiteLabel(origin)
            Text(if (savedFor != null) stringResource(R.string.login_update_links_same_site, savedFor, here)
                else stringResource(R.string.login_update_links, here))
        }
    }
}
