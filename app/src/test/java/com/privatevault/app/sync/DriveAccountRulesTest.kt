package com.privatevault.app.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * One Google account for Drive sync ([DriveAccountRules]). The vector file `drive-account-v1.json` is
 * byte-identical with Windows `src-tauri/fixtures/drive-account-v1.json` (shared spec 4.4).
 */
class DriveAccountRulesTest {
    private val vectors = JSONObject(requireNotNull(javaClass.classLoader?.getResource("sync-vectors/drive-account-v1.json")).readText())

    private val named = mapOf(
        "A" to DriveClaim.Usable(DriveAccount("ada@example.com", "111", "2026-12-01T10:00:00Z")),
        "B" to DriveClaim.Usable(DriveAccount("bob@example.com", "222", "2026-11-30T09:00:00Z")),
        "OFF" to DriveClaim.Off)

    /** A vector claim: a name above, or an object read like a `driveAccount` value. */
    private fun claim(value: Any): DriveClaim =
        if (value is String) requireNotNull(named[value]) else DriveAccountRules.claimOfValue(JSONObject(value.toString()).put("v", 1))

    private fun claims(vector: JSONObject): Map<String, DriveClaim> {
        val removed = vector.optJSONArray("removed")?.let { array -> (0 until array.length()).map(array::getString) }.orEmpty()
        val all = vector.getJSONObject("claims")
        return all.keySet().filter { it !in removed }.associateWith { claim(all.get(it)) }
    }

    /** Android's org.json has no `keySet()`, and unit tests compile against it. */
    private fun JSONObject.keySet(): Set<String> = keys().asSequence().toSet()

    private fun account(value: JSONObject) = DriveAccount(value.getString("email"), value.getString("id"))
    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
    private fun JSONArray.strings() = (0 until length()).map(::getString).toSet()

    @Test fun normalizeVectors() {
        vectors.getJSONArray("normalize").objects().forEach {
            assertEquals(it.getString("out"), DriveAccountRules.normalize(it.getString("in")))
        }
        // ASCII only: other letters keep their case, so Kotlin and Rust agree byte for byte.
        assertEquals("Ä@example.com", DriveAccountRules.normalize("Ä@EXAMPLE.COM"))
        assertEquals("ada@example.com", DriveAccountRules.normalize("\tADA@EXAMPLE.COM\n"))
    }

    @Test fun sameAccountVectors() {
        vectors.getJSONArray("same").objects().forEach {
            val a = account(it.getJSONObject("a"))
            val b = account(it.getJSONObject("b"))
            assertEquals(it.optString("note"), it.getBoolean("same"), DriveAccountRules.sameAccount(a, b))
            assertEquals(it.optString("note"), it.getBoolean("same"), DriveAccountRules.sameAccount(b, a))
        }
        assertFalse(DriveAccountRules.sameAccount(DriveAccount(""), DriveAccount("")))
    }

    @Test fun claimVectors() {
        vectors.getJSONArray("claims").objects().forEach { vector ->
            val payload = JSONObject().put("name", "Studio PC")
            if (vector.has("driveAccount")) payload.put("driveAccount", vector.get("driveAccount"))
            val expected = vector.getString("kind")
            val kind = when (DriveAccountRules.claimOf(payload)) {
                DriveClaim.Absent -> "absent"
                DriveClaim.Off -> "off"
                is DriveClaim.Usable -> "usable"
            }
            assertEquals(vector.toString(), expected, kind)
        }
    }

