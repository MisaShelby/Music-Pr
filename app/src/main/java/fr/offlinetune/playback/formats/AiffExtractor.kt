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
import kotlin.math.pow

/**
 * AIFF / AIFF-C reader for ExoPlayer (which has none): plain PCM, big-endian (or « sowt » little-endian), handed to
 * the player as little-endian PCM. Chunks before the sound (ID3, comments, markers…) are skipped.
 */
@UnstableApi
class AiffExtractor : Extractor {
    private lateinit var output: ExtractorOutput
    private lateinit var track: TrackOutput
    private var header: Header? = null
    private var buf = ByteArray(0)
    private var pending = 0
    private var remaining = 0L
    private var framesOut = 0L

    private class Header(
        val channels: Int, val frames: Long, val bits: Int, val rate: Int, val dataStart: Long, val dataSize: Long,
        val littleEndian: Boolean, val float: Boolean,
    ) {
        val sampleBytes get() = (bits + 7) / 8
        val frameSize get() = sampleBytes * channels
        val encoding get() = when {
            float -> C.ENCODING_PCM_FLOAT
            bits <= 8 -> C.ENCODING_PCM_8BIT
            bits <= 16 -> C.ENCODING_PCM_16BIT
            bits <= 24 -> C.ENCODING_PCM_24BIT
            else -> C.ENCODING_PCM_32BIT
        }
        fun timeUs(frame: Long) = frame * 1_000_000L / rate
    }

    override fun sniff(input: ExtractorInput): Boolean {
        val head = ByteArray(12)
        if (!input.peekFully(head, 0, 12, true)) return false
        return looksLikeAiff(head)
    }

    override fun init(output: ExtractorOutput) {
        this.output = output
        track = output.track(0, C.TRACK_TYPE_AUDIO)
        output.endTracks()
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val h = header ?: return readHeader(input)
        if (remaining <= 0 && pending < h.frameSize) return Extractor.RESULT_END_OF_INPUT
        val want = minOf((buf.size - pending).toLong(), remaining).toInt()
        if (want > 0) {
            val n = input.read(buf, pending, want)
            if (n == C.RESULT_END_OF_INPUT) remaining = 0 else { pending += n; remaining -= n }
        }
        val whole = pending - pending % h.frameSize
        if (whole > 0) {
            convert(buf, whole, h)
            track.sampleData(ParsableByteArray(buf.copyOf(whole)), whole)
            track.sampleMetadata(h.timeUs(framesOut), C.BUFFER_FLAG_KEY_FRAME, whole, 0, null)
            framesOut += whole / h.frameSize
            System.arraycopy(buf, whole, buf, 0, pending - whole)
            pending -= whole
        }
        return if (remaining <= 0 && pending < h.frameSize) Extractor.RESULT_END_OF_INPUT else Extractor.RESULT_CONTINUE
    }

