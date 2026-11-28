package fr.offlinetune.library

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import fr.offlinetune.core.dsp.LoudnessMeter
import fr.offlinetune.core.net.LenientJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.nio.ByteOrder

/** Loudness measured by the app (EBU R128). [lufs] null = silent file. [v] = algorithm version. */
@Serializable
data class Measured(val lufs: Double?, val peak: Double, val v: Int = ALGO_VERSION)

/** Measurement algorithm version: bump it when the measurement changes, older values are then measured again. */
const val ALGO_VERSION = 1

/** Measured loudness per song uri, kept in `loudness.json`. Thread-safe. */
class LoudnessStore(private val file: File) {
    private val map: MutableMap<String, Measured> = runCatching {
        LenientJson.decodeFromString(MapSerializer(String.serializer(), Measured.serializer()), file.readText()).toMutableMap()
    }.getOrDefault(mutableMapOf())

    @Synchronized fun get(uri: String): Measured? = map[uri]?.takeIf { it.v == ALGO_VERSION }
    @Synchronized fun put(uri: String, m: Measured) { map[uri] = m }
    @Synchronized fun measuredCount(uris: Collection<String>): Int = uris.count { get(it) != null }
    @Synchronized fun save() {
        runCatching { file.writeText(LenientJson.encodeToString(MapSerializer(String.serializer(), Measured.serializer()), map)) }
    }
}

/** Decodes a whole file and measures it (about 1 s for a 4-minute song on a recent phone). */
object LoudnessMeasurer {
    fun measure(context: Context, uri: String, deadlineMs: Long = 60_000): Measured? = runCatching {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, Uri.parse(uri), null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: return@runCatching null
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            var meter = LoudnessMeter(rate, channels)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).apply { configure(format, null, null, 0); start() }
            val info = MediaCodec.BufferInfo()
            var scratch = FloatArray(0)
            var inputDone = false
            val deadline = System.currentTimeMillis() + deadlineMs
            while (System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    meter = LoudnessMeter(rate, channels)
                } else if (o >= 0) {
                    val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    buf.position(info.offset); buf.limit(info.offset + info.size)
                    val samples = info.size / (if (isFloat) 4 else 2)
                    if (scratch.size < samples) scratch = FloatArray(samples)
                    for (k in 0 until samples) scratch[k] = if (isFloat) buf.getFloat() else buf.getShort() / 32768f
                    meter.add(scratch, samples / channels)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return@runCatching Measured(meter.integratedLufs(), meter.peak)
                }
            }
            null // too slow: not stored, tried again later
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }; ex.release()
        }
    }.getOrNull()
}
