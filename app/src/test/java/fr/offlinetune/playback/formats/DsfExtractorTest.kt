package fr.offlinetune.playback.formats

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class DsfExtractorTest {
    /** DSF file: [channels] channels of DSD64 data (same bytes per channel), blocks of 4096 bytes per channel. */
    private fun dsf(perChannel: ByteArray, channels: Int): ByteArray {
        val block = 4096
        val groups = (perChannel.size + block - 1) / block
        val data = ByteArrayOutputStream()
        for (g in 0 until groups) for (c in 0 until channels) {
            val part = ByteArray(block) { 0x69 } // padding = silence
            val n = minOf(block, perChannel.size - g * block)
            System.arraycopy(perChannel, g * block, part, 0, n)
            data.write(part)
        }
        val d = data.toByteArray()
        val fmt = le32(1) + le32(0) + le32(if (channels == 2) 2 else 1) + le32(channels) + le32(2_822_400) + le32(1) +
            le64(perChannel.size * 8L) + le32(block) + le32(0)
        val dsdChunk = ascii("DSD ") + le64(28) + le64(28L + 12 + fmt.size + 12 + d.size) + le64(0)
        return dsdChunk + ascii("fmt ") + le64(12L + fmt.size) + fmt + ascii("data") + le64(12L + d.size) + d
    }

    @Test fun `sniffs DSF only`() {
        assertTrue(DsfExtractor.looksLikeDsf(ascii("DSD ") + le64(28)))
        assertFalse(DsfExtractor.looksLikeDsf(ascii("FORM") + le64(28)))
    }

    @Test fun `stereo DSD64 plays as 88_2 kHz float PCM of the same sine`() {
        val dsd = DsdToPcmTest.dsdSine(2_822_400, 0.1, 1000.0, 0.5)
        val run = runExtractor(DsfExtractor(), dsf(dsd, 2))
        val f = run.format!!
        assertEquals(MimeTypes.AUDIO_RAW, f.sampleMimeType)
        assertEquals(C.ENCODING_PCM_FLOAT, f.pcmEncoding)
        assertEquals(88_200, f.sampleRate)
        assertEquals(2, f.channelCount)
        // Duration from the sample count, not from the padded last block.
        assertTrue(abs(run.seekMap!!.durationUs - 100_000L) <= 200, "duration ${run.seekMap!!.durationUs}")
        val pcm = ByteBuffer.wrap(run.data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().let { b -> FloatArray(b.remaining()).also { b.get(it) } }
        assertEquals(dsd.size * 8 / 32 * 2, pcm.size) // padding dropped
        // Left and right identical, a sine peaking near 0.5 once the filter has settled.
        val peak = (2000 until pcm.size / 2).maxOf { abs(pcm[it * 2]) }
        assertEquals(0.5, peak.toDouble(), 0.03)
        for (i in 2000 until pcm.size / 2) assertEquals(pcm[i * 2], pcm[i * 2 + 1], 1e-6f)
    }

    @Test fun `seeking goes to whole blocks`() {
        val dsd = DsdToPcmTest.dsdSine(2_822_400, 0.1, 1000.0, 0.5)
        val run = runExtractor(DsfExtractor(), dsf(dsd, 2))
        val p = run.seekMap!!.getSeekPoints(50_000).first
        val dataStart = 28 + 12 + 40 + 12
        assertEquals(0L, (p.position - dataStart) % (4096 * 2))
        assertTrue(p.timeUs <= 50_000)
    }
}
