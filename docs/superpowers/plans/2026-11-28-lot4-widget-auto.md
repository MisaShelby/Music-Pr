# Lot 4 — Widget, notification ♡, Android Auto, pochettes animées, traduction — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** See spec. **Spec:** `docs/superpowers/specs/2026-11-28-lot4-widget-auto-design.md`
**Tech:** Kotlin, Compose, Media3 1.5.1 (session MediaLibraryService), Glance appwidget 1.1.1, ML Kit translate 17.0.3 + language-id 17.0.6.

## Global Constraints
French copy; keep line endings; new settings / LibTrack fields defaulted; no work while screen off for the cover video.

## Review Focus
- Lyrics with blank lines / instrumental markers → translations stay aligned (pairTranslations test).
- Auto browsing an empty library → root still lists folders, children empty, no crash (AutoTree test).
- Old library.json without videoCoverUri decodes (scanner/compat test).
- Widget tapped while the service is not running → starts playback/opens app without crash (device check).
- Favourite toggled from notification → player heart and widget follow (device check).

### Task 1: Translation
Files: `app/src/main/java/fr/offlinetune/lyrics/LyricsTranslator.kt` (+ `pairTranslations` pure), `ui/player/LyricsView.kt`, `ui/lyrics/LyricsScreen.kt`/PlayerScreen lyrics area; test `app/src/test/java/fr/offlinetune/lyrics/PairTranslationsTest.kt`; deps in `gradle/libs.versions.toml`, `app/build.gradle.kts`.
- [ ] Test first: `pairTranslations(lines: List<String>, translated: List<String>): List<String?>` — blank lines → null, count mismatch → nulls, never shifted.
- [ ] Implement translator (identify → download model if needed → translate non-blank lines) and the « Traduire » toggle + language picker.

### Task 2: Animated covers
Files: `library/LibraryScanner.kt` (detect cover.mp4/webm), `LibTrack.videoCoverUri`, `ui/player/AnimatedCover.kt`, PlayerScreen, `settings` (`animatedCovers`), Appearance toggle; test in `LibraryScannerTest` (video cover found) + compat decode.

### Task 3: Notification ♡
Files: `PlaybackService.kt`, drawables `ic_notif_fav.xml`, `ic_notif_fav_on.xml`.

### Task 4: Android Auto
Files: `playback/AutoTree.kt` (pure) + test `AutoTreeTest.kt`; `PlaybackService.kt` → `MediaLibraryService` + `MediaLibrarySession.Callback`; manifest + `res/xml/automotive_app_desc.xml`.

### Task 5: Widget
Files: `widget/NowPlayingWidget.kt` (+ receiver, ActionCallbacks), `res/xml/now_playing_widget.xml`, manifest receiver, push from PlaybackService; dep glance-appwidget.

### Task 6: Verify
Suite green, install, device checks when the phone is free.
