package com.privatevault.app.autofill

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.service.autofill.*
import android.view.autofill.AutofillId
import com.privatevault.app.VaultCodesActivity
import com.privatevault.app.security.appSigningIdentity
import com.privatevault.app.security.httpsOrigin
import com.privatevault.app.security.trustedBrowser
import com.privatevault.app.security.VaultKeyManager
import java.util.UUID

/**
 * [embeddedSite] is the https site an app's WebView claims to show. A picker hint only: it never authorizes a fill,
 * never feeds keyboard suggestions or same-site fills, and is never stored as a link. [origin] stays null for apps.
 */
/**
 * [unverified]: Nuvori could not confirm the site (a browser it does not recognize, a non-https page, or a WebView with
 * frames or several sites). The picker lists nothing until the user searches, fills a login only after the user
 * confirms it for this app, never links a login here and never offers a card ([pickerBrowsing], review M-01).
 */
internal data class LoginFillRequest(val packageName: String, val identity: String,
    val username: AutofillId?, val password: AutofillId?, val otp: AutofillId?, val expiresAt: Long, val origin: String? = null,
    val newPasswords: List<AutofillId> = emptyList(), val embeddedWebView: Boolean = false,
    val previousUsername: AutofillId? = null, val pinPassword: Boolean = false, val embeddedSite: String? = null,
    val unverified: Boolean = false,
    /** The user was in the username or email field and it was empty: a sign-in reminder may fill its account there. */
    val usernameFocusedEmpty: Boolean = false)

private const val SAVE_USERNAME_ID = "save_username_id"
private const val SAVE_ORIGIN = "save_origin"
private const val SAVE_PACKAGE = "save_package"
private const val SAVE_IDENTITY = "save_identity"
/** Marks a node in or under a non-https document while a save reads values. Never equal to an https origin. */
private const val UNTRUSTED_ORIGIN = "untrusted:"

internal fun LoginFillRequest.saveClientState(): Bundle? {
    val id = username ?: previousUsername ?: return null
    val website = origin ?: return null
    return Bundle().apply {
        putParcelable(SAVE_USERNAME_ID, id)
        putString(SAVE_ORIGIN, website)
        putString(SAVE_PACKAGE, packageName)
        putString(SAVE_IDENTITY, identity)
    }
}

private const val SUGGESTED_PACKAGE = "suggested_package"
private const val SUGGESTED_IDENTITY = "suggested_identity"
private const val SUGGESTED_ORIGIN = "suggested_origin"
private const val SUGGESTED_EMBEDDED = "suggested_embedded"
private const val SUGGESTED_AT = "suggested_at"
private const val SUGGESTED_PROCESS = "suggested_process"

/**
 * Client state of a keyboard-suggestion response: the save state plus where and when its datasets were built. Android
 * hands it back with the dataset the user picks, so the next code screen can offer that login's code. No account data.
 */
internal fun LoginFillRequest.suggestionClientState(now: Long): Bundle = (saveClientState() ?: Bundle()).apply {
    val stamp = KeyboardSuggestionStamp(packageName, identity, origin, embeddedWebView, now)
    putString(SUGGESTED_PACKAGE, stamp.packageName)
    putString(SUGGESTED_IDENTITY, stamp.identity)
    stamp.origin?.let { putString(SUGGESTED_ORIGIN, it) }
    putBoolean(SUGGESTED_EMBEDDED, stamp.embeddedWebView)
    putLong(SUGGESTED_AT, stamp.at)
    putString(SUGGESTED_PROCESS, stamp.process)
}

private fun Bundle.suggestionStamp(): KeyboardSuggestionStamp? {
    if (!containsKey(SUGGESTED_AT)) return null
    return KeyboardSuggestionStamp(getString(SUGGESTED_PACKAGE) ?: return null, getString(SUGGESTED_IDENTITY) ?: return null,
        getString(SUGGESTED_ORIGIN), getBoolean(SUGGESTED_EMBEDDED), getLong(SUGGESTED_AT), getString(SUGGESTED_PROCESS) ?: return null)
}

