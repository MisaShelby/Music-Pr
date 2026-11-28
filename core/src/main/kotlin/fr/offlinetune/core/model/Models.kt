package fr.offlinetune.core.model

enum class Platform(val label: String) {
    SPOTIFY("Spotify"), DEEZER("Deezer"), YOUTUBE("YouTube"), YOUTUBE_MUSIC("YouTube Music"), SOUNDCLOUD("SoundCloud")
}

data class TrackInfo(
    val title: String,
    val artist: String,
    val album: String? = null,
    val albumArtist: String? = null,
    val year: Int? = null,
    val trackNumber: Int? = null,
    val genre: String? = null,
    val durationSec: Int? = null,
    val coverUrl: String? = null,
    val isrc: String? = null,
    /** UPC / EAN of the release. */
    val barcode: String? = null,
    /** Record label (publisher). */
    val label: String? = null,
    val copyright: String? = null,
)

enum class Container(val extension: String) { OGG_OPUS("opus"), MP3("mp3"), M4A("m4a") }

data class AudioFormat(val container: Container, val codecLabel: String, val bitrateKbps: Int) {
    fun label() = if (bitrateKbps > 0) "$codecLabel · $bitrateKbps kb/s" else codecLabel
}

data class SourceCandidate(
    val url: String,
    val title: String,
    val artist: String,
    val durationSec: Int?,
    val score: Double = 0.0,
    val rejectedReason: String? = null,
)

/** synced = LRC body lines "[mm:ss.xx]text"; plain = unsynced text. */
data class LyricsResult(val synced: String?, val plain: String?)

data class Sheet(
    val info: TrackInfo,
    val origin: Platform,
    val source: SourceCandidate?,
    val candidates: List<SourceCandidate>,
    val format: AudioFormat?,
    val warnings: List<String>,
    val lyrics: LyricsResult?,
    val coverBytes: ByteArray?,
)

data class SearchHit(
    val kind: Platform,
    val url: String,
    val title: String,
    val artist: String,
    val durationSec: Int?,
    val thumbUrl: String?,
)

sealed class OfflineTuneException(msg: String, cause: Throwable? = null) : Exception(msg, cause) {
    abstract fun userMessage(): String
}

class ExtractionBroken(val platform: Platform, cause: Throwable? = null) :
    OfflineTuneException("extraction broken: $platform", cause) {
    override fun userMessage() = "${platform.label} a changé, mise à jour de l'app nécessaire"
}

class NotFound(val what: String) : OfflineTuneException("not found: $what") {
    override fun userMessage() = "Introuvable : $what"
}

class NetworkLost(cause: Throwable? = null) : OfflineTuneException("network lost", cause) {
    override fun userMessage() = "Connexion perdue ou serveur injoignable"
}

/** A server answered with an error status; [detail] is its own message when it gives one. */
class HttpError(val code: Int, val host: String, val detail: String?) : OfflineTuneException("HTTP $code from $host: $detail") {
    override fun userMessage() = "$host a répondu $code" + (detail?.let { " : $it" } ?: "")
}

/** Local write failure (full storage, folder not writable): never reported as a network problem. */
class StorageError(detail: String, cause: Throwable? = null) : OfflineTuneException("storage: $detail", cause) {
    override fun userMessage() = "Espace insuffisant ou dossier non accessible"
}

/** A platform that needs the user's own developer key (Spotify, Tidal) and none is set. */
class NeedsKey(val platform: String) : OfflineTuneException("key needed: $platform") {
    override fun userMessage() = "Clé $platform requise (Réglages › Plateformes)"
}

/** The platform refused the key the user entered. */
class BadKey(val platform: String) : OfflineTuneException("key refused: $platform") {
    override fun userMessage() = "Clé $platform refusée : vérifiez-la dans Réglages › Plateformes"
}

class Unsupported(val what: String) : OfflineTuneException("unsupported: $what") {
    override fun userMessage() = "Non pris en charge : $what"
}

/** French message for any throwable, never a stack trace. */
fun Throwable.userMessage(): String = when (this) {
    is OfflineTuneException -> userMessage()
    is java.io.IOException -> "Pas de connexion internet ou serveur injoignable"
    else -> "Erreur inattendue : ${this::class.simpleName}"
}
