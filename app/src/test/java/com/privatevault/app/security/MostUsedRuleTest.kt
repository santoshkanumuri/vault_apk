package com.privatevault.app.security

import com.privatevault.app.security.MostUsedRule.Candidate
import org.junit.Assert.assertEquals
import org.junit.Test

/** The "Most used" rule shared with Nuvori for Windows and the browser extension (item_usage.rs there). */
class MostUsedRuleTest {
    private fun used(id: String, site: String, score: Double, count: Int) = Candidate(id, site, score, count)

    @Test fun aLoginAloneForItsSiteEarnsTheBadge() {
        assertEquals(setOf("mail"), MostUsedRule.pick(listOf(used("mail", "example.com", 3.4, 4))))
    }

    @Test fun itNeedsThreeUsesAndAScoreOfOne() {
        assertEquals(emptySet<String>(), MostUsedRule.pick(listOf(used("a", "a.example", 2.0, 2))))
        assertEquals(setOf("a"), MostUsedRule.pick(listOf(used("a", "a.example", 3.0, 3))))
        // Used often, but months ago.
        assertEquals(emptySet<String>(), MostUsedRule.pick(listOf(used("a", "a.example", 0.9, 12))))
        assertEquals(setOf("a"), MostUsedRule.pick(listOf(used("a", "a.example", 1.0, 3))))
        assertEquals(emptySet<String>(), MostUsedRule.pick(emptyList()))
    }

    @Test fun oneBadgePerSiteForTheClearLeaderOnly() {
        val bank = listOf(used("work", "bank.example", 5.0, 6), used("home", "bank.example", 4.0, 5))
        assertEquals(setOf("work"), MostUsedRule.pick(bank))
        // A tie has no winner.
        assertEquals(emptySet<String>(), MostUsedRule.pick(listOf(used("a", "x.example", 4.0, 4), used("b", "x.example", 4.0, 4))))
        // The leader must qualify itself: the one behind it never takes the badge instead.
        assertEquals(emptySet<String>(), MostUsedRule.pick(listOf(used("new", "y.example", 2.0, 2), used("old", "y.example", 1.5, 9))))
        // Another site's logins don't compete.
        assertEquals(setOf("work", "z"), MostUsedRule.pick(bank + used("z", "z.example", 3.0, 3)))
    }

    @Test fun atMostTenInTheVaultTheHighestScoresFirst() {
        val sites = (1..12).map { used("login-$it", "site-$it.example", 20.0 - it, 5) }
        assertEquals((1..10).map { "login-$it" }.toSet(), MostUsedRule.pick(sites.shuffled(java.util.Random(7))))
    }

    @Test fun aRepeatedIdCountsOnce() {
        assertEquals(setOf("a"), MostUsedRule.pick(listOf(used("a", "a.example", 4.0, 4), used("a", "a.example", 4.0, 4))))
    }
}
