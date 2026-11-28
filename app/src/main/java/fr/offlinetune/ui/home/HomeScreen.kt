package fr.offlinetune.ui.home

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import fr.offlinetune.App
import fr.offlinetune.LibraryRequest
import fr.offlinetune.library.LibTrack
import fr.offlinetune.ui.CoverImage
import fr.offlinetune.ui.Covers
import fr.offlinetune.ui.download.ForYouState
import fr.offlinetune.ui.glass.GlassSurface
import fr.offlinetune.ui.library.playable
import fr.offlinetune.ui.theme.Ink
import fr.offlinetune.ui.theme.rounded
import kotlinx.coroutines.launch

/**
 * « Accueil »: the sections the user chose, in their order (Reprendre, Favoris, Récents, Plus écoutés, Jamais
 * écoutés, Mes playlists, For you), each as a carousel with « Tout voir ». « Modifier » shows, hides and reorders them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(padding: PaddingValues, onOpenLibrary: () -> Unit, onOpenPlayer: () -> Unit, onOpenDownload: () -> Unit) {
    val app = LocalContext.current.applicationContext as App
    val settings by app.settings.flow.collectAsState(initial = app.latest)
    val tracks by app.library.tracks.collectAsState()
    val statsVersion by app.library.statsVersion.collectAsState()
    val favorites by app.library.favorites.collectAsState()
    val playlists by app.library.playlists.collectAsState()
    val player by app.player.state.collectAsState()
    val forYou by app.downloadModel.forYou.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(tracks.size) { if (tracks.isNotEmpty()) app.downloadModel.loadForYou(tracks, app.library.stats.playCounts()) }

    val byUri = remember(tracks) { tracks.associateBy { it.uri } }
    val stats = app.library.stats
    val favList = remember(tracks, favorites) { favorites.entries.sortedByDescending { it.value }.mapNotNull { byUri[it.key] }.take(30) }
    val recent = remember(tracks, statsVersion) { stats.recent(30).mapNotNull { byUri[it] } }
    val most = remember(tracks, statsVersion) { stats.mostPlayed(30).mapNotNull { byUri[it] } }
    val never = remember(tracks, statsVersion) { tracks.filter { stats.count(it.uri) == 0 }.sortedByDescending { it.lastModified }.take(30) }
    val sections = orderedSections(settings.homeSections, settings.homeHidden)

    fun openTab(tab: String) { app.libraryRequest.value = LibraryRequest(tab); onOpenLibrary() }
    fun play(list: List<LibTrack>, i: Int) = app.player.playList(list.map { it.playable() }, i)

    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                // Large title: tighter tracking as type grows.
                Text("Accueil", fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { editing = true }) { Icon(Icons.Rounded.Edit, "Modifier l'accueil", tint = Ink.Text) }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Rechercher dans votre musique") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    app.libraryRequest.value = LibraryRequest("TITRES", query.trim()); query = ""; onOpenLibrary()
                }),
                shape = rounded(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        for (s in sections) when (s) {
            HomeSection.RESUME -> {
                val last = player.mediaId?.let { byUri[it] } ?: recent.firstOrNull()
                if (last != null) item(key = s.name) {
                    SectionTitle(s.title, null)
                    ResumeCard(last, playingNow = player.mediaId == last.uri && player.isPlaying) {
                        if (player.mediaId == last.uri) onOpenPlayer() else play(recent.ifEmpty { listOf(last) }, recent.indexOf(last).coerceAtLeast(0))
                    }
                }
            }
            HomeSection.FAVORITES -> item(key = s.name) {
                SectionTitle(s.title) { openTab("FAVORIS") }
                if (favList.isEmpty()) Text("Touchez ♡ dans le lecteur pour ajouter un favori.", color = Ink.Muted,
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                else TrackCarousel(favList) { i -> play(favList, i) }
            }
            HomeSection.RECENT -> if (recent.isNotEmpty()) item(key = s.name) {
                SectionTitle(s.title) { openTab("RECENTS") }; TrackCarousel(recent) { i -> play(recent, i) }
            }
            HomeSection.MOST -> if (most.isNotEmpty()) item(key = s.name) {
                SectionTitle(s.title) { openTab("PLUS_ECOUTES") }; TrackCarousel(most) { i -> play(most, i) }
            }
            HomeSection.NEVER -> if (never.isNotEmpty()) item(key = s.name) {
                SectionTitle(s.title) { openTab("TITRES") }; TrackCarousel(never) { i -> play(never, i) }
            }
            HomeSection.PLAYLISTS -> if (playlists.isNotEmpty()) item(key = s.name) {
                SectionTitle(s.title) { openTab("PLAYLISTS") }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(playlists, key = { it.file.uri.toString() }) { p ->
                        val first = p.playable.firstOrNull()
                        Card(Covers.key(first?.coverUri, first?.uri ?: p.file.uri.toString()), p.name, "${p.playable.size} titres") {
                            app.libraryRequest.value = LibraryRequest("PLAYLISTS", playlistUri = p.file.uri.toString()); onOpenLibrary()
                        }
                    }
                }
            }
            HomeSection.FOR_YOU -> {
                val rows = (forYou as? ForYouState.Ready)?.rows.orEmpty()
                val hits = forYouHits(rows, 20)
                if (hits.isNotEmpty()) item(key = s.name) {
                    SectionTitle(s.title, onOpenDownload)
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(hits, key = { it.url }) { h -> Card(h.coverUrl, h.title, h.artist, onClick = onOpenDownload) }
                    }
                }
            }
        }
    }

    if (editing) ModalBottomSheet(onDismissRequest = { editing = false }, containerColor = Ink.Surface) {
        EditSections(settings.homeSections, settings.homeHidden) { order, hidden ->
            scope.launch { app.settings.update { it.copy(homeSections = order, homeHidden = hidden) } }
        }
    }
}

@Composable
private fun SectionTitle(title: String, onSeeAll: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, modifier = Modifier.weight(1f))
        if (onSeeAll != null) TextButton(onClick = onSeeAll) { Text("Tout voir") }
    }
}

@Composable
private fun TrackCarousel(list: List<LibTrack>, onPlay: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(list, key = { i, t -> "$i:${t.uri}" }) { i, t ->
            Card(Covers.key(t.coverUri, t.uri), t.title, t.artist) { onPlay(i) }
        }
    }
}

@Composable
private fun Card(coverKey: String?, title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clip(rounded(14.dp)).clickable(onClick = onClick)) {
        CoverImage(coverKey, rounded(14.dp), Modifier.size(140.dp), size = 256)
        Spacer(Modifier.height(6.dp))
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Ink.Muted)
    }
}

@Composable
private fun ResumeCard(t: LibTrack, playingNow: Boolean, onClick: () -> Unit) {
    GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp), rounded(22.dp), strong = true) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverImage(Covers.key(t.coverUri, t.uri), rounded(14.dp), Modifier.size(84.dp), size = 256)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(if (playingNow) "En cours" else "Reprendre", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(t.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.artist, style = MaterialTheme.typography.bodyMedium, color = Ink.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(if (playingNow) Icons.AutoMirrored.Rounded.QueueMusic else Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
        }
    }
}

/**
 * « Modifier l'accueil »: a switch per section and a ≡ handle to move it. The row follows the finger 1:1 and lands
 * with a spring that starts at the finger's speed, without bounce (a reposition, not a throw).
 */
