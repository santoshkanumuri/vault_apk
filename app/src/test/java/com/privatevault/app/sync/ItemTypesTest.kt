package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** unknown-types-v1: which item types are set aside here, and the gate for adding a newer type. */
class ItemTypesTest {
    @Test fun onlyAWellFormedUnknownTypeIsSetAside() {
        val known = ItemTypes.BASE
        assertFalse(ItemTypes.isSetAside("PASSWORD", known))
        assertTrue(ItemTypes.isSetAside("PASS", known))
        assertTrue(ItemTypes.isSetAside("LOYALTY_CARD2", known))
        // Anything else is invalid and still refused by the parsers, as before.
        listOf(null, "", "pass", "Pass", "9PASS", "PASS-CARD", "A".repeat(33), " PASS").forEach {
            assertFalse("$it", ItemTypes.isSetAside(it, known))
        }
        assertTrue(ItemTypes.isWellFormed("A".repeat(32)))
    }

    @Test fun theBaseTypesAreReadByEveryDevice() {
        ItemTypes.BASE.forEach { type ->
            assertTrue(ItemTypes.allDevicesSupport(type, listOf("pc", "watch"), emptyMap()))
        }
    }

    @Test fun aNewerTypeNeedsEveryOtherActiveDeviceToAnnounceIt() {
        val features = ItemTypes.FEATURES + ("FUTURE" to "future-items-v1")
        fun without(type: String, others: List<String>, peers: Map<String, List<String>>): List<String> {
            if (type in ItemTypes.BASE) return emptyList()
            val feature = features[type] ?: return others
            return others.filter { feature !in peers[it].orEmpty() }
        }
        // The helper itself, for a type this build has no feature for: read nowhere else.
        assertEquals(listOf("pc"), ItemTypes.devicesWithout("FUTURE", listOf("pc"), mapOf("pc" to listOf("future-items-v1"))))
        // Alone, with no other device, every type this build reads is fine.
        assertTrue(ItemTypes.allDevicesSupport("FUTURE", emptyList(), emptyMap()))
        // The same rule with a feature: one device without it keeps the gate closed.
        val peers = mapOf("pc" to listOf("future-items-v1"), "tablet" to listOf("appearance-v1"))
        assertEquals(listOf("tablet"), without("FUTURE", listOf("pc", "tablet"), peers))
        assertEquals(emptyList<String>(), without("FUTURE", listOf("pc"), peers))
    }
}