@Suppress("DEPRECATION")
internal fun Bundle.previousUsernameFor(packageName: String, identity: String, origin: String?): AutofillId? {
    if (origin == null || getString(SAVE_ORIGIN) != origin || getString(SAVE_PACKAGE) != packageName ||
        getString(SAVE_IDENTITY) != identity) return null
    return if (Build.VERSION.SDK_INT >= 33) getParcelable(SAVE_USERNAME_ID, AutofillId::class.java)
        else getParcelable(SAVE_USERNAME_ID)
}

internal fun LoginFillRequest.saveInfo(): SaveInfo? {
    // A form without an account field still saves its password; the review screen asks which account it belongs to,
    // or offers to update a login of this site or app. In a browser that is a password page whose account step Nuvori
    // did not see (the site remembered the account, say), as the Windows extension saves it. Android shows the save
    // prompt only when the password differs from the one Nuvori filled. Which fields are required: [loginSavePlan].
    val plan = loginSavePlan(username, previousUsername, password, newPasswords, otp, pinPassword) ?: return null
    val type = if (plan.withUsername) SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD
        else SaveInfo.SAVE_DATA_TYPE_PASSWORD
    // Saved once every watched field is gone too: a single-activity app or a web page that moves on after a sign-up
    // without finishing the activity would otherwise never be asked.
    return SaveInfo.Builder(type, plan.required.toTypedArray()).apply {
        if (plan.optional.isNotEmpty()) setOptionalIds(plan.optional.toTypedArray())
    }.setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE).build()
}

/** An app's own sign-up or change-password screen: offered for saving only ([appNewPasswordForm]). */
internal val LoginFillRequest.appNewPasswordScreen: Boolean get() = appNewPasswordForm(origin, newPasswords)

internal fun LoginFillRequest.delayedUsernameSave(): SaveInfo? =
    if (origin != null && username != null && password == null && newPasswords.isEmpty() && otp == null)
        SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_USERNAME, arrayOf(username))
            .setFlags(SaveInfo.FLAG_DELAY_SAVE).build() else null

/** Only field IDs and verified destination identity. No form contents or vault data. */
internal object PendingLoginFills {
    private val requests = mutableMapOf<String, LoginFillRequest>()
    @Synchronized fun put(request: LoginFillRequest): String {
        requests.entries.removeAll { it.value.expiresAt <= SystemClock.elapsedRealtime() }
        if (requests.size >= 8) requests.remove(requests.keys.first())
        return UUID.randomUUID().toString().also { requests[it] = request }
    }
    @Synchronized fun take(token: String?): LoginFillRequest? = requests.remove(token)?.takeIf { it.expiresAt > SystemClock.elapsedRealtime() }
    @Synchronized fun remove(token: String) { requests.remove(token) }
}

/**
 * A contact form waiting for the profile picker: field ids and kinds plus the verified destination ([origin] only for a
 * trusted browser). No profile values and no form contents.
 */
internal data class ProfileFillRequest(val packageName: String, val identity: String, val origin: String?,
    val fields: Map<AutofillId, ProfileField>, val expiresAt: Long, val embeddedWebView: Boolean = false,
    /** State, country and birth date drop-downs: their entries, to pick the one matching the saved address. */
    val options: Map<AutofillId, List<String>> = emptyMap(),
    /** How each whole-birth-date field takes a date ([ProfileForm.formats]). Never a value. */
    val formats: Map<AutofillId, String> = emptyMap())

/** One-use tokens: at most [capacity] waiting requests (oldest dropped first), each taken once and only before it expires. */
internal open class PendingProfileRequests(private val capacity: Int = 8) {
    private val requests = LinkedHashMap<String, ProfileFillRequest>()
    @Synchronized fun put(request: ProfileFillRequest, now: Long = SystemClock.elapsedRealtime()): String {
        requests.entries.removeAll { it.value.expiresAt <= now }
        while (requests.size >= capacity) requests.remove(requests.keys.first())
        return UUID.randomUUID().toString().also { requests[it] = request }
    }
    @Synchronized fun take(token: String?, now: Long = SystemClock.elapsedRealtime()): ProfileFillRequest? =
        token?.let(requests::remove)?.takeIf { it.expiresAt > now }
    @Synchronized fun remove(token: String) { requests.remove(token) }
    @Synchronized fun size(): Int = requests.size
}

