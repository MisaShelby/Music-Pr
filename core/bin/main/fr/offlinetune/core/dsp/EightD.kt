package fr.offlinetune.core.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * « Son 8D »: the music turns around the listener's head (headphones).
 *
 * A part of the mix ([depth]: 0 = original stereo, 1 = all of it) becomes one source that circles the head:
 * level difference between the ears (constant power), time difference (up to 0.6 ms on the far ear), head shadow
 * (the far ear loses its highs), a slight dip of the presence band when the source is behind, and a short room
 * reverb that takes the sound out of the head. The rest of the stereo plays untouched.
 *
 * Angle: 0 = in front, π/2 = right, π = behind, −π/2 = left. Interleaved stereo, in place, no allocation.
 */
class EightD(private val sampleRate: Int) {
    // Far-ear delay line (mono source).
    // Room for the largest interaural delay at any sample rate.
    private val RING = (MAX_ITD_SEC * sampleRate).toInt() + 4
    private val ring = DoubleArray(RING)
    private var w = 0

    // Head shadow, one-pole low-pass per ear.
    private var lpL = 0.0
    private var lpR = 0.0
    private var aL = 0.0
    private var aR = 0.0

    // « Behind » cue: presence dip on the source.
    private val rear = Biquad(1)
    private var rearDb = Double.NaN

    // Short room: 4 combs + 2 all-pass per ear (Schroeder), slightly different per ear for width.
    // Arrays, not lists: a for loop over an array allocates no iterator on the audio thread.
    private val combsL = Array(COMB_MS_L.size) { Comb(ms(COMB_MS_L[it]), feedback(COMB_MS_L[it])) }
    private val combsR = Array(COMB_MS_R.size) { Comb(ms(COMB_MS_R[it]), feedback(COMB_MS_R[it])) }
    private val apL = arrayOf(AllPass(ms(5.0)), AllPass(ms(1.7)))
    private val apR = arrayOf(AllPass(ms(5.3)), AllPass(ms(1.9)))

    private var mixNow = 0.0
    private val mixStep = 1 - exp(-1.0 / (RAMP_SEC * sampleRate))

    private fun ms(v: Double) = max(1, (v * sampleRate / 1000).toInt())
    private fun feedback(delayMs: Double) = 10.0.pow(-3 * delayMs / 1000 / REVERB_SEC)

    /**
     * Processes [frames] stereo frames. The angle of frame k is [startAngle] + k × [anglePerFrame] (radians).
     * [mix] is the target amount of effect (0 = off, 1 = on), reached smoothly.
     */
    fun process(buf: FloatArray, frames: Int, startAngle: Double, anglePerFrame: Double, depth: Float, mix: Float) {
        val target = mix.toDouble().coerceIn(0.0, 1.0)
        val d = depth.toDouble().coerceIn(0.0, 1.0)
        if (target == 0.0 && mixNow == 0.0) return
        for (f in 0 until frames) {
            val i = f * 2
            val angle = startAngle + f * anglePerFrame
            if (f % UPDATE_EVERY == 0) updateFilters(angle)
            mixNow += (target - mixNow) * mixStep
            if (target == 0.0 && mixNow < 1e-5) mixNow = 0.0

            val inL = buf[i].toDouble()
            val inR = buf[i + 1].toDouble()
            val src = rear.process(d * (inL + inR) / 2, 0)

            ring[w] = src
            val itd = itdSamples(angle, sampleRate)
            val l0 = if (itd > 0) tap(itd) else src // source on the right: the left ear hears it later
            val r0 = if (itd < 0) tap(-itd) else src
            w = (w + 1) % RING

            lpL = (1 - aL) * l0 + aL * lpL
            lpR = (1 - aR) * r0 + aR * lpR
            val p = (sin(angle) + 1) / 2
            val gl = cos(p * PI / 2)
            val gr = sin(p * PI / 2)

            var revL = 0.0; var revR = 0.0
            for (c in combsL) revL += c.process(src)
            for (c in combsR) revR += c.process(src)
            for (a in apL) revL = a.process(revL)
            for (a in apR) revR = a.process(revR)

            val wetL = (1 - d) * inL + gl * lpL + WET * revL / 4
            val wetR = (1 - d) * inR + gr * lpR + WET * revR / 4
            buf[i] = (inL + (wetL - inL) * mixNow).toFloat()
            buf[i + 1] = (inR + (wetR - inR) * mixNow).toFloat()
        }
    }

    fun reset() {
        ring.fill(0.0); w = 0; lpL = 0.0; lpR = 0.0; rear.reset(); rearDb = Double.NaN
        combsL.forEach { it.reset() }; combsR.forEach { it.reset() }; apL.forEach { it.reset() }; apR.forEach { it.reset() }
        mixNow = 0.0
    }

    /** Linear-interpolated read [delay] samples back (before the current write position's sample). */
    private fun tap(delay: Double): Double {
        val pos = w - delay
        val p0 = floor(pos)
        val frac = pos - p0
        val a = ring[((p0.toInt() % RING) + RING) % RING]
        val b = ring[(((p0.toInt() + 1) % RING) + RING) % RING]
        return a + (b - a) * frac
    }

    private fun updateFilters(angle: Double) {
        val lateral = sin(angle)
        // Far ear: cutoff falls from 20 kHz to 3 kHz as the source goes to the other side.
        aL = onePole(20_000 - 17_000 * max(0.0, lateral))
        aR = onePole(20_000 - 17_000 * max(0.0, -lateral))
        val db = -3.0 * max(0.0, -cos(angle))
        if (rearDb.isNaN() || kotlin.math.abs(db - rearDb) > 0.05) {
            rear.set(Biquad.Type.PEAK, minOf(6000.0, 0.45 * sampleRate), db, 1.0, sampleRate); rearDb = db
        }
    }

    private fun onePole(fc: Double) = exp(-2 * PI * minOf(fc, 0.45 * sampleRate) / sampleRate)

    private class Comb(size: Int, private val g: Double) {
        private val buf = DoubleArray(size); private var i = 0
        fun process(x: Double): Double { val y = buf[i]; buf[i] = x + y * g; i = (i + 1) % buf.size; return y }
        fun reset() { buf.fill(0.0); i = 0 }
    }

    private class AllPass(size: Int) {
        private val buf = DoubleArray(size); private var i = 0
        fun process(x: Double): Double { val b = buf[i]; val y = -G * x + b; buf[i] = x + G * y; i = (i + 1) % buf.size; return y }
        fun reset() { buf.fill(0.0); i = 0 }
        companion object { const val G = 0.7 }
    }

    companion object {
        private const val UPDATE_EVERY = 32
        private const val RAMP_SEC = 0.05
        private const val REVERB_SEC = 0.4
        private const val WET = 0.15
        private const val MAX_ITD_SEC = 0.0006
        private val COMB_MS_L = doubleArrayOf(29.7, 37.1, 41.1, 43.7)
        private val COMB_MS_R = doubleArrayOf(30.9, 35.9, 40.3, 44.9)

        /** Constant-power ear gains (left, right) for [angle] (same law as the audio loop). */
        fun earGains(angle: Double): Pair<Double, Double> {
            val p = (sin(angle) + 1) / 2
            return cos(p * PI / 2) to sin(p * PI / 2)
        }

        /** Interaural delay in samples: > 0 when the source is on the right (left ear late), ≤ 0.6 ms. */
        fun itdSamples(angle: Double, sampleRate: Int): Double = MAX_ITD_SEC * sampleRate * sin(angle)
    }
}
