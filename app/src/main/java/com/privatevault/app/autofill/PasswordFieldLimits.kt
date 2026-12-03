package com.privatevault.app.autofill

import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import com.privatevault.app.security.PasswordRules
import java.util.Locale

/**
 * What a login form's password fields accept. [current]: the sign-in password field, whose maximum length decides
 * whether a saved password would be cut off. [fresh]: the new-password fields of a sign-up or change form, which a
 * generated password must meet. Only limits and rules are read, never a value.
 */
internal data class PasswordFieldLimits(val current: PasswordRules = PasswordRules.NONE, val fresh: PasswordRules = PasswordRules.NONE) {
    companion object {
        val NONE = PasswordFieldLimits()
    }
}

/**
 * The limits of the fields [password] and [newPasswords] of a fill request, read from the screen Android sends with
 * the authentication intent (EXTRA_ASSIST_STRUCTURE). The field ids come from the request the service verified, so
 * the screen only adds each field's maxlength, minlength and passwordrules (and the view's own maximum length).
 * A missing or unreadable screen means no limits: the fill goes on as before.
 */
internal fun passwordFieldLimits(intent: Intent, password: AutofillId?, newPasswords: List<AutofillId>): PasswordFieldLimits {
    if (password == null && newPasswords.isEmpty()) return PasswordFieldLimits.NONE
    return runCatching {
        val structure = if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra(AutofillManager.EXTRA_ASSIST_STRUCTURE, AssistStructure::class.java)
        else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<AssistStructure>(AutofillManager.EXTRA_ASSIST_STRUCTURE)
        } ?: return@runCatching PasswordFieldLimits.NONE
        var current = PasswordRules.NONE
        var fresh = PasswordRules.NONE
        var count = 0
        fun visit(node: AssistStructure.ViewNode, depth: Int) {
            // The same bounds as the form classifier: a larger tree was never classified.
            if (++count > 2000 || depth > 40) return
            val id = node.autofillId
            if (id != null && (id == password || id in newPasswords)) {
                val attributes = node.htmlInfo?.attributes.orEmpty()
                    .associate { it.first.lowercase(Locale.ROOT) to it.second.orEmpty() }
                val rules = PasswordRules.forField(attributes, node.maxTextLength)
                if (id == password) current = current.merge(rules) else fresh = fresh.merge(rules)
            }
            for (index in 0 until node.childCount) visit(node.getChildAt(index), depth + 1)
        }
        for (index in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(index).rootViewNode, 0)
        PasswordFieldLimits(current, fresh)
    }.getOrDefault(PasswordFieldLimits.NONE)
}
