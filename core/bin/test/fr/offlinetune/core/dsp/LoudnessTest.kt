package fr.offlinetune.core.dsp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

class LoudnessTest {
    private fun stereoSine(rate: Int, seconds: Int, freq: Double, peakDbfs: Double): FloatArray {
        val a = 10.0.pow(peakDbfs / 20)
        return FloatArray(rate * seconds * 2) { i -> (a * sin(2 * PI * freq * (i / 2) / rate)).toFloat() }
    }

    private fun measure(rate: Int, pcm: FloatArray): LoudnessMeter {
        val m = LoudnessMeter(rate, 2)
        var f = 0; val frames = pcm.size / 2
        while (f < frames) { val n = minOf(4096, frames - f); m.add(pcm.copyOfRange(f * 2, (f + n) * 2), n); f += n }
        return m
    }

    @Test fun `stereo 1 kHz sine peaking at -23 dBFS measures -23 LUFS`() {
        // EBU Tech 3341, case 1.
        assertEquals(-23.0, measure(48_000, stereoSine(48_000, 20, 1000.0, -23.0)).integratedLufs()!!, 0.1)
        assertEquals(-23.0, measure(44_100, stereoSine(44_100, 20, 1000.0, -23.0)).integratedLufs()!!, 0.1)
    }

    @Test fun `peak is the largest sample`() {
        assertEquals(10.0.pow(-23.0 / 20), measure(48_000, stereoSine(48_000, 2, 1000.0, -23.0)).peak, 1e-3)
    }

    @Test fun `silence is gated`() {
        assertNull(measure(48_000, FloatArray(48_000 * 4)).integratedLufs())
    }

    @Test fun `gain tags in their usual spellings`() {
        assertEquals(-6.52, ReplayGain.parseGainTag("-6.52 dB")!!, 1e-9)
        assertEquals(1.2, ReplayGain.parseGainTag("+1.2 dB")!!, 1e-9)
        assertEquals(-6.52, ReplayGain.parseGainTag(" -6.52 ")!!, 1e-9)
        assertEquals(-3.5, ReplayGain.parseGainTag("-3,5 dB")!!, 1e-9)
        assertNull(ReplayGain.parseGainTag("loud"))
        assertNull(ReplayGain.parseGainTag(""))
    }

    @Test fun `opus r128 gains are moved to the replaygain reference`() {
        assertEquals(5.0, ReplayGain.opusR128ToDb(0), 1e-9)
        assertEquals(0.0, ReplayGain.opusR128ToDb(-1280), 1e-9)
    }

    @Test fun `gain from loudness uses the -18 LUFS reference`() {
        assertEquals(-4.0, ReplayGain.gainDb(-14.0), 1e-9)
    }

    @Test fun `noClip caps the boost by the peak`() {
        assertEquals(1.25f, ReplayGain.linearGain(10.0, 0.0, peak = 0.8, noClip = true), 1e-4f)
        assertEquals(10.0.pow(10.0 / 20).toFloat(), ReplayGain.linearGain(10.0, 0.0, peak = 0.8, noClip = false), 1e-4f)
        assertEquals(10.0.pow(-2.0 / 20).toFloat(), ReplayGain.linearGain(-5.0, 3.0, peak = null, noClip = true), 1e-4f)
        assertEquals(1f, ReplayGain.linearGain(Double.NaN, 0.0, null, true))
        assertEquals(1f, ReplayGain.linearGain(Double.POSITIVE_INFINITY, 0.0, null, true))
    }

    @Test fun `album loudness is a power mean`() {
        assertEquals(-12.6, ReplayGain.albumLufs(listOf(-10.0, -20.0))!!, 0.1)
        assertNull(ReplayGain.albumLufs(emptyList()))
    }
}
