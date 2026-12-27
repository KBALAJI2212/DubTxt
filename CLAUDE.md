# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

DubTxt (`io.github.kbalaji2212.dubtxt`): an Android 10+ arm64 app that shows live English subtitles over any app, translated from Korean, Japanese, Chinese or English audio. Everything runs on the phone. The target device is an iQOO 3 on Android 12.

## Commands

Needs JDK 17 and the Android SDK (platform 36, build-tools 36.0.0).

```
./scripts/fetch-deps.sh                                         # once: downloads the speech library into app/libs
./gradlew :app:testDebugUnitTest                                # unit tests (debug variant only)
./gradlew :app:testDebugUnitTest --tests '*SubtitleStateTest.languageTags'   # one test
./gradlew :app:assembleRelease                                  # app/build/outputs/apk/release/
adb logcat -s DubTxt                                            # per-step recognition and translation timings
```

Release builds are signed only when `signing/signing.properties` (key `password`) and `signing/release.jks` (alias `dubtxt`) exist. Both stay out of git.

## Architecture

`MainActivity` (settings, permissions, downloads) starts `SubtitleService`, which owns the audio source, `SpeechPipeline` and `SubtitleOverlay`.

`SpeechPipeline` has three threads: capture → recognize → translate. The open sentence is re-recognized every ~0.6 s for drafts and once more when the voice detector ends it. Drafts are skipped when audio is queuing; final sentences never are. `SubtitleState` drops late drafts that arrive after the final version.

`Packs` handles downloads: the SenseVoice speech model (pinned revision, SHA-256 checked, resumable) and the ML Kit translation models.

## Findings worth keeping

- Apps can block playback capture. Blocked apps deliver digital silence, not an error. Chrome blocks it; YouTube allowed it on the test image. The service detects silence while media is playing and offers the microphone. Do not try to bypass the block.
- Keep SenseVoice 2024-07-17. The 2025-09-09 release was far worse on Korean (85% vs 10% character errors) and Japanese (78% vs 14%). Nemotron 3.5 streaming halves English errors but is a ~680 MB download and is worse on Chinese.
- SenseVoice inserts stray spaces inside words. They are removed for Japanese and Chinese; Korean needs real spaces, so its text is left alone.
- `uiautomator dump` fails while a download percentage is changing. Use screenshots for that.
