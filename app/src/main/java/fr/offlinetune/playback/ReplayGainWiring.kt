package fr.offlinetune.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import fr.offlinetune.App
import fr.offlinetune.library.LibTrack
import fr.offlinetune.library.LoudnessMeasurer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * Keeps [ReplayGainState] in step with the app (settings, library, measurements) and measures the next song of the
 * queue when it has never been measured (about 1 s, even on battery: confirmed by the user).
 */
@UnstableApi
class ReplayGainWiring(private val context: Context, private val app: App, private val engine: CrossfadeController) {
    private val measurer = Executors.newSingleThreadExecutor { r -> Thread(r, "loudness-next").apply { priority = Thread.MIN_PRIORITY } }
    private val main = Handler(Looper.getMainLooper())
    private val pending = HashSet<String>()
    @Volatile private var latest = fr.offlinetune.settings.AppSettings()

    fun start(scope: CoroutineScope) {
        val library = app.library
        // Settings changes apply at once (the user asked for them); library / measurement changes only refresh the
        // lookup, used from the next song on — never a volume change in the middle of a song.
        scope.launch {
            var lastRg: Triple<String, Float, Boolean>? = null
            combine(app.settings.flow, library.tracks) { s, tracks -> s to albumIndex(tracks) }.collect { (s, albums) ->
                latest = s
                ReplayGainState.resolver = { info -> ReplayGainResolver.gainFor(info, s, library.loudness) { uri -> albums[uri] ?: listOf(uri) } }
                // Bumped after the new resolver is in place, so processors never cache a gain from the old one.
                val rg = Triple(s.replayGainMode, s.replayGainPreampDb, s.replayGainNoClip)
                if (rg != lastRg) { lastRg = rg; ReplayGainState.version++ }
            }
        }
        engine.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = measureNext()
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = measureNext()
        })
    }

    private fun measureNext() {
        if (latest.replayGainMode == "OFF" || latest.bitPerfect) return
        val p = engine.main
        val i = p.nextMediaItemIndex.takeIf { it >= 0 } ?: return
        val uri = p.getMediaItemAt(i).mediaId
        if (uri.isEmpty() || !uri.startsWith("content:") && !uri.startsWith("file:") || app.library.loudness.get(uri) != null || !pending.add(uri)) return
        measurer.execute {
            val m = LoudnessMeasurer.measure(context, uri)
            main.post {
                pending.remove(uri)
                if (m != null) { app.library.loudness.put(uri, m); app.library.onLoudnessMeasured() }
            }
        }
    }

    fun release() = measurer.shutdownNow()

    companion object {
        /** uri → uris of the same album (same album name and album artist), for « Album » mode. */
        fun albumIndex(tracks: List<LibTrack>): Map<String, List<String>> =
            tracks.filter { !it.album.isNullOrBlank() }
                .groupBy { it.album!!.trim().lowercase() + "\u0000" + (it.albumArtist ?: it.artist).trim().lowercase() }
                .values.flatMap { group -> val uris = group.map { it.uri }; uris.map { it to uris } }
                .toMap()
    }
}
