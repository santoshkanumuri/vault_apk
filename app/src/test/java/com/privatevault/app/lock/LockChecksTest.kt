package com.privatevault.app.lock

import com.privatevault.app.security.MasterPasswordProof
import com.privatevault.app.sync.LockCodeRecord
import com.privatevault.app.sync.LockCodeRules
import com.privatevault.app.sync.LockKdf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Security tests of the check, its passes, the grants and the kept record. */
class LockChecksTest {
    @get:Rule val folder = TemporaryFolder()

    /** A quick stand-in for Argon2id, so many tries can be made. */
    private val quickKdf: LockKdf = { code, salt, iterations ->
        MessageDigest.getInstance("SHA-256").digest(String(code).toByteArray() + salt + iterations.toByte())
    }

    /** Preferences on disk: a new one over the same file is the app after a restart. */
    private class Disk(private val file: File) : LockTryStore {
        var broken = false
        override fun read() = if (file.exists()) file.readText().toInt() else 0
        override fun write(count: Int): Boolean { if (broken) return false; file.writeText("$count"); return true }
    }

    private val session = ByteArray(32) { 5 }
    private val record = LockCodeRules.create("4907".toCharArray(), true, 1000, ByteArray(16) { 3 }, quickKdf)
    private val disk by lazy { Disk(File(folder.root, "tries")) }
    private fun tries(kdf: LockKdf = quickKdf) = LockTries(disk, kdf)

    private fun ask(tries: LockTries, code: String, vararg ids: String = arrayOf("a")) =
        LockPass.withCode(tries, record, code.toCharArray(), ids.toSet(), session)
    private fun pass(vararg ids: String) = (ask(tries(), "4907", *ids) as LockAnswer.Passed).pass
    private fun proof(session: ByteArray = this.session) = requireNotNull(MasterPasswordProof.check(session, "right".toCharArray()) { session.copyOf() })

    @Test fun theSixthTryIsRefusedEvenWithTheRightCodeAlsoAfterARestart() {
        assertEquals(listOf(4, 3, 2, 1), (1..4).map { (ask(tries(), "000$it") as LockAnswer.Wrong).left })
        assertEquals(LockAnswer.MasterPasswordOnly, ask(tries(), "0005"))
        assertEquals(LockAnswer.MasterPasswordOnly, ask(tries(), "4907"))
        // A new process over the same storage.
        val restarted = LockTries(Disk(File(folder.root, "tries")), quickKdf)
        assertTrue(restarted.masterPasswordOnly())
        assertEquals(LockAnswer.MasterPasswordOnly, ask(restarted, "4907"))
        // A new code from the managing device doesn't start the count over.
        val changed = LockCodeRules.create("7315".toCharArray(), true, 2000, ByteArray(16) { 4 }, quickKdf)
        assertEquals(LockAnswer.MasterPasswordOnly, LockPass.withCode(restarted, changed, "7315".toCharArray(), setOf("a"), session))
        // The right master password does.
        assertTrue(restarted.reset())
        assertTrue(ask(restarted, "4907") is LockAnswer.Passed)
    }

    @Test fun theRightCodeBeforeTheFifthStartsOver() {
        repeat(4) { ask(tries(), "0000") }
        assertTrue(ask(tries(), "4907") is LockAnswer.Passed)
        assertEquals(0, disk.read())
        assertEquals(4, (ask(tries(), "0000", "other item") as LockAnswer.Wrong).left)
    }

    @Test fun aTryIsOnDiskBeforeItIsChecked() {
        var during = -1
        val slow = tries { code, salt, iterations -> during = disk.read(); quickKdf(code, salt, iterations) }
        ask(slow, "0000")
        assertEquals("closing the app during the check gives no try back", 1, during)
        // Nothing is checked when the count can't be saved.
        disk.broken = true
        assertEquals(LockAnswer.NotChecked, ask(tries { _, _, _ -> error("must not run") }, "4907"))
        disk.broken = false
        // A check that couldn't run costs nothing; a count that was tampered with opens nothing.
        assertEquals(LockAnswer.NotChecked, ask(tries { _, _, _ -> throw OutOfMemoryError() }, "4907"))
        assertEquals(1, disk.read())
        disk.write(-3)
        assertEquals(LockAnswer.MasterPasswordOnly, ask(tries(), "4907"))
    }

