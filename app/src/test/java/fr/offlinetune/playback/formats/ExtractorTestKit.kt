package fr.offlinetune.playback.formats

import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.ByteArrayOutputStream

/** Runs a Media3 extractor over bytes on the JVM and keeps what it outputs. */
class ExtractorRun(val format: Format?, val data: ByteArray, val seekMap: SeekMap?, val sampleTimesUs: List<Long>)

fun runExtractor(extractor: Extractor, bytes: ByteArray): ExtractorRun {
    fun input(from: Long): DefaultExtractorInput {
        var pos = from.toInt()
        val reader = object : DataReader {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (pos >= bytes.size) return androidx.media3.common.C.RESULT_END_OF_INPUT
                val n = minOf(length, bytes.size - pos, 777) // odd chunks: exercises partial reads
                System.arraycopy(bytes, pos, buffer, offset, n); pos += n; return n
            }
        }
        return DefaultExtractorInput(reader, from, bytes.size.toLong())
    }
    var format: Format? = null
    var seekMap: SeekMap? = null
    val out = ByteArrayOutputStream()
    val times = mutableListOf<Long>()
    val track = object : TrackOutput {
        override fun format(f: Format) { format = f }
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val b = ByteArray(length); val n = input.read(b, 0, length); if (n > 0) out.write(b, 0, n); return n
        }
        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            val b = ByteArray(length); data.readBytes(b, 0, length); out.write(b)
        }
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) { times += timeUs }
    }
    extractor.init(object : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput = track
        override fun endTracks() {}
        override fun seekMap(s: SeekMap) { seekMap = s }
    })
    val holder = PositionHolder()
    var inp = input(0)
    while (true) {
        val r = extractor.read(inp, holder)
        if (r == Extractor.RESULT_END_OF_INPUT) break
        if (r == Extractor.RESULT_SEEK) inp = input(holder.position)
    }
    return ExtractorRun(format, out.toByteArray(), seekMap, times)
}

/** Big-endian helpers for building test files. */
fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
fun be16(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())
fun le32(v: Int) = byteArrayOf(v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte(), (v ushr 24).toByte())
fun le64(v: Long) = ByteArray(8) { (v ushr (8 * it)).toByte() }
fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)
