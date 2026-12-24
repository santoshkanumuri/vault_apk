package com.privatevault.app

import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.CodeToCopy

/** The clipboard label of a copied code, and the name in its "copied" message. */
internal const val CODE_COPY_LABEL = "Authenticator code"

/** Given to a copy in place of [CODE_COPY_LABEL] when the next code was copied, so its message says so (MainActivity). */
internal const val NEXT_CODE_COPY_LABEL = "Next authenticator code"

/**
 * Copies [entry]'s code through [copy], worked out now so it is never stale: the next code when the current one is
 * about to expire ([CodeToCopy]). False when the item can't make a code; nothing is copied then.
 */
internal fun copyCode(entry: VaultEntry, copy: (String, String) -> Unit, nowMs: Long = System.currentTimeMillis()): Boolean {
    val code = runCatching {
        CodeToCopy.at(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, entry.totpPeriod.coerceAtLeast(1), nowMs)
    }.getOrNull() ?: return false
    copy(if (code.isNext) NEXT_CODE_COPY_LABEL else CODE_COPY_LABEL, code.value)
    return true
}
