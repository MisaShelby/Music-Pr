package fr.offlinetune.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FavoritesStoreTest {
    @TempDir lateinit var dir: File

    @Test fun `toggle adds then removes`() {
        val s = FavoritesStore(File(dir, "f.json"))
        assertTrue(s.toggle("a", now = 10))
        assertTrue(s.isFavorite("a"))
        assertFalse(s.toggle("a", now = 20))
        assertFalse(s.isFavorite("a"))
    }

    @Test fun `favourites survive a restart with their date`() {
        val f = File(dir, "f.json")
        FavoritesStore(f).apply { toggle("a", 10); toggle("b", 30) }
        assertEquals(mapOf("a" to 10L, "b" to 30L), FavoritesStore(f).all)
    }

    @Test fun `a broken file starts empty`() {
        val f = File(dir, "f.json").apply { writeText("[oops") }
        assertEquals(emptyMap<String, Long>(), FavoritesStore(f).all)
    }
}
