package com.privatevault.app.sync

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncVaultStateEntity
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** A PIN changed on two devices apart: the review names no PIN, and the one that isn't chosen is kept once. */
class PinConflictTest {
    @Test fun theChosenOneOfThisDeviceKeepsTheOther() = conflict(useIncoming = false, saved = "1111", kept = "2222")

    @Test fun theChosenOneOfTheOtherDeviceKeepsThisOne() = conflict(useIncoming = true, saved = "2222", kept = "1111")

    private fun conflict(useIncoming: Boolean, saved: String, kept: String) = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        fun own(name: String): Context = object : ContextWrapper(base) {
            override fun getSharedPreferences(file: String, mode: Int) = base.getSharedPreferences("pin-conflict-$name-$file", mode)
        }
        val a = own("a"); val b = own("b")
        val dbA = Room.inMemoryDatabaseBuilder(a, VaultDatabase::class.java).build()
        val dbB = Room.inMemoryDatabaseBuilder(b, VaultDatabase::class.java).build()
        val idA = AndroidDeviceIdentityStore(a); val idB = AndroidDeviceIdentityStore(b)
        val key = ByteArray(32) { 9 }
        try {
            idA.clear(); idB.clear()
            val first = idA.getOrCreate(); val second = idB.getOrCreate()
            fun secret(fill: Int) = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { fill.toByte() })
            listOf(dbA, dbB).forEach { db ->
                db.dao().saveSettings(VaultSettings(vaultId = "vault"))
                db.syncDao().saveVaultState(SyncVaultStateEntity(vaultId = "vault", contentKey = secret(3), transportSecret = secret(4)))
                listOf(first, second).forEachIndexed { index, member ->
                    db.syncDao().upsertMembership(SyncMembershipEntity.from(DeviceMembership("vault", member.deviceId, "Phone",
                        member.publicKeyBase64Url, MemberStatus.ACTIVE, first.deviceId, index + 1L, 1)))
                }
            }
            val pin = VaultEntry(id = "pin", type = EntryType.PIN, title = "Bank app", secondaryValue = "4821")
            LocalEntryChangeWriter(dbA, idA).save(pin, emptySet(), key)
            assertEquals(IncomingResult.APPLIED, IncomingEntryChangeApplier(dbB).apply(dbA.syncDao().operations().single(), key))
            LocalEntryChangeWriter(dbA, idA).save(pin.copy(secondaryValue = "1111"), emptySet(), key)
            LocalEntryChangeWriter(dbB, idB).save(pin.copy(secondaryValue = "2222"), emptySet(), key)
            val other = dbB.syncDao().operations().single { it.deviceId == second.deviceId }
            assertEquals(IncomingResult.CONFLICT, IncomingEntryChangeApplier(dbA).apply(other, key))

            val resolver = SyncConflictResolver(dbA, idA)
            assertEquals(0, resolver.autoMerge(key))
            val review = resolver.reviews(key).single()
            listOf(review.current.description, review.incoming.description).forEach {
                assertTrue(it.contains("PIN"))
                assertFalse(it.contains("1111") || it.contains("2222") || it.contains("4821"))
            }
            resolver.resolve(review.id, useIncoming, key, review.currentVersion)
            assertEquals(saved, dbA.dao().entryRow("pin")?.secondaryValue)
            val old = dbA.dao().trash().single()
            assertEquals("Bank app (old)" to EntryType.PIN, old.title to old.type)
            assertEquals(kept, SyncEntryCodec.parseTrash(old.entryJson).secondaryValue)
        } finally {
            dbA.close(); dbB.close(); idA.clear(); idB.clear()
        }
    }
}
