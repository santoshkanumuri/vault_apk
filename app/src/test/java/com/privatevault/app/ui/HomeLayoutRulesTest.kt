package com.privatevault.app

import com.privatevault.app.HomePlace.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutRulesTest {
    private val rules = HomeLayoutRules

    /** An update must not move anything for people who never open the new page. */
    @Test fun nothingSavedIsTheLayoutFromBefore() {
        val layout = rules.read(null, null, true)
        assertTrue(layout.isStandard)
        assertEquals(listOf(CARDS, PASSWORDS, CODES), layout.bar)
        assertEquals(listOf(PASSWORDS, CARDS, CODES, NOTES, PINS, QUESTIONS, AUTOFILL, PASSKEYS, GROUPS, SIGN_INS), rules.onHome(layout))
        assertEquals(listOf(PINS, NOTES, QUESTIONS, AUTOFILL, PASSKEYS, SIGN_INS, GROUPS), rules.inMore(layout.bar))
        assertEquals(listOf(CARDS, PASSWORDS, CODES, PINS, NOTES, QUESTIONS, AUTOFILL, PASSKEYS), rules.inRail(layout))
    }

    @Test fun onlyPasswordsAndNotes() {
        val layout = rules.only(setOf(NOTES, PASSWORDS))
        assertEquals(listOf(PASSWORDS, NOTES), rules.onHome(layout))
        assertEquals(listOf(PASSWORDS, NOTES), layout.bar)
        assertEquals(listOf(PASSWORDS, NOTES), rules.inRail(layout))
    }

    @Test fun onlyPinsAndCards() {
        val layout = rules.only(setOf(PINS, CARDS))
        assertEquals(listOf(CARDS, PINS), rules.onHome(layout))
        assertEquals(listOf(CARDS, PINS), layout.bar)
    }

    @Test fun pickingEverythingIsTheStandardLayout() {
        assertTrue(rules.only(rules.PICKABLE.toSet()).isStandard)
    }

    @Test fun theBarNeverHoldsMoreThanThree() {
        assertEquals(listOf(CARDS, PASSWORDS, NOTES), rules.barFor(setOf(NOTES, PINS, QUESTIONS, PASSWORDS, CARDS)))
        assertEquals(3, rules.read("", "notes,pins,cards,codes", true).bar.size)
        assertEquals(rules.STANDARD_BAR, rules.add(rules.STANDARD_BAR, NOTES))
    }

    /** Passkeys, groups and sign-ins open over the app, so they have no place in the bar. */
    @Test fun aSectionWithoutAListStaysOutOfTheBar() {
        assertEquals(emptyList<HomePlace>(), rules.barFor(setOf(PASSKEYS, GROUPS)))
        assertFalse(rules.canAdd(emptyList(), PASSKEYS))
        assertEquals(listOf(NOTES), rules.read(null, "groups,notes", true).bar)
    }

    /** The promise behind hiding: whatever is chosen, each section is in the bar or in More, once. */
    @Test fun everySectionIsAlwaysReachable() {
        val places = HomePlace.entries
        for (mask in 0 until (1 shl places.size)) {
            val picked = places.filterIndexed { i, _ -> mask shr i and 1 == 1 }.toSet()
            val layout = rules.only(picked)
            val reached = layout.bar + rules.inMore(layout.bar)
            assertEquals("picked $picked", places.toSet(), reached.toSet())
            assertEquals("picked $picked lists a section twice", places.size, reached.size)
            val rail = rules.inRail(layout)
            assertEquals("picked $picked repeats a section in the rail", rail.size, rail.toSet().size)
        }
    }

    @Test fun movingInTheBar() {
        val bar = listOf(PASSWORDS, NOTES, PINS)
        assertEquals(listOf(NOTES, PASSWORDS, PINS), rules.move(bar, NOTES, -1))
        assertEquals(listOf(PASSWORDS, PINS, NOTES), rules.move(bar, NOTES, 1))
        assertEquals(bar, rules.move(bar, PASSWORDS, -1))
        assertEquals(bar, rules.move(bar, PINS, 1))
        assertEquals(bar, rules.move(bar, CARDS, 1))
    }

    /** Home says how many saved items only More leads to; those in the bar or in groups don't count. */
    @Test fun itemsThatOnlyMoreLeadsTo() {
        val counts = mapOf(PASSWORDS to 5, CARDS to 3, CODES to 2, NOTES to 4, GROUPS to 9, PASSKEYS to 1)
        assertEquals(0, rules.onlyInMore(HomeLayout(), counts))
        assertEquals(6, rules.onlyInMore(rules.only(setOf(PASSWORDS, NOTES)), counts))
        assertEquals(0, rules.onlyInMore(HomeLayout(hidden = setOf(CARDS), bar = listOf(CARDS)), counts))
        assertEquals(0, rules.onlyInMore(HomeLayout(hidden = setOf(GROUPS)), counts))
    }

    /** The chosen sections and the most used one: one tile each, and the badge moves nothing. */
    @Test fun theMostUsedSectionHasOneTile() {
        val layout = rules.only(setOf(PASSWORDS, NOTES))
        assertEquals(listOf(PASSWORDS, NOTES), rules.tiles(layout, null))
        assertEquals(listOf(PASSWORDS, NOTES), rules.tiles(layout, NOTES))
        assertEquals(listOf(PASSWORDS, NOTES, CARDS), rules.tiles(layout, CARDS))
        assertEquals(HomePlace.entries.toList(), rules.tiles(HomeLayout(), CARDS))
        val counts = mapOf(PASSWORDS to 5, CARDS to 3, CODES to 2)
        assertEquals("Cards has a tile, so only the codes are left", 2, rules.onlyInMore(layout, counts, CARDS))
    }

    @Test fun savedAndReadBack() {
        val layout = HomeLayout(setOf(CARDS, SIGN_INS), listOf(PINS, NOTES), quickActions = false, mostUsed = false)
        assertEquals(layout, rules.read(rules.encode(layout.hidden), rules.encode(layout.bar), layout.quickActions, layout.mostUsed))
        val none = HomeLayout(bar = emptyList())
        assertEquals("Home and More only is a choice", none, rules.read("", rules.encode(none.bar), true))
    }

    /** A name from a newer version is skipped, and never empties the bar or hides something else. */
    @Test fun unknownNamesAreLeftOut() {
        assertEquals(HomeLayout(setOf(CARDS), listOf(NOTES)), rules.read("cards,files", "files,notes,notes", true))
        assertEquals(rules.STANDARD_BAR, rules.read(null, "files", true).bar)
    }

    /** Names on disk: changing one would lose people's layouts. */
    @Test fun theSavedNamesStay() {
        assertEquals("passwords,cards,codes,notes,pins,questions,autofill,passkeys,groups,sign_ins", rules.encode(HomePlace.entries))
    }
}
