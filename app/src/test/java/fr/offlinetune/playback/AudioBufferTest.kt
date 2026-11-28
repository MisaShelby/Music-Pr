package fr.offlinetune.playback

import androidx.media3.common.C
import androidx.media3.exoplayer.audio.DefaultAudioSink
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AudioBufferTest {
    @Test fun `audio output buffer stays short even with tempo changes done by the output`() {
        val rate = 44_100; val frame = 4
        // DefaultAudioSink asks for an 8x buffer (several seconds) when the output does the tempo changes.
        val bytes = AudioBuffer.provider.getBufferSizeInBytes(
            /* minBufferSizeInBytes= */ 14_144, C.ENCODING_PCM_16BIT, DefaultAudioSink.OUTPUT_MODE_PCM, frame, rate, -1,
            DefaultAudioSink.MAX_PLAYBACK_SPEED.toDouble(),
        )
        val ms = bytes * 1000L / (rate * frame)
        assertTrue(ms in 250..1700, "buffer = $ms ms")
    }
}
