package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordHealthTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private val strong = "x7Kp2mQ9vL4w-fjord"

    private fun login(id: String, password: String = strong + id, site: String = "$id.example", title: String = id,
        createdAt: Long = now - day, replacedAt: Long? = null) = HealthLogin(id, title, password, site, createdAt, replacedAt)

    @Test fun reusedNeedsTheSamePasswordOnTwoSites() {
        val logins = listOf(
            login("mail", "shared-Pass-123!", "example.com"),
            login("shop", "shared-Pass-123!", "shop.example"),
            login("bank", "other-Pass-456!", "bank.example"),
        )
        val groups = PasswordHealth.reusedGroups(logins)
        assertEquals(listOf(listOf("mail", "shop")), groups.map { group -> group.map { it.id } })
    }

    @Test fun twoAccountsOnOneSiteAreNotReuse() {
        val logins = listOf(login("work", "same-Pass-123!", "example.com"), login("home", "same-Pass-123!", "example.com"))
        assertTrue(PasswordHealth.reusedGroups(logins).isEmpty())
    }

    @Test fun aGroupKeepsEveryLoginThatUsesThePassword() {
        // Two accounts on one site and one elsewhere: all three share the password across sites.
        val logins = listOf(login("b", "p-Pass-123!", "example.com", title = "Beta"), login("a", "p-Pass-123!", "example.com", title = "alpha"),
            login("c", "p-Pass-123!", "other.example", title = "Gamma"))
        assertEquals(listOf("a", "b", "c"), PasswordHealth.reusedGroups(logins).single().map { it.id })
    }

    @Test fun passwordsMustBeExactlyEqual() {
        val logins = listOf(login("a", "Secret-Pass-1"), login("b", "secret-Pass-1"), login("c", "Secret-Pass-1 "))
        assertTrue(PasswordHealth.reusedGroups(logins).isEmpty())
    }

    @Test fun emptyPasswordsAreNeverReusedWeakOrOld() {
        val logins = listOf(login("a", "", createdAt = now - 800 * day), login("b", "", createdAt = now - 800 * day))
        val report = PasswordHealth.report(logins, emptySet(), now)
        assertTrue(report.reused.isEmpty() && report.weak.isEmpty() && report.old.isEmpty())
        assertEquals(0, report.needsAttention)
    }

    @Test fun largestGroupComesFirst() {
        val logins = listOf(login("a1", "aa-Pass-1!", "a.example"), login("a2", "aa-Pass-1!", "b.example"),
            login("z1", "zz-Pass-1!", "a.example"), login("z2", "zz-Pass-1!", "b.example"), login("z3", "zz-Pass-1!", "c.example"))
        assertEquals(listOf(3, 2), PasswordHealth.reusedGroups(logins).map { it.size })
    }

    @Test fun weakIsTheEstimatorsTwoLowestScores() {
        assertTrue(PasswordHealth.isWeak("123456"))           // score 0
        assertTrue(PasswordHealth.isWeak("hunter2"))          // score 1
        assertFalse(PasswordHealth.isWeak("P@ssw0rd"))        // score 2
        assertFalse(PasswordHealth.isWeak("Summer2024!!"))    // score 3
        assertFalse(PasswordHealth.isWeak(""))
        assertEquals(2, PasswordHealth.WEAK_BELOW_SCORE)
    }

    @Test fun oldGoesByTheNewestReplacementElseWhenAdded() {
        assertEquals(500L, PasswordHealth.passwordSetAt(createdAt = 100L, newestReplacedAt = 500L))
        assertEquals(100L, PasswordHealth.passwordSetAt(createdAt = 100L, newestReplacedAt = null))
        // A restored copy can be newer than its history: the history still says when the password was set.
        assertEquals(50L, PasswordHealth.passwordSetAt(createdAt = 100L, newestReplacedAt = 50L))
    }

    @Test fun overAYearMeansMoreThan365Days() {
        assertFalse(PasswordHealth.isOld(now - 365 * day, now))
        assertTrue(PasswordHealth.isOld(now - 365 * day - 1, now))
        assertFalse(PasswordHealth.isOld(0L, now))
        assertFalse(PasswordHealth.isOld(now + 400 * day, now))
    }

    @Test fun reportListsOldLoginsOldestFirstWithTheirSource() {
        val logins = listOf(
            login("added", createdAt = now - 400 * day),
            login("changed", createdAt = now - 900 * day, replacedAt = now - 500 * day),
            login("recent", createdAt = now - 900 * day, replacedAt = now - 30 * day),
            login("new", createdAt = now - 10 * day),
        )
        val old = PasswordHealth.report(logins, emptySet(), now).old
        assertEquals(listOf(OldPassword("changed", now - 500 * day, true), OldPassword("added", now - 400 * day, false)), old)
    }

    @Test fun ignoredLoginsLeaveTheListsButStayCounted() {
        val logins = listOf(
            login("a", "shared-Pass-123!", "a.example"), login("b", "shared-Pass-123!", "b.example"),
            login("c", "shared-Pass-123!", "c.example"), login("weak", "123456"),
        )
        val report = PasswordHealth.report(logins, setOf("a", "weak", "gone"), now)
        val group = report.reused.single()
        assertEquals(listOf("a", "b", "c"), group.loginIds)
        assertEquals(listOf("b", "c"), group.shownIds)
        assertTrue(report.weak.isEmpty())
        // "gone" is a login that no longer exists: it is not listed.
        assertEquals(listOf("a", "weak"), report.ignored)
        assertEquals(setOf(HealthIssue.REUSED), report.issues["a"])
        assertEquals(setOf(HealthIssue.WEAK), report.issues["weak"])
        assertEquals(2, report.needsAttention)
    }

    @Test fun aGroupWhoseLoginsAreAllIgnoredDisappears() {
        val logins = listOf(login("a", "shared-Pass-123!", "a.example"), login("b", "shared-Pass-123!", "b.example"))
        assertTrue(PasswordHealth.report(logins, setOf("a", "b"), now).reused.isEmpty())
    }

    @Test fun oneLoginWithSeveralIssuesCountsOnce() {
        val logins = listOf(login("a", "123456", "a.example", createdAt = now - 800 * day),
            login("b", "123456", "b.example", createdAt = now - day))
        val report = PasswordHealth.report(logins, emptySet(), now)
        assertEquals(setOf(HealthIssue.REUSED, HealthIssue.WEAK, HealthIssue.OLD), report.issues["a"])
        assertEquals(2, report.needsAttention)
    }

    @Test fun alsoUsedByCountsOtherLoginsWhenAnotherSiteSharesIt() {
        val others = listOf(login("work", "same-Pass-1!", "example.com"), login("shop", "same-Pass-1!", "shop.example"),
            login("bank", "other-Pass-1!", "bank.example"))
        assertEquals(2, PasswordHealth.alsoUsedBy("same-Pass-1!", "example.com", others))
        assertEquals(0, PasswordHealth.alsoUsedBy("same-Pass-1!", "example.com", others.take(1)))
        assertEquals(1, PasswordHealth.alsoUsedBy("same-Pass-1!", "elsewhere.example", others.take(1)))
        assertEquals(0, PasswordHealth.alsoUsedBy("new-Pass-1!", "example.com", others))
        assertEquals(0, PasswordHealth.alsoUsedBy("", "example.com", listOf(login("x", ""))))
    }

    @Test fun reportHoldsNoPasswords() {
        val secret = "shared-Pass-123!"
        val logins = listOf(login("a", secret, "a.example"), login("b", secret, "b.example"))
        val report = PasswordHealth.report(logins, emptySet(), now)
        assertFalse(report.toString().contains(secret))
        assertFalse(logins.toString().contains(secret))
    }

    @Test fun ignoreListAddsRemovesAndAgesOut() {
        assertEquals(listOf("a", "b"), PasswordHealth.withIgnored(listOf("a"), "b", true))
        assertEquals(listOf("b", "a"), PasswordHealth.withIgnored(listOf("a", "b"), "a", true))
        assertEquals(listOf("b"), PasswordHealth.withIgnored(listOf("a", "b"), "a", false))
        assertEquals(listOf("a"), PasswordHealth.withIgnored(listOf("a"), "x\ny", true))
        assertEquals(listOf("a"), PasswordHealth.withIgnored(listOf("a"), " ", true))
        val full = (1..PasswordHealth.MAX_IGNORED).map { "id$it" }
        val added = PasswordHealth.withIgnored(full, "new", true)
        assertEquals(PasswordHealth.MAX_IGNORED, added.size)
        assertEquals("id2", added.first())
        assertEquals("new", added.last())
    }
}
