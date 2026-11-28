package fr.offlinetune.core.dsp

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class DspChainSpaceTest {
    private val sr = 48_000

    private fun noise(frames: Int, channels: Int, seed: Int = 1): FloatArray {
        val r = Random(seed)
        return FloatArray(frames * channels) { (r.nextFloat() - 0.5f) * 0.4f }
    }

    /** Runs [input] through a fresh chain in 480-frame buffers, the 8D phase advancing with the samples. */
    private fun run(s: DspSettings, input: FloatArray, channels: Int, gain: Float = 1f, periodAt: (Int) -> Float = { s.eightDPeriodSec }): FloatArray {
        val chain = DspChain().apply { configure(s, sr, channels) }
        val phase = RotationPhase()
        val out = input.copyOf()
        var f = 0; val frames = input.size / channels
        while (f < frames) {
            val n = minOf(480, frames - f)
            val buf = out.copyOfRange(f * channels, (f + n) * channels)
            val period = periodAt(f)
            chain.configure(s.copy(eightDPeriodSec = period), sr, channels)
            chain.process(buf, n, gain, phase.turns)
            phase.advance(n, period, sr)
            buf.copyInto(out, f * channels); f += n
        }
        return out
    }

    private val flat = DspSettings(limiter = false)

    @Test fun `default gain and clock change nothing`() {
        val input = noise(sr, 2)
        val chain = DspChain().apply { configure(flat, sr, 2) }
        val a = input.copyOf().also { chain.process(it, sr) }
        assertArrayEquals(input, a, 1e-6f)
    }

    @Test fun `gain scales the sound`() {
        val input = noise(sr, 2)
        val out = run(flat, input, 2, gain = 0.5f)
        for (i in sr until input.size) assertEquals(input[i] * 0.5f, out[i], 1e-4f) // after the ~30 ms ramp
    }

    @Test fun `disabled chain ignores gain and effects`() {
        val input = noise(sr, 2)
        val out = run(flat.copy(enabled = false, eightD = true), input, 2, gain = 2f)
        assertArrayEquals(input, out, 0f)
    }

    @Test fun `8D and spatial are exclusive`() {
        val input = noise(sr, 2)
        val both = run(flat.copy(eightD = true, spatial = "WIDE"), input, 2)
        val eightOnly = run(flat.copy(eightD = true), input, 2)
        assertArrayEquals(eightOnly, both, 1e-6f)
    }

    @Test fun `8D changes stereo sound`() {
        val input = noise(sr, 2)
        val out = run(flat.copy(eightD = true), input, 2)
        assertTrue((sr until input.size).any { kotlin.math.abs(out[it] - input[it]) > 1e-3f })
    }

    @Test fun `mono and multichannel sources are left alone by 8D and spatial`() {
        for (ch in listOf(1, 6)) {
            val input = noise(sr / 2, ch)
            val out = run(flat.copy(eightD = true, spatial = "WIDE"), input, ch)
            assertArrayEquals(input, out, 1e-6f, "channels $ch")
        }
    }

    @Test fun `changing the 8D speed while playing does not click`() {
        val frames = sr * 2
        val tone = FloatArray(frames * 2) { i -> (0.3 * kotlin.math.sin(2 * kotlin.math.PI * 220 * (i / 2) / sr)).toFloat() }
        // Speed slider moved every 0.1 s.
        val out = run(flat.copy(eightD = true), tone, 2) { f -> 4f + (f / (sr / 10)) % 16 }
        for (c in 0..1) for (f in sr / 10 until frames) {
            val d = kotlin.math.abs(out[f * 2 + c] - out[(f - 1) * 2 + c])
            assertTrue(d < 0.08f, "jump $d at frame $f")
        }
    }

    @Test fun `replaygain applies from the very first sample`() {
        val input = noise(sr / 10, 2)
        val out = run(flat, input, 2, gain = 0.25f)
        for (i in 0 until 200) assertEquals(input[i] * 0.25f, out[i], 1e-4f)
    }
}
