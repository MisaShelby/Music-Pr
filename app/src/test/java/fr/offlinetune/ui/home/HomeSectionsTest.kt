package fr.offlinetune.ui.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HomeSectionsTest {
    @Test fun `saved order is kept, hidden ones removed`() {
        assertEquals(
            listOf(HomeSection.FAVORITES, HomeSection.RESUME, HomeSection.RECENT, HomeSection.NEVER, HomeSection.PLAYLISTS, HomeSection.FOR_YOU),
            orderedSections(listOf("FAVORITES", "RESUME", "RECENT", "MOST", "NEVER", "PLAYLISTS", "FOR_YOU"), setOf("MOST")),
        )
    }

    @Test fun `unknown names are ignored and missing sections come last`() {
        val got = orderedSections(listOf("GONE", "RECENT"), emptySet())
        assertEquals(HomeSection.RECENT, got.first())
        assertEquals(HomeSection.entries.toSet(), got.toSet())
        assertEquals(HomeSection.entries.size, got.size)
    }

    @Test fun `for you never shows the same song twice (duplicate keys crash the list)`() {
        fun hit(url: String) = fr.offlinetune.core.search.ProviderHit(fr.offlinetune.core.search.Provider.DEEZER, url, "t", "a", album = null, durationSec = null, isrc = null, coverUrl = null, quality = "")
        val rows = listOf(
            fr.offlinetune.core.search.RecRow.Tracks("Populaire", listOf(hit("u1"), hit("u2"))),
            fr.offlinetune.core.search.RecRow.Tracks("Si vous aimez", listOf(hit("u2"), hit("u3"))),
        )
        assertEquals(listOf("u1", "u2", "u3"), forYouHits(rows, 20).map { it.url })
    }
}
