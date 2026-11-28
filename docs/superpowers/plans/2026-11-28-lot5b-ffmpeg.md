# Lot 5b — FFmpeg sur mesure (WMA, APE, WavPack, DFF) — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Spec:** `docs/superpowers/specs/2026-11-28-lot5b-ffmpeg-design.md`

## Global Constraints
LGPL FFmpeg (no --enable-gpl), static libs, ABIs arm64-v8a + armeabi-v7a, conversion never on the main thread, temp-file-then-rename.

## Review Focus
- Truncated/corrupt input → no cached WAV left behind (device test).
- 24-bit APE / WavPack hi-res → 24-bit WAV, exact samples (device test compares against reference decode).
- Concurrent opens of the same file (crossfade deck + analysis) → one conversion, both wait (pure lock test).
- Cache eviction keeps total ≤ limit, never evicts the file being opened (pure test).

### Task 1: Build FFmpeg in Docker
`tools/ffmpeg/Dockerfile`, `tools/ffmpeg/build.sh` → `app/src/main/cpp/ffmpeg/<abi>/{lib/*.a,include}`; a reference-files script generating test.wma/ape/wv/dff from a sine (ffmpeg CLI in the container) into `app/src/androidTest/assets/`.
### Task 2: JNI transcoder
`app/src/main/cpp/{CMakeLists.txt,transcode.c}`, Gradle externalNativeBuild; `playback/formats/FfmpegTranscoder.kt`.
### Task 3: Cache + DataSource
`playback/formats/TranscodeCache.kt` (+ JVM test: key, eviction, single-flight), `TranscodingDataSource.kt`; wired in `buildPlayer`; Formats: wma/ape/wv/dff playable.
### Task 4: Device test + verify
`app/src/androidTest/.../TranscodeDeviceTest.kt` (each asset → WAV with expected rate/channels/bits and sine content); connectedDebugAndroidTest.
