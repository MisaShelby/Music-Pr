package fr.offlinetune.ui.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AudioBadgesTest {
    @Test fun `lossless shows its depth`() {
        assertEquals("FLAC" to "24 bits", AudioBadges.of("audio/flac", 96_000, 24))
        assertEquals("FLAC" to "16 bits", AudioBadges.of("audio/flac", 44_100, 16))
        assertEquals("WAV" to "24 bits", AudioBadges.of("audio/raw", 48_000, 24))
    }

    @Test fun `lossy shows its frequency`() {
        assertEquals("MP3" to "44,1 kHz", AudioBadges.of("audio/mpeg", 44_100, null))
        assertEquals("Opus" to "48 kHz", AudioBadges.of("audio/opus", 48_000, null))
        assertEquals("AAC" to "44,1 kHz", AudioBadges.of("audio/mp4a-latm", 44_100, null))
    }

    @Test fun `dolby formats`() {
        assertEquals("Dolby", AudioBadges.of("audio/ac3", 48_000, null).first)
        assertEquals("Dolby", AudioBadges.of("audio/eac3", 48_000, null).first)
        assertEquals("Dolby", AudioBadges.of("audio/eac3-joc", 48_000, null).first)
    }

    @Test fun `unknown pieces are left out`() {
        assertEquals(null to null, AudioBadges.of(null, null, null))
        assertEquals(null to "48 kHz", AudioBadges.of("audio/x-unknown", 48_000, null))
    }

    @Test fun `decoded-in-extractor flac (audio raw) is still named from the file`() {
        assertEquals("FLAC" to "24 bits", AudioBadges.of("audio/raw", 96_000, 24, ext = "flac"))
        assertEquals("AIFF" to "16 bits", AudioBadges.of(null, 44_100, 16, ext = "aiff"))
        assertEquals("WAV", AudioBadges.of("audio/raw", 44_100, 16, ext = "wav").first)
    }

    @Test fun `32-bit files say 32 bits`() {
        assertEquals("32 bits", AudioBadges.of("audio/flac", 192_000, 32).second)
    }

    @Test fun `lossless badge`() {
        assertEquals(true, AudioBadges.lossless("FLAC")); assertEquals(true, AudioBadges.lossless("ALAC"))
        assertEquals(false, AudioBadges.lossless("MP3"))
    }
}
