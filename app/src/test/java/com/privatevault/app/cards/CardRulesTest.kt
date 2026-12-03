package com.privatevault.app.cards

import com.privatevault.app.nfc.cardNetwork
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CardRulesTest {
    private val today = LocalDate.of(2026, 12, 1)

    private fun card(id: String, expiry: String, number: String = "4111111111111111", holder: String = "Asha Verma",
        title: String = "Travel", network: String = "") = WalletCard(id, title, number, holder, expiry, network)

    @Test fun groupsByExpiryLikeHome() {
        assertEquals(CardGroup.EXPIRED, cardGroup("11/26", today))
        assertEquals(CardGroup.EXPIRING_SOON, cardGroup("12/26", today))
        assertTrue(expiresThisMonth("12/26", today))
        assertFalse(expiresThisMonth("01/27", today))
        assertEquals(CardGroup.EXPIRING_SOON, cardGroup("02/27", today))
        assertEquals(CardGroup.IN_USE, cardGroup("03/27", today))
        assertEquals(CardGroup.IN_USE, cardGroup("8/2031", today))
        assertEquals(CardGroup.EXPIRING_SOON, cardGroup("0127", today))
        // Unreadable expiries stay in use rather than guessing.
        assertEquals(CardGroup.IN_USE, cardGroup("", today))
        assertEquals(CardGroup.IN_USE, cardGroup("13/27", today))
    }

    @Test fun expiringSoonIsTheLastNinetyDays() {
        // 2027-03-31 is 90 days after 2026-12-31 and 89 days after 2027-01-01.
        assertEquals(CardGroup.IN_USE, cardGroup("03/27", LocalDate.of(2026, 12, 31)))
        assertEquals(CardGroup.EXPIRING_SOON, cardGroup("03/27", LocalDate.of(2027, 1, 1)))
        // Valid through the last day of the month.
        assertEquals(CardGroup.EXPIRING_SOON, cardGroup("03/27", LocalDate.of(2027, 3, 31)))
        assertEquals(CardGroup.EXPIRED, cardGroup("03/27", LocalDate.of(2027, 4, 1)))
    }

    @Test fun detectsRupayBeforeDiscover() {
        assertEquals("RuPay", cardNetwork("6521530012345679"))
        assertEquals("RuPay", cardNetwork("6531490000000000"))
        assertEquals("Discover", cardNetwork("6531500000000000"))
        assertEquals("RuPay", cardNetwork("6070123412341234"))
        assertEquals("RuPay", cardNetwork("5081234512345678"))
        assertEquals("RuPay", cardNetwork("8112345612345678"))
        assertEquals("RuPay", cardNetwork("8212345612345678"))
        assertEquals("Discover", cardNetwork("6011111111111117"))
        assertEquals("Discover", cardNetwork("6500000000000000"))
        // While a 6011 number is typed, 60 alone shows no network rather than RuPay.
        assertEquals("", cardNetwork("60"))
        assertEquals("", cardNetwork("601"))
        assertEquals("RuPay", cardNetwork("6070"))
        assertEquals("UnionPay", cardNetwork("6210000000000000"))
        assertEquals("RuPay", walletNetworkName("", "6521530012345679"))
        assertEquals("Visa", walletNetworkName(" Visa ", "6521530012345679"))
    }

    @Test fun namesNetworksForTheFace() {
        assertEquals(CardNetwork.AMEX, cardNetworkOf("American Express"))
        assertEquals(CardNetwork.DINERS, cardNetworkOf("Diners Club"))
        assertEquals(CardNetwork.RUPAY, cardNetworkOf("RUPAY"))
        assertEquals(CardNetwork.OTHER, cardNetworkOf("Elo"))
        assertEquals("Amex", networkWord("American Express"))
        assertEquals("Elo", networkWord(" Elo "))
        assertEquals("", networkWord(""))
        assertEquals(4, securityCodeLength("American Express"))
        assertEquals(3, securityCodeLength("RuPay"))
        assertEquals(3, securityCodeLength(""))
    }

    @Test fun linksAnExpiredCardToTheCardThatRenewedIt() {
        val old = card("old", "08/26")
        val renewed = card("new", "08/31", holder = "  ASHA   verma ")
        val result = renewalOf(old, listOf(old, renewed), today)
        assertSame(renewed, result?.card)
        assertEquals(RenewalMatch.SAME_NUMBER, result?.match)
        assertEquals(mapOf("new" to old), renewedFrom(listOf(old, renewed), today))
        assertTrue(renewedFrom(listOf(old, renewed), today, setOf(notReplacementKey("old", "new"))).isEmpty())
    }

    @Test fun needsTheSameNetworkHolderAndALaterExpiry() {
        val old = card("old", "08/26")
        assertNull(renewalOf(old, listOf(old, card("a", "08/31", holder = "Ravi Verma")), today))
        assertNull(renewalOf(old, listOf(old, card("b", "08/31", number = "5555555555554444")), today))
        assertNull(renewalOf(old, listOf(old, card("c", "08/31", network = "Mastercard")), today))
        assertNull(renewalOf(old, listOf(old, card("d", "07/26")), today))
        // An expired card can't be the replacement.
        assertNull(renewalOf(old, listOf(old, card("e", "10/26")), today))
        // A card that's still in use needs no replacement.
        val current = card("current", "08/30")
        assertNull(renewalOf(current, listOf(current, card("f", "08/31")), today))
    }

    @Test fun prefersTheStrongestMatchThenTheLaterExpiry() {
        val old = card("old", "08/26", number = "4111111111111111")
        val byName = card("name", "09/32", number = "4012888888881881")
        val byLastFour = card("last", "08/29", number = "4000000000001111")
        val byNumber = card("number", "08/28")
        assertSame(byNumber, renewalOf(old, listOf(old, byName, byLastFour, byNumber), today)?.card)
        assertEquals(RenewalMatch.SAME_LAST_FOUR, renewalOf(old, listOf(old, byName, byLastFour), today)?.match)
        assertEquals(RenewalMatch.SAME_NAME, renewalOf(old, listOf(old, byName), today)?.match)
        val laterSameNumber = card("later", "08/30")
        assertSame(laterSameNumber, renewalOf(old, listOf(old, byNumber, laterSameNumber), today)?.card)
        assertSame(laterSameNumber, renewalOf(old, listOf(old, laterSameNumber, byNumber), today)?.card)
        // A different name and number is not a renewal.
        assertNull(renewalOf(old, listOf(old, card("other", "08/30", number = "4012888888881882", title = "Office")), today))
    }

    @Test fun notTheReplacementUnlinksOnlyThatPair() {
        val old = card("old", "08/26")
        val first = card("first", "08/30")
        val second = card("second", "08/29")
        val all = listOf(old, first, second)
        assertSame(first, renewalOf(old, all, today)?.card)
        val unlinked = setOf(notReplacementKey("old", "first"))
        assertSame(second, renewalOf(old, all, today, unlinked)?.card)
        assertNull(renewalOf(old, all, today, unlinked + notReplacementKey("old", "second")))
    }

    @Test fun anExpiringCardCanAlreadyHaveItsReplacement() {
        val expiring = card("expiring", "01/27")
        val renewed = card("renewed", "01/32")
        assertSame(renewed, renewalOf(expiring, listOf(expiring, renewed), today)?.card)
    }

    @Test fun groupsTheGalleryAndKeepsRecordsApart() {
        val inUse = card("in-use", "08/30")
        val laterSoon = card("later-soon", "02/27")
        val sooner = card("sooner", "12/26")
        val oldest = card("oldest", "01/20")
        val recent = card("recent", "10/26")
        val kept = card("kept", "05/25")
        val groups = walletGroups(listOf(inUse, laterSoon, oldest, sooner, recent, kept), today, setOf("kept"))
        assertEquals(listOf("in-use"), groups.inUse.map { it.id })
        assertEquals(listOf("sooner", "later-soon"), groups.expiringSoon.map { it.id })
        assertEquals(listOf("recent", "oldest"), groups.expired.map { it.id })
        assertEquals(listOf("kept"), groups.kept.map { it.id })
        assertFalse(groups.isEmpty)
        assertTrue(walletGroups(emptyList(), today, emptySet()).isEmpty)
    }

    @Test fun filtersByNameNetworkHolderOrLastFour() {
        val travel = card("a", "08/29", number = "378282246310005", title = "Travel  rewards")
        assertTrue(walletFilterMatches(travel, ""))
        assertTrue(walletFilterMatches(travel, "travel rewards"))
        assertTrue(walletFilterMatches(travel, "AMEX"))
        assertTrue(walletFilterMatches(travel, "american"))
        assertTrue(walletFilterMatches(travel, "asha"))
        assertTrue(walletFilterMatches(travel, "0005"))
        assertFalse(walletFilterMatches(travel, "8282"))
        assertFalse(walletFilterMatches(travel, "visa"))
    }

    @Test fun theCalmLineNamesTheMostPressingCard() {
        assertNull(walletLine(emptyList(), today, emptySet()))
        val current = card("current", "08/30")
        assertSame(WalletLine.Current, walletLine(listOf(current), today, emptySet()))

        val soon = card("soon", "02/27", title = "Office", number = "5555555555554444")
        val thisMonth = card("this-month", "12/26", title = "Shopping", number = "4012888888881881", holder = "Ravi")
        val line = walletLine(listOf(current, soon, thisMonth), today, emptySet())
        assertTrue(line is WalletLine.Soon && line.card.id == "this-month" && line.thisMonth)

        val lost = card("lost", "08/25", title = "Fuel", number = "4000056655665556", holder = "Ravi")
        val lostLine = walletLine(listOf(current, soon, lost), today, emptySet())
        assertTrue(lostLine is WalletLine.Lost && lostLine.card.id == "lost")
        // Kept for records: no longer pressing.
        val keptLine = walletLine(listOf(current, soon, lost), today, setOf("lost"))
        assertTrue(keptLine is WalletLine.Soon && keptLine.card.id == "soon" && !keptLine.thisMonth)
        // An expired card that was renewed is not pressing either.
        val renewed = card("renewed", "08/31", title = "Fuel", number = "4000056655665556", holder = "Ravi")
        assertSame(WalletLine.Current, walletLine(listOf(current, lost, renewed), today, emptySet()))
    }

    @Test fun masksAndGroupsNumbers() {
        assertEquals("•••• •••• •••• " to "1111", maskedNumber("4111 1111 1111 1111"))
        assertEquals("•••• •••••• •" to "0005", maskedNumber("378282246310005"))
        assertEquals("•••• •••• •••• " to "12••", maskedNumber("12"))
        assertEquals("•••• •••• •••• " to "••••", maskedNumber(""))
        assertEquals("4111 1111 1111 1111", groupDigits("4111111111111111"))
        assertEquals("3782 822463 10005", groupDigits("378282246310005"))
        assertEquals("4111 11", groupDigits("411111"))
        assertEquals("", groupDigits(""))
        assertEquals("6521 5300 1234 5679 123", groupDigits("6521530012345679123"))
    }

    @Test fun checksTheNumberWithoutBlockingSave() {
        assertEquals(NumberCheck.EMPTY, numberCheck(""))
        assertEquals(NumberCheck.TOO_SHORT, numberCheck("4111 1111"))
        assertEquals(NumberCheck.FAILS_CHECK, numberCheck("4111111111111112"))
        assertEquals(NumberCheck.OK, numberCheck("4111 1111 1111 1111"))
        assertEquals(NumberCheck.OK, numberCheck("6521530012345677"))
    }

    @Test fun checksTheExpiryAsItIsTyped() {
        assertEquals(ExpiryCheck.EMPTY, expiryCheck(" ", today))
        assertEquals(ExpiryCheck.INCOMPLETE, expiryCheck("0", today))
        assertEquals(ExpiryCheck.INCOMPLETE, expiryCheck("08", today))
        assertEquals(ExpiryCheck.INCOMPLETE, expiryCheck("08/2", today))
        assertEquals(ExpiryCheck.INCOMPLETE, expiryCheck("08/202", today))
        assertEquals(ExpiryCheck.BAD_MONTH, expiryCheck("13", today))
        assertEquals(ExpiryCheck.BAD_MONTH, expiryCheck("00/30", today))
        assertEquals(ExpiryCheck.PASSED, expiryCheck("11/26", today))
        assertEquals(ExpiryCheck.THIS_MONTH, expiryCheck("12/26", today))
        assertEquals(ExpiryCheck.OK, expiryCheck("08/29", today))
        assertEquals(ExpiryCheck.OK, expiryCheck("8/2029", today))
        assertEquals(ExpiryCheck.OK, expiryCheck("0829", today))
    }

    @Test fun formatsTheExpiryWhileTyping() {
        assertEquals("", formatExpiryInput(""))
        assertEquals("1", formatExpiryInput("1"))
        assertEquals("08", formatExpiryInput("08/"))
        assertEquals("08/2", formatExpiryInput("082"))
        assertEquals("08/29", formatExpiryInput("0829"))
        assertEquals("12/34", formatExpiryInput("12/3456"))
    }

    @Test fun warnsAboutSecurityCodeLength() {
        assertFalse(securityCodeLooksWrong("", "Visa"))
        assertFalse(securityCodeLooksWrong("123", "Visa"))
        assertTrue(securityCodeLooksWrong("1234", "Visa"))
        assertTrue(securityCodeLooksWrong("123", "American Express"))
        assertFalse(securityCodeLooksWrong("1234", "Amex"))
    }

    @Test fun recognisesTheReadersMessages() {
        assertEquals(NfcMiss.NFC_OFF, nfcMiss("Turn on NFC in your phone settings, then try again."))
        assertEquals(NfcMiss.TIMED_OUT, nfcMiss("No card read. Tap the NFC icon to try again."))
        assertEquals(NfcMiss.MOVED_AWAY, nfcMiss("Could not read the card. Hold it still and try again, or enter it manually."))
        assertEquals(NfcMiss.NOT_READABLE, nfcMiss("This card did not expose readable details. Enter it manually."))
        assertEquals(NfcMiss.NO_READER, nfcMiss("This phone has no NFC reader. Enter the card manually."))
        assertEquals(NfcMiss.UNAVAILABLE, nfcMiss("NFC scanning is unavailable. Enter the card manually."))
        assertNull(nfcMiss("Vault locked"))
    }

    @Test fun neverPrintsTheNumber() {
        assertEquals("WalletCard(id-1)", card("id-1", "08/29").toString())
    }
}
