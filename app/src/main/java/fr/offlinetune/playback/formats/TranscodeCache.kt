package fr.offlinetune.playback.formats

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * WAV copies of songs the player cannot read directly (WMA, APE, WavPack, DFF), made on first play.
 * - one conversion per song even when several players ask at once (the others wait for it);
 * - written to a « .part » file and renamed only when complete: a failed conversion leaves nothing;
 * - total kept under [limitBytes] by removing the least recently used copies (never the one just asked for).
 */
class TranscodeCache(
    private val dir: File,
    private val limitBytes: Long,
    private val clock: () -> Long = System::currentTimeMillis,
    private val convert: (source: String, out: File) -> Unit,
) {
    private val locks = ConcurrentHashMap<String, Any>()

    /** WAV for [key] (identifies the source version: uri, size, date), converting [source] if needed. */
    fun get(key: String, source: String): File {
        dir.mkdirs()
        val name = sha1(key) + ".wav"
        val file = File(dir, name)
        synchronized(locks.getOrPut(name) { Any() }) {
            if (file.exists() && file.length() > 0) { file.setLastModified(clock()); return file }
            val part = File(dir, "$name.part")
            try {
                part.delete()
                convert(source, part)
                if (!part.renameTo(file)) throw java.io.IOException("cannot keep the converted file")
            } finally {
                part.delete()
            }
            file.setLastModified(clock())
        }
        evict(keep = file)
        return file
    }

    private fun evict(keep: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") }.orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= limitBytes) break
            if (f == keep) continue
            val size = f.length()
            if (f.delete()) total -= size
        }
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