    private fun readHeader(input: ExtractorInput): Int {
        val form = ByteArray(12)
        input.readFully(form, 0, 12)
        if (!looksLikeAiff(form)) throw ParserException.createForMalformedContainer("Not AIFF", null)
        val aifc = String(form, 8, 4, Charsets.US_ASCII) == "AIFC"
        var channels = 0; var frames = 0L; var bits = 0; var rate = 0; var little = false; var float = false
        val id = ByteArray(8)
        while (true) {
            if (!input.readFully(id, 0, 8, true)) throw ParserException.createForMalformedContainer("No sound data", null)
            val name = String(id, 0, 4, Charsets.US_ASCII)
            val size = be32(id, 4).toLong() and 0xFFFFFFFFL
            when (name) {
                "COMM" -> {
                    val c = ByteArray(size.toInt()); input.readFully(c, 0, c.size)
                    channels = be16(c, 0); frames = be32(c, 2).toLong() and 0xFFFFFFFFL; bits = be16(c, 6); rate = extended80(c, 8).toInt()
                    if (aifc && c.size >= 22) when (String(c, 18, 4, Charsets.US_ASCII)) {
                        "NONE", "twos", "in24", "in32" -> {}
                        "sowt" -> little = true
                        "fl32", "FL32" -> { float = true; bits = 32 }
                        else -> throw ParserException.createForUnsupportedContainerFeature("AIFC compression " + String(c, 18, 4, Charsets.US_ASCII))
                    }
                    if (size % 2 == 1L) input.skipFully(1)
                }
                "SSND" -> {
                    val o = ByteArray(8); input.readFully(o, 0, 8)
                    val offset = be32(o, 0).toLong() and 0xFFFFFFFFL
                    input.skipFully(offset.toInt())
                    if (channels == 0 || rate == 0) throw ParserException.createForMalformedContainer("SSND before COMM", null)
                    val frameSize = ((bits + 7) / 8) * channels
                    var dataSize = size - 8 - offset
                    if (frames > 0) dataSize = minOf(dataSize, frames * frameSize)
                    val h = Header(channels, dataSize / frameSize, bits, rate, input.position, dataSize, little, float)
                    header = h
                    remaining = dataSize; pending = 0; framesOut = 0
                    buf = ByteArray(maxOf(h.frameSize, (rate / 10) * h.frameSize))
                    track.format(
                        Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setChannelCount(channels).setSampleRate(rate)
                            .setPcmEncoding(h.encoding).setMaxInputSize(buf.size).setAverageBitrate(rate * h.frameSize * 8).build(),
                    )
                    output.seekMap(seekMap(h))
                    return Extractor.RESULT_CONTINUE
                }
                else -> input.skipFully((size + (size and 1)).toInt())
            }
        }
    }

    private fun seekMap(h: Header) = object : SeekMap {
        override fun isSeekable() = true
        override fun getDurationUs() = h.timeUs(h.frames)
        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val frame = (timeUs * h.rate / 1_000_000L).coerceIn(0, maxOf(0, h.frames - 1))
            return SeekMap.SeekPoints(SeekPoint(h.timeUs(frame), h.dataStart + frame * h.frameSize))
        }
    }

    override fun seek(position: Long, timeUs: Long) {
        val h = header
        if (h == null || position < h.dataStart) { header = null; pending = 0; return }
        val offset = position - h.dataStart
        framesOut = offset / h.frameSize
        remaining = h.dataSize - offset
        pending = 0
    }

    override fun release() {}

    /** In place: to little-endian (reverse each sample), signed 8-bit to unsigned. */
    private fun convert(b: ByteArray, n: Int, h: Header) {
        val s = h.sampleBytes
        if (s == 1) { for (i in 0 until n) b[i] = (b[i].toInt() xor 0x80).toByte(); return }
        if (h.littleEndian) return
        var i = 0
        while (i + s <= n) {
            var a = i; var z = i + s - 1
            while (a < z) { val t = b[a]; b[a] = b[z]; b[z] = t; a++; z-- }
            i += s
        }
    }

    companion object {
        fun looksLikeAiff(head: ByteArray): Boolean =
            head.size >= 12 && String(head, 0, 4, Charsets.US_ASCII) == "FORM" &&
                String(head, 8, 4, Charsets.US_ASCII).let { it == "AIFF" || it == "AIFC" }

        private fun be16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
        private fun be32(b: ByteArray, o: Int) = (be16(b, o) shl 16) or be16(b, o + 2)

        /** 80-bit IEEE 754 extended (the sample rate in COMM). */
        fun extended80(b: ByteArray, o: Int): Double {
            val exp = ((b[o].toInt() and 0x7F) shl 8) or (b[o + 1].toInt() and 0xFF)
            var mant = 0.0
            for (i in 0 until 8) mant = mant * 256 + (b[o + 2 + i].toInt() and 0xFF)
            if (exp == 0 && mant == 0.0) return 0.0
            return mant * 2.0.pow(exp - 16383 - 63)
        }
    }
}
