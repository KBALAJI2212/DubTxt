# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

DubTxt (`io.github.kbalaji2212.dubtxt`): an Android 10+ arm64 app that shows live English subtitles over any app, translated from Korean, Japanese, Chinese or English audio. Everything runs on the phone. The target device is an iQOO 3 on Android 12.

## Commands

Needs JDK 17 and the Android SDK (platform 36, build-tools 36.0.0).

```
./scripts/fetch-deps.sh                                         # once: downloads the speech library into app/libs
./scripts/build-native.sh                                       # once: builds the translation engines (needs NDK, cmake, ninja)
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

`Translators` lists the engines a user can pick, with pros, cons and pinned files. quickmt runs on CTranslate2 (`native/ct2`); Hy-MT, LFM2 and VoxNexus run on voxnexus-mt.cpp, a llama.cpp fork (`native/llm`). Nothing downloads unless the user taps it. VoxNexus is gated, so the user accepts its licence and imports the file; never mirror it or download it for them.

Debug builds install as "DubTxt Dev" beside the release. `scripts/phone-test.sh` builds and installs one. `TranslateFileActivity` (debug only) runs one engine over `segs.json` for scoring.

Live subtitles: `SpeechPipeline` re-reads the open sentence about every 0.6 s, the translator continues from the words already shown (`TextTranslator.extend`), and `StableText` only shows words two translations agree on. The finished sentence may correct the line once. `Recognizers` holds the speech models and the speaker-change check. `GeminiLive` replaces recognition and translation when that engine is chosen; the user's key is stored on the phone, sent in a header and must never be logged.

`AudioMemory` prints the sound so rewound scenes get their saved subtitles back; known sound never reaches recognition or Gemini. `SubtitleService` treats "no app is playing" or digital silence as a pause: `SubtitleState.held` then keeps every visible line. If Gemini fails, `SpeechPipeline.backup()` picks a translator on the phone.

`Controls` holds the shared actions, the floating button and the Quick Settings tile. `AppWatch` hides a waiting box when the user leaves the video.

## Findings worth keeping

- Leaving an app often arrives before its pause (players pause because the user leaves), so `AppWatch` also looks 4 s back. `ACTION_CLOSE_SYSTEM_DIALOGS` covers Home and Recents without permission; other switches need Usage access.
- Test pausing with `PlayFileActivity` (debug). The YouTube Music preview closes itself when left.

- Rewind recognition on real speech: 32 of 32 found, 0.6 s on average, no false match in 19 minutes of other speech.
- Create a new sherpa-onnx `Vad` after a jump. Its `reset()` keeps old positions and then cuts the wrong audio.

- Time to the first English words in continuous speech (simulated, ko/ja/zh): whole sentences 7.3/7.4/6.3 s; live 3.3/3.8/3.2 s at the same final quality. Forcing the final text to keep the early words costs 4-6 chrF.
- Speaker changes by comparing voices: about 5% errors each way with 3 s of speech, much worse below 1.5 s. sherpa-onnx added streaming diarization (Nemotron-3-Diarization) after 2.0.4; revisit when released.

- Translators on 75 FLEURS clips, using real recognition output (chrF ko/ja/zh; time on an iQOO 3): ML Kit 43/47/48; quickmt 51/53/54, 0.2 s; Hy-MT3 56/50/56, 2-3 s; LFM2 ja 51, 0.4 s; VoxNexus 53/50/54, 0.3 s. SenseVoice there: 0.15 s per live update, 0.25 s per finished sentence.
- Phone benchmarks need the screen on. Asleep, the iQOO 3 turns off two fast cores and four threads become extremely slow. The app uses three.

- Apps can block playback capture. Blocked apps deliver digital silence, not an error. Chrome blocks it; YouTube allowed it on the test image. The service detects silence while media is playing and offers the microphone. Do not try to bypass the block.
- Keep SenseVoice 2024-07-17. The 2025-09-09 release was far worse on Korean (85% vs 10% character errors) and Japanese (78% vs 14%). Nemotron 3.5 streaming halves English errors but is a ~680 MB download and is worse on Chinese.
- SenseVoice inserts stray spaces inside words. They are removed for Japanese and Chinese; Korean needs real spaces, so its text is left alone.
- `uiautomator dump` fails while a download percentage is changing. Use screenshots for that.
