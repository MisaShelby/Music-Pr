package fr.offlinetune.ui.download

/**
 * Artists « For you » starts from: the most listened ones ([played] = artist → plays of one song, summed), completed
 * with the artists most present in the library ([library], one entry per song) while fewer than 3 come from plays.
 */
fun forYouArtists(played: List<Pair<String, Int>>, library: List<String>, n: Int = 5): List<String> {
    val byPlays = played.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
        .entries.sortedByDescending { it.value }.map { it.key }
    if (byPlays.size >= 3) return byPlays.take(n)
    val byPresence = library.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    return (byPlays + byPresence).distinct().take(n)
}
