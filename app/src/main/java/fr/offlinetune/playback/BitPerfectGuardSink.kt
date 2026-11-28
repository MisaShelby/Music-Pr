package fr.offlinetune.playback

import android.content.Context
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/** Tells [BitPerfect] the rate the output is really opened at, whatever renderer decoded the song (see onSinkConfigured). */
@UnstableApi
class BitPerfectGuardSink(private val context: Context, sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        BitPerfect.onSinkConfigured(context, inputFormat.sampleRate)
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }
}
