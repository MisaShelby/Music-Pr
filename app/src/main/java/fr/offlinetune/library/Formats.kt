package fr.offlinetune.library

/** Audio file formats the library knows: which ones play, which are lossless, how they are named. */
object Formats {
    /**
     * Played by ExoPlayer, its FFmpeg decoder (ALAC, Dolby, DTS), the app's own readers (AIFF, DSF), or converted to
     * WAV on first play by the app's FFmpeg build (WMA, APE, WavPack, DFF — see TranscodingDataSource).
     */
    private val PLAYABLE = setOf(
        "mp3", "aac", "m4a", "m4b", "ogg", "oga", "opus", "amr", "awb", "flac", "wav", "aiff", "aif", "aifc", "mka",
        "ac3", "eac3", "ec3", "dsf", "wma", "ape", "wv", "dff",
    )
    /** Listed but not playable yet: raw DTS files (no reader; DTS inside MKA plays). */
    private val NOT_YET = setOf("dts")
    val SCANNED: Set<String> = PLAYABLE + NOT_YET
    private val LOSSLESS = setOf("flac", "wav", "aiff", "aif", "aifc")

    /** Extension of a file name or (decoded) uri, lower case. */
    fun ext(nameOrUri: String): String =
        decode(nameOrUri.substringBefore('?')).substringAfterLast('/').substringAfterLast('.', "").lowercase()

    /** Percent-decoding that never throws (a lone « % », as in « 100% Hits », stays as it is). */
    fun decode(s: String): String = runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    /**
     * Known not to play: only these are kept away from the player. A link without an extension (a file opened from
     * another app: content://media/…/42) is not blocked — the player finds out what it is.
     */
    fun blocked(nameOrUri: String) = ext(nameOrUri) in NOT_YET

    fun playable(nameOrUri: String) = ext(nameOrUri) in PLAYABLE
    fun lossless(extension: String) = extension.lowercase() in LOSSLESS

    fun label(nameOrUri: String): String = when (val e = ext(nameOrUri)) {
        "wv" -> "WavPack"
        "dsf", "dff" -> "DSD"
        "aif", "aifc" -> "AIFF"
        "m4b" -> "M4B"
        "eac3", "ec3" -> "E-AC-3"
        else -> e.uppercase()
    }
}
