package com.privatevault.app.autofill

import android.app.assist.AssistStructure
import android.os.Bundle
import android.os.SystemClock
import android.service.autofill.FillContext
import android.service.autofill.RegexValidator
import android.service.autofill.SaveInfo
import android.service.autofill.Validator
import android.service.autofill.Validators
import android.view.autofill.AutofillId
import java.util.UUID
import java.util.regex.Pattern

/** Intent extra of the details review: the one-use token of a [ProfileSaveRequest]. */
internal const val PROFILE_SAVE_TOKEN = "profile_save_token"

/** Client state of a contact-form response that carries the details save: marks the save request as a profile save. */
private const val PROFILE_SAVE_STATE = "profile_save"

/** The validators get no bigger than this many pattern characters; past it, the prompt always shows (the review decides). */
private const val MAX_PATTERN_CHARS = 64 * 1024

/**
 * Submitted contact details waiting for the review screen: where they came from ([origin] only for a trusted browser)
 * and the ten parts as typed ([capture], see [capturedProfile]). [formHasUnit]: the form had its own unit box, so its
 * line 2 is not read as a unit ([ProfileMerge.readLine2]). No vault data.
 */
internal class ProfileSaveRequest(val packageName: String, val identity: String, val origin: String?,
    val capture: Map<String, String>, val formHasUnit: Boolean, val expiresAt: Long)

/** One-use tokens: at most four waiting reviews, each taken once and only before it expires. */
internal object PendingProfileSaves {
    private val requests = LinkedHashMap<String, ProfileSaveRequest>()
    @Synchronized fun put(request: ProfileSaveRequest, now: Long = SystemClock.elapsedRealtime()): String {
        requests.entries.removeAll { it.value.expiresAt <= now }
        while (requests.size >= 4) requests.remove(requests.keys.first())
        return UUID.randomUUID().toString().also { requests[it] = request }
    }
    @Synchronized fun take(token: String?, now: Long = SystemClock.elapsedRealtime()): ProfileSaveRequest? =
        token?.let(requests::remove)?.takeIf { it.expiresAt > now }
    @Synchronized fun remove(token: String) { requests.remove(token) }
}

/**
 * The save offer for a contact form, built from the device copy of the profiles ([saved]). Android shows its own
 * "Save to Nuvori?" sheet before Nuvori sees the values, so the sheet's validator carries the "already saved" test
 * ([ProfileSaveCheck]): the sheet stays away when every filled-in value is one Nuvori already has. Null when the form
 * captures nothing (a lone full-address box, say).
 */
internal fun profileSaveInfo(fields: Map<AutofillId, ProfileField>, saved: List<AutofillProfile>): SaveInfo? {
    val capturing = fields.mapNotNull { (id, field) -> field.captureSlot()?.let { id to it } }
    if (capturing.isEmpty()) return null
    val alreadySaved = ProfileSaveCheck.alreadySavedCheck(capturing, saved.map { it.mergeParts() })
    if (alreadySaved === SaveCheck.ALWAYS) return null
    val slots = capturing.map { it.second }.toSet()
    var type = 0
    if (slots.any { it in setOf(CaptureSlot.ADDRESS1, CaptureSlot.ADDRESS2, CaptureSlot.UNIT, CaptureSlot.CITY, CaptureSlot.STATE,
            CaptureSlot.POSTAL_CODE, CaptureSlot.COUNTRY) }) type = type or SaveInfo.SAVE_DATA_TYPE_ADDRESS
    if (CaptureSlot.EMAIL in slots) type = type or SaveInfo.SAVE_DATA_TYPE_EMAIL_ADDRESS
    if (type == 0) type = SaveInfo.SAVE_DATA_TYPE_GENERIC
    val builder = SaveInfo.Builder(type).setOptionalIds(capturing.map { it.first }.distinct().toTypedArray())
        .setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
    val showWhen = SaveCheck.not(alreadySaved)
    if (showWhen !== SaveCheck.ALWAYS && patternChars(showWhen) <= MAX_PATTERN_CHARS) builder.setValidator(validator(showWhen))
    return builder.build()
}

internal fun profileSaveClientState(): Bundle = Bundle().apply { putBoolean(PROFILE_SAVE_STATE, true) }

internal fun Bundle.isProfileSave(): Boolean = getBoolean(PROFILE_SAVE_STATE, false)

private fun patternChars(check: SaveCheck<AutofillId>): Int = when (check) {
    is SaveCheck.Matches -> check.pattern.length
    is SaveCheck.All -> check.checks.sumOf(::patternChars)
    is SaveCheck.AnyOf -> check.checks.sumOf(::patternChars)
    is SaveCheck.Not -> patternChars(check.check)
    else -> 0
}

/** [check] holds no [SaveCheck.ALWAYS] or [SaveCheck.NEVER] below its top ([SaveCheck.all] and [SaveCheck.any] fold them). */
private fun validator(check: SaveCheck<AutofillId>): Validator = when (check) {
    is SaveCheck.Matches -> RegexValidator(check.field, Pattern.compile(check.pattern))
    is SaveCheck.All -> Validators.and(*check.checks.map(::validator).toTypedArray())
    is SaveCheck.AnyOf -> Validators.or(*check.checks.map(::validator).toTypedArray())
    is SaveCheck.Not -> Validators.not(validator(check.check))
    else -> error("Unfolded constant in a save check")
}

/**
 * The submitted details of a profile save request, or null when the form is gone or not one Nuvori reads. Values are
 * read only from the form's own fields: in a trusted browser, only from structures of the same https page.
 */
internal fun profileSaveRequest(contexts: List<FillContext>, packageName: String, identity: String, browser: Boolean): ProfileSaveRequest? {
    val structures = contexts.map { it.structure }.filter { it.activityComponent?.packageName == packageName }
    val form = structures.asReversed().firstNotNullOfOrNull { lockedProfileForm(it, browser) } ?: return null
    val origin = form.destination.origin
    if (browser && origin == null) return null
    val values = HashMap<AutofillId, String>()
    for (structure in structures) {
        if (browser && lockedProfileForm(structure, true)?.destination?.origin != origin) continue
        readValues(structure, form.fields.keys, values)
    }
    val capture = capturedProfile(form.fields.mapNotNull { (id, field) -> field.captureSlot()?.let { it to values[id].orEmpty() } })
    if (ProfileMerge.PARTS.all { ProfileMerge.ownKey(capture, it).isEmpty() }) return null
    return ProfileSaveRequest(packageName, identity, origin, capture, ProfileField.UNIT in form.fields.values,
        SystemClock.elapsedRealtime() + 120_000)
}

/** Each wanted field's text, or the label of its chosen drop-down entry. Later structures replace earlier values. */
private fun readValues(structure: AssistStructure, wanted: Set<AutofillId>, into: MutableMap<AutofillId, String>) {
    var count = 0
    fun visit(node: AssistStructure.ViewNode, depth: Int) {
        if (++count > 2000 || depth > 40) return
        val id = node.autofillId
        if (id != null && id in wanted) {
            val value = node.autofillValue
            val text = when {
                value == null -> null
                value.isText -> value.textValue?.toString()
                value.isList -> node.autofillOptions?.getOrNull(value.listValue)?.toString()
                else -> null
            }
            if (text != null && text.length <= 1024) into[id] = text
        }
        for (index in 0 until node.childCount) visit(node.getChildAt(index), depth + 1)
    }
    for (index in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(index).rootViewNode, 0)
}
