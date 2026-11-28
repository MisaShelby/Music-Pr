package fr.offlinetune.playback

import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class StreamGainTrackerTest {
    @Test fun `queued stream applies only once started`() {
        val t = StreamGainTracker()
        t.onStreamQueued("A", null); t.onStreamStarted()
        assertEquals("A", t.current?.mediaId)
        t.onStreamQueued("B", null)
        assertEquals("A", t.current?.mediaId) // B's samples have not reached the processor yet
        t.onStreamStarted()
        assertEquals("B", t.current?.mediaId)
    }

    @Test fun `reset makes the last queued stream current at once`() {
        val t = StreamGainTracker()
        t.onStreamQueued("A", null); t.onStreamStarted()
        t.onStreamQueued("B", null) // read ahead
        t.onReset()                // seek: pending changes are dropped, output comes from the latest stream
        assertEquals("B", t.current?.mediaId)
        t.onStreamStarted()        // a stale start after the reset changes nothing
        assertEquals("B", t.current?.mediaId)
    }

    @Test fun `same song twice keeps order`() {
        val t = StreamGainTracker()
        t.onStreamQueued("A", null); t.onStreamStarted()
        t.onStreamQueued("A", null); t.onStreamQueued("C", null)
        t.onStreamStarted(); assertEquals("A", t.current?.mediaId)
        t.onStreamStarted(); assertEquals("C", t.current?.mediaId)
    }

    @Test fun `disable forgets everything`() {
        val t = StreamGainTracker()
        t.onStreamQueued("A", null); t.onStreamStarted(); t.onDisabled()
        assertNull(t.current)
    }

    @Test fun `vorbis replaygain tags`() {
        val tags = rgTags(Metadata(VorbisComment("REPLAYGAIN_TRACK_GAIN", "-7.10 dB"), VorbisComment("replaygain_track_peak", "0.98"),
            VorbisComment("REPLAYGAIN_ALBUM_GAIN", "-6.00 dB")))
        assertEquals(-7.10, tags.trackGainDb!!, 1e-9)
        assertEquals(0.98, tags.trackPeak!!, 1e-9)
        assertEquals(-6.0, tags.albumGainDb!!, 1e-9)
        assertNull(tags.albumPeak)
    }

    @Test fun `opus r128 tag`() {
        assertEquals(0.0, rgTags(Metadata(VorbisComment("R128_TRACK_GAIN", "-1280"))).trackGainDb!!, 1e-9)
    }

    @Test fun `id3 and itunes tags`() {
        val id3 = rgTags(Metadata(TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_GAIN", listOf("-3.20 dB"))))
        assertEquals(-3.2, id3.trackGainDb!!, 1e-9)
        val mp4 = rgTags(Metadata(InternalFrame("com.apple.iTunes", "replaygain_album_gain", "+1.50 dB")))
        assertEquals(1.5, mp4.albumGainDb!!, 1e-9)
    }

    @Test fun `no metadata means no tags`() {
        assertEquals(RgTags(null, null, null, null), rgTags(null))
    }
}
