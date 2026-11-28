package fr.offlinetune.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FormatsTest {
    @Test fun `every listed format is found by the scanner`() {
        for (ext in listOf("mp3", "aac", "m4a", "m4b", "ogg", "opus", "amr", "flac", "wav", "aiff", "aif", "aifc", "mka", "ac3", "eac3", "ec3", "dsf", "wma", "ape", "wv", "dff"))
            assertTrue(ext in Formats.SCANNED, ext)
    }

    @Test fun `every scanned format is playable now (wma, ape, wavpack, dff through FFmpeg)`() {
        for (ext in Formats.SCANNED - "dts") assertTrue(Formats.playable("x.$ext"), ext) // raw .dts: no reader yet
        assertFalse(Formats.playable("cover.mp4")); assertFalse(Formats.playable("notes.txt"))
        for (ext in listOf("mp3", "flac", "aiff", "dsf", "m4b", "mka", "ac3")) assertTrue(Formats.playable("Song.${ext.uppercase()}"), ext)
    }

    @Test fun `lossless formats`() {
        for (ext in listOf("flac", "wav", "aiff", "aif")) assertTrue(Formats.lossless(ext), ext)
        for (ext in listOf("mp3", "opus", "aac", "dsf")) assertFalse(Formats.lossless(ext), ext)
    }

    @Test fun `display names`() {
        assertEquals("WMA", Formats.label("song.wma"))
        assertEquals("WavPack", Formats.label("a.wv"))
        assertEquals("DSD", Formats.label("a.dsf"))
    }

    @Test fun `extension from a content uri`() {
        assertEquals("flac", Formats.ext("content://x/tree/abc/document/primary%3AMusic%2FSong.flac"))
    }

    @Test fun `links without an extension (opened from another app) are not blocked`() {
        assertFalse(Formats.blocked("content://media/external/audio/media/42"))
        assertFalse(Formats.blocked("content://com.android.providers.downloads.documents/document/msf%3A123"))
        assertTrue(Formats.blocked("x.dts"))
        assertFalse(Formats.playable("x.dts"))
    }

    @Test fun `a stray percent sign never crashes`() {
        assertEquals("mp3", Formats.ext("content://x/100% Hits/song.mp3"))
    }
}
