package com.privatevault.app.pins

import com.privatevault.app.SearchTarget
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.TrashedEntry
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.entrySubtitle
import com.privatevault.app.linkedPins
import com.privatevault.app.notes.NoteMentions
import com.privatevault.app.pinHits
import com.privatevault.app.pinTiles
import com.privatevault.app.quickCopyValues
import com.privatevault.app.search.SearchKind
import com.privatevault.app.searchCopyFor
import com.privatevault.app.searchFields
import com.privatevault.app.security.CLIPBOARD_CLEAR_MS
import com.privatevault.app.security.exactPasswordDuplicateGroups
import com.privatevault.app.security.exportedCodes
import com.privatevault.app.security.exportedLogins
import com.privatevault.app.security.writeLoginsCsv
import com.privatevault.app.sync.ItemTypes
import com.privatevault.app.sync.KNOWN_ITEM_TYPES
import com.privatevault.app.sync.SyncEntryCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A PIN's value stays out of lists, search, exports, Quick copy and notes, even where a PIN's whole item is handed in. */
class PinListsTest {
    private val value = "48213579"
    private val card = item(VaultEntry(id = "card", type = EntryType.CARD, title = "Northbank Visa", primaryValue = "4111111111111111"))
    private val login = item(VaultEntry(id = "login", type = EntryType.PASSWORD, title = "Streamly", primaryValue = "me", secondaryValue = "secret"))
    private val note = item(VaultEntry(id = "note", type = EntryType.NOTE, title = "Note", notes = "text"))
    private val pin = item(VaultEntry(id = "pin", type = EntryType.PIN, title = "Bank app", secondaryValue = value, tertiaryValue = "login"))
    private val entries = listOf(card, login, note)

    private fun item(entry: VaultEntry) = EntryWithDetails(entry, emptyList(), emptyList())

    @Test fun tilesAreSortedByNameAndKnowWhatTheyBelongTo() {
        val pins = listOf(PinItem("1", "UPI", "", 1), PinItem("2", "Northbank Visa PIN", "card", 2), PinItem("3", "front door", "gone", 3),
            PinItem("4", "Streamly", "login", 4), PinItem("5", "A note's", "note", 5))
        val tiles = pinTiles(pins, entries)
        assertEquals(listOf("A note's", "front door", "Northbank Visa PIN", "Streamly", "UPI"), tiles.map { it.pin.title })
        assertEquals(listOf("Northbank Visa PIN"), tiles.filter { it.forCard }.map { it.pin.title })
        // An ID that isn't here, or is another kind of item, reads as not linked; the PIN still shows.
        assertEquals(listOf(null, null, "card", "login", null), tiles.map { it.linked?.id })
        assertEquals(listOf("2"), pinTiles(pins, entries, "visa").map { it.pin.id })
        assertEquals(listOf("4"), pinTiles(pins, entries, "STREAM").map { it.pin.id })
        assertTrue(pinTiles(pins, entries, "nothing").isEmpty())
    }

    @Test fun anItemsPageListsItsPlainPinFirst() {
        val pins = listOf(PinItem("1", "Northbank Visa Mobile PIN", "card", 1), PinItem("2", "Northbank Visa ATM", "card", 2),
            PinItem("3", "Northbank Visa PIN", "card", 3), PinItem("4", "Streamly PIN", "login", 4))
        assertEquals(listOf("3", "2", "1"), linkedPins(pins, "card", "Northbank Visa").map { it.id })
        assertEquals(listOf("4"), linkedPins(pins, "login", "Streamly").map { it.id })
        assertTrue(linkedPins(pins, "", "").isEmpty())
    }

    @Test fun searchFindsNamesAndOffersNothingToCopy() {
        val hit = pinHits(listOf(PinItem("pin", "Bank app", "login", 7)), entries).single()
        assertEquals(SearchKind.PINS, hit.doc.kind)
        assertEquals("Bank app" to "Streamly", hit.doc.title to hit.doc.subtitle)
        assertEquals(SearchTarget.Pin("pin"), hit.target)
        // Without an entry the row has no copy button.
        assertNull(hit.entry)
        assertNull(searchCopyFor(pin.entry))
        assertFalse(searchFields(pin).any { value in it.text })
        assertEquals("", entrySubtitle(pin))
    }

    @Test fun nothingThatLeavesTheAppHoldsAPin() {
        val all = entries + pin
        val csv = StringBuilder().also { writeLoginsCsv(exportedLogins(all, includeCodes = true), true, it) }.toString()
        assertTrue("Streamly" in csv)
        assertFalse(value in csv)
        assertFalse("Bank app" in csv)
        assertTrue(exportedCodes(all).isEmpty())
        assertTrue(quickCopyValues(pin.entry, all.map { it.entry }).isEmpty())
        assertFalse(NoteMentions.canMention(pin.entry))
        assertTrue(exactPasswordDuplicateGroups(listOf(pin, item(pin.entry.copy(id = "other")))).isEmpty())
    }

    @Test fun anItemNeverPrintsWhatItHolds() {
        val trashed = TrashedEntry(id = "row", entryId = "pin", type = EntryType.PIN, title = "Bank app",
            entryJson = with(SyncEntryCodec) { pin.entry.toTrashJson() }, groupIds = "", deletedAt = 0L, deletedElsewhere = false)
        assertTrue(value in trashed.entryJson)
        listOf(pin.entry, pin, trashed).forEach {
            assertFalse(value in it.toString())
            assertFalse("Bank app" in it.toString())
        }
    }

    @Test fun aPinFromAnotherDeviceIsKeptAsItIs() {
        listOf("1", "12 34", "pin: ४८२१", "x".repeat(200), "").forEach { odd ->
            val sent = pin.entry.copy(secondaryValue = odd, tertiaryValue = "not here")
            val read = SyncEntryCodec.parseTrash(with(SyncEntryCodec) { sent.toTrashJson() })
            assertEquals(sent, read)
        }
    }

    @Test fun everyItemTypeIsOneEveryDeviceReadsOrHasAFeature() {
        assertEquals(ItemTypes.BASE + ItemTypes.FEATURES.keys, KNOWN_ITEM_TYPES)
        assertTrue(PinRules.TYPE in KNOWN_ITEM_TYPES)
        assertEquals(EntryType.PIN.name, PinRules.TYPE)
        assertTrue(PinRules.LINK_TYPES.all { it in KNOWN_ITEM_TYPES })
    }

    @Test fun aCopiedPinIsClearedWithinItsLimit() = assertTrue(CLIPBOARD_CLEAR_MS <= PinRules.CLIPBOARD_MAX_MILLIS)
}
