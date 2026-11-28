package fr.offlinetune.ui.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri

/** The two pills under the player's bar: the format, then the bit depth (or, without one, the frequency). */
object AudioBadges {
    /** [ext] = the file's extension: names formats the platform reports as plain PCM (audio/raw) or not at all. */
    fun of(mime: String?, sampleRate: Int?, bits: Int?, ext: String? = null): Pair<String?, String?> {
        val m = mime?.lowercase().orEmpty()
        val byExt = when (ext?.lowercase()) {
            "flac" -> "FLAC"; "aiff", "aif", "aifc" -> "AIFF"; "wav" -> "WAV"; "dsf", "dff" -> "DSD"; "mka" -> null
            else -> null
        }
        val format = when {
            byExt != null && (m.isEmpty() || m.contains("raw")) -> byExt
            m.isEmpty() -> null
            m.contains("flac") -> "FLAC"
            m.contains("mpeg") && !m.contains("mpegh") -> "MP3"
            m.contains("mp4a") || m.contains("aac") -> "AAC"
            m.contains("opus") -> "Opus"
            m.contains("vorbis") || m.contains("ogg") -> "OGG"
            m.contains("ac3") || m.contains("eac3") -> "Dolby"
            m.contains("alac") -> "ALAC"
            m.contains("aiff") -> "AIFF"
            m.contains("wav") || m.contains("raw") -> "WAV"
            else -> null
        }
        val second = when {
            bits != null && bits >= 25 -> "32 bits"
            bits != null && bits >= 17 -> "24 bits"
            bits != null && bits in 1..16 -> "16 bits"
            sampleRate != null && sampleRate > 0 -> kHz(sampleRate)
            else -> null
        }
        return format to second
    }

    /** « Sans perte » badge: FLAC, ALAC, WAV, AIFF. */
    fun lossless(format: String?) = format in setOf("FLAC", "ALAC", "WAV", "AIFF")

    private fun kHz(rate: Int): String {
        val k = rate / 1000.0
        val text = if (k == Math.floor(k)) k.toInt().toString() else "%.1f".format(java.util.Locale.ROOT, k).replace('.', ',')
        return "$text kHz"
    }
}

/** MIME type, frequency and bit depth of a local song (read from the file; call off the main thread). */
data class AudioInfo(val mime: String?, val sampleRate: Int?, val bits: Int?)

fun audioInfo(context: Context, uri: String): AudioInfo? = runCatching {
    val ex = MediaExtractor()
    try {
        ex.setDataSource(context, Uri.parse(uri), null)
        val f = (0 until ex.trackCount).map { ex.getTrackFormat(it) }.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ?: return@runCatching null
        val mime = f.getString(MediaFormat.KEY_MIME)
        val rate = if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) f.getInteger(MediaFormat.KEY_SAMPLE_RATE) else null
        val bits = when {
            f.containsKey("bits-per-sample") -> f.getInteger("bits-per-sample")
            f.containsKey(MediaFormat.KEY_PCM_ENCODING) -> when (f.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                AudioFormat.ENCODING_PCM_16BIT -> 16
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
                AudioFormat.ENCODING_PCM_8BIT -> 8
                else -> null
            }
            mime?.contains("flac") == true -> flacBits(context, uri)
            else -> null
        }
        AudioInfo(mime, rate, bits)
    } finally { ex.release() }
}.getOrNull()

/** FLAC STREAMINFO (right after "fLaC" + the 4-byte block header): bits per sample − 1 in bytes 12–13. */
private fun flacBits(context: Context, uri: String): Int? = runCatching {
    context.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
        val head = ByteArray(8 + 14)
        var read = 0
        while (read < head.size) { val n = input.read(head, read, head.size - read); if (n < 0) break; read += n }
        if (read < head.size || head[0] != 'f'.code.toByte() || head[1] != 'L'.code.toByte()) return@use null
        val b12 = head[8 + 12].toInt() and 0xFF
        val b13 = head[8 + 13].toInt() and 0xFF
        (((b12 and 0x01) shl 4) or (b13 ushr 4)) + 1
    }
}.getOrNull()
