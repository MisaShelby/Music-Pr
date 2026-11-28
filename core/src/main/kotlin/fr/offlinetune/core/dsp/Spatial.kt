package fr.offlinetune.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

/** « Son spatial » levels: stereo width applied after the crossfeed and the room. */
enum class SpatialLevel(val width: Double, internal val crossfeed: Double, internal val room: Double) {
    OFF(1.0, 0.0, 0.0),
    LIGHT(1.15, 0.12, 0.10),
    MEDIUM(1.3, 0.16, 0.16),
    WIDE(1.5, 0.20, 0.22),
}

/**
 * « Son spatial »: a sense of space without movement, for headphones.
 * - crossfeed: each ear gets a little of the other channel, low-passed and slightly late (as from speakers);
 * - early reflections of a small virtual room, crossed between the ears;
 * - then a wider stereo image (mid/side).
 * Symmetric by design: a centred (mono) sound stays centred. Level changes are ramped. Interleaved stereo, in place.
 */
class Spatial(private val sampleRate: Int) {
    // Room for the longest reflection (25 ms) and the crossfeed delay at any sample rate.
    private val HIST = (0.026 * sampleRate).toInt() + (0.0003 * sampleRate).toInt() + 4
    private val histL = DoubleArray(HIST)
    private val histR = DoubleArray(HIST)
    private var w = 0
    private var lpL = 0.0
    private var lpR = 0.0
    private val lpA = exp(-2 * PI * 700.0 / sampleRate)
    private val xfDelay = (0.0003 * sampleRate).toInt().coerceAtLeast(1)
    private val taps = IntArray(REFLECT_MS.size) { (REFLECT_MS[it] * sampleRate / 1000).toInt().coerceIn(1, HIST - 1) }

    private var width = 1.0
    private var xf = 0.0
    private var room = 0.0
    private val step = 1 - exp(-1.0 / (0.05 * sampleRate))

    fun process(buf: FloatArray, frames: Int, level: SpatialLevel) {
        val settled = abs(width - level.width) < 1e-6 && abs(xf - level.crossfeed) < 1e-6 && abs(room - level.room) < 1e-6
        if (level == SpatialLevel.OFF && settled) {
            width = 1.0; xf = 0.0; room = 0.0
            // Keep the history running so turning it on later starts from real sound, not silence.
            for (f in 0 until frames) { histL[w] = buf[f * 2].toDouble(); histR[w] = buf[f * 2 + 1].toDouble(); w = (w + 1) % HIST }
            return
        }
        for (f in 0 until frames) {
            width += (level.width - width) * step
            xf += (level.crossfeed - xf) * step
            room += (level.room - room) * step
            val l = buf[f * 2].toDouble()
            val r = buf[f * 2 + 1].toDouble()
            histL[w] = l; histR[w] = r

            // Crossfeed: the other channel, low-passed, ~0.3 ms late.
            lpL = (1 - lpA) * histL[(w - xfDelay + HIST) % HIST] + lpA * lpL
            lpR = (1 - lpA) * histR[(w - xfDelay + HIST) % HIST] + lpA * lpR
            var outL = l + xf * lpR
            var outR = r + xf * lpL

            // Early reflections, crossed: the same taps on both sides keep a centred sound centred.
            var refL = 0.0; var refR = 0.0
            for (k in taps.indices) {
                val g = REFLECT_GAIN[k]
                refL += g * histR[(w - taps[k] + HIST) % HIST]
                refR += g * histL[(w - taps[k] + HIST) % HIST]
            }
            outL += room * refL
            outR += room * refR
            w = (w + 1) % HIST

            // Width.
            val m = (outL + outR) / 2
            val s = (outL - outR) / 2 * width
            buf[f * 2] = (m + s).toFloat()
            buf[f * 2 + 1] = (m - s).toFloat()
        }
    }

    fun reset() { histL.fill(0.0); histR.fill(0.0); w = 0; lpL = 0.0; lpR = 0.0; width = 1.0; xf = 0.0; room = 0.0 }

    companion object {
        private val REFLECT_MS = doubleArrayOf(5.3, 8.9, 12.1, 16.7, 20.3, 24.9)
        private val REFLECT_GAIN = doubleArrayOf(0.55, 0.45, 0.38, 0.30, 0.24, 0.18)
    }
}
