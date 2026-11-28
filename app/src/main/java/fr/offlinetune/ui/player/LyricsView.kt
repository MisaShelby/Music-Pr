package fr.offlinetune.ui.player

import androidx.compose.runtime.setValue
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.offlinetune.core.lyrics.LrcFormat
import androidx.compose.material.icons.rounded.EditNote
import fr.offlinetune.ui.theme.Ink

/** Synced lyrics scroll and highlight the current line (tap a line to seek); plain lyrics are shown as text. */
@Composable
fun LyricsView(lrc: String?, positionMs: Long, onSeek: (Long) -> Unit, onWrite: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    if (lrc.isNullOrBlank()) {
        androidx.compose.foundation.layout.Column(modifier.padding(24.dp)) {
            Text("Pas de paroles pour ce morceau.", color = Ink.Muted)
            if (onWrite != null) androidx.compose.material3.Button(onClick = onWrite, modifier = Modifier.padding(top = 12.dp)) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.EditNote, null)
                androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 6.dp))
                Text("Écrire et synchroniser les paroles")
            }
        }
        return
    }
    val lines = remember(lrc) { LrcFormat.parse(lrc) }
    val plainLines = remember(lrc) { lrc.lines().filterNot { it.matches(Regex("""^\[[a-z]+:.*]$""")) }.joinToString("\n").trim().lines() }
    val texts = if (lines.isEmpty()) plainLines else lines.map { it.second }

    // « Traduire »: ML Kit on the phone, one translation under each line.
    var translateOn by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var target by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(fr.offlinetune.lyrics.LyricsTranslator.targets.first()) }
    var result by remember(lrc) { androidx.compose.runtime.mutableStateOf<fr.offlinetune.lyrics.TranslationResult?>(null) }
    var busy by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(translateOn, target, lrc) {
        result = null
        if (translateOn) { busy = true; result = fr.offlinetune.lyrics.LyricsTranslator.translate(texts, target); busy = false }
    }
    val translations = (result as? fr.offlinetune.lyrics.TranslationResult.Done)?.lines

    androidx.compose.foundation.layout.Column(modifier.fillMaxSize()) {
        TranslateBar(translateOn, target, busy, result, onToggle = { translateOn = !translateOn }, onTarget = { target = it })
        if (lines.isEmpty()) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp)) {
                plainLines.forEachIndexed { i, line ->
                    Text(line, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 28.sp))
                    TranslationLine(translations?.getOrNull(i))
                }
            }
        } else SyncedLyrics(lines, translations, positionMs, onSeek, Modifier.weight(1f))
    }
}

@Composable
private fun SyncedLyrics(lines: List<Pair<Long, String>>, translations: List<String?>?, positionMs: Long, onSeek: (Long) -> Unit, modifier: Modifier) {
    val current = lines.indexOfLast { it.first <= positionMs + 150 }.coerceAtLeast(0)
    val listState = rememberLazyListState()
    LaunchedEffect(current) { listState.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(vertical = 120.dp, horizontal = 24.dp)) {
        itemsIndexed(lines) { i, (time, text) ->
            val active = i == current
            val color by animateColorAsState(
                when { active -> MaterialTheme.colorScheme.primary; i < current -> Ink.Muted.copy(alpha = 0.6f); else -> Ink.Text.copy(alpha = 0.75f) },
                label = "lyric",
            )
            Text(
                text.ifBlank { "♪" },
                color = color,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = if (active) FontWeight.Black else FontWeight.Bold),
                modifier = Modifier.fillMaxWidth().clickable { onSeek(time) }.padding(top = 8.dp, bottom = if (translations?.getOrNull(i) != null) 0.dp else 8.dp),
            )
            TranslationLine(translations?.getOrNull(i), active)
        }
    }
}

/** The translation of a line, smaller and softer, appearing smoothly (no jump of the lines around it). */
@Composable
private fun TranslationLine(text: String?, active: Boolean = false) {
    androidx.compose.animation.AnimatedVisibility(
        text != null,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
    ) {
        Text(
            text.orEmpty(), color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.8f) else Ink.Muted,
            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        )
    }
}

/** « Traduire » chip, target language, and what is happening (download, already in that language…). */
@Composable
private fun TranslateBar(
    on: Boolean, target: String, busy: Boolean, result: fr.offlinetune.lyrics.TranslationResult?,
    onToggle: () -> Unit, onTarget: (String) -> Unit,
) {
    var menu by remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.material3.FilterChip(selected = on, onClick = onToggle, label = { Text("Traduire") },
            leadingIcon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Translate, null) })
        if (on) {
            androidx.compose.foundation.layout.Box {
                androidx.compose.material3.TextButton(onClick = { menu = true }) { Text("→ " + fr.offlinetune.lyrics.LyricsTranslator.displayName(target)) }
                androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    fr.offlinetune.lyrics.LyricsTranslator.targets.forEach { code ->
                        androidx.compose.material3.DropdownMenuItem(text = { Text(fr.offlinetune.lyrics.LyricsTranslator.displayName(code)) }, onClick = { menu = false; onTarget(code) })
                    }
                }
            }
            val status = when {
                busy -> "Traduction… (1re fois : téléchargement de la langue)"
                result is fr.offlinetune.lyrics.TranslationResult.AlreadyIn -> "Paroles déjà en ${result.language.lowercase()}"
                result is fr.offlinetune.lyrics.TranslationResult.Unsupported -> "Langue des paroles non prise en charge"
                result is fr.offlinetune.lyrics.TranslationResult.Failed -> "Impossible : ${result.message}"
                else -> null
            }
            if (status != null) Text(status, style = MaterialTheme.typography.labelMedium, color = Ink.Muted, maxLines = 2)
        }
    }
}
