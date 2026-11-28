package fr.offlinetune.lyrics

import android.util.LruCache
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Lines worth translating: real lyric text, not blanks or music markers. */
fun linesToTranslate(lines: List<String>): List<String> = lines.filter(::isLyric)

private fun isLyric(s: String) = s.isNotBlank() && s.any { it.isLetter() }

/**
 * One translation per line, aligned with [lines]: the translator got [linesToTranslate] in order, so the n-th
 * translation belongs to the n-th lyric line. Blank lines, markers, missing or unchanged translations → null.
 */
fun pairTranslations(lines: List<String>, translated: List<String>): List<String?> {
    var k = 0
    return lines.map { line ->
        if (!isLyric(line)) null
        else translated.getOrNull(k++)?.takeIf { it.isNotBlank() && it.trim() != line.trim() }
    }
}

/** Outcome of « Traduire ». */
sealed interface TranslationResult {
    data class Done(val lines: List<String?>, val from: String) : TranslationResult
    data class AlreadyIn(val language: String) : TranslationResult
    data object Unsupported : TranslationResult
    data class Failed(val message: String) : TranslationResult
}

/**
 * Lyrics translation on the phone (Google ML Kit): the language is recognised, the model for it is downloaded once
 * (~30 MB), then everything works offline — the lyrics never leave the phone.
 */
object LyricsTranslator {
    private val cache = LruCache<String, TranslationResult.Done>(16)

    /** Languages offered as targets (ML Kit codes), the phone's language first. */
    val targets: List<String> get() {
        val phone = Locale.getDefault().language
        val common = listOf(TranslateLanguage.FRENCH, TranslateLanguage.ENGLISH, TranslateLanguage.SPANISH, TranslateLanguage.PORTUGUESE,
            TranslateLanguage.GERMAN, TranslateLanguage.ITALIAN, TranslateLanguage.JAPANESE, TranslateLanguage.KOREAN, TranslateLanguage.CHINESE)
        return (listOfNotNull(TranslateLanguage.fromLanguageTag(phone)) + common).distinct()
    }

    fun displayName(code: String): String = Locale(code).getDisplayLanguage(Locale.FRENCH).replaceFirstChar { it.uppercase() }

    suspend fun translate(lines: List<String>, target: String): TranslationResult {
        val key = target + "\u0000" + lines.joinToString("\n")
        cache.get(key)?.let { return it }
        val text = linesToTranslate(lines)
        if (text.isEmpty()) return TranslationResult.Done(lines.map { null }, target)
        return try {
            val tag = LanguageIdentification.getClient().use { it.identifyLanguage(text.joinToString("\n").take(2000)).await() }
            val source = TranslateLanguage.fromLanguageTag(tag) ?: return TranslationResult.Unsupported
            if (source == target) return TranslationResult.AlreadyIn(displayName(target))
            val options = TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build()
            val out = Translation.getClient(options).use { tr ->
                tr.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                text.map { line -> tr.translate(line).await() }
            }
            TranslationResult.Done(pairTranslations(lines, out), source).also { cache.put(key, it) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            TranslationResult.Failed(e.message ?: "Traduction impossible")
        }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() }
}
