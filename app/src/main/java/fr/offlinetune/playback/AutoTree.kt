package fr.offlinetune.playback

import fr.offlinetune.library.LibTrack

/** A playlist as the car sees it. */
data class AutoPlaylist(val uri: String, val name: String, val tracks: List<LibTrack>)

/** What the car's browser shows, taken from the library at the time it asks. */
data class AutoData(
    val tracks: List<LibTrack>,
    val favorites: Map<String, Long>,
    val recent: List<String>,
    val most: List<String>,
    val playlists: List<AutoPlaylist>,
) {
    companion object { val EMPTY = AutoData(emptyList(), emptyMap(), emptyList(), emptyList(), emptyList()) }
}

/** One line in the car: a folder to open ([browsable]) or something to play ([playable]). */
data class AutoNode(
    val id: String, val title: String, val subtitle: String? = null,
    val browsable: Boolean = false, val playable: Boolean = false, val track: LibTrack? = null,
)

/**
 * Android Auto browsing tree: Favoris, Récents, Plus écoutés, Playlists, Albums, Artistes, Lecture aléatoire.
 * A song's id carries its folder (`track:<folder>|<uri>`), so playing it queues the whole folder from that song.
 */
object AutoTree {
    const val ROOT = "root"
    const val SHUFFLE = "shuffle"
    private const val SEP = "\u0001"

    fun children(id: String, d: AutoData): List<AutoNode> {
        val byUri = d.tracks.associateBy { it.uri }
        return when {
            // Android Auto shows about 4 root entries (as tabs), folders only.
            id == ROOT -> listOf(
                AutoNode("fav", "Favoris", browsable = true),
                AutoNode("recent", "Récents", browsable = true),
                AutoNode("library", "Bibliothèque", browsable = true),
                AutoNode("shufflefolder", "Aléatoire", browsable = true),
            )
            id == "library" -> listOf(
                AutoNode("most", "Plus écoutés", browsable = true),
                AutoNode("playlists", "Playlists", browsable = true),
                AutoNode("albums", "Albums", browsable = true),
                AutoNode("artists", "Artistes", browsable = true),
            )
            id == "shufflefolder" -> listOf(AutoNode(SHUFFLE, "Tout mélanger", "Jamais écoutés d'abord, puis les moins entendus", playable = true))
            id == "playlists" -> d.playlists.map { AutoNode("pl:${it.uri}", it.name, "${it.tracks.size} titres", browsable = true) }
            id == "albums" -> d.tracks.filter { !it.album.isNullOrBlank() }
                .groupBy { it.album!! to (it.albumArtist ?: it.artist) }.keys.sortedBy { it.first.lowercase() }
                .map { (album, artist) -> AutoNode("album:$album$SEP$artist", album, artist, browsable = true) }
            id == "artists" -> d.tracks.map { it.artist }.distinct().sortedBy { it.lowercase() }
                .map { AutoNode("artist:$it", it, browsable = true) }
            else -> songsOf(id, d, byUri)?.map { t -> AutoNode("track:$id|${t.uri}", t.title, t.artist, playable = true, track = t) } ?: emptyList()
        }
    }

    /** The songs of a folder id, or null if it is not a song folder. */
    private fun songsOf(id: String, d: AutoData, byUri: Map<String, LibTrack>): List<LibTrack>? = when {
        id == "fav" -> d.favorites.entries.sortedByDescending { it.value }.mapNotNull { byUri[it.key] }
        id == "recent" -> d.recent.mapNotNull { byUri[it] }
        id == "most" -> d.most.mapNotNull { byUri[it] }
        id.startsWith("pl:") -> d.playlists.firstOrNull { it.uri == id.removePrefix("pl:") }?.tracks
        id.startsWith("album:") -> {
            val (album, artist) = id.removePrefix("album:").split(SEP, limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            d.tracks.filter { it.album == album && (it.albumArtist ?: it.artist) == artist }
                .sortedWith(compareBy<LibTrack> { it.trackNumber ?: Int.MAX_VALUE }.thenBy { it.title })
        }
        id.startsWith("artist:") -> d.tracks.filter { it.artist == id.removePrefix("artist:") }.sortedBy { it.title.lowercase() }
        else -> null
    }

    /** Songs whose title, artist or album contains [query] (voice search in the car). */
    fun search(query: String, d: AutoData): List<LibTrack> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return d.tracks.filter { t -> listOfNotNull(t.title, t.artist, t.album).any { it.lowercase().contains(q) } }
            .sortedBy { if (it.title.lowercase().contains(q)) 0 else 1 }
    }

    /** Queue for a played song id: its folder's songs and where to start; null if unknown. */
    fun queueFor(trackId: String, d: AutoData): Pair<List<LibTrack>, Int>? {
        if (!trackId.startsWith("track:")) return null
        val rest = trackId.removePrefix("track:")
        val folder = rest.substringBeforeLast('|')
        val uri = rest.substringAfterLast('|')
        val songs = songsOf(folder, d, d.tracks.associateBy { it.uri }) ?: return null
        val start = songs.indexOfFirst { it.uri == uri }.takeIf { it >= 0 } ?: return null
        return songs to start
    }
}
