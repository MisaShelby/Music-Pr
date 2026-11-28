package fr.offlinetune.playback

import android.content.Context
import android.os.Handler
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import fr.offlinetune.core.dsp.ReplayGain
import fr.offlinetune.library.LoudnessStore
import fr.offlinetune.settings.AppSettings

/** ReplayGain values found in a file's tags. */
data class RgTags(val trackGainDb: Double?, val albumGainDb: Double?, val trackPeak: Double?, val albumPeak: Double?)

/** The song the audio processor is receiving samples of, with its tags. */
data class StreamInfo(val mediaId: String, val tags: RgTags)

/**
 * Which song the samples entering a player's audio processor belong to.
 *
 * The decoder reads ahead: the next song is queued ([onStreamQueued]) while the current one still goes out. The
 * renderer reports when the last samples of the previous song have been handed to the audio output
 * ([onStreamStarted]); from then on, every sample is the new song's. All calls come from the playback thread.
 */
class StreamGainTracker {
    private val queued = ArrayDeque<StreamInfo>()
    private var last: StreamInfo? = null

    @Volatile var current: StreamInfo? = null
        private set

    fun onStreamQueued(mediaId: String, metadata: Metadata?) {
        val s = StreamInfo(mediaId, rgTags(metadata))
        queued.addLast(s); last = s
    }

    fun onStreamStarted() { queued.removeFirstOrNull()?.let { current = it } }

    /** Seek: read-ahead is dropped and the output now comes from the latest stream given to the renderer. */
    fun onReset() { queued.clear(); last?.let { current = it } }

    fun onDisabled() { queued.clear(); last = null; current = null }
}

/** Reads REPLAYGAIN_* (Vorbis comments, ID3 TXXX, iTunes freeform) and Opus R128_* tags. */
fun rgTags(metadata: Metadata?): RgTags {
    if (metadata == null) return RgTags(null, null, null, null)
    val values = HashMap<String, String>()
    for (i in 0 until metadata.length()) {
        when (val e = metadata.get(i)) {
            is VorbisComment -> values[e.key.uppercase()] = e.value
            is TextInformationFrame -> if (e.id == "TXXX" && e.description != null) e.values.firstOrNull()?.let { values[e.description!!.uppercase()] = it }
            is InternalFrame -> values[e.description.uppercase()] = e.text
        }
    }
    fun gain(name: String, r128: String): Double? =
        values["REPLAYGAIN_$name"]?.let(ReplayGain::parseGainTag) ?: values[r128]?.trim()?.toIntOrNull()?.let(ReplayGain::opusR128ToDb)
    fun peak(name: String) = values["REPLAYGAIN_$name"]?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
    return RgTags(gain("TRACK_GAIN", "R128_TRACK_GAIN"), gain("ALBUM_GAIN", "R128_ALBUM_GAIN"), peak("TRACK_PEAK"), peak("ALBUM_PEAK"))
}

/** The ReplayGain factor for a song: its tags first, then the app's measurement, else none. */
object ReplayGainResolver {
    /** [albumOf] gives the uris of the songs of [StreamInfo.mediaId]'s album (itself included), for « Album » mode. */
    fun gainFor(info: StreamInfo, s: AppSettings, store: LoudnessStore, albumOf: (String) -> List<String>): Float {
        val album = s.replayGainMode == "ALBUM"
        if (s.replayGainMode != "TRACK" && !album) return 1f
        val t = info.tags
        val tagGain = if (album) t.albumGainDb ?: t.trackGainDb else t.trackGainDb
        val (gainDb, peak) = if (tagGain != null) {
            tagGain to (if (album) t.albumPeak ?: t.trackPeak else t.trackPeak)
        } else {
            val own = store.get(info.mediaId)
            val members = if (album) albumOf(info.mediaId).mapNotNull { store.get(it) }.filter { it.lufs != null } else emptyList()
            when {
                members.size > 1 -> ReplayGain.albumLufs(members.map { it.lufs!! })?.let(ReplayGain::gainDb) to members.maxOf { it.peak }
                own?.lufs != null -> ReplayGain.gainDb(own.lufs) to own.peak
                else -> return 1f
            }
        }
        return ReplayGain.linearGain(gainDb ?: return 1f, s.replayGainPreampDb.toDouble(), peak, s.replayGainNoClip)
    }
}

/** Live link between the app's state and every player's processor (set by the playback service). */
object ReplayGainState {
    /** Gain for a stream; replaced whenever the settings, the measurements or the library change. */
    @Volatile var resolver: (StreamInfo) -> Float = { 1f }
    /** Bumped with [resolver]: processors recompute their cached gain. */
    @Volatile var version = 0
}

/**
 * The audio renderer, telling [tracker] which song its output belongs to (see [StreamGainTracker]). Song = the
 * media item of the stream's period in the player's timeline.
 */
@UnstableApi
class GainRenderer(
    private val appContext: Context, codecAdapterFactory: MediaCodecAdapter.Factory, selector: MediaCodecSelector, enableDecoderFallback: Boolean,
    handler: Handler?, listener: AudioRendererEventListener?, sink: AudioSink, private val tracker: StreamGainTracker,
) : MediaCodecAudioRenderer(appContext, codecAdapterFactory, selector, enableDecoderFallback, handler, listener, sink) {
    private val period = Timeline.Period()
    private val window = Timeline.Window()

    init { experimentalEnableProcessedStreamChangedAtStart() }

    override fun onStreamChanged(formats: Array<out Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) {
        // Queued before super: when nothing is pending, super reports the change at once and it must find this stream.
        tracker.onStreamQueued(mediaIdOf(mediaPeriodId) ?: "", formats.firstOrNull()?.metadata)
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
    }

    /** The audio output is about to be (re)configured for [format]: bit-perfect must be in place before it opens. */
    override fun onOutputFormatChanged(format: Format, mediaFormat: android.media.MediaFormat?) {
        BitPerfect.applyFor(appContext, format)
        super.onOutputFormatChanged(format, mediaFormat)
    }

    override fun onProcessedStreamChange() {
        super.onProcessedStreamChange()
        tracker.onStreamStarted()
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean) {
        super.onPositionReset(positionUs, joining)
        tracker.onReset()
    }

    override fun onDisabled() {
        super.onDisabled()
        tracker.onDisabled()
    }

    private fun mediaIdOf(id: MediaSource.MediaPeriodId): String? = runCatching {
        val tl = timeline
        if (tl.isEmpty) return@runCatching null
        val w = tl.getPeriodByUid(id.periodUid, period).windowIndex
        tl.getWindow(w, window).mediaItem.mediaId
    }.getOrNull()
}
