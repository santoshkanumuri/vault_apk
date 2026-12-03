package com.privatevault.app.security

/**
 * Which saved logins earn "Most used". Nuvori for Windows and its browser extension use the same rule
 * (`src-tauri/src/item_usage.rs` there). Uses are counted on each device and never sync.
 *
 * A login earns it when this device used it at least [MIN_USES] times, it is still in use (its score, a use count
 * that halves every 30 days, is at least [MIN_SCORE]), it is ahead of every other login for the same site, and it is
 * one of the [MAX_BADGES] highest scores in the vault. A login that is the only one for its site earns it too, so a
 * modest vault still shows the logins its owner uses most.
 *
 * Plain Kotlin on purpose: no Android or Room types, so the rule runs in JVM unit tests.
 */
internal object MostUsedRule {
    /** Uses on this device before a login can earn the badge, so a tap or two never does. */
    const val MIN_USES = 3
    /** About one use today, or three a month and a half ago: a login not used for a few months drops out. */
    const val MIN_SCORE = 1.0
    /** At most this many logins in the vault carry the badge at once. */
    const val MAX_BADGES = 10

    /** One used login: [site] groups the logins of one website, [score] is its score now, [count] its plain total. */
    data class Candidate(val id: String, val site: String, val score: Double, val count: Int)

    /**
     * The ids that earn the badge. Logins never used on this device can be left out: they can't win and can't block
     * one that does. A tie at the top of a site has no winner, since a badge on either would be a guess.
     */
    fun pick(candidates: Collection<Candidate>): Set<String> {
        val winners = candidates.distinctBy { it.id }.groupBy { it.site }.values.mapNotNull { group ->
            val ranked = group.sortedByDescending { it.score }
            val top = ranked[0]
            val ahead = ranked.size == 1 || top.score > ranked[1].score
            top.takeIf { ahead && it.count >= MIN_USES && it.score >= MIN_SCORE }
        }
        return winners.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.id })
            .take(MAX_BADGES).mapTo(LinkedHashSet()) { it.id }
    }
}
