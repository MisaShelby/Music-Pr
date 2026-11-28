package fr.offlinetune.playback

import fr.offlinetune.library.LibTrack
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AutoTreeTest {
    private fun t(uri: String, album: String? = "Al", artist: String = "A", n: Int? = null) =
        LibTrack(uri, "T$uri", artist, album, null, null, n, 1000, null, null, 1)

    private val tracks = listOf(t("1", n = 2), t("2", n = 1), t("3", album = "Bo", artist = "B"))
    private val data = AutoData(tracks, favorites = mapOf("3" to 5L, "1" to 9L), recent = listOf("2"), most = listOf("1", "3"),
        playlists = listOf(AutoPlaylist("p1", "Route", listOf(tracks[2], tracks[0]))))

    @Test fun `root lists the folders even for an empty library`() {
        // Android Auto shows about 4 root entries, folders only.
        val root = AutoTree.children(AutoTree.ROOT, AutoData.EMPTY)
        assertEquals(listOf("Favoris", "Récents", "Bibliothèque", "Aléatoire"), root.map { it.title })
        assertTrue(root.all { it.browsable && !it.playable })
        assertEquals(listOf("Plus écoutés", "Playlists", "Albums", "Artistes"), AutoTree.children("library", AutoData.EMPTY).map { it.title })
        assertEquals(listOf("Tout mélanger"), AutoTree.children("shufflefolder", AutoData.EMPTY).map { it.title })
        assertTrue(AutoTree.children("fav", AutoData.EMPTY).isEmpty())
    }

    @Test fun `favourites newest first, playable`() {
        val fav = AutoTree.children("fav", data)
        assertEquals(listOf("T1", "T3"), fav.map { it.title })
        assertTrue(fav.all { it.playable && !it.browsable })
    }

    @Test fun `albums open on their songs in track order`() {
        val albums = AutoTree.children("albums", data)
        assertEquals(listOf("Al", "Bo"), albums.map { it.title })
        assertEquals(listOf("T2", "T1"), AutoTree.children(albums[0].id, data).map { it.title })
    }

    @Test fun `playing a song queues its whole folder from it`() {
        val songs = AutoTree.children("pl:p1", data)
        val (queue, start) = AutoTree.queueFor(songs[1].id, data)!!
        assertEquals(listOf("3", "1"), queue.map { it.uri })
        assertEquals(1, start)
    }

    @Test fun `unknown ids give nothing`() {
        assertTrue(AutoTree.children("nope", data).isEmpty())
        assertNull(AutoTree.queueFor("track:zzz|9", data))
    }

    @Test fun `voice search finds songs by title or artist`() {
        assertEquals(listOf("3"), AutoTree.search("b", data).map { it.uri }) // artist B
        assertEquals(listOf("1"), AutoTree.search("T1", data).map { it.uri })
        assertTrue(AutoTree.search("zzz", data).isEmpty())
    }
}
