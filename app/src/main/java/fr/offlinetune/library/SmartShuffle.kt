package fr.offlinetune.library

import kotlin.math.pow
import kotlin.random.Random

/**
 * « Aléatoire » that feels random to a listener rather than to a dice:
 * - songs never played on this phone come first (in random order);
 * - then the others, drawn at random but weighted: rarely played and long-unheard songs tend to come before the
 *   ones heard a lot or lately;
 * - the same artist does not come twice in a row when that can be avoided.
 */
object SmartShuffle {
    private const val DAY = 86_400_000L
    /** A song heard today weighs this much of one heard [FRESH_DAYS] days ago or more. */
    private const val RECENT_WEIGHT = 0.15
    private const val FRESH_DAYS = 60.0

    fun <T> order(items: List<T>, key: (T) -> String, artist: (T) -> String, stats: PlayStats, now: Long, random: Random = Random.Default): List<T> {
        if (items.size < 2) return items
        val (unplayed, played) = items.partition { stats.count(key(it)) == 0 }
        // Weighted random order (Efraimidis–Spirakis): sort by u^(1/w), u uniform in (0, 1). Each song's draw is made
        // once, before sorting (a draw per comparison would break the sort).
        val weighted = played.map { t ->
            val days = (now - stats.lastPlayed(key(t))).coerceAtLeast(0) / DAY.toDouble()
            val freshness = RECENT_WEIGHT + (1 - RECENT_WEIGHT) * (days / FRESH_DAYS).coerceAtMost(1.0)
            val w = freshness / (1 + stats.count(key(t)))
            t to random.nextDouble(1e-12, 1.0).pow(1 / w)
        }.sortedByDescending { it.second }.map { it.first }
        val first = spread(unplayed.shuffled(random), artist, last = null)
        return first + spread(weighted, artist, last = first.lastOrNull()?.let(artist))
    }

    /**
     * Keeps [seq]'s order as much as possible while avoiding the same artist twice in a row. An artist that holds
     * half of what is left must be taken now, or it could not be spread any more.
     */
    private fun <T> spread(seq: List<T>, artistOf: (T) -> String, last: String?): List<T> {
        fun a(t: T) = artistOf(t).trim().lowercase().ifEmpty { "\u0000" + System.identityHashCode(t) }
        val left = seq.toMutableList()
        val counts = left.groupingBy { a(it) }.eachCount().toMutableMap()
        val out = ArrayList<T>(seq.size)
        var prev = last?.trim()?.lowercase()
        while (left.isNotEmpty()) {
            val n = left.size
            // After one other song, n - 1 places are left: an artist can still be spread over them if it holds at most
            // half of them, rounded up (= n / 2).
            val forced = counts.entries.firstOrNull { it.key != prev && it.value > n / 2 }?.key
            val i = when {
                forced != null -> left.indexOfFirst { a(it) == forced }
                else -> left.indexOfFirst { a(it) != prev }.takeIf { it >= 0 } ?: 0
            }
            val t = left.removeAt(i)
            val k = a(t)
            counts[k] = counts.getValue(k) - 1
            if (counts[k] == 0) counts.remove(k)
            out += t
            prev = k
        }
        return out
    }
}

/** Library songs in « Aléatoire » order (see [SmartShuffle]). */
fun List<LibTrack>.smartShuffled(stats: PlayStats): List<LibTrack> =
    SmartShuffle.order(this, { it.uri }, { it.artist }, stats, System.currentTimeMillis())
