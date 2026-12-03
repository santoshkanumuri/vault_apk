package com.privatevault.app.passkeys

import com.privatevault.app.passkeys.PasskeySiteIndex.Answer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class PasskeySiteIndexTest {
    private fun macOf(seed: Int): (ByteArray) -> ByteArray {
        val key = SecretKeySpec(ByteArray(32) { (it * 7 + seed).toByte() }, "HmacSHA256")
        return { data -> Mac.getInstance("HmacSHA256").run { init(key); doFinal(data) } }
    }
    private val mac = macOf(1)
    private val otherKey = macOf(2)
    private val noChanges = { false }

    private fun index(vararg rpIds: String) =
        requireNotNull(PasskeySiteIndex.decode(requireNotNull(PasskeySiteIndex.encode(rpIds.toList(), mac)), mac))

    @Test fun listsOnlyTheSitesWithAPasskey() {
        val snapshot = index("github.com", "example.com", "github.com")
        assertEquals(3, snapshot.count)
        assertEquals(2, snapshot.sites.size)
        assertEquals(Answer.LISTED, PasskeySiteIndex.answer(snapshot, "github.com", mac, noChanges))
        assertEquals(Answer.LISTED, PasskeySiteIndex.answer(snapshot, "example.com", mac, noChanges))
        assertEquals(Answer.NOT_LISTED, PasskeySiteIndex.answer(snapshot, "gitlab.com", mac, noChanges))
    }

    @Test fun rpIdsMatchExactlyLikeThePicker() {
        // PasskeyCrypto.matches compares the stored RP ID with the request's as plain strings.
        val snapshot = index("example.com")
        assertEquals(Answer.NOT_LISTED, PasskeySiteIndex.answer(snapshot, "login.example.com", mac, noChanges))
        assertEquals(Answer.NOT_LISTED, PasskeySiteIndex.answer(snapshot, "example.co", mac, noChanges))
        assertEquals(Answer.NOT_LISTED, PasskeySiteIndex.answer(snapshot, "example.com.", mac, noChanges))
    }

    @Test fun anEmptyVaultListsNothing() {
        val snapshot = index()
        assertEquals(0, snapshot.count)
        assertTrue(snapshot.sites.isEmpty())
        assertEquals(Answer.NOT_LISTED, PasskeySiteIndex.answer(snapshot, "github.com", mac, noChanges))
    }

    @Test fun theFileHoldsNoSiteNames() {
        val bytes = requireNotNull(PasskeySiteIndex.encode(listOf("github.com", "accounts.example.org"), mac))
        val text = String(bytes, Charsets.UTF_8)
        listOf("github", "example", "accounts", ".com", ".org").forEach { assertFalse(it, text.contains(it, ignoreCase = true)) }
        assertEquals(setOf("v", "count", "tag", "sites", "mac"), JSONObject(text).keys().asSequence().toSet())
    }

    @Test fun noIndexOrChangesWaitingAnswerUnknown() {
        assertEquals(Answer.UNKNOWN, PasskeySiteIndex.answer(null, "github.com", mac, noChanges))
        val snapshot = index("github.com")
        assertEquals(Answer.UNKNOWN, PasskeySiteIndex.answer(snapshot, "gitlab.com", mac) { true })
        assertEquals(Answer.UNKNOWN, PasskeySiteIndex.answer(snapshot, "gitlab.com", mac) { error("store unreadable") })
    }

    @Test fun waitingChangesAreAskedOnlyForSitesNotListed() {
        var asked = 0
        val snapshot = index("github.com")
        assertEquals(Answer.LISTED, PasskeySiteIndex.answer(snapshot, "github.com", mac) { asked++; true })
        assertEquals(0, asked)
    }

    @Test fun onlyAClearNoHidesNuvori() {
        assertTrue(PasskeySiteIndex.offer(Answer.LISTED))
        assertTrue(PasskeySiteIndex.offer(Answer.UNKNOWN))
        assertFalse(PasskeySiteIndex.offer(Answer.NOT_LISTED))
    }

    @Test fun anotherKeyCantReadOrMatchTheIndex() {
        val bytes = requireNotNull(PasskeySiteIndex.encode(listOf("github.com"), mac))
        assertNull(PasskeySiteIndex.decode(bytes, otherKey))
        assertFalse(PasskeySiteIndex.siteHash("github.com", mac) == PasskeySiteIndex.siteHash("github.com", otherKey))
    }

    @Test fun aChangedFileIsRejected() {
        val json = JSONObject(String(requireNotNull(PasskeySiteIndex.encode(listOf("github.com", "example.com"), mac)), Charsets.UTF_8))
        fun decode(edit: (JSONObject) -> Unit): PasskeySiteIndex.Snapshot? {
            val copy = JSONObject(json.toString()).also(edit)
            return PasskeySiteIndex.decode(copy.toString().toByteArray(Charsets.UTF_8), mac)
        }
        assertNotNull(decode { })
        // Dropping a site would hide Nuvori where it has a passkey: the MAC catches it.
        assertNull(decode { it.put("sites", org.json.JSONArray().put(it.getJSONArray("sites").getString(0))) })
        assertNull(decode { it.put("count", 5) })
        assertNull(decode { it.put("tag", PasskeySiteIndex.siteHash("other", mac)) })
        assertNull(decode { it.put("v", 2) })
        assertNull(decode { it.remove("mac") })
        assertNull(decode { it.put("mac", "A".repeat(43)) })
        assertNull(decode { it.put("sites", org.json.JSONArray().put("not a hash").put("x")) })
    }

    @Test fun damagedOrOversizedBytesAreRejected() {
        assertNull(PasskeySiteIndex.decode(ByteArray(0), mac))
        assertNull(PasskeySiteIndex.decode("not json".toByteArray(), mac))
        assertNull(PasskeySiteIndex.decode(ByteArray(PasskeySiteIndex.MAX_BYTES + 1) { ' '.code.toByte() }, mac))
        val bytes = requireNotNull(PasskeySiteIndex.encode(listOf("github.com"), mac))
        assertNull(PasskeySiteIndex.decode(bytes.copyOf(bytes.size - 3), mac))
    }

    @Test fun theSetTagNoticesEveryChange() {
        val snapshot = index("github.com", "example.com")
        assertTrue(PasskeySiteIndex.unchanged(snapshot, listOf("example.com", "github.com"), mac))
        assertFalse(PasskeySiteIndex.unchanged(snapshot, listOf("github.com"), mac))
        assertFalse(PasskeySiteIndex.unchanged(snapshot, listOf("github.com", "example.com", "gitlab.com"), mac))
        // A second passkey for a site already listed changes the count, so the index is written again.
        assertFalse(PasskeySiteIndex.unchanged(snapshot, listOf("github.com", "example.com", "github.com"), mac))
        assertFalse(PasskeySiteIndex.unchanged(null, listOf("github.com"), mac))
        assertFalse(PasskeySiteIndex.unchanged(snapshot, listOf("example.com", "github.com"), otherKey))
    }

    @Test fun partsCantRunTogether() {
        // Length prefixes: "a" + "bc" and "ab" + "c" give different tags.
        assertFalse(PasskeySiteIndex.setTag(listOf("a", "bc"), mac) == PasskeySiteIndex.setTag(listOf("ab", "c"), mac))
        assertFalse(PasskeySiteIndex.setTag(listOf("a\n1:b"), mac) == PasskeySiteIndex.setTag(listOf("a", "b"), mac))
    }

    @Test fun encodingIsStable() {
        val first = requireNotNull(PasskeySiteIndex.encode(listOf("b.example", "a.example"), mac))
        val second = requireNotNull(PasskeySiteIndex.encode(listOf("a.example", "b.example"), mac))
        assertArrayEquals(first, second)
    }

    @Test fun tooManySitesKeepNoIndex() {
        val many = (0..PasskeySiteIndex.MAX_SITES).map { "site$it.example" }
        assertNull(PasskeySiteIndex.encode(many, mac))
        val most = (1..PasskeySiteIndex.MAX_SITES).map { "site$it.example" }
        val snapshot = requireNotNull(PasskeySiteIndex.decode(requireNotNull(PasskeySiteIndex.encode(most, mac)), mac))
        assertEquals(Answer.LISTED, PasskeySiteIndex.answer(snapshot, "site4096.example", mac, noChanges))
    }
}