internal object PendingProfileFills : PendingProfileRequests()

internal data class NativeLoginFields(val username: AutofillId?, val password: AutofillId?, val otp: AutofillId?, val origin: String? = null,
    val newPasswords: List<AutofillId> = emptyList(), val embeddedWebView: Boolean = false, val pinPassword: Boolean = false,
    val usernameGuessed: Boolean = false, val embeddedSite: String? = null)

/** Thin adapter: the rules live in [classifyLoginForm], which runs on plain nodes so it can be unit tested. */
internal fun nativeLoginFields(structure: AssistStructure, browser: Boolean = false, lenient: Boolean = false): NativeLoginFields? {
    val tree = formTree(structure) ?: return null
    val form = classifyLoginForm(tree.roots, browser, lenient) ?: return null
    return NativeLoginFields(form.username?.let { tree.ids[it] }, form.password?.let { tree.ids[it] },
        form.otp?.let { tree.ids[it] }, form.origin, form.newPasswords.map { tree.ids[it] }, form.embeddedWebView, form.pinPassword, form.usernameGuessed,
        form.embeddedSite)
}

/** The field the user is in, as the structure reports it, or null when none is marked focused. */
internal fun focusedAutofillId(structure: AssistStructure): AutofillId? {
    var count = 0
    fun find(node: AssistStructure.ViewNode, depth: Int): AutofillId? {
        if (++count > 2000 || depth > 40) return null
        if (node.isFocused && node.autofillId != null && node.autofillType != android.view.View.AUTOFILL_TYPE_NONE) return node.autofillId
        for (index in 0 until node.childCount) find(node.getChildAt(index), depth + 1)?.let { return it }
        return null
    }
    for (index in 0 until structure.windowNodeCount) find(structure.getWindowNodeAt(index).rootViewNode, 0)?.let { return it }
    return null
}

/**
 * The page a browser shows, as its first node with a web address reports it, for [SignInUnlock.leave] only: a card or
 * address form names no login origin, and an http page is never the sign-in's own site. Null when no node names one.
 */
internal fun reportedPage(structure: AssistStructure): String? {
    var count = 0
    fun find(node: AssistStructure.ViewNode, depth: Int): String? {
        if (++count > 2000 || depth > 40) return null
        node.webDomain?.takeIf { it.isNotBlank() }?.let { return "${node.webScheme ?: "unknown"}://$it" }
        for (index in 0 until node.childCount) find(node.getChildAt(index), depth + 1)?.let { return it }
        return null
    }
    for (index in 0 until structure.windowNodeCount) find(structure.getWindowNodeAt(index).rootViewNode, 0)?.let { return it }
    return null
}

/** The text of the field [id] as the structure reports it, or null when it has none or is not found. */
internal fun autofillTextOf(structure: AssistStructure, id: AutofillId): CharSequence? {
    var count = 0
    fun find(node: AssistStructure.ViewNode, depth: Int): AssistStructure.ViewNode? {
        if (++count > 2000 || depth > 40) return null
        if (node.autofillId == id) return node
        for (index in 0 until node.childCount) find(node.getChildAt(index), depth + 1)?.let { return it }
        return null
    }
    for (index in 0 until structure.windowNodeCount) find(structure.getWindowNodeAt(index).rootViewNode, 0)?.let { node ->
        return node.autofillValue?.takeIf { it.isText }?.textValue ?: node.text
    }
    return null
}

/**
 * How long a login suggestion made while the user is in another field of the form stays usable. Android won't ask
 * again when they reach the login fields, and a long sign-up form can take minutes. The request holds field ids only.
 */
private const val ELSEWHERE_LOGIN_LIFETIME_MS = 15 * 60_000L

/** A login's "Unlock to choose a login" suggestion: the dataset, the fields it covers and its parts for a keyboard unlock. */
private class LoginUnlock(val dataset: Dataset.Builder, val fieldIds: List<AutofillId>, val sender: android.content.IntentSender,
    val menu: android.widget.RemoteViews, val inline: InlinePresentation?)

