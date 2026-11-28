package fr.offlinetune.core.dsp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class SpatialTest {
    private val rate = 48_000

    private fun run(level: SpatialLevel, input: FloatArray): FloatArray {
        val s = Spatial(rate)
        val out = input.copyOf()
        var f = 0; val frames = input.size / 2
        while (f < frames) {
            val n = minOf(480, frames - f)
            val buf = out.copyOfRange(f * 2, (f + n) * 2)
            s.process(buf, n, level)
            buf.copyInto(out, f * 2); f += n
        }
        return out
    }

    @Test fun `mono input stays centred`() {
        val input = FloatArray(rate * 2) { i -> (0.4 * sin(2 * PI * 300 * (i / 2) / rate)).toFloat() }
        for (level in SpatialLevel.entries) {
            val out = run(level, input)
            for (f in 0 until rate) assertTrue(abs(out[f * 2] - out[f * 2 + 1]) < 1e-4f, "$level frame $f")
        }
    }

    @Test fun `wider level raises side energy`() {
        val r = Random(3)
        val input = FloatArray(rate * 2) { (r.nextFloat() - 0.5f) * 0.5f }
        fun sideOverMid(o: FloatArray): Double {
            var m = 0.0; var s = 0.0
            for (f in rate / 2 until rate) { val l = o[f * 2]; val rr = o[f * 2 + 1]; m += (l + rr) * (l + rr); s += (l - rr) * (l - rr) }
            return sqrt(s / m)
        }
        val ratios = SpatialLevel.entries.map { sideOverMid(run(it, input)) }
        for (i in 1 until ratios.size) assertTrue(ratios[i] > ratios[i - 1], "ratios $ratios")
    }

    @Test fun `OFF is transparent after the ramp`() {
        val r = Random(5)
        val input = FloatArray(rate * 2) { (r.nextFloat() - 0.5f) * 0.5f }
        val out = run(SpatialLevel.OFF, input)
        for (i in 4096 * 2 until input.size) assertEquals(input[i], out[i], 1e-6f)
    }

    @Test fun `reflections keep their delays at 192 kHz`() {
        val rate = 192_000
        val s = Spatial(rate)
        val frames = rate / 20 // 50 ms
        val buf = FloatArray(frames * 2)
        buf[1] = 1f // impulse on the right
        // Let the level ramp settle first on silence, then send the impulse.
        repeat(20) { s.process(FloatArray(4800 * 2), 4800, SpatialLevel.WIDE) }
        s.process(buf, frames, SpatialLevel.WIDE)
        // The last reflection (24.9 ms) must land on the left near 24.9 ms, not be squeezed earlier.
        val at = (0.0249 * rate).toInt()
        val near = (at - 3..at + 3).maxOf { kotlin.math.abs(buf[it * 2].toDouble()) }
        assertTrue(near > 0.01, "no reflection at 24.9 ms: $near")
    }
}
