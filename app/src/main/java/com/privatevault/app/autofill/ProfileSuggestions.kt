package com.privatevault.app.autofill

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.autofill.Dataset
import android.service.autofill.InlinePresentation
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.RemoteViews
import com.privatevault.app.MainActivity
import com.privatevault.app.R

/**
 * One suggestion per saved profile, from the device copy. Like the system's own Autofill, each field shows the value
 * it receives as the main line ("alice@example.com" in the email field), and the profile's name with the other values
 * it fills below ("Home · Alice Smith · +1 555 0100").
 *
 * Each field lists each value once (shared rule, SPEC 5): when several profiles hold the same email, the email field
 * shows it once, from the most complete of them. The others still fill that field when picked from another field:
 * their value is set there without a row of its own. A profile with no row in any field is left out.
 */
@Suppress("DEPRECATION")
internal fun profileDatasets(context: Context, fields: Map<AutofillId, ProfileField>,
    profiles: List<Pair<String, AutofillProfile>>, inlineRequest: InlineSuggestionsRequest?,
    options: Map<AutofillId, List<String>> = emptyMap(), formats: Map<AutofillId, String> = emptyMap()): List<Dataset> {
    val datasets = ArrayList<Dataset>()
    val slots = if (Build.VERSION.SDK_INT >= 30 && inlineRequest != null)
        inlineRequest.maxSuggestionCount.coerceIn(1, 8) else 8
    val attribution = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
        .setAction("vault.autofill.profiles"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    class Candidate(val title: String, val profile: AutofillProfile, val values: Map<AutofillId, AutofillValue>,
        val filled: Map<AutofillId, String>)
    val candidates = profiles.mapNotNull { (title, profile) ->
        // A drop-down without an entry for this address is left as it is.
        val values = profileAutofillValues(profile, fields, options, formats)
        val filled = profileFillValues(profile, fields).filterKeys(values::containsKey)
        if (filled.isEmpty()) null else Candidate(title, profile, values, filled)
    }
    val shown: Map<AutofillId, Set<Candidate>> = fields.mapValues { (id, field) ->
        uniqueForField(candidates.filter { id in it.filled }, field) { it.profile }.toSet()
    }
    candidates.filter { candidate -> candidate.filled.keys.any { candidate in shown.getValue(it) } }.take(slots)
        .forEachIndexed { index, candidate ->
            val profile = candidate.profile
            val filled = candidate.filled
            val kinds = filled.keys.map(fields::getValue)
            val name = candidate.title.ifBlank { "Contact details" }
            val dataset = Dataset.Builder().setId("profile-$index")
            filled.keys.forEach { id ->
                val value = candidate.values.getValue(id)
                if (candidate !in shown.getValue(id)) { dataset.fillOnly(id, value); return@forEach }
                // A birth date reads as a date ("Jul 4, 1990"), whichever part the field takes.
                val main = if (fields.getValue(id).birth) birthDateLabel(profile.birthDate) else filled.getValue(id).trim()
                val sub = listOf(name, profileFillPreview(profile, kinds, except = main)).filter(String::isNotBlank).joinToString(" · ")
                val description = "Fill $main from $name"
                val menu = RemoteViews(context.packageName, R.layout.autofill_suggestion).apply {
                    setTextViewText(R.id.autofill_suggestion_title, main)
                    setTextViewText(R.id.autofill_suggestion_subtitle, sub)
                    setContentDescription(R.id.autofill_suggestion_root, description)
                }
                dataset.presentField(id, value, menu, profileInlinePresentation(context, inlineRequest, index, attribution, main, sub, description))
            }
            datasets.add(dataset.build())
        }
    return datasets
}

/** Fills [id] when the dataset is picked elsewhere, without a row of its own in that field. */
@Suppress("DEPRECATION")
private fun Dataset.Builder.fillOnly(id: AutofillId, value: AutofillValue) {
    if (Build.VERSION.SDK_INT >= 33) setField(id, android.service.autofill.Field.Builder().setValue(value).build())
    else setValue(id, value)
}

private fun profileInlinePresentation(context: Context, request: InlineSuggestionsRequest?, index: Int,
    attribution: PendingIntent, title: String, subtitle: String, description: String): InlinePresentation? {
    if (Build.VERSION.SDK_INT < 30 || request == null) return null
    return runCatching {
        val specs = request.inlinePresentationSpecs
        val spec = specs.getOrNull(index) ?: specs.lastOrNull() ?: return@runCatching null
        if (!androidx.autofill.inline.UiVersions.getVersions(spec.style)
                .contains(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)) return@runCatching null
        val content: androidx.autofill.inline.UiVersions.Content = androidx.autofill.inline.v1.InlineSuggestionUi
            .newContentBuilder(attribution).setTitle(title).setSubtitle(subtitle)
            .setStartIcon(android.graphics.drawable.Icon.createWithResource(context, R.mipmap.ic_launcher))
            .setContentDescription(description).build()
        InlinePresentation(content.slice, spec, false)
    }.getOrNull()
}