/** Intent extra of a save review: the site an app's WebView claimed. A default name only, never a link or website. */
internal const val SAVE_EMBEDDED_SITE = "login_save_embedded_site"

class VaultAutofillService : AutofillService() {
    /**
     * A code screen after a login the user picked from the keyboard strip. Android reports that pick in the fill event
     * history with the dataset id (the login id) and the client state written when the strip was built. Only a stamp
     * from this process, for this app and signing identity, within the code window counts. The picker re-checks the
     * destination and the linked code after unlock ([com.privatevault.app.security.pickerFillAllowed]).
     */
    @Suppress("DEPRECATION")
    private fun rememberKeyboardSignIn(packageName: String, identity: String) {
        val event = runCatching { fillEventHistory?.events }.getOrNull()
            ?.lastOrNull { it.type == FillEventHistory.Event.TYPE_DATASET_SELECTED } ?: return
        val stamp = runCatching { event.clientState?.suggestionStamp() }.getOrNull() ?: return
        keyboardSignIn(event.datasetId, stamp, packageName, identity, SystemClock.elapsedRealtime())?.let(RecentLoginFills::remember)
    }

    /**
     * Counts each login picked from a keyboard strip as one use, for "Most used". Android reports the pick only here,
     * at the next fill request, after the picker has closed: the record takes the login id, never a value.
     */
    @Suppress("DEPRECATION")
    private fun countKeyboardPicks() {
        val events = runCatching { fillEventHistory?.events }.getOrNull() ?: return
        for (event in events) {
            if (event.type != FillEventHistory.Event.TYPE_DATASET_SELECTED) continue
            val stamp = runCatching { event.clientState?.suggestionStamp() }.getOrNull() ?: continue
            val key = keyboardPickKey(event.datasetId, stamp) ?: continue
            com.privatevault.app.security.ItemUsageStore.recordKeyboardPick(this, key, requireNotNull(event.datasetId))
        }
    }

