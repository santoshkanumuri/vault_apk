package com.privatevault.app.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherItemIdsTest {
    @Test fun knowsTheItemsItKeptAndNoOthers() {
        val kept = OtherItemIds.decode(OtherItemIds.encode(listOf("login", "card", "login")))
        assertEquals(2, kept.size)
        assertTrue(OtherItemIds.of("login") in kept)
        assertFalse(OtherItemIds.of("code") in kept)
    }

    @Test fun theOrderOfItemsChangesNothing() =
        assertTrue(OtherItemIds.encode(listOf("a", "b", "c")).contentEquals(OtherItemIds.encode(listOf("c", "a", "b"))))

    @Test fun anEmptyVaultKeepsAnEmptyList() = assertEquals(emptySet<Long>(), OtherItemIds.decode(OtherItemIds.encode(emptyList())))

    @Test(expected = IllegalArgumentException::class) fun aCutFileIsRefused() { OtherItemIds.decode(ByteArray(9)) }
}
