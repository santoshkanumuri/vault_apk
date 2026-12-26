package com.privatevault.app.autofill

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.autofill.Dataset
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.view.autofill.AutofillValue
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.RemoteViews
import com.privatevault.app.MainActivity
import com.privatevault.app.R
import com.privatevault.app.VaultCodesActivity
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.UsageSnapshot
import com.privatevault.app.security.authorizedPasswordSuggestions
import com.privatevault.app.security.loginSuggestionLabel
import com.privatevault.app.security.mostUsedLogins

/**
 * [passkeyLogins]: ids of the logins with a passkey for the same account ("passkey_mark"). Their chip and row say so.
 * [usage]: logins this device fills most come first, and a login that earns "Most used" ([mostUsedLogins], chosen from
 * every saved login, so a login alone for its site can earn it) ends in a small orange flame (`ic_most_used`) in place
 * of the words "Most used", which took half the chip. Its description still says "Most used".
 * Each login's chip and row start with its avatar ([LoginAvatarIcons]: the site's logo, else its tinted letter) in place
 * of the Nuvori mark; the "Choose another login" row keeps the mark, as the locked "Unlock to fill" chip does.
 */
@Suppress("DEPRECATION")
internal fun passwordSuggestions(context: Context, request: LoginFillRequest, entries: List<VaultEntry>,
    inlineRequest: InlineSuggestionsRequest?, passkeyLogins: Set<String> = emptySet(),
    usage: UsageSnapshot = UsageSnapshot.EMPTY, reminder: com.privatevault.app.data.SignInMethod? = null): FillResponse {
    val mostUsedIds = mostUsedLogins(entries, usage)
    val matches = authorizedPasswordSuggestions(entries, request.packageName, request.identity, request.origin, usage,
        mostUsedIds, passkeyLogins)
    // Reserve a place for the picker and keep the Binder response bounded.
    val slots = if (Build.VERSION.SDK_INT >= 30 && inlineRequest != null)
        inlineRequest.maxSuggestionCount.coerceIn(1, 9) else 9
    val attribution = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
        .setAction("vault.autofill.attribution"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun menu(title: String, subtitle: String, description: String, mostUsed: Boolean = false,
        avatar: android.graphics.drawable.Icon? = null) = RemoteViews(context.packageName, R.layout.autofill_suggestion).apply {
        avatar?.let { setImageViewIcon(R.id.autofill_suggestion_icon, it) }
        setTextViewText(R.id.autofill_suggestion_title, title)
        setTextViewText(R.id.autofill_suggestion_subtitle, subtitle)
        setContentDescription(R.id.autofill_suggestion_root, description)
        if (mostUsed) setViewVisibility(R.id.autofill_suggestion_mark, android.view.View.VISIBLE)
    }
    fun inline(position: Int, title: String, subtitle: String, description: String, passkey: Boolean = false,
        mostUsed: Boolean = false, avatar: android.graphics.drawable.Icon? = null): InlinePresentation? {
        if (Build.VERSION.SDK_INT < 30 || inlineRequest == null) return null
        return runCatching {
            val specs = inlineRequest.inlinePresentationSpecs
            val spec = specs.getOrNull(position) ?: specs.lastOrNull() ?: return null
            if (!androidx.autofill.inline.UiVersions.getVersions(spec.style)
                    .contains(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)) return null
            val builder = androidx.autofill.inline.v1.InlineSuggestionUi.newContentBuilder(attribution)
                .setTitle(title).setSubtitle(subtitle)
                .setStartIcon(avatar ?: android.graphics.drawable.Icon.createWithResource(context, R.mipmap.ic_launcher))
                .setContentDescription(description)
            // One end icon fits: the flame wins and the subtitle says "Passkey" instead (see the caller), so neither
            // mark hides the other. The most used login also comes first in the strip.
            if (mostUsed) builder.setEndIcon(android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_most_used))
            else if (passkey) builder.setEndIcon(android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_passkey))
            val content: androidx.autofill.inline.UiVersions.Content = builder.build()
            InlinePresentation(content.slice, spec, false)
        }.getOrNull()
    }
    val response = FillResponse.Builder()
    // A sign-in reminder (the provider's mark with a sign-in badge and the account, SignInReminders) takes one place after the logins.
    val visible = matches.take((slots - 1 - (if (reminder != null) 1 else 0)).coerceAtLeast(0))
    // Logos the phone already holds; drawn once per site, and only for the logins this strip shows.
    val avatars = runCatching { LoginAvatarIcons.forLogins(context, visible) }.getOrDefault(emptyMap())
    // Chosen from every saved login, as on the Passwords page, not only from this strip.
    visible.forEachIndexed { index, entry ->
        val label = loginSuggestionLabel(entry)
        val passkey = entry.id in passkeyLogins
        val mostUsed = entry.id in mostUsedIds
        val description = label.contentDescription + (if (mostUsed) ". Most used" else "") + (if (passkey) ". Passkey saved" else "")
        val avatar = avatars[entry.id]
        val menu = menu(label.title, listOfNotNull(label.subtitle, "Passkey".takeIf { passkey }).joinToString(" · "),
            description, mostUsed, avatar)
        // The chip's end icon is the flame then, so its subtitle names the passkey.
        val inlineSubtitle = if (passkey && mostUsed) "${entry.title} · Passkey" else entry.title
        val inline = inline(index, label.title, inlineSubtitle, description, passkey, mostUsed, avatar)
        val dataset = Dataset.Builder(menu).setId(entry.id)
        request.username?.let { dataset.presentField(it, AutofillValue.forText(entry.primaryValue), menu, inline) }
        request.password?.let { dataset.presentField(it, AutofillValue.forText(entry.secondaryValue), menu, inline) }
        response.addDataset(dataset.build())
    }
    reminder?.let { SignInReminders.dataset(context, request, it, inlineRequest, visible.size, attribution) }?.let(response::addDataset)
    val token = PendingLoginFills.put(request)
    try {
        val picker = PendingIntent.getActivity(context, 0, Intent(context, VaultCodesActivity::class.java)
            .setAction("vault.autofill.picker.$token").putExtra("login_fill_token", token).putExtra(CHOOSE_LOGIN, true),
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE)
        val title = "Choose another login"
        val description = "Choose another login in Nuvori's account picker"
        // Shown before unlock, so it names the action rather than any saved account.
        val menu = menu(title, "Search all saved logins", description)
        val inline = inline(visible.size + if (reminder != null) 1 else 0, title, "Nuvori", description)
        val dataset = Dataset.Builder(menu).setId(PICKER_DATASET_ID).setAuthentication(picker.intentSender)
        listOfNotNull(request.username, request.password).forEach { dataset.presentField(it, null, menu, inline) }
        response.addDataset(dataset.build())
        // This answer replaces the one before it: keep a username step's delayed save, or the next page saves no account.
        (request.saveInfo() ?: request.delayedUsernameSave())?.let(response::setSaveInfo)
        // Also stamps where and when this strip was built, so a code screen next can offer the picked login's code.
        response.setClientState(request.suggestionClientState(android.os.SystemClock.elapsedRealtime()))
        return response.build()
    } catch (failure: Exception) {
        PendingLoginFills.remove(token)
        throw failure
    }
}
