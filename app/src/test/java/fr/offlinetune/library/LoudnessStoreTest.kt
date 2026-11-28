package fr.offlinetune.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class LoudnessStoreTest {
    @TempDir lateinit var dir: File

    @Test fun `measurements survive a restart`() {
        val f = File(dir, "loudness.json")
        LoudnessStore(f).apply { put("a", Measured(-14.2, 0.97)); save() }
        assertEquals(Measured(-14.2, 0.97), LoudnessStore(f).get("a"))
    }

    @Test fun `measurements of another algorithm version are ignored`() {
        val f = File(dir, "loudness.json")
        f.writeText("""{"a":{"lufs":-10.0,"peak":1.0,"v":0}}""")
        assertNull(LoudnessStore(f).get("a"))
    }

    @Test fun `counts measured songs among given ones`() {
        val s = LoudnessStore(File(dir, "x.json"))
        s.put("a", Measured(-14.0, 0.9)); s.put("b", Measured(null, 0.0))
        assertEquals(2, s.measuredCount(listOf("a", "b", "c")))
    }

    @Test fun `a broken file starts empty`() {
        val f = File(dir, "loudness.json").apply { writeText("{not json") }
        assertNull(LoudnessStore(f).get("a"))
    }
}