    @Test fun malformedClaimsCountAsAbsentAndNeverThrow() {
        fun kind(json: String) = DriveAccountRules.claimOfText(json)
        assertEquals(DriveClaim.Absent, kind("not json"))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":null}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":"ada@example.com","id":111}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":"ada@example.com","since":5}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":"ada@example.com","id":"a b"}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":"ada@example.com","id":"${"1".repeat(129)}"}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":" ada@example.com"}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":"a@b@example.com"}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":"@example.com"}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":"ada@"}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":"ada\u0000@example.com"}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":{"email":"a${"x".repeat(250)}@example.com"}}"""))
        assertEquals(DriveClaim.Absent, kind("""{"name":"P","driveAccount":["ada@example.com"]}"""))
        // v is ignored, and an unreadable since still leaves the claim usable (it sorts last).
        assertTrue(kind("""{"name":"P","driveAccount":{"v":"x","email":"ada@example.com","since":"yesterday"}}""") is DriveClaim.Usable)
        assertEquals(DriveClaim.Off, kind("""{"name":"P","driveAccount":{"v":1,"email":"","id":"","since":"2026-12-01T10:00:00Z"}}"""))
    }

    @Test fun groupVectors() {
        vectors.getJSONArray("group").objects().forEach { vector ->
            val claims = claims(vector)
            val group = DriveAccountRules.groupAccount(vector.getString("manager"), claims)
            val note = vector.optString("note")
            if (vector.isNull("group")) assertNull(note, group) else assertEquals(note, vector.getString("group"), group?.deviceId)
            assertEquals(note, vector.getJSONArray("differs").strings(), DriveAccountRules.differing(group, claims))
        }
    }

    @Test fun expectedVectors() {
        vectors.getJSONArray("expected").objects().forEach { vector ->
            val claims = claims(vector)
            val expected = DriveAccountRules.expectedAccount(vector.getString("device"), vector.getString("manager"), claims)
            val want = if (vector.isNull("expected")) null else (named.getValue(vector.getString("expected")) as DriveClaim.Usable).account
            assertEquals(vector.optString("note"), want, expected)
        }
    }

    @Test fun groupRuleEdges() {
        val a = DriveClaim.Usable(DriveAccount("ada@example.com", "", "2026-12-01T10:00:00Z"))
        val b = DriveClaim.Usable(DriveAccount("bob@example.com", "", "2026-12-01T10:00:00Z"))
        // No managing device known, or the managing device isn't an active member: no group account.
        assertNull(DriveAccountRules.groupAccount(null, mapOf("c1" to a)))
        assertNull(DriveAccountRules.groupAccount("p", mapOf("c1" to a)))
        // Device ids compare as UTF-8 bytes, not UTF-16 or locale order.
        assertEquals("Z", DriveAccountRules.groupAccount("p", mapOf("p" to DriveClaim.Off, "a" to b, "Z" to a))?.deviceId)
        assertTrue(DriveAccountRules.compareUtf8("�", "😀") < 0)
        // An unreadable since sorts with the empty ones.
        val bad = DriveClaim.Usable(DriveAccount("ada@example.com", "", "2026-13-01T10:00:00Z"))
        assertEquals("c2", DriveAccountRules.groupAccount("p", mapOf("p" to DriveClaim.Off, "c1" to bad, "c2" to b))?.deviceId)
    }

    @Test fun publishOnlyWhenEmailIdOrConnectedChange() {
        val desired = DriveAccountRules.desired(true, "Ada@Example.com", "111", "2026-12-01T10:00:00Z")
        assertEquals(DriveClaim.Usable(DriveAccount("Ada@Example.com", "111", "2026-12-01T10:00:00Z")), desired)
        assertTrue(DriveAccountRules.needsPublish(DriveClaim.Absent, desired))
        assertTrue(DriveAccountRules.needsPublish(DriveClaim.Off, desired))
        assertFalse(DriveAccountRules.needsPublish(DriveClaim.Usable(DriveAccount("ada@example.com", "111", "")), desired))
        assertTrue(DriveAccountRules.needsPublish(DriveClaim.Usable(DriveAccount("ada@example.com", "", "2026-12-01T10:00:00Z")), desired))
        assertTrue(DriveAccountRules.needsPublish(DriveClaim.Usable(DriveAccount("bob@example.com", "111")), desired))
        assertTrue(DriveAccountRules.needsPublish(desired, DriveClaim.Off))
        assertFalse(DriveAccountRules.needsPublish(DriveClaim.Off, DriveClaim.Off))
        assertTrue(DriveAccountRules.needsPublish(DriveClaim.Absent, DriveClaim.Off))
        // Not connected, and the "Google account" fallback without an address: both publish as not connected.
        assertEquals(DriveClaim.Off, DriveAccountRules.desired(false, "ada@example.com", "111", ""))
        assertEquals(DriveClaim.Off, DriveAccountRules.desired(true, "Google account", "", ""))
        // A since or id this device can't vouch for is left out rather than published.
        assertEquals(DriveClaim.Usable(DriveAccount("ada@example.com", "", "")), DriveAccountRules.desired(true, " ada@example.com ", "a b", "soon"))
    }

    @Test fun everyRenameCarriesTheClaim() {
        val claim = DriveClaim.Usable(DriveAccount("ada@example.com", "111", "2026-12-01T10:00:00Z"))
        for (published in listOf(DriveClaim.Absent, DriveClaim.Off, claim)) {
            for (desired in listOf(DriveClaim.Off, claim)) {
                val renamed = requireNotNull(DriveAccountRules.renamePayload("Pixel 8", "Work phone", published, desired))
                assertEquals("Work phone", renamed.getString("name"))
                assertEquals(desired, DriveAccountRules.claimOf(renamed))
                // A rename to the same name still writes when the claim changed, with the claim.
                val same = DriveAccountRules.renamePayload("Pixel 8", "Pixel 8", published, desired)
                if (DriveAccountRules.needsPublish(published, desired)) assertEquals(desired, DriveAccountRules.claimOf(requireNotNull(same)))
                else assertNull(same)
            }
        }
        // The payload older builds read: "name" stays a string, and the claim is one extra key.
        val payload = DriveAccountRules.deviceNamePayload("Studio PC", claim)
        assertEquals(setOf("name", "driveAccount"), payload.keySet())
        assertEquals("Studio PC", payload.getString("name"))
        assertEquals(setOf("v", "email", "id", "since"), payload.getJSONObject("driveAccount").keySet())
        assertEquals(1, payload.getJSONObject("driveAccount").getInt("v"))
        val off = DriveAccountRules.deviceNamePayload("Studio PC", DriveClaim.Off).getJSONObject("driveAccount")
        assertEquals(listOf("", "", ""), listOf(off.getString("email"), off.getString("id"), off.getString("since")))
    }

    @Test fun publishKeepsTheCurrentNameAndSkipsAnInvalidOne() {
        val claim = DriveClaim.Usable(DriveAccount("ada@example.com", "111"))
        val payload = requireNotNull(DriveAccountRules.publishPayload("Pixel 8", DriveClaim.Absent, claim))
        assertEquals("Pixel 8", payload.getString("name"))
        assertEquals(claim, DriveAccountRules.claimOf(payload))
        assertNull(DriveAccountRules.publishPayload("Pixel 8", claim, claim))
        // Readers set aside a device_name change with such a name, so nothing is written.
        assertNull(DriveAccountRules.publishPayload("x".repeat(41), DriveClaim.Absent, claim))
        assertNull(DriveAccountRules.publishPayload(" ", DriveClaim.Absent, claim))
        assertNull(DriveAccountRules.publishPayload("Pixel\n8", DriveClaim.Absent, claim))
    }

    @Test fun signInCheck() {
        val a = DriveAccount("ada@example.com", "111")
        assertEquals(DriveSignInCheck.ACCEPT, DriveAccountRules.check(null, null, ""))
        assertEquals(DriveSignInCheck.ACCEPT, DriveAccountRules.check(null, "bob@example.com", "222"))
        assertEquals(DriveSignInCheck.ACCEPT, DriveAccountRules.check(a, "ADA@example.com", ""))
        assertEquals(DriveSignInCheck.ACCEPT, DriveAccountRules.check(a, "ada.new@example.com", "111"))
        assertEquals(DriveSignInCheck.DIFFERENT, DriveAccountRules.check(a, "bob@example.com", "222"))
        assertEquals(DriveSignInCheck.DIFFERENT, DriveAccountRules.check(a, "ada@example.com", "222"))
        assertEquals(DriveSignInCheck.NO_EMAIL, DriveAccountRules.check(a, null, "111"))
        assertEquals(DriveSignInCheck.NO_EMAIL, DriveAccountRules.check(a, "Google account", "111"))
        // A pick carries no id: the address decides.
        assertEquals(DriveSignInCheck.DIFFERENT, DriveAccountRules.check(DriveAccount("bob@example.com"), "carol@example.com", "333"))
    }

    @Test fun sinceIsKeptForTheSameAccountOnly() {
        val now = Instant.parse("2026-12-03T04:05:06.789Z")
        val before = DriveAccount("ada@example.com", "111", "2026-12-01T10:00:00Z")
        assertEquals("2026-12-01T10:00:00Z", DriveAccountRules.sinceFor(before, DriveAccount("ADA@example.com", "111"), now))
        assertEquals("2026-12-03T04:05:06Z", DriveAccountRules.sinceFor(before, DriveAccount("bob@example.com", "222"), now))
        assertEquals("2026-12-03T04:05:06Z", DriveAccountRules.sinceFor(null, DriveAccount("ada@example.com", "111"), now))
        assertEquals("2026-12-03T04:05:06Z", DriveAccountRules.sinceFor(before.copy(since = ""), DriveAccount("ada@example.com"), now))
        // Whole seconds and Z, also on a round minute.
        assertEquals("2026-12-03T04:05:00Z", DriveAccountRules.formatSince(Instant.parse("2026-12-03T04:05:00.5Z")))
        assertNotNull(DriveAccountRules.sinceInstant("2026-12-03T04:05:00Z"))
        assertNull(DriveAccountRules.sinceInstant("2026-12-03T04:05:00.5Z"))
        assertNull(DriveAccountRules.sinceInstant("2026-12-03T04:05:00+01:00"))
    }

    // ---- What each device shows ----

    private val a = DriveClaim.Usable(DriveAccount("ada@example.com", "111", "2026-12-01T10:00:00Z"))
    private val b = DriveClaim.Usable(DriveAccount("bob@example.com", "222", "2026-11-30T09:00:00Z"))
    private fun members(vararg claims: Pair<String, DriveClaim>) = claims.map { (id, claim) ->
        DriveMember(id, mapOf("p" to "Pixel 8", "c1" to "Tablet", "c2" to "Studio PC")[id] ?: id, claim)
    }

    @Test fun phoneAndPcOnDifferentAccounts() {
        val pc = requireNotNull(DriveAccountRules.view("c2", "p", members("p" to a, "c2" to b), connected = true))
        assertEquals(DriveAccountState.DIFFERS, pc.state)
        assertEquals("ada@example.com", pc.group?.email)
        assertEquals("ada@example.com", pc.expected?.email)
        assertEquals("bob@example.com", pc.own?.email)
        assertEquals("Pixel 8", pc.managerName)
        assertEquals(DriveAccountNote.THIS_DEVICE_DIFFERS, DriveAccountRules.note(pc))
        assertEquals(emptyList<String>(), pc.differing)
        assertFalse(DriveAccountRules.offersOtherAccount(pc))

        val phone = requireNotNull(DriveAccountRules.view("p", "p", members("p" to a, "c2" to b), connected = true))
        assertEquals(DriveAccountState.MATCHES, phone.state)
        assertEquals(listOf("Studio PC"), phone.differing)
        assertEquals(DriveAccountNote.PEERS_DIFFER, DriveAccountRules.note(phone))
        assertTrue(DriveAccountRules.offersOtherAccount(phone))
        assertTrue(phone.othersConnected)
    }

    @Test fun offerOnADeviceNotConnected() {
        val pc = requireNotNull(DriveAccountRules.view("c2", "p", members("p" to a, "c2" to DriveClaim.Off), connected = false))
        assertEquals(DriveAccountState.OFFER, pc.state)
        assertEquals("ada@example.com", pc.expected?.email)
        assertEquals(DriveAccountNote.NONE, DriveAccountRules.note(pc))
        assertFalse(DriveAccountRules.offersOtherAccount(pc))
        // Nothing expected: unchanged card, and the plain choice of another account.
        val alone = requireNotNull(DriveAccountRules.view("c2", "p", members("p" to DriveClaim.Off, "c2" to DriveClaim.Off), connected = false))
        assertEquals(DriveAccountState.NONE, alone.state)
        assertTrue(DriveAccountRules.offersOtherAccount(alone))
        // An older managing build: nothing new shows anywhere.
        val older = requireNotNull(DriveAccountRules.view("c2", "p", members("p" to DriveClaim.Absent, "c1" to a, "c2" to b), connected = true))
        assertEquals(DriveAccountState.NONE, older.state)
        assertNull(older.expected)
        assertEquals(DriveAccountNote.NONE, DriveAccountRules.note(older))
    }

    @Test fun notPairedShowsNothing() {
        assertNull(DriveAccountRules.view("p", "p", members("p" to a), connected = true))
        assertNull(DriveAccountRules.view("x", "p", members("p" to a, "c2" to b), connected = true))
    }

    @Test fun peersNoteOnlyWhenThisDeviceMatches() {
        val tablet = requireNotNull(DriveAccountRules.view("c1", "p", members("p" to a, "c1" to a, "c2" to b), connected = true))
        assertEquals(DriveAccountState.MATCHES, tablet.state)
        assertEquals(DriveAccountNote.PEERS_DIFFER, DriveAccountRules.note(tablet))
        val offline = requireNotNull(DriveAccountRules.view("c1", "p", members("p" to a, "c1" to DriveClaim.Off, "c2" to b), connected = false))
        assertEquals(listOf("Studio PC"), offline.differing)
        assertEquals(DriveAccountNote.NONE, DriveAccountRules.note(offline))
        // A connection with no usable address is never compared.
        val fallback = requireNotNull(DriveAccountRules.view("c1", "p", members("p" to a, "c1" to DriveClaim.Off, "c2" to b), connected = true))
        assertEquals(DriveAccountState.NONE, fallback.state)
        assertEquals(DriveAccountNote.NONE, DriveAccountRules.note(fallback))
    }

    @Test fun chipOrder() {
        assertEquals(DriveAccountChip.SYNCING, DriveAccountRules.chip(true, true, true, true))
        assertEquals(DriveAccountChip.DIFFERENT, DriveAccountRules.chip(false, true, true, true))
        assertEquals(DriveAccountChip.SIGN_IN, DriveAccountRules.chip(false, false, true, true))
        assertEquals(DriveAccountChip.ATTENTION, DriveAccountRules.chip(false, false, false, true))
        assertEquals(DriveAccountChip.ON, DriveAccountRules.chip(false, false, false, false))
    }

    @Test fun picksOnTheManagingDevice() {
        val phone = requireNotNull(DriveAccountRules.view("p", "p", members("p" to a, "c2" to a), connected = true))
        assertEquals(DrivePick.Already("ada@example.com"), DriveAccountRules.pick(phone, "ADA@example.com"))
        assertEquals(DrivePick.Confirm("ada@example.com", "bob@example.com"), DriveAccountRules.pick(phone, "bob@example.com"))
        val move = DriveAccountRules.connectPlan(phone, "ada@example.com", "bob@example.com")
        assertEquals(DriveConnectPlan("bob@example.com", DriveAccount("bob@example.com"), picked = true, move = true), move)
        // No other device connected: the move needs no confirm.
        val solo = requireNotNull(DriveAccountRules.view("p", "p", members("p" to a, "c2" to DriveClaim.Off), connected = true))
        assertEquals(DrivePick.Connect("bob@example.com"), DriveAccountRules.pick(solo, "bob@example.com"))
        assertTrue(DriveAccountRules.connectPlan(solo, "ada@example.com", "bob@example.com").move)
        // A managing device that isn't connected yet picking the group's account just connects it.
        val off = requireNotNull(DriveAccountRules.view("p", "p", members("p" to DriveClaim.Off, "c2" to a), connected = false))
        assertTrue(DriveAccountRules.offersOtherAccount(off))
        assertEquals(DrivePick.Connect("ada@example.com"), DriveAccountRules.pick(off, "ada@example.com"))
        assertFalse(DriveAccountRules.connectPlan(off, "", "ada@example.com").move)
        assertEquals(DrivePick.Confirm("ada@example.com", "bob@example.com"), DriveAccountRules.pick(off, "bob@example.com"))
        assertNull(DriveAccountRules.pick(phone, "not an address"))
    }

    @Test fun connectPlans() {
        // Offer: preselect and require the group's account.
        val pc = requireNotNull(DriveAccountRules.view("c2", "p", members("p" to a, "c2" to DriveClaim.Off), connected = false))
        val offer = DriveAccountRules.connectPlan(pc, "", null)
        assertEquals("ada@example.com", offer.preselect)
        assertEquals(a.account, offer.expected)
        assertTrue(offer.othersAccount)
        // Sign in again on the managing device: its own account, worded as before.
        val phone = requireNotNull(DriveAccountRules.view("p", "p", members("p" to a, "c2" to b), connected = true))
        val again = DriveAccountRules.connectPlan(phone, "ada@example.com", null)
        assertEquals(a.account, again.expected)
        assertFalse(again.othersAccount)
        // Nothing expected: the saved account is preselected and any account is accepted, as before.
        assertEquals(DriveConnectPlan("ada@example.com", null), DriveAccountRules.connectPlan(null, "ada@example.com", null))
        assertEquals(DriveConnectPlan(null, null), DriveAccountRules.connectPlan(null, "Google account", null))
    }

    @Test fun nothingPrintsAnAddress() {
        val view = requireNotNull(DriveAccountRules.view("c2", "p", members("p" to a, "c2" to b), connected = true))
        listOf(a.toString(), a.account.toString(), view.toString(), DriveAccountRules.connectPlan(view, "", null).toString(),
            DrivePick.Already("ada@example.com").toString(), DrivePick.Confirm("ada@example.com", "bob@example.com").toString(),
            DrivePick.Connect("bob@example.com").toString(), DriveMember("p", "Pixel 8", a).toString())
            .forEach { assertFalse(it, "@" in it || "111" in it) }
    }
}
