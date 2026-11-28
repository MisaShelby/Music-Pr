package fr.offlinetune.playback

import fr.offlinetune.library.LoudnessStore
import fr.offlinetune.library.Measured
import fr.offlinetune.settings.AppSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.pow

class ReplayGainResolverTest {
    @TempDir lateinit var dir: File

    private fun db(g: Float) = 20 * kotlin.math.log10(g.toDouble())
    private val track = AppSettings(replayGainMode = "TRACK", replayGainNoClip = false)
    private val noTags = RgTags(null, null, null, null)

    @Test fun `off means unity`() {
        val store = LoudnessStore(File(dir, "l.json")).apply { put("a", Measured(-10.0, 0.5)) }
        assertEquals(1f, ReplayGainResolver.gainFor(StreamInfo("a", noTags), AppSettings(), store) { emptyList() })
    }

    @Test fun `tags come before measurements`() {
        val store = LoudnessStore(File(dir, "l.json")).apply { put("a", Measured(-10.0, 0.5)) }
        val g = ReplayGainResolver.gainFor(StreamInfo("a", RgTags(-3.0, null, null, null)), track, store) { emptyList() }
        assertEquals(-3.0, db(g), 1e-4)
    }

    @Test fun `measurement when there is no tag, nothing when neither`() {
        val store = LoudnessStore(File(dir, "l.json")).apply { put("a", Measured(-10.0, 0.5)) }
        assertEquals(-8.0, db(ReplayGainResolver.gainFor(StreamInfo("a", noTags), track, store) { emptyList() }), 1e-4)
        assertEquals(1f, ReplayGainResolver.gainFor(StreamInfo("z", noTags), track, store) { emptyList() })
    }

    @Test fun `album mode uses the album tag, else the album's measured loudness`() {
        val album = track.copy(replayGainMode = "ALBUM")
        val store = LoudnessStore(File(dir, "l.json")).apply { put("a", Measured(-10.0, 0.5)); put("b", Measured(-20.0, 0.4)) }
        assertEquals(-2.0, db(ReplayGainResolver.gainFor(StreamInfo("a", RgTags(-3.0, -2.0, null, null)), album, store) { emptyList() }), 1e-4)
        // Power mean of -10 and -20 LUFS ≈ -12.6 → gain ≈ -5.4 dB.
        assertEquals(-5.4, db(ReplayGainResolver.gainFor(StreamInfo("a", noTags), album, store) { listOf("a", "b") }), 0.1)
    }

    @Test fun `preamp and clipping guard`() {
        val s = track.copy(replayGainPreampDb = 2f, replayGainNoClip = true)
        val store = LoudnessStore(File(dir, "l.json"))
        // +6 dB wanted (+4 tag +2 preamp) but the peak 0.8 allows only ×1.25.
        assertEquals(1.25f, ReplayGainResolver.gainFor(StreamInfo("a", RgTags(4.0, null, 0.8, null)), s, store) { emptyList() }, 1e-4f)
        assertEquals(10.0.pow(6.0 / 20).toFloat(), ReplayGainResolver.gainFor(StreamInfo("a", RgTags(4.0, null, 0.8, null)), s.copy(replayGainNoClip = false), store) { emptyList() }, 1e-4f)
    }
}
