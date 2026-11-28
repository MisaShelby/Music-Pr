package fr.offlinetune.playback.formats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class TranscodeCacheTest {
    @TempDir lateinit var dir: File

    @Test fun `converts once, then serves the cached file`() {
        val calls = AtomicInteger()
        val cache = TranscodeCache(dir, 10_000) { _, out -> calls.incrementAndGet(); out.writeBytes(ByteArray(100)) }
        val a = cache.get("song.ape|1|1", "src")
        val b = cache.get("song.ape|1|1", "src")
        assertEquals(a, b); assertEquals(1, calls.get()); assertEquals(100, a.length())
    }

    @Test fun `two players opening the same song at once share one conversion`() {
        val calls = AtomicInteger()
        val start = CountDownLatch(1)
        val cache = TranscodeCache(dir, 10_000) { _, out -> calls.incrementAndGet(); Thread.sleep(200); out.writeBytes(ByteArray(10)) }
        val results = arrayOfNulls<File>(2)
        val ts = (0..1).map { i -> thread { start.await(); results[i] = cache.get("k", "src") } }
        start.countDown(); ts.forEach { it.join() }
        assertEquals(1, calls.get()); assertEquals(results[0], results[1])
    }

    @Test fun `a failed conversion leaves nothing behind`() {
        val cache = TranscodeCache(dir, 10_000) { _, out -> out.writeBytes(ByteArray(50)); throw IllegalStateException("corrupt") }
        assertThrows(IllegalStateException::class.java) { cache.get("bad", "src") }
        assertTrue(dir.listFiles().orEmpty().none { it.length() > 0 }, dir.listFiles().orEmpty().joinToString { it.name })
    }

    @Test fun `oldest files go first to stay under the limit, never the one just made`() {
        var t = 1_000_000L
        val cache = TranscodeCache(dir, 250, clock = { t }) { _, out -> out.writeBytes(ByteArray(100)) }
        val a = cache.get("a", "s"); t += 1000
        val b = cache.get("b", "s"); t += 1000
        cache.get("a", "s"); t += 1000 // a used again: b is now the oldest
        val c = cache.get("c", "s")
        assertTrue(a.exists()); assertFalse(b.exists()); assertTrue(c.exists())
        val big = TranscodeCache(dir, 50, clock = { t }) { _, out -> out.writeBytes(ByteArray(100)) }.get("d", "s")
        assertTrue(big.exists()) // larger than the limit on its own, but it is the one being played
    }
}
