package com.privatevault.app

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.Totp
import org.junit.Assert.*
import org.junit.Test

class CodeCopyTest {
    private val code = VaultEntry(id = "code", type = EntryType.AUTHENTICATOR, title = "Mail", secondaryValue = "JBSWY3DPEHPK3PXP",
        totpAlgorithm = "SHA256", totpDigits = 8, totpPeriod = 60)

    private fun copied(entry: VaultEntry, nowMs: Long): List<Pair<String, String>> = buildList {
        assertEquals(entry.secondaryValue.isNotEmpty(), copyCode(entry, { label, value -> add(label to value) }, nowMs))
    }

    @Test fun theLabelTellsTheMessageWhichCodeWasCopied() {
        fun at(seconds: Long) = Totp.code(code.secondaryValue, "SHA256", 8, 60, seconds)
        assertEquals(listOf(CODE_COPY_LABEL to at(0)), copied(code, 58_500))
        assertEquals(listOf(NEXT_CODE_COPY_LABEL to at(60)), copied(code, 58_501))
        assertEquals(listOf(CODE_COPY_LABEL to at(60)), copied(code, 60_000))
        // 28.6 seconds into a 60 second code is no reason to hurry.
        assertEquals(listOf(CODE_COPY_LABEL to at(0)), copied(code, 28_600))
    }

    @Test fun aBrokenSetupKeyCopiesNothing() {
        assertTrue(copied(code.copy(secondaryValue = ""), 58_600).isEmpty())
    }
}