    @Suppress("DEPRECATION")
    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        if (cancellationSignal.isCanceled) return
        countKeyboardPicks()
        val response = runCatching {
            val structure = request.fillContexts.lastOrNull()?.structure ?: return@runCatching null
            val destination = structure.activityComponent?.packageName ?: return@runCatching null
            if (destination == packageName) return@runCatching null
            val identity = appSigningIdentity(this, destination) ?: return@runCatching null
            val browserIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.invalid"))
            val browser = trustedBrowser(destination, identity)
            // A browser Nuvori does not recognize can report any site, so nothing there is matched or saved by site.
            // The user can still fill any login there, as in an app, after confirming it (the "unverified" fallback).
            val unknownBrowser = !browser && packageManager.queryIntentActivities(browserIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                    .any { it.activityInfo.packageName == destination }
            val strict = if (unknownBrowser) null else nativeLoginFields(structure, browser)
            // Nothing verified to offer, but the user is in a login field (a non-https page, frames in a WebView, say).
            val fallback = if (strict == null) nativeLoginFields(structure, browser = false, lenient = true) else null
            val unverified = fallback != null
            val fields = strict ?: fallback
            // Autofill in another app or on another site ends the 30-second sign-in window.
            SignInUnlock.leave(destination, identity, fields?.origin ?: if (browser) reportedPage(structure) else null)
            val inlineRequest = if (Build.VERSION.SDK_INT >= 30) request.inlineSuggestionsRequest else null
            // One form can hold a login, a card and an address (roboform.com's test form, many sign-up pages). Offer the
            // login only in its own fields; in a card or address field, offer the card or the address.
            val focused = focusedAutofillId(structure)
            val loginIds = listOfNotNull(fields?.username, fields?.password, fields?.otp) + fields?.newPasswords.orEmpty()
            val elsewhere = focused != null && fields != null && focused !in loginIds
            val loginForm = !elsewhere && (fields?.password != null || fields?.otp != null || !fields?.newPasswords.isNullOrEmpty())
            val previousUsername = if (browser && fields != null) request.clientState?.previousUsernameFor(destination, identity, fields.origin) else null
            val fill = fields?.let {
                LoginFillRequest(destination, identity, it.username, it.password, it.otp,
                    SystemClock.elapsedRealtime() + 120_000, it.origin, it.newPasswords, it.embeddedWebView || unverified,
                    previousUsername, it.pinPassword, it.embeddedSite, unverified = unverified,
                    usernameFocusedEmpty = it.username != null && focused == it.username &&
                        autofillTextOf(structure, it.username).isNullOrEmpty())
            }
            // An unverified page never offers to save: the login would be tied to whatever the page claimed.
            val answer = fill?.let {
                loginAnswer(elsewhere, unverified, it.appNewPasswordScreen, AutofillPreferences.keyboardSuggestions(this),
                    codeOrNewPassword = it.otp != null || it.newPasswords.isNotEmpty())
            }
            fun FillResponse.Builder.watchLoginSave() = apply {
                val login = fill?.takeIf { answer?.watchSave == true } ?: return@apply
                (login.saveInfo() ?: login.delayedUsernameSave())?.let(::setSaveInfo)
                login.saveClientState()?.let(::setClientState)
            }
            /**
             * The login's "Unlock to choose a login" suggestion over its own fields. [cleanups] runs if Android cancels
             * the request.
             */
            fun loginDataset(login: LoginFillRequest, keyboard: Boolean, cleanups: MutableList<() -> Unit>): LoginUnlock {
                val token = PendingLoginFills.put(login)
                cleanups += { PendingLoginFills.remove(token) }
                val intent = Intent(this, VaultCodesActivity::class.java).setAction("vault.autofill.$token")
                    .putExtra("login_fill_token", token).putExtra("keyboard_suggestions", keyboard)
                val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE)
                val description = if (login.otp != null) "Unlock Nuvori to choose a code" else "Unlock Nuvori to choose a login"
                val presentation = unlockMenuPresentation(this, description)
                val inline = unlockInlinePresentation(this, inlineRequest, pendingIntent,
                    if (login.otp != null) "Unlock to choose code" else "Unlock to fill", description)
                val fieldIds = listOfNotNull(login.username, login.password, login.otp) + login.newPasswords
                val dataset = Dataset.Builder(presentation).setAuthentication(pendingIntent.intentSender)
                fieldIds.forEach { dataset.presentField(it, null, presentation, inline) }
                return LoginUnlock(dataset, fieldIds, pendingIntent.intentSender, presentation, inline)
            }
            // An app's own sign-up screen, the user in one of its login fields: the login part of the answer is its save.
            val saveOnlyHere = !elsewhere && answer != null && !answer.offerLogin && answer.watchSave
            if (!loginForm || saveOnlyHere) {
                // A checkout can hold card and address fields: each kind gets its own dataset, and Android shows the
                // one that covers the focused field.
                val datasets = ArrayList<Dataset>()
                val cleanups = ArrayList<() -> Unit>()
                val store = UnlockedProfileStore(this)
                val vault = VaultKeyManager(this).isInitialized
                if (!vault) store.clear()
                if (vault && AutofillPreferences.offerCards(this))
                    lockedCardDataset(structure, browser && !unknownBrowser, destination, identity, inlineRequest, cleanups, unknownBrowser)?.let(datasets::add)
                val profileForm = if (unknownBrowser) null else profileForm(structure, browser)
                val profileIds = profileForm?.fields
                var profileSave: SaveInfo? = null
                if (profileIds != null) {
                    val copy = store.read()
                    val fromCopy = profileDatasets(this, profileIds, copy, inlineRequest, profileForm.options, profileForm.formats)
                    datasets += fromCopy
                    // Fallback only: without a device copy, offer an unlock that leads to the profile picker.
                    if (fromCopy.isEmpty() && copy.isEmpty() && vault && AutofillPreferences.offerLockedProfiles(this) &&
                        lockedProfileOfferWorthwhile(profileIds.values, loginForm = false))
                        lockedProfileDataset(structure, browser, destination, identity, inlineRequest, cleanups)?.let(datasets::add)
                    // Offer to save what is typed here, only where Nuvori can tell what is already saved: with the device
                    // copy, the save sheet stays away when every value is saved (shared rule, SPEC 3). Never on a form with
                    // login fields (its login save comes first) or a lone email or phone box (a sign-in or newsletter box).
                    if (vault && fields == null && store.enabled() && lockedProfileOfferWorthwhile(profileIds.values, loginForm = false))
                        profileSave = runCatching { profileSaveInfo(profileIds, copy.map { it.second }) }.getOrNull()
                }
                /*
                 * The user started in another field of a form that has login fields (the name on a sign-up screen, a card
                 * number on a checkout that also makes an account). Android asks again for the login fields only when no
                 * answer named them, and after an empty answer it asks for no field of this screen at all, and only the
                 * last answer's SaveInfo is ever used. So this answer carries the login too: its suggestion over its own
                 * fields and its save, as the answer for the login fields would. A lone account box (a newsletter or
                 * contact form's e-mail) is left to its own request, as before.
                 */
                val withLogin = answer != null && (saveOnlyHere || (elsewhere &&
                    (fill?.password != null || fill?.otp != null || !fill?.newPasswords.isNullOrEmpty())))
                val loginHere = if (withLogin && answer?.offerLogin == true) {
                    val login = requireNotNull(fill)
                    if (login.otp != null) rememberKeyboardSignIn(destination, identity)
                    // The user may take a while to reach the login fields; the request holds field ids only.
                    loginDataset(login.copy(expiresAt = SystemClock.elapsedRealtime() + ELSEWHERE_LOGIN_LIFETIME_MS),
                        keyboard = false, cleanups)
                } else null
                if (datasets.isNotEmpty() || profileSave != null || withLogin) {
                    // The Vault codes tile can suggest this app's codes without Usage access. Package and time only, in memory.
                    if (saveOnlyHere) RecentAutofillApps.record(destination, browser, packageName, SystemClock.elapsedRealtime())
                    cancellationSignal.setOnCancelListener { cleanups.forEach { it() } }
                    return@runCatching FillResponse.Builder().apply {
                        datasets.forEach { addDataset(it) }
                        loginHere?.let { addDataset(it.dataset.build()) }
                        if (profileSave != null) { setSaveInfo(profileSave); setClientState(profileSaveClientState()) }
                        else watchLoginSave()
                    }.build()
                }
            }
            if (fill == null || answer == null || elsewhere) return@runCatching null
            RecentAutofillApps.record(destination, browser, packageName, SystemClock.elapsedRealtime())
            if (fill.otp != null) rememberKeyboardSignIn(destination, identity)
            val response = FillResponse.Builder()
            val cleanups = ArrayList<() -> Unit>()
            cancellationSignal.setOnCancelListener { cleanups.forEach { it() } }
            if (answer.offerLogin) loginDataset(fill, answer.keyboard, cleanups).let {
                if (answer.keyboard) response.requireUnlock(it.fieldIds, it.sender, it.menu, it.inline)
                else response.addDataset(it.dataset.build())
            }
            response.watchLoginSave()
            // Nothing to fill and nothing to save (an app's sign-up screen whose save Android can't watch): no answer.
            if (!answer.offerLogin && !answer.watchSave) return@runCatching null
            response.build()
        }.getOrNull()
        if (!cancellationSignal.isCanceled) callback.onSuccess(response)
    }

    /**
     * "Unlock to fill your details": one authenticated dataset over the form's profile fields. It carries no values;
     * the picker fills only after unlock and a tap on one profile, and re-checks the destination first.
     */
    @Suppress("DEPRECATION")
    private fun lockedProfileDataset(structure: AssistStructure, browser: Boolean, destination: String, identity: String,
        inlineRequest: android.view.inputmethod.InlineSuggestionsRequest?, cleanups: MutableList<() -> Unit>): Dataset? {
        val form = lockedProfileForm(structure, browser) ?: return null
        val fill = ProfileFillRequest(destination, identity, form.destination.origin, form.fields,
            SystemClock.elapsedRealtime() + 120_000, form.destination.embeddedWebView, form.options, form.formats)
        val token = PendingProfileFills.put(fill)
        cleanups += { PendingProfileFills.remove(token) }
        val intent = Intent(this, VaultCodesActivity::class.java).setAction("vault.profile.$token").putExtra(PROFILE_FILL_TOKEN, token)
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE)
        val description = "Unlock Nuvori to fill your details"
        val menu = unlockMenuPresentation(this, description, "Unlock to fill your details")
        val inline = unlockInlinePresentation(this, inlineRequest, pendingIntent, "Unlock to fill your details", description)
        val dataset = Dataset.Builder(menu).setAuthentication(pendingIntent.intentSender)
        form.fields.keys.forEach { dataset.presentField(it, null, menu, inline) }
        return dataset.build()
    }

    /**
     * "Unlock to fill a card": one authenticated dataset over the form's card fields. It carries no card data; the
     * picker fills only after unlock and a tap on one card, re-checks the destination, and adds the security code
     * only when the user leaves that switch on.
     */
    @Suppress("DEPRECATION")
    private fun lockedCardDataset(structure: AssistStructure, browser: Boolean, destination: String, identity: String,
        inlineRequest: android.view.inputmethod.InlineSuggestionsRequest?, cleanups: MutableList<() -> Unit>,
        unknownBrowser: Boolean = false): Dataset? {
        // Verified forms only. Cards are never offered on the "unverified" fallback (an unknown browser, a non-https
        // page, a WebView with frames): Nuvori can't tell who receives the card there (security review M-01).
        if (unknownBrowser) return null
        val (fields, form) = cardFormFields(structure, browser) ?: return null
        if (fields.isEmpty()) return null
        val fill = CardFillRequest(destination, identity, form.origin, fields, SystemClock.elapsedRealtime() + 120_000,
            form.embeddedWebView)
        val token = PendingCardFills.put(fill)
        cleanups += { PendingCardFills.remove(token) }
        val intent = Intent(this, VaultCodesActivity::class.java).setAction("vault.card.$token").putExtra(CARD_FILL_TOKEN, token)
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE)
        val description = "Unlock Nuvori to fill a card"
        val menu = unlockMenuPresentation(this, description, "Unlock to fill a card")
        val inline = unlockInlinePresentation(this, inlineRequest, pendingIntent, "Unlock to fill a card", description)
        val dataset = Dataset.Builder(menu).setAuthentication(pendingIntent.intentSender)
        fields.keys.forEach { dataset.presentField(it, null, menu, inline) }
        return dataset.build()
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        // A pick can also show up first here, when the form is submitted. The event key stops a double count.
        countKeyboardPicks()
        if (request.clientState?.isProfileSave() == true) { saveProfile(request, callback); return }
        var pending: LoginSaveRequest? = null
        var token: String? = null
        try {
            val structure = request.fillContexts.asReversed().map { it.structure }.firstOrNull { candidate ->
                val candidatePackage = candidate.activityComponent?.packageName ?: return@firstOrNull false
                val candidateIdentity = appSigningIdentity(this, candidatePackage) ?: return@firstOrNull false
                val candidateBrowser = trustedBrowser(candidatePackage, candidateIdentity)
                nativeLoginFields(candidate, candidateBrowser)?.let { it.password != null || it.newPasswords.isNotEmpty() } == true
            } ?: error("Missing login form")
            val destination = structure.activityComponent?.packageName ?: error("Missing app")
            val identity = appSigningIdentity(this, destination) ?: error("Missing identity")
            val browser = trustedBrowser(destination, identity)
            val browserIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.invalid"))
            if (!browser && packageManager.queryIntentActivities(browserIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                    .any { it.activityInfo.packageName == destination }) error("Unsupported browser")
            val fields = nativeLoginFields(structure, browser) ?: error("Unsupported form")
            val savedPassword = fields.newPasswords.firstOrNull() ?: fields.password
            check(savedPassword != null && fields.otp == null)
            val origin = fields.origin
            if (browser) requireNotNull(origin)
            val previousUsername = if (browser) request.clientState?.previousUsernameFor(destination, identity, origin) else null
            val values = mutableMapOf<AutofillId, CharSequence>()
            // [here]: the node's own https origin as the classifier sees it (a frame never inherits one; nothing in or
            // under a non-https document has one). A browser save never reads a value from another origin.
            fun visit(node: AssistStructure.ViewNode, inherited: String?) {
                val tag = node.htmlInfo?.tag?.lowercase(java.util.Locale.ROOT)
                var here = if (inherited == UNTRUSTED_ORIGIN || (tag != "iframe" && tag != "frame")) inherited else null
                if (here != UNTRUSTED_ORIGIN && !node.webDomain.isNullOrBlank()) here =
                    (if (node.webScheme == "https") httpsOrigin("https://${node.webDomain}") else null) ?: UNTRUSTED_ORIGIN
                if ((!browser || here == origin) && (node.autofillId == fields.username || node.autofillId == previousUsername ||
                        node.autofillId == savedPassword || node.autofillId in fields.newPasswords)) {
                    node.autofillValue?.takeIf { it.isText }?.textValue?.let { values[requireNotNull(node.autofillId)] = it }
                }
                for (i in 0 until node.childCount) visit(node.getChildAt(i), here)
            }
            for (context in request.fillContexts) {
                if (context.structure.activityComponent?.packageName != destination) continue
                if (browser && nativeLoginFields(context.structure, true)?.origin != origin) continue
                for (i in 0 until context.structure.windowNodeCount) visit(context.structure.getWindowNodeAt(i).rootViewNode, null)
            }
            val selected = request.clientState?.takeIf {
                browser && it.getString("selected_origin") == origin && it.getString("selected_browser") == destination
            }?.getString("selected_username")
            // No readable account: the review screen asks for it. A blank field counts as missing.
            val formUsername = values[fields.username]?.toString()?.takeIf { it.isNotBlank() }
            val username = listOf(formUsername, values[previousUsername]?.toString(), selected)
                .firstOrNull { !it.isNullOrBlank() }.orEmpty()
            // A guessed account box (the field before a lone password) may hold a server or workspace name: confirm it first.
            val confirmed = formUsername == null || !fields.usernameGuessed
            val password = requireNotNull(values[savedPassword])
            check(fields.newPasswords.all { values[it]?.toString() == password.toString() })
            require(username.length <= 1024 && password.isNotEmpty() && password.length <= 4096)
            pending = LoginSaveRequest(destination, identity, origin, username, CharArray(password.length) { password[it] },
                SystemClock.elapsedRealtime() + 120_000, usernameConfirmed = confirmed)
            token = PendingLoginSaves.put(pending)
            val intent = Intent(this, VaultCodesActivity::class.java).setAction("vault.save.$token").putExtra("login_save_token", token)
            // The WebView's claimed site names a new login. It is never saved as its website: that would let browsers fill it.
            if (!browser && fields.embeddedWebView) fields.embeddedSite?.let { intent.putExtra(SAVE_EMBEDDED_SITE, it) }
            val sender = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE).intentSender
            callback.onSuccess(sender)
        } catch (_: Exception) {
            token?.let(PendingLoginSaves::remove)
            pending?.clear()
            callback.onFailure("Could not prepare this login. Save it manually in Nuvori.")
        }
    }

    /**
     * Submitted contact details: hands them to the review screen, which compares them with the vault after unlock and
     * offers "Update <profile>" or "Save as new", or says they are already saved. Nothing is written before the user
     * confirms there.
     */
    private fun saveProfile(request: SaveRequest, callback: SaveCallback) {
        var token: String? = null
        try {
            val destination = request.fillContexts.lastOrNull()?.structure?.activityComponent?.packageName ?: error("Missing app")
            require(destination != packageName)
            val identity = appSigningIdentity(this, destination) ?: error("Missing identity")
            val browser = trustedBrowser(destination, identity)
            val browserIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.invalid"))
            if (!browser && packageManager.queryIntentActivities(browserIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                    .any { it.activityInfo.packageName == destination }) error("Unsupported browser")
            val pending = profileSaveRequest(request.fillContexts, destination, identity, browser) ?: error("Nothing to save")
            token = PendingProfileSaves.put(pending)
            val intent = Intent(this, VaultCodesActivity::class.java).setAction("vault.profile_save.$token").putExtra(PROFILE_SAVE_TOKEN, token)
            val sender = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE).intentSender
            callback.onSuccess(sender)
        } catch (_: Exception) {
            token?.let(PendingProfileSaves::remove)
            callback.onFailure("Could not read these details. Add them in Nuvori instead.")
        }
    }
}
