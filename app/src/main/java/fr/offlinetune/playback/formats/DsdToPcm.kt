package fr.offlinetune.playback.formats

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * DSD (1-bit, LSB-first bytes) to PCM for one channel, at 88.2 kHz: a linear-phase low-pass FIR (cut at 24 kHz,
 * where DSD's shaped noise starts to rise) evaluated with one 256-entry table per input byte (dsd2pcm method), so
 * each output sample costs one lookup per byte of filter instead of one multiply per bit.
 */
class DsdToPcm(dsdRate: Int) {
    val outputRate = OUTPUT_RATE
    private val bytesPerOut = dsdRate / OUTPUT_RATE / 8 // DSD64 → 4, DSD128 → 8
    private val nBytes: Int
    private val tables: Array<FloatArray>
    private val history: ByteArray
    private var pos = 0       // next write index in history
    private var phase = 0     // bytes received since the last output sample

    init {
        require(dsdRate % OUTPUT_RATE == 0 && bytesPerOut >= 1) { "DSD rate $dsdRate" }
        // ~600 taps per DSD64 (transition 24 → 44 kHz at 2.8 MHz), scaled with the rate; whole bytes.
        val taps = ((dsdRate / 2_822_400.0) * 576).toInt().let { (it + 7) / 8 * 8 }
        nBytes = taps / 8
        val h = DoubleArray(taps)
        val fc = CUTOFF_HZ / dsdRate
        val mid = (taps - 1) / 2.0
        var sum = 0.0
        for (i in 0 until taps) {
            val t = i - mid
            val sinc = if (t == 0.0) 2 * fc else sin(2 * PI * fc * t) / (PI * t)
            val w = 0.42 - 0.5 * cos(2 * PI * i / (taps - 1)) + 0.08 * cos(4 * PI * i / (taps - 1)) // Blackman
            h[i] = sinc * w; sum += h[i]
        }
        for (i in 0 until taps) h[i] /= sum // all-ones DSD → 1.0
        // tables[k][v]: contribution of byte value v when it is the k-th newest byte. Newest bit = bit 7 (LSB first).
        tables = Array(nBytes) { k ->
            FloatArray(256) { v ->
                var acc = 0.0
                for (j in 0 until 8) {
                    val age = 8 * k + (7 - j)
                    acc += h[age] * (if ((v shr j) and 1 == 1) 1.0 else -1.0)
                }
                acc.toFloat()
            }
        }
        // Start from digital silence (alternating bits) so the first samples are not a burst.
        history = ByteArray(nBytes) { 0x69 }
    }

    /** Converts [dsd] (continuing from previous calls) and returns the PCM samples produced. */
    fun convert(dsd: ByteArray, from: Int = 0, length: Int = dsd.size - from): FloatArray {
        val out = FloatArray((phase + length) / bytesPerOut)
        var o = 0
        for (i in from until from + length) {
            history[pos] = dsd[i]
            pos = (pos + 1) % nBytes
            if (++phase == bytesPerOut) {
                phase = 0
                var acc = 0f
                var idx = pos - 1
                for (k in 0 until nBytes) {
                    if (idx < 0) idx += nBytes
                    acc += tables[k][history[idx].toInt() and 0xFF]
                    idx--
                }
                out[o++] = acc
            }
        }
        return out
    }

    fun reset() { history.fill(0x69); pos = 0; phase = 0 }

    companion object {
        const val OUTPUT_RATE = 88_200
        private const val CUTOFF_HZ = 24_000.0
    }
}
