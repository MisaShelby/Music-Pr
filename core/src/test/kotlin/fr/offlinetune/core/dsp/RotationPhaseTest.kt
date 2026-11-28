package fr.offlinetune.core.dsp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RotationPhaseTest {
    @Test fun `phase advances by turns per frame and wraps`() {
        val p = RotationPhase()
        p.advance(frames = 48_000 * 4, periodSec = 8f, sampleRate = 48_000)
        assertEquals(0.5, p.turns, 1e-9)
        p.advance(frames = 48_000 * 6, periodSec = 8f, sampleRate = 48_000)
        assertEquals(0.25, p.turns, 1e-9) // 1.25 turns → wrapped
    }

    @Test fun `changing the period never moves the current position`() {
        val p = RotationPhase()
        p.advance(48_000, 8f, 48_000)
        val before = p.turns
        p.advance(0, 9f, 48_000)
        assertEquals(before, p.turns, 1e-12)
        p.advance(48_000, 9f, 48_000)
        assertEquals(before + 1.0 / 9, p.turns, 1e-9)
    }

    @Test fun `sync takes another player's position`() {
        val p = RotationPhase()
        p.syncTo(0.7)
        assertEquals(0.7, p.turns, 1e-12)
    }
}
