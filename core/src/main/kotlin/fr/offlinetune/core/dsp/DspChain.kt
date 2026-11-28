package fr.offlinetune.core.dsp

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.tanh

@Serializable
data class DspSettings(
    val enabled: Boolean = true,
    val preampDb: Float = 0f,
    val bands: FloatArray = FloatArray(10),
    val bassDb: Float = 0f,
    val trebleDb: Float = 0f,
    /** -1 = left only … 0 = centre … 1 = right only. */
    val balance: Float = 0f,
    val mono: Boolean = false,
    val limiter: Boolean = true,
    /** « Égal. » switch: bands ignored when off (values kept). */
    val eqEnabled: Boolean = true,
    /** « Ton. » switch: bass/treble ignored when off (values kept). */
    val toneEnabled: Boolean = true,
    /** « Son 8D »: the music turns around the head (see [EightD]). Exclusive with [spatial]. */
    val eightD: Boolean = false,
    /** Seconds per turn, 4…20. */
    val eightDPeriodSec: Float = 8f,
    /** Share of the mix that turns, 0…1. */
    val eightDDepth: Float = 0.8f,
    /** « Son spatial »: a [SpatialLevel] name. */
    val spatial: String = "OFF",
) {
    /** The spatial level in effect: none while 8D is on (they are exclusive). */
    val spatialLevel: SpatialLevel get() = if (eightD) SpatialLevel.OFF else SpatialLevel.entries.firstOrNull { it.name == spatial } ?: SpatialLevel.OFF

    override fun equals(other: Any?) = other is DspSettings && enabled == other.enabled && preampDb == other.preampDb &&
        bands.contentEquals(other.bands) && bassDb == other.bassDb && trebleDb == other.trebleDb &&
        balance == other.balance && mono == other.mono && limiter == other.limiter &&
        eqEnabled == other.eqEnabled && toneEnabled == other.toneEnabled &&
        eightD == other.eightD && eightDPeriodSec == other.eightDPeriodSec && eightDDepth == other.eightDDepth && spatial == other.spatial

    override fun hashCode() = listOf(
        enabled, preampDb, bands.contentHashCode(), bassDb, trebleDb, balance, mono, limiter, eqEnabled, toneEnabled,
        eightD, eightDPeriodSec, eightDDepth, spatial,
    ).hashCode()

    companion object {
        val FREQUENCIES = doubleArrayOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
        val LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
        const val MAX_DB = 12f
    }
}

/**
 * The app's own sound processing: ReplayGain → preamp → 10-band EQ → bass/treble shelves → 8D or spatial (stereo
 * sources only) → mono → balance → soft limiter.
 */
class DspChain {
    private var settings = DspSettings()
    private var sampleRate = 0
    private var channels = 0
    private var filters: List<Biquad> = emptyList()
    private var active: List<Biquad> = emptyList()
    private var preamp = 1.0
    private var gainL = 1.0
    private var gainR = 1.0
    private var eightD: EightD? = null
    private var spatial: Spatial? = null
    /** ReplayGain factor actually applied, eased toward the requested one (~30 ms). */
    private var rgNow = 1.0
    private var rgStep = 0.0
    /** No sound has gone through yet: the first buffer starts at the requested gain (no ramp from 1). */
    private var rgFresh = true

    fun configure(s: DspSettings, sampleRate: Int, channels: Int) {
        if (sampleRate != this.sampleRate || channels != this.channels || filters.isEmpty()) {
            this.sampleRate = sampleRate; this.channels = channels
            filters = List(12) { Biquad(channels) }
            eightD = if (channels == 2) EightD(sampleRate) else null
            spatial = if (channels == 2) Spatial(sampleRate) else null
            rgStep = 1 - kotlin.math.exp(-1.0 / (0.03 * sampleRate))
            rgFresh = true
        }
        settings = s
        val nyquistLimit = 0.45 * sampleRate
        val list = mutableListOf<Biquad>()
        DspSettings.FREQUENCIES.forEachIndexed { i, f ->
            val g = s.bands.getOrElse(i) { 0f }.coerceIn(-DspSettings.MAX_DB, DspSettings.MAX_DB)
            if (s.eqEnabled && g != 0f && f < nyquistLimit) list += filters[i].apply { set(Biquad.Type.PEAK, f, g.toDouble(), 1.41, sampleRate) }
        }
        if (s.toneEnabled && s.bassDb != 0f) list += filters[10].apply { set(Biquad.Type.LOW_SHELF, 100.0, s.bassDb.toDouble(), 0.707, sampleRate) }
        if (s.toneEnabled && s.trebleDb != 0f && 10000.0 < nyquistLimit) list += filters[11].apply { set(Biquad.Type.HIGH_SHELF, 10000.0, s.trebleDb.toDouble(), 0.707, sampleRate) }
        active = list
        preamp = 10.0.pow(s.preampDb / 20.0)
        val b = s.balance.coerceIn(-1f, 1f).toDouble()
        gainL = if (b > 0) cos(b * PI / 2) else 1.0
        gainR = if (b < 0) cos(-b * PI / 2) else 1.0
    }

    /**
     * In-place processing of [frames] interleaved frames. [gain] is the ReplayGain factor of the song these samples
     * belong to (eased in when it changes); [phaseTurns] is where the 8D rotation stands at the first frame (see
     * [RotationPhase]).
     */
    fun process(buf: FloatArray, frames: Int, gain: Float = 1f, phaseTurns: Double = 0.0) {
        val s = settings
        if (!s.enabled || channels == 0) return
        val ch = channels
        val stereo = ch == 2
        val target = gain.toDouble()
        if (rgFresh) { rgNow = target; rgFresh = false }
        for (f in 0 until frames) {
            val base = f * ch
            rgNow += (target - rgNow) * rgStep
            val pre = preamp * rgNow
            for (c in 0 until ch) {
                var x = buf[base + c] * pre
                for (flt in active) x = flt.process(x, c)
                buf[base + c] = x.toFloat()
            }
        }
        if (stereo) {
            val period = s.eightDPeriodSec.coerceIn(4f, 20f).toDouble()
            val step = 2 * PI / (period * sampleRate)
            eightD?.process(buf, frames, 2 * PI * phaseTurns, step, s.eightDDepth, if (s.eightD) 1f else 0f)
            spatial?.process(buf, frames, s.spatialLevel)
        }
        for (f in 0 until frames) {
            val base = f * ch
            if (stereo) {
                var l = buf[base].toDouble(); var r = buf[base + 1].toDouble()
                if (s.mono) { val m = (l + r) / 2; l = m; r = m }
                l *= gainL; r *= gainR
                if (s.limiter) { l = limit(l); r = limit(r) }
                buf[base] = l.toFloat(); buf[base + 1] = r.toFloat()
            } else if (s.limiter) {
                for (c in 0 until ch) buf[base + c] = limit(buf[base + c].toDouble()).toFloat()
            }
        }
    }

    fun reset() { filters.forEach { it.reset() }; rgFresh = true }

    private fun limit(x: Double): Double {
        val ax = abs(x)
        if (ax <= THRESHOLD) return x
        val y = THRESHOLD + (1 - THRESHOLD) * tanh((ax - THRESHOLD) / (1 - THRESHOLD))
        return if (x < 0) -y else y
    }

    companion object {
        /** −1 dBFS. */
        private const val THRESHOLD = 0.8912509381337456
    }
}