@Composable
private fun EditSections(order: List<String>, hidden: Set<String>, onChange: (List<String>, Set<String>) -> Unit) {
    var list by remember { mutableStateOf(orderedSections(order, emptySet())) }
    var hiddenNow by remember { mutableStateOf(hidden) }
    var dragging by remember { mutableStateOf<HomeSection?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val rowPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Text("Modifier l'accueil", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 24.dp))
        Text("Affichez, masquez et déplacez les sections.", style = MaterialTheme.typography.bodyMedium, color = Ink.Muted,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(ROW_HEIGHT * list.size)) {
            list.forEachIndexed { index, s ->
                val lifted = s == dragging
                Row(
                    Modifier.fillMaxWidth().height(ROW_HEIGHT).zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationY = index * rowPx + if (lifted) dragY else 0f
                            if (lifted) { scaleX = 1.02f; scaleY = 1.02f; shadowElevation = 14.dp.toPx(); shape = rounded(14.dp); clip = true }
                        }
                        .background(if (lifted) Ink.SurfaceHigh else Color.Transparent)
                        .padding(start = 24.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(s.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                        color = if (s.name in hiddenNow) Ink.Muted else Ink.Text)
                    Switch(checked = s.name !in hiddenNow, onCheckedChange = { on ->
                        hiddenNow = if (on) hiddenNow - s.name else hiddenNow + s.name
                        onChange(list.map { it.name }, hiddenNow)
                    })
                    Box(
                        Modifier.size(48.dp).pointerInput(s) {
                            detectDragGestures(
                                onDragStart = { dragging = s; dragY = 0f; haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDragEnd = {
                                    val from = list.indexOf(s)
                                    val to = (from + Math.round(dragY / rowPx)).coerceIn(0, list.lastIndex)
                                    val settleFrom = dragY - (to - from) * rowPx
                                    if (to != from) list = list.toMutableList().apply { add(to, removeAt(from)) }
                                    dragY = settleFrom
                                    onChange(list.map { it.name }, hiddenNow)
                                    scope.launch {
                                        animate(dragY, 0f, 0f, spring(dampingRatio = 1f, stiffness = 420f)) { v, _ -> dragY = v }
                                        dragging = null
                                    }
                                },
                                onDragCancel = { dragging = null; dragY = 0f },
                            ) { change, amount ->
                                change.consume()
                                val before = Math.round(dragY / rowPx)
                                dragY += amount.y
                                if (Math.round(dragY / rowPx) != before) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.DragHandle, "Déplacer", tint = Ink.Muted) }
                }
            }
        }
    }
}

private val ROW_HEIGHT = 56.dp
