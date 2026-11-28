package fr.offlinetune.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class SmartShuffleTest {
    private data class Song(val uri: String, val artist: String)

    private val day = 86_400_000L
    private val now = 1_000 * day

    private fun order(songs: List<Song>, stats: PlayStats, seed: Int) =
        SmartShuffle.order(songs, { it.uri }, { it.artist }, stats, now, Random(seed))

    @Test fun `songs never played come first`() {
        val stats = PlayStats()
        val songs = (1..30).map { Song("s$it", "a${it % 7}") }
        // s1..s10 played, the rest never.
        for (i in 1..10) stats.record("s$i") { now - i * day }
        repeat(50) { seed ->
            val o = order(songs, stats, seed)
            assertEquals(songs.toSet(), o.toSet())
            assertEquals(songs.size, o.size)
            assertTrue(o.take(20).none { it.uri in (1..10).map { i -> "s$i" } }, "played song before an unplayed one: $o")
        }
    }

    @Test fun `among played songs, the ones heard a lot and lately tend to come last`() {
        val stats = PlayStats()
        val songs = (1..20).map { Song("s$it", "a$it") }
        // s1: played 30 times, yesterday. s20: once, two months ago.
        repeat(30) { stats.record("s1") { now - day } }
        stats.record("s20") { now - 60 * day }
        for (i in 2..19) stats.record("s$i") { now - 10 * day }
        var s1 = 0.0; var s20 = 0.0; var others = 0.0
        repeat(400) { seed ->
            val o = order(songs, stats, seed)
            s1 += o.indexOfFirst { it.uri == "s1" }; s20 += o.indexOfFirst { it.uri == "s20" }
            others += (2..19).sumOf { i -> o.indexOfFirst { it.uri == "s$i" } } / 18.0
        }
        // Places 0..19, 9.5 on average for a plain shuffle.
        assertTrue(s1 / 400 > 16, "s1 average place ${s1 / 400}")
        assertTrue(s20 / 400 < others / 400 - 1.5, "s20 average place ${s20 / 400}, others ${others / 400}")
    }

    @Test fun `the same artist is not played twice in a row when it can be avoided`() {
        val stats = PlayStats()
        val songs = (1..12).map { Song("x$it", "X") } + (1..12).map { Song("y$it", "Y") } + (1..12).map { Song("z$it", "Z") }
        repeat(50) { seed ->
            val o = order(songs, stats, seed)
            assertTrue(o.zipWithNext().none { (a, b) -> a.artist == b.artist }, "artist twice in a row: ${o.map { it.artist }}")
        }
    }

    @Test fun `a whole library is shuffled quickly`() {
        val stats = PlayStats()
        val songs = (1..2100).map { Song("s$it", "a${it % 300}") }
        for (i in 1..1500 step 2) repeat(i % 5 + 1) { stats.record("s$i") { now - (i % 90) * day } }
        val t0 = System.nanoTime()
        val o = order(songs, stats, 7)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(songs.toSet(), o.toSet())
        assertTrue(ms < 1500, "took $ms ms")
    }

    @Test fun `small lists are fine`() {
        val stats = PlayStats()
        assertEquals(emptyList<Song>(), order(emptyList(), stats, 1))
        assertEquals(listOf(Song("a", "A")), order(listOf(Song("a", "A")), stats, 1))
    }
}
