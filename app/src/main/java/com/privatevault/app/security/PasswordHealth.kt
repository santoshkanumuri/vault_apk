package com.privatevault.app.security

import java.util.Locale

/*
 * Password health (PWD-1): reused, weak and old passwords, worked out on this phone from the logins it already
 * holds. Nothing here touches the network, the disk or a log. The passwords are compared in memory, and what comes
 * out ([PasswordHealthReport]) holds login ids and times only, never a password or a hash of one.
 * Keep the three rules in step with Nuvori for Windows, which shows the same page.
 */

/**
 * One saved login as Password health sees it. [siteKey] is [healthSiteKey]: the registrable domain of its website
 * (http or https, "www." or not), or its name when it has no usable website. [newestReplacedAt] is the newest Previous passwords entry on this
 * phone, or null when there is none. Not a data class, so the password never shows up in a toString().
 */
internal class HealthLogin(
    val id: String,
    val title: String,
    val password: String,
    val siteKey: String,
    val createdAt: Long,
    val newestReplacedAt: Long?,
) {
    override fun toString(): String = "HealthLogin($id)"
}

internal enum class HealthIssue { REUSED, WEAK, OLD }

/** Logins that share one password. [loginIds] is every login using it; [shownIds] leaves out the ignored ones. */
internal data class ReusedPasswordGroup(val loginIds: List<String>, val shownIds: List<String>)

/** A login whose password is over a year old. [fromHistory]: [setAt] is its last change, else when it was added. */
internal data class OldPassword(val loginId: String, val setAt: Long, val fromHistory: Boolean)

/**
 * What Password health shows. The three lists leave out ignored logins; [ignored] lists those that still exist,
 * with or without an issue. [issues] holds every login that has one, ignored or not.
 */
internal data class PasswordHealthReport(
    val reused: List<ReusedPasswordGroup>,
    val weak: List<String>,
    val old: List<OldPassword>,
    val ignored: List<String>,
    val issues: Map<String, Set<HealthIssue>>,
) {
    /** Logins that are in at least one of the three lists. */
    val needsAttention: Int get() = (reused.flatMap { it.shownIds } + weak + old.map { it.loginId }).toSet().size
}

internal object PasswordHealth {
    /** Scores below this ([passwordStrengthScore]: "Weak" and "Fair") count as weak. */
    const val WEAK_BELOW_SCORE = 2
    /** "Not changed in over a year": more than this many days. */
    const val OLD_AFTER_DAYS = 365L
    /** The most ignored logins this phone remembers; the oldest go first. */
    const val MAX_IGNORED = 5000
    private const val DAY_MS = 86_400_000L

    /** The one weak rule. Swap the estimator here, and only here. An empty password is not judged. */
    fun isWeak(password: String): Boolean = password.isNotEmpty() && passwordStrengthScore(password) < WEAK_BELOW_SCORE

    /** When the current password was set: its newest replacement on this phone, else when the login was added. */
    fun passwordSetAt(createdAt: Long, newestReplacedAt: Long?): Long = newestReplacedAt ?: createdAt

    /** Over a year since [setAt]. An unknown (0) or future time never counts. */
    fun isOld(setAt: Long, now: Long): Boolean = setAt > 0 && now - setAt > OLD_AFTER_DAYS * DAY_MS

    /**
     * Logins whose passwords are exactly equal and whose sites differ: every password used on at least two
     * [HealthLogin.siteKey]s, with all the logins that use it. Two accounts on one site sharing a password are not
     * listed. Largest group first, then by name.
     */
    fun reusedGroups(logins: List<HealthLogin>): List<List<HealthLogin>> =
        logins.asSequence().filter { it.password.isNotEmpty() }
            .groupBy { it.password }.values
            .filter { group -> group.mapTo(HashSet()) { it.siteKey }.size >= 2 }
            .map { group -> group.sortedWith(byName) }
            .sortedWith(compareByDescending<List<HealthLogin>> { it.size }.thenBy { nameKey(it.first()) }.thenBy { it.first().id })

    /**
     * The login editor's "Also used by N other logins": how many of [others] (every other saved login) use
     * [password], when at least one of them is on a site other than [siteKey]. 0 otherwise, the same rule as
     * [reusedGroups].
     */
    fun alsoUsedBy(password: String, siteKey: String, others: List<HealthLogin>): Int {
        if (password.isEmpty()) return 0
        val sharing = others.filter { it.password == password }
        return if (sharing.any { it.siteKey != siteKey }) sharing.size else 0
    }

    fun report(logins: List<HealthLogin>, ignored: Set<String>, now: Long): PasswordHealthReport {
        val issues = HashMap<String, MutableSet<HealthIssue>>()
        fun mark(id: String, issue: HealthIssue) { issues.getOrPut(id) { linkedSetOf() } += issue }

        val groups = reusedGroups(logins)
        groups.forEach { group -> group.forEach { mark(it.id, HealthIssue.REUSED) } }
        val sorted = logins.sortedWith(byName)
        val weak = sorted.filter { isWeak(it.password) }
        weak.forEach { mark(it.id, HealthIssue.WEAK) }
        val old = sorted.filter { it.password.isNotEmpty() }.mapNotNull { login ->
            val setAt = passwordSetAt(login.createdAt, login.newestReplacedAt)
            if (isOld(setAt, now)) OldPassword(login.id, setAt, login.newestReplacedAt != null) else null
        }.sortedBy { it.setAt }
        old.forEach { mark(it.loginId, HealthIssue.OLD) }

        return PasswordHealthReport(
            reused = groups.map { group -> ReusedPasswordGroup(group.map { it.id }, group.map { it.id }.filter { it !in ignored }) }
                .filter { it.shownIds.isNotEmpty() },
            weak = weak.map { it.id }.filter { it !in ignored },
            old = old.filter { it.loginId !in ignored },
            ignored = sorted.map { it.id }.filter { it in ignored },
            issues = issues,
        )
    }

    /** [ignoredIds] with [id] added (as the newest) or removed, keeping at most [MAX_IGNORED]. */
    fun withIgnored(ignoredIds: List<String>, id: String, ignore: Boolean): List<String> {
        val without = ignoredIds.filter { it != id }
        val storable = id.isNotBlank() && id.none { it == '\n' || it == '\r' }
        return if (ignore && storable) (without + id).takeLast(MAX_IGNORED) else without
    }

    private fun nameKey(login: HealthLogin): String = login.title.trim().lowercase(Locale.ROOT)
    private val byName = compareBy<HealthLogin> { nameKey(it) }.thenBy { it.id }
}
