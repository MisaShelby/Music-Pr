# Lot 3 — Accueil, favoris, pastilles, couleur, For you, Singles — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Home screen with user-arranged sections, favourites, audio badges, cover-area accent colour, listening-based For you, remembered Singles option.

**Architecture:** Pure logic (accent pick, badges, For you artists, favourites store) in testable Kotlin; Compose screens consume `StateFlow`s from `LibraryRepository` and `AppSettings`.

**Tech Stack:** Kotlin, Compose (BOM 2024.12.01), Media3 1.5.1, kotlinx.serialization, JUnit 5, androidx.palette.

**Spec:** `docs/superpowers/specs/2026-11-28-lot3-accueil-design.md`

## Global Constraints
- French UI copy as in the spec. Keep each file's line endings. No I/O on the main thread for the home screen.
- New settings fields have defaults (`SettingsCompatTest`).
- Motion: springs dampingRatio 1 (bounce only on the heart pop), haptic on favourite toggle.

## Review Focus
- Empty library / no plays / no favourites: home shows only what has content (Favoris shows its hint) — HomeSections test.
- Accent on a grey/black cover: falls back, never picks near-black — AccentTest.
- Lossy file without bit depth → frequency shown; unknown MIME → no format pill — AudioBadgesTest.
- Favourite toggled twice, app restarted → state kept — FavoritesStoreTest.
- For you with zero plays → library artists — ForYouArtistsTest.

---

### Task 1: Pure logic
**Files:** Create `app/src/main/java/fr/offlinetune/ui/Accent.kt`, `app/src/main/java/fr/offlinetune/ui/player/AudioBadges.kt`, `app/src/main/java/fr/offlinetune/library/Favorites.kt`, `app/src/main/java/fr/offlinetune/ui/home/HomeSections.kt`; tests `app/src/test/java/fr/offlinetune/{ui/AccentTest,ui/player/AudioBadgesTest,library/FavoritesStoreTest,ui/home/HomeSectionsTest,ui/download/ForYouArtistsTest}.kt`.
**Produces:**
- `data class Swatch(val rgb: Int, val population: Int)`; `fun pickAccent(swatches: List<Swatch>): Int?`.
- `object AudioBadges { fun of(mime: String?, sampleRate: Int?, bits: Int?): Pair<String?, String?> }` — format names: flac→FLAC, mpeg→MP3, mp4a/aac→AAC, opus→Opus, vorbis→OGG, wav/raw→WAV, aiff→AIFF, alac→ALAC, ac3/eac3/eac3-joc→Dolby; second: "24 bits" if bits ≥ 17, "16 bits" if bits in 1..16, else "44,1 kHz"/"48 kHz" (French decimal comma), else null.
- `class FavoritesStore(file: File)` — `val all: Map<String, Long>`, `fun isFavorite(uri)`, `fun toggle(uri, now: Long): Boolean` (returns new state), persisted on each toggle.
- `enum class HomeSection(val title: String) { RESUME("Reprendre"), FAVORITES("Favoris"), RECENT("Récents"), MOST("Plus écoutés"), NEVER("Jamais écoutés"), PLAYLISTS("Mes playlists"), FOR_YOU("For you") }`; `fun orderedSections(order: List<String>, hidden: Set<String>): List<HomeSection>` (unknown names ignored, missing sections appended, hidden removed).
- `fun forYouArtists(played: List<Pair<String, Int>>, library: List<String>, n: Int = 5): List<String>` (played = artist→plays; fill with library frequency when < 3 played artists; distinct).
- [ ] Tests first (watch fail): accent picks large pink over small red, ignores near-black/grey, null when none; badges per mapping; favourites toggle/persist/restart; sections order/hidden/unknown/missing; For you fills from library.
- [ ] Implement; `./gradlew :app:testDebugUnitTest` green.

### Task 2: Data wiring
**Files:** Modify `settings/SettingsStore.kt` (`homeSections: List<String> = HomeSection.entries.map { it.name }`, `homeHidden: Set<String> = emptySet()`, `TabPref.singles: Boolean = true`), `library/LibraryRepository.kt` (`favorites: StateFlow<Map<String, Long>>`, `toggleFavorite(uri)`), `App.kt` (`libraryRequest = MutableStateFlow<LibraryRequest?>(null)`; `data class LibraryRequest(val tab: String, val query: String? = null)`), `MainActivity.kt` (accent via `pickAccent`), `ui/download/DownloadModel.kt` + `DownloadScreen.kt` (For you from `forYouArtists`).
- [ ] Extend `SettingsCompatTest` (defaults) — fail, implement, pass.

### Task 3: Library and player UI
**Files:** `ui/library/LibraryScreen.kt` (LibTab.FAVORIS « Favoris » with « Exporter en playlist »; Singles chip on Albums; ⋮ sheet favourite line; honour `libraryRequest`), `ui/player/PlayerScreen.kt` (heart + two badge pills opening `TrackInfoScreen` overlay; `audioInfo` on IO).
- [ ] Build, install, screenshots.

### Task 4: Home screen and navigation
**Files:** Create `ui/home/HomeScreen.kt`; modify `ui/Nav.kt` (Accueil · Biblio · Télécharger · Paroles · Son · Réglages).
- [ ] Build, install, screenshots (home, edit sheet, drag reorder).

### Task 5: Verification
- [ ] Full test suite green; device screenshots; report.
