package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** unknown-types-v1: this build tells its peers it sets aside unknown item types, and which newer types it reads. */
class ItemTypesAnnouncedTest {
    @Test fun everyItemTypeFeatureIsAnnounced() {
        assertTrue(ItemTypes.UNKNOWN_TYPES_FEATURE in SyncFeatures.ANNOUNCED)
        ItemTypes.FEATURES.values.forEach { assertTrue(it, it in SyncFeatures.ANNOUNCED) }
        assertEquals(SyncFeatures.ANNOUNCED.size, SyncFeatures.ANNOUNCED.distinct().size)
        // Peers keep at most 32 features of a device (recordPeerFeatures).
        assertTrue(SyncFeatures.ANNOUNCED.size <= 32)
    }
}