    @Test fun triesAtTheSameTimeGetNoExtraOnes() {
        val running = AtomicInteger()
        val most = AtomicInteger()
        val checks = AtomicInteger()
        val shared = tries { code, salt, iterations ->
            checks.incrementAndGet()
            most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
            Thread.sleep(5)
            running.decrementAndGet()
            quickKdf(code, salt, iterations)
        }
        val pool = Executors.newFixedThreadPool(16)
        val start = CountDownLatch(1)
        val answers = (0 until 40).map { pool.submit<LockAnswer> { start.await(); ask(shared, "%04d".format(it)) } }
        start.countDown()
        val got = answers.map { it.get(30, TimeUnit.SECONDS) }
        pool.shutdown()
        assertEquals("one at a time", 1, most.get())
        assertEquals("five codes looked at, never more", 5, checks.get())
        assertEquals(4, got.count { it is LockAnswer.Wrong })
        assertEquals(36, got.count { it == LockAnswer.MasterPasswordOnly })
        assertEquals(LockAnswer.MasterPasswordOnly, ask(shared, "4907"))
    }

    @Test fun aCodeThatIsOffOpensNothing() {
        assertEquals(LockAnswer.NotChecked, LockPass.withCode(tries(), LockCodeRecord.off(2000), "4907".toCharArray(), setOf("a"), session))
        assertFalse(LockCodeRecord.off(2000).matches("4907".toCharArray(), quickKdf))
        assertFalse(LockCodeRecord.off(2000).matches(CharArray(0), quickKdf))
    }

    @Test fun aPassIsForOneSetOfItemsOnce() {
        val pass = pass("a")
        assertTrue(pass.take(setOf("a"), session, record))
        assertFalse("used", pass.take(setOf("a"), session, record))
        listOf(setOf("b"), setOf("a", "b"), emptySet()).forEach { ids ->
            val other = pass("a")
            assertFalse(other.take(ids, session, record))
            assertFalse("a wrong use ends it", other.take(setOf("a"), session, record))
        }
        // Another unlock, even with an equal key; another record; after the app left.
        assertFalse(pass("a").take(setOf("a"), session.copyOf(), record))
        assertFalse(pass("a").take(setOf("a"), session, record.withScramble(false, 2000)))
        assertFalse(pass("a").take(setOf("a"), session, null))
        assertFalse(pass("a").also { it.end() }.take(setOf("a"), session, record))
        assertTrue(pass("a", "b").take(setOf("b", "a"), session, record))
    }

    @Test fun onlyTheMasterPasswordOpensTheSettings() {
        assertFalse(pass("a").opensSettings(session))
        val settings = requireNotNull(LockPass.forSettings(proof(), session))
        assertTrue(settings.opensSettings(session))
        assertTrue("while the new code is typed twice", settings.opensSettings(session))
        assertFalse("not an item's", settings.take(setOf("a"), session, null))
        val another = requireNotNull(LockPass.forSettings(proof(), session))
        assertFalse(another.opensSettings(session.copyOf()))
        another.end()
        assertFalse(another.opensSettings(session))
        // An item opened with the master password doesn't open the settings.
        assertFalse(requireNotNull(LockPass.withPassword(proof(), setOf("a"), session, record)).opensSettings(session))
    }

