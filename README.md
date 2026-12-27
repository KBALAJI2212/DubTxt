<div align="center">

<img src="docs/logo.svg" width="112" alt="DubTxt logo">

# DubTxt

**Live English subtitles over any Android app. Everything runs on your phone.**

[![Build](https://github.com/KBALAJI2212/DubTxt/actions/workflows/build.yml/badge.svg)](https://github.com/KBALAJI2212/DubTxt/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/KBALAJI2212/DubTxt)](https://github.com/KBALAJI2212/DubTxt/releases/latest)
[![License](https://img.shields.io/github/license/KBALAJI2212/DubTxt)](LICENSE)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)

[**Download the APK**](https://github.com/KBALAJI2212/DubTxt/releases/latest) · [How it works](#how-it-works) · [Limits](#limits) · [Build it](#build-it)

<img src="docs/landscape.png" width="640" alt="English subtitles over Japanese audio playing in another app">

</div>

DubTxt listens to the video you are playing, recognizes the speech, translates it and shows English subtitles on top. No account, API key or subscription.

> [!NOTE]
> This is an early release, tested on an Android 12 emulator with Korean and Japanese speech. Reports from real phones are welcome.

## Features

- **Works over other apps.** Subtitles float on top, in portrait and landscape. Drag them where you like.
- **Korean, Japanese, Chinese and English audio.** Pick the language or let DubTxt detect it.
- **Subtitles while people are still talking.** Drafts appear first and are corrected when the sentence ends.
- **Works offline** once the language packs are downloaded.
- **Manage packs in the app.** Download, pause, resume or delete them at any time.
- **Microphone mode** for apps that block audio capture, when the video plays on the speaker.

## Install

You need Android 10 or newer and a 64-bit ARM phone.

1. Download the APK from the [latest release](https://github.com/KBALAJI2212/DubTxt/releases/latest) and open it. Allow installs from your browser or file manager if Android asks.
2. In DubTxt, download **Speech recognition** (228 MB) and the languages you need (about 30 MB each).
3. Choose the video language and tap **Start subtitles**. Allow the permissions.
4. Play your video.

To stop, use the notification or the button in the app. If subtitles stop when you switch apps, allow DubTxt to run in the background in your phone's battery settings.

<details>
<summary>Main screen</summary>
<br>
<img src="docs/main.png" width="270" alt="DubTxt main screen with language, audio source, subtitle size and downloads">
</details>

## Limits

- **Some apps block audio capture.** DubTxt does not bypass this or any DRM. It tells you when no sound arrives and offers the microphone. With headphones on, a blocked app cannot be subtitled.
- **Expect the gist, not perfect wording.** Music, background voices, slang and overlapping speech cause mistakes.
- **English is the only subtitle language** for now.

## Privacy

Speech recognition and translation run on the phone, and DubTxt does not save or upload your audio or subtitles. It has no ads or analytics of its own.

The internet is used to download packs from Hugging Face and Google. Google's ML Kit library may send Google [usage and diagnostic data](https://developers.google.com/ml-kit/android-data-disclosure).

| Permission | Why |
|---|---|
| Display over other apps | Showing subtitles |
| Record audio and screen sharing | How Android lets an app hear other apps. DubTxt does not record the screen |
| Notifications | The Stop button while DubTxt runs |

## How it works

```mermaid
flowchart LR
    A[App audio or microphone] --> B[Silero VAD<br>finds speech]
    B --> C[SenseVoice<br>speech to text]
    C --> D[ML Kit<br>translation]
    D --> E[Floating subtitles]
```

The sentence being spoken is recognized again about every 0.6 seconds, so text appears early. On a slower phone DubTxt skips drafts first to keep up.

### Choosing the speech model

Error rates on 25 [FLEURS](https://huggingface.co/datasets/google/fleurs) recordings per language, measured on a computer. Lower is better. Korean, Japanese and Chinese count characters; English counts words.

| Model | Korean | Japanese | Chinese | English |
|---|---|---|---|---|
| **SenseVoice 2024-07 (used)** | 10% | 14% | 13% | 24% |
| SenseVoice 2025-09 | 85% | 78% | 18% | 47% |
| Nemotron 3.5 streaming | 11% | 15% | 24% | 12% |

With added music and background voices, the model used here made 26–45% errors. This is a small test, so treat the numbers as a guide.

## Build it

You need JDK 17 and the Android SDK (platform 36).

```bash
git clone https://github.com/KBALAJI2212/DubTxt.git
cd DubTxt
./scripts/fetch-deps.sh          # downloads and verifies the speech library
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

## Contributing

[Problem reports](https://github.com/KBALAJI2212/DubTxt/issues/new/choose) are the most useful help right now, especially which apps work or block capture on your phone. Pull requests are welcome.

## Licence and credits

DubTxt is licensed under [Apache-2.0](LICENSE). It builds on [SenseVoice](https://github.com/FunAudioLLM/SenseVoice) by FunAudioLLM (Alibaba), [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), [Silero VAD](https://github.com/snakers4/silero-vad) and [Google ML Kit](https://developers.google.com/ml-kit/language/translation), which have their own terms. See [THIRD_PARTY.md](THIRD_PARTY.md).
