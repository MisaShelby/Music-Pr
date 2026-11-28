package fr.offlinetune.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AccentTest {
    private val pink = 0xFFF06292.toInt()     // large pink background
    private val red = 0xFFE53935.toInt()      // small, more vivid red detail
    private val nearBlack = 0xFF101014.toInt()
    private val grey = 0xFF8A8A8A.toInt()

    @Test fun `the colour covering the most surface wins over a vivid detail`() {
        assertEquals(pink, pickAccent(listOf(Swatch(red, 40), Swatch(pink, 900), Swatch(nearBlack, 2000))))
    }

    @Test fun `greys and near-blacks are never picked`() {
        assertEquals(red, pickAccent(listOf(Swatch(nearBlack, 5000), Swatch(grey, 3000), Swatch(red, 10))))
    }

    @Test fun `nothing colourful enough means no pick`() {
        assertNull(pickAccent(listOf(Swatch(nearBlack, 5000), Swatch(grey, 3000))))
        assertNull(pickAccent(emptyList()))
    }
}
