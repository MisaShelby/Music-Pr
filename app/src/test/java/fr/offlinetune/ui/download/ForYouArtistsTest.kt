package fr.offlinetune.ui.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForYouArtistsTest {
    @Test fun `most played artists first`() {
        val played = listOf("A" to 3, "B" to 10, "A" to 9, "C" to 1, "D" to 2)
        assertEquals(listOf("A", "B", "D", "C"), forYouArtists(played, library = listOf("Z", "Z"), n = 4))
    }

    @Test fun `few plays are completed with the library's artists`() {
        assertEquals(listOf("A", "Z", "Y"), forYouArtists(listOf("A" to 2), library = listOf("Y", "Z", "Z", "A"), n = 3))
    }

    @Test fun `no plays at all uses the library`() {
        assertEquals(listOf("Z", "Y"), forYouArtists(emptyList(), library = listOf("Y", "Z", "Z"), n = 5))
    }
}
