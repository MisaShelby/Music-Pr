package fr.offlinetune.playback.formats

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

class AiffExtractorTest {
    /** 44100 Hz as an 80-bit IEEE extended number (AIFF COMM). */
    private val rate44100 = byteArrayOf(0x40, 0x0E, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0)

    private fun chunk(id: String, body: ByteArray) = ascii(id) + be32(body.size) + body + (if (body.size % 2 == 1) byteArrayOf(0) else byteArrayOf())

    private fun aiff(channels: Int, bits: Int, frames: Int, samples: ByteArray, aifc: String? = null, junkFirst: Boolean = false): ByteArray {
        val comm = be16(channels) + be32(frames) + be16(bits) + rate44100 + (aifc?.let { ascii(it) + byteArrayOf(0) + byteArrayOf(0) } ?: byteArrayOf())
        val ssnd = be32(0) + be32(0) + samples
        val body = ByteArrayOutputStream().apply {
            write(ascii(if (aifc != null) "AIFC" else "AIFF"))
            if (junkFirst) write(chunk("ID3 ", ByteArray(301) { 7 })) // odd size → pad byte
            write(chunk("COMM", comm))
            write(chunk("SSND", ssnd))
        }.toByteArray()
        return ascii("FORM") + be32(body.size) + body
    }

    @Test fun `sniffs AIFF and AIFC, not WAV`() {
        assertTrue(AiffExtractor.looksLikeAiff(aiff(1, 16, 0, byteArrayOf())))
        assertTrue(AiffExtractor.looksLikeAiff(aiff(1, 16, 0, byteArrayOf(), aifc = "NONE")))
        assertFalse(AiffExtractor.looksLikeAiff(ascii("RIFF") + be32(4) + ascii("WAVE")))
    }

    @Test fun `16-bit big-endian stereo comes out little-endian`() {
        val samples = byteArrayOf(0x12, 0x34, 0x56, 0x78, 0x7F, 0x00, 0x80.toByte(), 0x01)
        val run = runExtractor(AiffExtractor(), aiff(2, 16, 2, samples, junkFirst = true))
        assertEquals(MimeTypes.AUDIO_RAW, run.format!!.sampleMimeType)
        assertEquals(C.ENCODING_PCM_16BIT, run.format!!.pcmEncoding)
        assertEquals(2, run.format!!.channelCount)
        assertEquals(44_100, run.format!!.sampleRate)
        assertArrayEquals(byteArrayOf(0x34, 0x12, 0x78, 0x56, 0x00, 0x7F, 0x01, 0x80.toByte()), run.data)
        assertEquals(2 * 1_000_000L / 44_100, run.seekMap!!.durationUs)
    }

    @Test fun `24-bit samples are reversed per sample`() {
        val samples = byteArrayOf(0x01, 0x02, 0x03, 0x7A, 0x7B, 0x7C)
        val run = runExtractor(AiffExtractor(), aiff(1, 24, 2, samples))
        assertEquals(C.ENCODING_PCM_24BIT, run.format!!.pcmEncoding)
        assertArrayEquals(byteArrayOf(0x03, 0x02, 0x01, 0x7C, 0x7B, 0x7A), run.data)
    }

    @Test fun `AIFC sowt is already little-endian`() {
        val samples = byteArrayOf(0x34, 0x12, 0x78, 0x56)
        val run = runExtractor(AiffExtractor(), aiff(1, 16, 2, samples, aifc = "sowt"))
        assertArrayEquals(samples, run.data)
    }

    @Test fun `8-bit signed becomes unsigned`() {
        val run = runExtractor(AiffExtractor(), aiff(1, 8, 3, byteArrayOf(0, 127, -128)))
        assertEquals(C.ENCODING_PCM_8BIT, run.format!!.pcmEncoding)
        assertArrayEquals(byteArrayOf(-128, -1, 0), run.data)
    }

    @Test fun `seek points land on frame boundaries`() {
        val frames = 44_100
        val run = runExtractor(AiffExtractor(), aiff(2, 16, frames, ByteArray(frames * 4)))
        val p = run.seekMap!!.getSeekPoints(500_000).first
        // FORM header 12 + COMM chunk 26 + SSND header 8 + offset/blockSize 8 = 54 bytes before the samples; 4-byte frames.
        assertEquals(0L, (p.position - 54) % 4)
        assertTrue(kotlin.math.abs(p.timeUs - 500_000) <= 23, "time ${p.timeUs}")
    }
}
