package fr.offlinetune.playback

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class BitPerfectChoiceTest {
    // android.media.AudioFormat constants, spelled out (JVM test).
    private val pcm16 = 2
    private val pcmFloat = 4
    private val stereo = 12
    private val mono = 4

    @Test fun `picks the exact bit-perfect option`() {
        val options = listOf(
            MixerOption(48_000, pcm16, stereo, bitPerfect = true),
            MixerOption(44_100, pcm16, stereo, bitPerfect = false),
            MixerOption(44_100, pcm16, stereo, bitPerfect = true),
        )
        assertEquals(options[2], chooseMixer(options, 44_100, pcm16))
    }

    @Test fun `no option at that rate, or not bit-perfect, means none`() {
        assertNull(chooseMixer(listOf(MixerOption(48_000, pcm16, stereo, true)), 44_100, pcm16))
        assertNull(chooseMixer(listOf(MixerOption(44_100, pcm16, stereo, false)), 44_100, pcm16))
        assertNull(chooseMixer(listOf(MixerOption(96_000, pcm16, stereo, true)), 96_000, pcmFloat))
    }

    @Test fun `stereo is preferred`() {
        val options = listOf(MixerOption(44_100, pcm16, mono, true), MixerOption(44_100, pcm16, stereo, true))
        assertEquals(options[1], chooseMixer(options, 44_100, pcm16))
    }

    @Test fun `switching on only arms it until the next song is set up`() {
        // Not « Active » yet: the song already playing still goes through the normal mixer.
        assertEquals(BitPerfectState.Pending("DAC"), armedState(enabled = true, reason = null, device = "DAC", current = BitPerfectState.Off))
        val applied = BitPerfectState.Active("DAC")
        assertEquals(applied, armedState(true, null, "DAC", applied))
        assertEquals(BitPerfectState.Off, armedState(false, null, "DAC", applied))
        assertEquals(BitPerfectState.Unavailable("Aucun DAC USB branché."), armedState(true, "Aucun DAC USB branché.", null, applied))
    }
}
