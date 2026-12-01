package com.privatevault.app.drafts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DraftTextTest {
    @Test fun idsRoundTripIncludingColonsAndEmptyOnes() {
        val ids = linkedSetOf("group-1", "a:b", "", "12:x")
        assertEquals(ids, DraftText.splitIds(DraftText.joinIds(ids)))
        assertEquals(emptySet<String>(), DraftText.splitIds(DraftText.joinIds(emptyList())))
    }

    @Test fun textNotMadeByJoinIdsIsRefused() {
        assertNull(DraftText.splitIds("group-1"))
        assertNull(DraftText.splitIds("5:abc"))
        assertNull(DraftText.splitIds(":abc"))
        assertNull(DraftText.splitIds("-1:abc"))
        assertNull(DraftText.splitIds("3:abc2"))
    }
}
