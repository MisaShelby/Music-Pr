package fr.offlinetune.playback.formats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class DsdToPcmTest {
    companion object {
        /** 2nd-order delta-sigma modulator: [seconds] of a sine at [freq]/[amp], DSD at [rate], packed LSB-first. */
        fun dsdSine(rate: Int, seconds: Double, freq: Double, amp: Double): ByteArray {
            val bits = (rate * seconds).toInt() / 8 * 8
            val out = ByteArray(bits / 8)
            var i1 = 0.0; var i2 = 0.0; var y = 0.0
            for (n in 0 until bits) {
                val x = amp * sin(2 * PI * freq * n / rate)
                i1 += x - y
                i2 += i1 - y
                y = if (i2 >= 0) 1.0 else -1.0
                if (y > 0) out[n / 8] = (out[n / 8].toInt() or (1 shl (n % 8))).toByte()
            }
            return out
        }
    }

    /** Amplitude and residual RMS of the best-fitting sine at [freq] (least squares on sin/cos). */
    private fun fit(x: FloatArray, rate: Int, freq: Double, from: Int): Pair<Double, Double> {
        var ss = 0.0; var sc = 0.0; var cc = 0.0; var xs = 0.0; var xc = 0.0
        for (n in from until x.size) {
            val s = sin(2 * PI * freq * n / rate); val c = cos(2 * PI * freq * n / rate)
            ss += s * s; sc += s * c; cc += c * c; xs += x[n] * s; xc += x[n] * c
        }
        val det = ss * cc - sc * sc
        val a = (xs * cc - xc * sc) / det; val b = (xc * ss - xs * sc) / det
        var r = 0.0
        for (n in from until x.size) {
            val e = x[n] - (a * sin(2 * PI * freq * n / rate) + b * cos(2 * PI * freq * n / rate)); r += e * e
        }
        return sqrt(a * a + b * b) to sqrt(r / (x.size - from))
    }

    @Test fun `a DSD64 sine comes back as the same sine at 88_2 kHz`() {
        val conv = DsdToPcm(2_822_400)
        assertEquals(88_200, conv.outputRate)
        val dsd = dsdSine(2_822_400, 0.2, 1000.0, 0.5)
        val pcm = conv.convert(dsd)
        assertEquals(dsd.size * 8 / 32, pcm.size)
        val (amp, noise) = fit(pcm, 88_200, 1000.0, from = 1000)
        assertEquals(0.5, amp, 0.02)
        assertTrue(noise < 0.01, "noise $noise")
    }

    @Test fun `DSD128 decimates to 88_2 kHz too`() {
        val conv = DsdToPcm(5_644_800)
        assertEquals(88_200, conv.outputRate)
        val pcm = conv.convert(dsdSine(5_644_800, 0.1, 440.0, 0.4))
        val (amp, noise) = fit(pcm, 88_200, 440.0, from = 1000)
        assertEquals(0.4, amp, 0.02)
        assertTrue(noise < 0.01, "noise $noise")
    }

    @Test fun `conversion is the same in one go or in pieces`() {
        val dsd = dsdSine(2_822_400, 0.05, 1000.0, 0.5)
        val whole = DsdToPcm(2_822_400).convert(dsd)
        val c = DsdToPcm(2_822_400)
        val parts = c.convert(dsd.copyOfRange(0, 4096)) + c.convert(dsd.copyOfRange(4096, dsd.size))
        assertEquals(whole.size, parts.size)
        for (i in whole.indices) assertEquals(whole[i], parts[i], 1e-6f)
    }
}
