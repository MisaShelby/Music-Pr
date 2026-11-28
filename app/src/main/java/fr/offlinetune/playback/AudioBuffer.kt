package fr.offlinetune.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider

/**
 * Size of the audio output buffer.
 *
 * When the output itself does the tempo changes (Mix automatique), ExoPlayer makes the buffer 8× bigger — several
 * seconds of sound. Android only starts an output once its buffer is full, so each song started ~0.5 s late (heard as
 * a cut at the start of a crossfade), and the equaliser, the bass swap and the spectrum all lagged seconds behind.
 * Tempo here never goes beyond ×2 (speed setting) × 1.08 (Mix automatique), so the buffer is sized for that.
 */
@UnstableApi
object AudioBuffer {
    private const val MAX_SPEED = 2.2

    val provider: DefaultAudioSink.AudioTrackBufferSizeProvider = object : DefaultAudioSink.AudioTrackBufferSizeProvider {
        private val base = DefaultAudioTrackBufferSizeProvider.Builder().build()
        override fun getBufferSizeInBytes(
            minBufferSizeInBytes: Int, encoding: Int, outputMode: Int, pcmFrameSize: Int, sampleRate: Int, bitrate: Int,
            maxAudioTrackPlaybackSpeed: Double,
        ): Int = base.getBufferSizeInBytes(
            minBufferSizeInBytes, encoding, outputMode, pcmFrameSize, sampleRate, bitrate,
            minOf(maxAudioTrackPlaybackSpeed, MAX_SPEED),
        )
    }
}
