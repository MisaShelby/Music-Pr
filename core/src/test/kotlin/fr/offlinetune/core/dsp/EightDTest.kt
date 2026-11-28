package fr.offlinetune.core.dsp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class EightDTest {
    private val rate = 48_000

    @Test fun `ear gains are constant power`() {
        for (i in 0 until 36) {
            val (l, r) = EightD.earGains(i * 2 * PI / 36)
            assertEquals(1.0, l * l + r * r, 1e-6)
        }
        assertTrue(EightD.earGains(PI / 2).second > 0.99)
        assertTrue(EightD.earGains(-PI / 2).first > 0.99)
    }

    @Test fun `itd never exceeds 0_6 ms`() {
        val max = (0 until 360).maxOf { abs(EightD.itdSamples(it * PI / 180, rate)) }
        assertTrue(max <= 0.0006 * rate + 1e-9, "max $max")
        assertEquals(0.0, EightD.itdSamples(0.0, rate), 1e-9)
    }

    private fun sine(frames: Int) = FloatArray(frames * 2) { i -> (0.5 * sin(2 * PI * 440 * (i / 2) / rate)).toFloat() }

    /** Angle grows by [step] radians per frame from [a0]. */
    private fun run(e: EightD, input: FloatArray, a0: Double, step: Double, depth: Float, mix: Float): FloatArray {
        val out = input.copyOf()
        val chunk = 512
        var f = 0
        val frames = input.size / 2
        while (f < frames) {
            val n = minOf(chunk, frames - f)
            val buf = out.copyOfRange(f * 2, (f + n) * 2)
            e.process(buf, n, a0 + step * f, step, depth, mix)
            buf.copyInto(out, f * 2)
            f += n
        }
        return out
    }

    @Test fun `a rotating tone moves smoothly`() {
        val frames = 2 * rate
        val out = run(EightD(rate), sine(frames), 0.0, 2 * PI / (8.0 * rate), 1f, 1f)
        // No clicks: consecutive samples of a 440 Hz tone never jump by more than a sine step allows.
        for (c in 0..1) for (f in 1 until frames) {
            val d = abs(out[f * 2 + c] - out[(f - 1) * 2 + c])
            assertTrue(d < 0.2f, "jump $d at frame $f ch $c")
        }
        // First quarter turn (front → right): the right ear is clearly louder.
        fun rms(c: Int, from: Int, to: Int) = sqrt((from until to).sumOf { out[it * 2 + c].toDouble() * out[it * 2 + c] } / (to - from))
        val q = rate // 1 s ≈ an eighth of a turn, past the front
        val l = rms(0, q, 2 * q); val r = rms(1, q, 2 * q)
        assertTrue(20 * log10(r / l) > 3, "L=$l R=$r")
    }

    @Test fun `mix 0 leaves the sound untouched`() {
        val input = sine(rate)
        val out = run(EightD(rate), input, 1.0, 0.0, 1f, 0f)
        for (i in 4096 * 2 until input.size) assertEquals(input[i], out[i], 1e-6f)
    }

    @Test fun `far ear delay is right at 384 kHz`() {
        val rate = 384_000
        val e = EightD(rate)
        val frames = 4096
        val angle = PI / 3 // front-right: the left ear still hears the source, later
        // Let the effect fade in fully on silence, then send a centred click.
        repeat(100) { e.process(FloatArray(frames * 2), frames, angle, 0.0, depth = 1f, mix = 1f) }
        val buf = FloatArray(frames * 2)
        buf[0] = 1f; buf[1] = 1f
        e.process(buf, frames, angle, 0.0, depth = 1f, mix = 1f)
        // 0.6 ms × sin(60°) × 384 kHz ≈ 200 samples between the ears (before any reverb, which starts after ~30 ms).
        val win = 0 until 400
        val peakL = win.maxByOrNull { abs(buf[it * 2]) }!!
        val peakR = win.maxByOrNull { abs(buf[it * 2 + 1]) }!!
        assertTrue(peakL - peakR in 185..215, "left peak $peakL right peak $peakR")
    }
}
