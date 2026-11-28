package fr.offlinetune.playback.formats

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * DSF (Sony DSD stream file) reader: 1-bit DSD (DSD64, DSD128…) converted to 88.2 kHz float PCM by [DsdToPcm], one
 * converter per channel. Data comes in blocks of 4096 bytes per channel, channel after channel.
 */
@UnstableApi
class DsfExtractor : Extractor {
    private lateinit var output: ExtractorOutput
    private lateinit var track: TrackOutput
    private var info: Info? = null
    private var converters: Array<DsdToPcm> = emptyArray()
    private var group = ByteArray(0)
    private var consumed = 0L // bytes per channel already converted
    private var framesOut = 0L

    private class Info(val channels: Int, val dsdRate: Int, val msbFirst: Boolean, val bytesPerChannel: Long, val block: Int, val dataStart: Long) {
        val bytesPerOut get() = dsdRate / DsdToPcm.OUTPUT_RATE / 8
        fun timeUsOfBytes(bytes: Long) = bytes * 8 * 1_000_000L / dsdRate
    }

    override fun sniff(input: ExtractorInput): Boolean {
        val head = ByteArray(4)
        return input.peekFully(head, 0, 4, true) && looksLikeDsf(head)
    }

    override fun init(output: ExtractorOutput) {
        this.output = output
        track = output.track(0, C.TRACK_TYPE_AUDIO)
        output.endTracks()
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val i = info ?: return readHeader(input)
        if (consumed >= i.bytesPerChannel) return Extractor.RESULT_END_OF_INPUT
        if (!input.readFully(group, 0, group.size, true)) return Extractor.RESULT_END_OF_INPUT
        val valid = minOf(i.block.toLong(), i.bytesPerChannel - consumed).toInt()
        val perChannel = Array(i.channels) { c ->
            if (i.msbFirst) for (k in 0 until valid) group[c * i.block + k] = REVERSE[group[c * i.block + k].toInt() and 0xFF]
            converters[c].convert(group, c * i.block, valid)
        }
        consumed += valid
        val n = perChannel.minOf { it.size }
        if (n > 0) {
            val bytes = ByteBuffer.allocate(n * i.channels * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (f in 0 until n) for (c in 0 until i.channels) bytes.putFloat(perChannel[c][f])
            val arr = bytes.array()
            track.sampleData(ParsableByteArray(arr), arr.size)
            track.sampleMetadata(framesOut * 1_000_000L / DsdToPcm.OUTPUT_RATE, C.BUFFER_FLAG_KEY_FRAME, arr.size, 0, null)
            framesOut += n
        }
        return if (consumed >= i.bytesPerChannel) Extractor.RESULT_END_OF_INPUT else Extractor.RESULT_CONTINUE
    }

    private fun readHeader(input: ExtractorInput): Int {
        val dsd = ByteArray(28); input.readFully(dsd, 0, 28)
        if (!looksLikeDsf(dsd)) throw ParserException.createForMalformedContainer("Not DSF", null)
        val fmtHead = ByteArray(12); input.readFully(fmtHead, 0, 12)
        if (String(fmtHead, 0, 4, Charsets.US_ASCII) != "fmt ") throw ParserException.createForMalformedContainer("No fmt chunk", null)
        val fmt = ByteArray((le64(fmtHead, 4) - 12).toInt()); input.readFully(fmt, 0, fmt.size)
        val channels = le32(fmt, 12)
        val rate = le32(fmt, 16)
        val bits = le32(fmt, 20)
        val samples = le64(fmt, 24)
        val block = le32(fmt, 32)
        if (channels !in 1..6 || block <= 0 || rate % (DsdToPcm.OUTPUT_RATE * 8) != 0) {
            throw ParserException.createForUnsupportedContainerFeature("DSF $channels ch, $rate Hz, block $block")
        }
        // Skip to the data chunk (other chunks may come first).
        val head = ByteArray(12)
        while (true) {
            input.readFully(head, 0, 12)
            if (String(head, 0, 4, Charsets.US_ASCII) == "data") break
            input.skipFully((le64(head, 4) - 12).toInt())
        }
        val i = Info(channels, rate, bits == 8, samples / 8, block, input.position)
        info = i
        converters = Array(channels) { DsdToPcm(rate) }
        group = ByteArray(block * channels)
        consumed = 0; framesOut = 0
        track.format(
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_FLOAT)
                .setChannelCount(channels).setSampleRate(DsdToPcm.OUTPUT_RATE)
                .setMaxInputSize(block * 8 / (rate / DsdToPcm.OUTPUT_RATE) * channels * 4 + 64).build(),
        )
        output.seekMap(object : SeekMap {
            override fun isSeekable() = true
            override fun getDurationUs() = i.timeUsOfBytes(i.bytesPerChannel)
            override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
                val g = (timeUs * i.dsdRate / 8 / 1_000_000L / i.block).coerceIn(0, maxOf(0, (i.bytesPerChannel - 1) / i.block))
                return SeekMap.SeekPoints(SeekPoint(i.timeUsOfBytes(g * i.block), i.dataStart + g * i.block * i.channels))
            }
        })
        return Extractor.RESULT_CONTINUE
    }

    override fun seek(position: Long, timeUs: Long) {
        val i = info
        if (i == null || position < i.dataStart) { info = null; return }
        val g = (position - i.dataStart) / (i.block.toLong() * i.channels)
        consumed = g * i.block
        framesOut = consumed / i.bytesPerOut
        converters.forEach { it.reset() }
    }

    override fun release() {}

    companion object {
        fun looksLikeDsf(head: ByteArray) = head.size >= 4 && String(head, 0, 4, Charsets.US_ASCII) == "DSD "

        private fun le32(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
        private fun le64(b: ByteArray, o: Int) = (le32(b, o).toLong() and 0xFFFFFFFFL) or (le32(b, o + 4).toLong() shl 32)

        /** Bit order reversal (8-bit-per-sample DSF stores the earliest bit in the MSB). */
        private val REVERSE = ByteArray(256) { v -> Integer.reverse(v).ushr(24).toByte() }
    }
}
