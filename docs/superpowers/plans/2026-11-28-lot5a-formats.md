# Lot 5a — Formats, « Sans perte », playlists, paroles, tags — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Spec:** `docs/superpowers/specs/2026-11-28-lot5a-formats-design.md`

## Global Constraints
French copy; keep line endings; pure parts JVM-tested; no allocation per sample in extractors' hot loops beyond buffers.

## Review Focus
- AIFF 24-bit big-endian and AIFC 'sowt' little-endian → correct samples (test).
- DSF: a DSD-encoded 1 kHz sine decodes to a 1 kHz sine at the right level, low noise (test).
- Unsupported formats never reach the player (UI guard).
- Tag rewrite keeps unknown fields (existing tests + new ones).
- ExtractorsFactory: default formats still sniffed first (mp3/flac unaffected).

### Task 1: Formats + scanner + badges
`library/Formats.kt` (+ test), `LibraryScanner.AUDIO` from Formats, `AudioBadges` (extension fallback, « Sans perte », DSD label), UI guard on tap.
### Task 2: FFmpeg decoder
Dependency + renderer in `buildPlayer`, tracker feeding.
### Task 3: AIFF extractor
`playback/formats/AiffExtractor.kt` + test on synthetic files; ExtractorsFactory wiring.
### Task 4: DSF extractor
`playback/formats/DsdToPcm.kt` (+ test), `DsfExtractor.kt` (+ test).
### Task 5: Playlist import, lyrics export
PlaylistsUi « Importer », TrackInfo « Exporter en .lrc ».
### Task 6: Tags ISRC / code-barres / label / copyright
TrackInfo fields, three writers, info screen fields, tests.
### Task 7: Verify