    @Test fun aMasterPasswordProofIsRealAndForOneUse() {
        assertNull(MasterPasswordProof.check(session, "wrong".toCharArray()) { throw GeneralSecurityException() })
        assertNull("another vault's password", MasterPasswordProof.check(session, "x".toCharArray()) { ByteArray(32) })
        assertThrows(IllegalStateException::class.java) { MasterPasswordProof.check(session, "x".toCharArray()) { error("not run") } }
        val proof = proof()
        assertNotNull(LockPass.withPassword(proof, setOf("a"), session, record))
        assertNull(LockPass.withPassword(proof, setOf("a"), session, record))
        assertNull(LockPass.forSettings(proof(), session.copyOf()))
    }

    @Test fun aGrantIsForOneItemAndEndsWithEveryEvent() {
        val grants = LockGrants()
        fun open(id: String, kind: LockGrants.Kind = LockGrants.Kind.ITEM) = assertTrue(grants.open(pass(id), id, kind, session, record))
        fun isOpen(id: String) = grants.isOpen(id, session, record)
        assertFalse("a pass for another item", grants.open(pass("b"), "a", LockGrants.Kind.ITEM, session, record))
        open("a")
        assertTrue(isOpen("a"))
        assertFalse(isOpen("b"))
        assertFalse("locked, then unlocked again", grants.isOpen("a", session.copyOf(), record))
        assertFalse(grants.isOpen("a", null, record))
        assertFalse("changed by the managing device", grants.isOpen("a", session, record.withScramble(false, 2000)))
        assertFalse(grants.isOpen("a", session, null))
        // Left for another item: a PIN's grant isn't touched by that.
        open("pin", LockGrants.Kind.PIN)
        grants.keepOnly(LockGrants.Kind.ITEM, setOf("b"))
        assertFalse(isOpen("a"))
        assertTrue(isOpen("pin"))
        open("a")
        grants.close("a")
        assertFalse(isOpen("a"))
        open("a")
        grants.recordIs(record)
        assertTrue(isOpen("a"))
        grants.recordIs(null)
        assertFalse(isOpen("a") || isOpen("pin"))
        open("a"); open("pin", LockGrants.Kind.PIN)
        grants.closeAll()
        assertFalse(isOpen("a") || isOpen("pin"))
    }

    @Test fun aCopyOpensOnlyFromAnOpenItem() {
        val grants = LockGrants()
        assertFalse(grants.extend("a", "new", session, record))
        grants.open(pass("a"), "a", LockGrants.Kind.ITEM, session, record)
        assertTrue(grants.extend("a", "new", session, record))
        grants.keepOnly(LockGrants.Kind.ITEM, emptySet())
        assertTrue(grants.isOpen("new", session, record))
        grants.closeAll()
        assertFalse(grants.isOpen("new", session, record))
    }

    @Test fun theKeptRecordIsSealed() {
        val store = LockCodeStore(folder.root)
        assertNull(store.read(session))
        store.write(record, session)
        assertEquals(record, store.read(session))
        val bytes = File(folder.root, LockCodeStore.NAME).readBytes()
        val json = record.toJson()
        val salt = java.util.Base64.getDecoder().decode(json.get("salt").asString)
        val check = java.util.Base64.getDecoder().decode(json.get("check").asString)
        listOf(salt, check, json.get("salt").asString.toByteArray(), json.get("check").asString.toByteArray(), "4907".toByteArray(),
            "lockCode".toByteArray(), "digits".toByteArray()).forEach { assertFalse(bytes.holds(it)) }
        // Another vault's key, a changed byte, a cut file: no record, never an open item.
        assertNull(store.read(ByteArray(32) { 6 }))
        bytes.indices.step(7).forEach { at ->
            val changed = bytes.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertThrows(Exception::class.java) { LockCodeCipher.open(changed, session) }
        }
        assertThrows(Exception::class.java) { LockCodeCipher.open(bytes.copyOf(20), session) }
        store.write(LockCodeRecord.off(3000), session)
        assertEquals(LockCodeRecord.off(3000), store.read(session))
        store.forget()
        assertNull(store.read(session))
    }

    private fun ByteArray.holds(part: ByteArray): Boolean =
        (0..size - part.size).any { at -> part.indices.all { this[at + it] == part[it] } }
}
