package com.privatevault.app

import com.privatevault.app.HomePlace.*
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.PasskeySummary
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.ItemUsage
import com.privatevault.app.security.ItemUse
import com.privatevault.app.security.UsageSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which section Home marks "Most used". */
class MostUsedPlaceTest {
    private val rule = MostUsedPlaceRule
    private val now = 1_700_000_000_000L

    private fun use(count: Int, score: Double = count.toDouble()) = PlaceUse(score, count)
    private fun usage(vararg counts: Pair<String, Int>, at: Long = now) =
        UsageSnapshot(counts.associate { (id, count) -> id to ItemUse(count.toDouble(), count, now) }, at)
    private fun entry(id: String, type: EntryType) = VaultEntry(id = id, type = type, title = id)
    private fun login(id: String, account: String = id) = VaultEntry(id = id, type = EntryType.PASSWORD, title = id,
        primaryValue = account, tertiaryValue = "https://example.com")

    /** A new vault, and the moment after "Reset use counts". */
    @Test fun nothingIsMarkedWithoutEnoughUses() {
        assertNull(rule.pick(emptyMap()))
        assertNull(rule.pick(mapOf(PASSWORDS to use(4), CODES to use(1))))
        assertNull("the mark goes when the counts are reset", rule.pick(emptyMap(), kept = PASSWORDS))
        assertEquals(PASSWORDS, rule.pick(mapOf(PASSWORDS to use(5), CODES to use(1))))
    }

    @Test fun aSectionNobodyUsesAnyMoreDropsOut() {
        val entries = listOf(login("a"))
        val months = 6 * ItemUsage.HALF_LIFE_MS
        assertEquals(PASSWORDS, rule.pick(rule.uses(entries, emptyList(), usage("a" to 20))))
        assertNull(rule.pick(rule.uses(entries, emptyList(), usage("a" to 20, at = now + months))))
    }

    @Test fun whatWasUsedLatelyBeatsAnOldHabit() {
        assertEquals(CODES, rule.pick(mapOf(PASSWORDS to use(400, 5.0), CODES to use(12, 11.0))))
    }

    /** Two sections used about the same: one more use of either must not move the tile between openings. */
    @Test fun aCloseCallStaysWhereItIs() {
        assertEquals(CODES, rule.pick(mapOf(PASSWORDS to use(21), CODES to use(20)), kept = CODES))
        assertEquals(PASSWORDS, rule.pick(mapOf(PASSWORDS to use(20), CODES to use(21)), kept = PASSWORDS))
        assertEquals("clearly ahead moves it", PASSWORDS, rule.pick(mapOf(PASSWORDS to use(40), CODES to use(20)), kept = CODES))
    }

    /** After a restart nothing is kept, so a close call goes by all uses ever, which one use rarely changes. */
    @Test fun aCloseCallAfterARestart() {
        assertEquals(CODES, rule.pick(mapOf(PASSWORDS to use(50, 10.5), CODES to use(80, 10.0))))
        assertEquals(CODES, rule.pick(mapOf(PASSWORDS to use(51, 11.0), CODES to use(80, 10.0))))
        assertEquals("equal in every way: the first on Home", PASSWORDS, rule.pick(mapOf(CODES to use(9), PASSWORDS to use(9))))
    }

    @Test fun usesAddUpPerSection() {
        val entries = listOf(login("a"), login("b"), entry("visa", EntryType.CARD), entry("gym", EntryType.PASS),
            entry("code", EntryType.AUTHENTICATOR), entry("q", EntryType.QUESTION), entry("n", EntryType.NOTE))
        val uses = rule.uses(entries, emptyList(), usage("a" to 2, "b" to 3, "visa" to 4, "gym" to 5, "code" to 6, "q" to 7, "gone" to 99))
        assertEquals(mapOf(PASSWORDS to 5, CARDS to 9, CODES to 6, QUESTIONS to 7), uses.mapValues { it.value.count })
        assertEquals(9.0, uses.getValue(CARDS).score, 1e-9)
    }

    /** A passkey sign-in is recorded on the passkey and on the logins of that account; it is one use, of Passkeys. */
    @Test fun aPasskeySignInIsNotAPasswordUse() {
        val passkeys = listOf(PasskeySummary("key", "example.com", "ann", 0))
        val uses = rule.uses(listOf(login("a", "ann"), login("b", "bob")), passkeys, usage("key" to 10, "a" to 12, "b" to 1))
        assertEquals(use(10), uses[PASSKEYS])
        assertEquals(use(3), uses[PASSWORDS])
        assertEquals(PASSKEYS, rule.pick(uses))
    }
}
