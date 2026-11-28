package fr.offlinetune.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/**
 * Integrated loudness (EBU R128 / ITU-R BS.1770-4): K-weighting, 400 ms blocks every 100 ms, absolute gate at
 * −70 LUFS, relative gate 10 LU below the absolute-gated level. Also keeps the sample peak.
 */
class LoudnessMeter(sampleRate: Int, private val channels: Int) {
    private val shelf = Array(channels) { Bq() }
    private val highPass = Array(channels) { Bq() }
    private val segment = (sampleRate / 10).coerceAtLeast(1) // 100 ms
    private val segEnergy = DoubleArray(channels)
    private var segFrames = 0
    private val segments = ArrayList<Double>() // weighted channel sum of mean squares per 100 ms
    private val weights = DoubleArray(channels) { c -> if (channels == 6) doubleArrayOf(1.0, 1.0, 1.0, 0.0, 1.41, 1.41)[c] else 1.0 }

    var peak = 0.0
        private set

    init {
        // Coefficients for any sample rate (same design as libebur128).
        val fs = sampleRate.toDouble()
        run {
            val f0 = 1681.974450955533; val g = 3.999843853973347; val q = 0.7071752369554196
            val k = tan(PI * f0 / fs); val vh = 10.0.pow(g / 20); val vb = vh.pow(0.4996667741545416)
            val a0 = 1 + k / q + k * k
            shelf.forEach { it.set((vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0) }
        }
        run {
            val f0 = 38.13547087602444; val q = 0.5003270373238773
            val k = tan(PI * f0 / fs); val a0 = 1 + k / q + k * k
            highPass.forEach { it.set(1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0) }
        }
    }

    /** Adds [frames] interleaved frames in [-1, 1]. */
    fun add(buf: FloatArray, frames: Int) {
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                val x = buf[f * channels + c].toDouble()
                if (abs(x) > peak) peak = abs(x)
                val y = highPass[c].process(shelf[c].process(x))
                segEnergy[c] += y * y
            }
            if (++segFrames == segment) {
                var z = 0.0
                for (c in 0 until channels) { z += weights[c] * segEnergy[c] / segment; segEnergy[c] = 0.0 }
                segments += z
                segFrames = 0
            }
        }
    }

    /** Integrated loudness in LUFS, or null when there is nothing above the gates (silence, < 400 ms). */
    fun integratedLufs(): Double? {
        if (segments.size < 4) return null
        val blocks = DoubleArray(segments.size - 3) { i -> (segments[i] + segments[i + 1] + segments[i + 2] + segments[i + 3]) / 4 }
        fun lufs(z: Double) = -0.691 + 10 * log10(z)
        val absGated = blocks.filter { it > 0 && lufs(it) > ABS_GATE }
        if (absGated.isEmpty()) return null
        val relGate = lufs(absGated.average()) - 10
        val gated = absGated.filter { lufs(it) > relGate }
        if (gated.isEmpty()) return null
        return lufs(gated.average())
    }

    private class Bq {
        private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
        private var z1 = 0.0; private var z2 = 0.0
        fun set(b0: Double, b1: Double, b2: Double, a1: Double, a2: Double) { this.b0 = b0; this.b1 = b1; this.b2 = b2; this.a1 = a1; this.a2 = a2 }
        fun process(x: Double): Double { val y = b0 * x + z1; z1 = b1 * x - a1 * y + z2; z2 = b2 * x - a2 * y; return y }
    }

    companion object { private const val ABS_GATE = -70.0 }
}

/** Volume normalisation maths (ReplayGain 2.0: reference −18 LUFS). */
object ReplayGain {
    const val REFERENCE_LUFS = -18.0

    fun gainDb(lufs: Double): Double = REFERENCE_LUFS - lufs

    /** « -6.52 dB », « +1.2 dB », « -6.52 », « -3,5 dB » → dB; anything else → null. */
    fun parseGainTag(text: String): Double? =
        text.trim().removeSuffix("dB").removeSuffix("DB").trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    /** Opus R128_*_GAIN: Q7.8 dB relative to −23 LUFS → dB relative to the ReplayGain reference (−18). */
    fun opusR128ToDb(q78: Int): Double = q78 / 256.0 + 5.0

    /** Linear factor for [gainDb] + [preampDb]; with [noClip], capped so that peak × factor ≤ 1. NaN/∞ → 1. */
    fun linearGain(gainDb: Double, preampDb: Double, peak: Double?, noClip: Boolean): Float {
        val db = gainDb + preampDb
        if (!db.isFinite()) return 1f
        var g = 10.0.pow(db / 20)
        if (noClip && peak != null && peak > 0) g = minOf(g, 1 / peak)
        return g.toFloat()
    }

    /** Loudness of an album from its tracks' loudness (mean power). */
    fun albumLufs(tracks: List<Double>): Double? {
        if (tracks.isEmpty()) return null
        return 10 * log10(tracks.map { 10.0.pow(it / 10) }.average())
    }
}
