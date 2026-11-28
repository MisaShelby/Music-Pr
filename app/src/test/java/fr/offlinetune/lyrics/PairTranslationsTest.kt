package fr.offlinetune.lyrics

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PairTranslationsTest {
    @Test fun `each line gets its own translation, blank lines none`() {
        val lines = listOf("Hello", "", "World", "  ")
        // The translator only sees the non-blank lines, in order.
        assertEquals(listOf("Bonjour", null, "Monde", null), pairTranslations(lines, listOf("Bonjour", "Monde")))
    }

    @Test fun `a missing translation never shifts the following ones`() {
        val lines = listOf("a", "b", "c")
        assertEquals(listOf("A", "B", null), pairTranslations(lines, listOf("A", "B")))
    }

    @Test fun `identical translation is not repeated`() {
        assertEquals(listOf(null, "Deux"), pairTranslations(listOf("Oh", "Two"), listOf("Oh", "Deux")))
    }

    @Test fun `only lyric text is sent, not markers`() {
        assertEquals(listOf("Hello"), linesToTranslate(listOf("Hello", "", "♪", "   ")))
    }
}
