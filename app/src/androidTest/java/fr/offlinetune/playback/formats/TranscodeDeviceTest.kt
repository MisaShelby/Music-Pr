package fr.offlinetune.playback.formats

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Runs the native FFmpeg converter on the phone with reference files (tools/ffmpeg/build.sh makes them). */
@RunWith(AndroidJUnit4::class)
class TranscodeDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets

    private class Wav(val format: Int, val channels: Int, val rate: Int, val bits: Int, val data: ByteArray)

    private fun convert(asset: String): Wav {
        val src = File(ctx.cacheDir, asset).apply { assets.open(asset).use { i -> outputStream().use { i.copyTo(it) } } }
        val out = File(ctx.cacheDir, "$asset.wav")
        FfmpegTranscoder.transcode(ctx, Uri.fromFile(src), out)
        val b = ByteBuffer.wrap(out.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(out.readBytes(), 0, 4))
        val wav = Wav(b.getShort(20).toInt(), b.getShort(22).toInt(), b.getInt(24), b.getShort(34).toInt(), out.readBytes().copyOfRange(44, out.length().toInt()))
        assertEquals(b.getInt(40), wav.data.size)
        return wav
    }

    /** Zero crossings of the left channel → frequency. */
    private fun frequency(w: Wav): Double {
        val step = w.channels * (w.bits / 8)
        val n = w.data.size / step
        fun s(i: Int): Double {
            val o = i * step
            val bb = ByteBuffer.wrap(w.data, o, w.bits / 8).order(ByteOrder.LITTLE_ENDIAN)
            return when {
                w.format == 3 -> bb.float.toDouble()
                w.bits == 16 -> bb.short.toDouble()
                w.bits == 24 -> ((w.data[o].toInt() and 0xFF) or ((w.data[o + 1].toInt() and 0xFF) shl 8) or (w.data[o + 2].toInt() shl 16)).toDouble()
                else -> bb.int.toDouble()
            }
        }
        // Rising crossings with hysteresis (±10 % of the peak): a lossy codec's small noise around zero
        // must not count as extra cycles.
        // Median period between rising crossings: encoder padding (silence at the start/end of lossy files) is ignored.
        val peak = (0 until n).maxOf { kotlin.math.abs(s(it)) }
        val ups = mutableListOf<Int>()
        var low = false
        for (i in 0 until n) {
            val v = s(i)
            if (v < -0.1 * peak) low = true
            else if (low && v > 0.1 * peak) { ups += i; low = false }
        }
        val periods = ups.zipWithNext { a, b -> b - a }.sorted()
        return w.rate / periods[periods.size / 2].toDouble()
    }

    private fun exists(asset: String) = runCatching { assets.open(asset).close() }.isSuccess

    @Test fun wmaBecomesA16BitWavOfTheSameSine() {
        val w = convert("sine.wma")
        assertEquals(2, w.channels); assertEquals(44_100, w.rate)
        val seconds = w.data.size / (w.channels * (w.bits / 8)).toDouble() / w.rate
        assertTrue("duration $seconds", seconds in 1.9..2.2) // 2 s + codec padding
        assertTrue("freq ${frequency(w)}", kotlin.math.abs(frequency(w) - 1000) < 15)
    }

    @Test fun wavpack16StaysLossless16Bit() {
        val w = convert("sine16.wv")
        assertEquals(1, w.format); assertEquals(16, w.bits); assertEquals(44_100, w.rate)
        assertTrue(kotlin.math.abs(frequency(w) - 1000) < 5)
    }

    @Test fun wavpack24GivesA24BitWav() {
        assumeTrue(exists("sine24.wv"))
        val w = convert("sine24.wv")
        assertEquals(24, w.bits); assertEquals(96_000, w.rate)
        assertTrue(kotlin.math.abs(frequency(w) - 1000) < 5)
    }

    @Test fun apeDecodes() {
        assumeTrue(exists("sample.ape"))
        val w = convert("sample.ape") // FFmpeg test suite: lossless-audio/luckynight-partial.ape (16-bit, 44.1 kHz, stereo)
        assertEquals(1, w.format); assertEquals(16, w.bits); assertEquals(2, w.channels); assertEquals(44_100, w.rate)
        assertTrue(w.data.size > 1_000_000)
        assertTrue("silent output", w.data.any { it.toInt() != 0 })
    }

    @Test(expected = IOException::class)
    fun garbageIsRefused() {
        val src = File(ctx.cacheDir, "bad.ape").apply { writeBytes(ByteArray(5000) { it.toByte() }) }
        FfmpegTranscoder.transcode(ctx, Uri.fromFile(src), File(ctx.cacheDir, "bad.wav"))
    }
}
