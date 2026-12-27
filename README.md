<div align="center">

<img src="docs/logo.svg" width="112" alt="DubTxt logo">

# DubTxt

### Live English subtitles over any Android app

Korean, Japanese and Chinese videos, translated while people are still talking.<br>
Private and offline on your phone, or online with your own Gemini key.

[![Release](https://img.shields.io/github/v/release/KBALAJI2212/DubTxt?style=for-the-badge&color=FCA311&labelColor=14213D)](https://github.com/KBALAJI2212/DubTxt/releases/latest)
[![Build](https://img.shields.io/github/actions/workflow/status/KBALAJI2212/DubTxt/build.yml?style=for-the-badge&labelColor=14213D)](https://github.com/KBALAJI2212/DubTxt/actions/workflows/build.yml)
[![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=14213D)](#-get-started)
[![Licence](https://img.shields.io/github/license/KBALAJI2212/DubTxt?style=for-the-badge&labelColor=14213D&color=5B8C5A)](LICENSE)

**[Download](https://github.com/KBALAJI2212/DubTxt/releases/latest)** &nbsp;·&nbsp; **[Get started](#-get-started)** &nbsp;·&nbsp; **[Translators](#-choose-a-translator)** &nbsp;·&nbsp; **[Privacy](#-privacy)** &nbsp;·&nbsp; **[Build](#-build-it-yourself)**

<br>

<img src="docs/landscape.png" width="760" alt="English subtitles floating over Japanese audio in another app">

</div>

## ✨ Features

| | |
|---|---|
| ⚡ **Live text** | English appears while a sentence is still being spoken, and grows without flicker |
| 📱 **Works over other apps** | A floating box in portrait and landscape. Drag it anywhere |
| ⏸️ **Pause to read** | Pause the video and the subtitles stay. Tap to pin the last lines, swipe to close them |
| 🎛️ **Control it anywhere** | Notification buttons, a floating button and a Quick Settings tile. Choose what each one does |
| ⏪ **Instant rewind** | DubTxt recognizes scenes it has already heard and shows their subtitles again |
| 🎨 **Your look** | Text size and colour, background colour and strength, with a live preview |
| 🗣️ **Speaker changes** | An optional dash when a different person starts talking |
| 📜 **History** | Reread, copy or share everything from this session |
| 📦 **Your choice of models** | Compare pros and cons in the app. Nothing downloads until you tap it |

<div align="center">
<br>
<img src="docs/main.png" width="235" alt="Main screen"> &nbsp; <img src="docs/look.png" width="235" alt="Subtitle look settings with preview"> &nbsp; <img src="docs/packs.png" width="235" alt="Speech models with pros and cons">
</div>

## 🚀 Get started

You need Android 10 or newer on a 64-bit ARM phone.

1. Install the APK from the [latest release](https://github.com/KBALAJI2212/DubTxt/releases/latest).
2. Choose how to translate:
   - **Offline:** download **SenseVoice** (228 MB) and **quickmt** for your language (about 350–390 MB).
   - **Online:** choose **Gemini Live** and add your own [API key](https://aistudio.google.com/apikey).
3. Tap **Start subtitles**, allow the permissions and play your video.

> [!TIP]
> If subtitles stop when you switch apps, allow DubTxt to run in the background in your phone's battery settings.

## 🌐 Choose a translator

| Translator | Korean | Japanese | Chinese | Time per sentence | Download |
|---|:-:|:-:|:-:|:-:|---|
| **quickmt** · best offline | 51 | **53** | 54 | **0.2 s** | 346–391 MB per language |
| **VoxNexus-MT** | 53 | 50 | 54 | 0.3 s | 346 MB, licence required |
| **Hy-MT3** | **56** | 50 | **56** | 2–3 s | 1.3 GB |
| **Hy-MT2** | 54 | 48 | 56 | – | 1.1 GB |
| **LFM2** | – | 51 | – | 0.4 s | 209 MB |
| **Google ML Kit** | 43 | 47 | 48 | Near-instant | 30 MB per language |
| **Gemini Live** · online | – | – | – | – | None |

<details>
<summary>How these were measured</summary>
<br>

Scores compare translations with human ones (chrF, higher is better) on 25 [FLEURS](https://huggingface.co/datasets/google/fleurs) recordings per language, using DubTxt's own speech recognition, mistakes included. Times are from an iQOO 3 (Snapdragon 865). A dash means not measured. This is a small test with clearly read speech, so treat close scores as equal and expect more mistakes with real dialogue.

| Speech model | Korean | Japanese | Chinese | English |
|---|:-:|:-:|:-:|:-:|
| **SenseVoice** (recommended) | 10% | 14% | 13% | 24% |
| Nemotron 3.5 | 11% | 15% | 24% | **12%** |

Recognition errors, lower is better. Choose Nemotron only for English videos: translations from the other languages came out worse with it.

</details>

> [!IMPORTANT]
> **Gemini Live sends the sound of your video to Google.** On the free tier, Google may use it to improve its products. If billing is on for your Google project, live translation costs money. When Gemini fails, DubTxt continues with a translator on your phone if you have downloaded one.

## ⚠️ Good to know

- **Some apps block audio capture.** DubTxt does not bypass that or any DRM. It tells you when no sound arrives and offers the microphone, which works when the video plays on the speaker.
- **Expect the gist, not perfect wording.** Music, slang and people talking over each other cause mistakes.
- **Subtitles are in English only** for now.

## 🔒 Privacy

With the offline translators, recognition and translation run on your phone. DubTxt has no ads, accounts or analytics of its own, and history is only kept in memory.

- **Downloads** come from Hugging Face, GitHub and Google.
- **Google ML Kit** may send Google [usage and diagnostic data](https://developers.google.com/ml-kit/android-data-disclosure).
- **Your Gemini key** stays in the app's private storage and is only sent to Google.

<details>
<summary>Why each permission is needed</summary>
<br>

| Permission | Why |
|---|---|
| Display over other apps | Showing subtitles |
| Record audio and screen sharing | How Android lets an app hear other apps. DubTxt does not record the screen |
| Notifications | Buttons to pause, show the last lines and stop |
| Usage access (optional) | Hiding waiting subtitles when you switch apps. DubTxt only checks which app is open while subtitles are waiting, and stores nothing |

</details>

## 🧠 How it works

```mermaid
flowchart LR
    A([App audio or<br>microphone]) --> M{Heard<br>before?}
    M -- yes --> R[Saved subtitles]
    M -- no --> B[Speech recognition]
    B --> C[Translator]
    M -- no, online --> G[Gemini Live]
    C --> E([Floating subtitles])
    G --> E
    R --> E
```

- **Early text without flicker.** The open sentence is read again about every 0.6 seconds, and the translator continues from the words already on screen. Only words that two passes agree on are shown.
- **Rewind memory.** Sound is stored as small prints, 32 bits for every 16 ms, not as audio. When the same prints return, so do their subtitles.

## 🛠️ Build it yourself

You need JDK 17 and the Android SDK with platform 36, an NDK and CMake.

```bash
git clone https://github.com/KBALAJI2212/DubTxt.git
cd DubTxt
./scripts/fetch-deps.sh      # speech library
./scripts/build-native.sh    # translation engines
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug build installs as **DubTxt Dev** beside the release. With a phone connected, `./scripts/phone-test.sh` builds it, installs it and shows live timings.

## 🤝 Contributing

[Tell us which apps and phones work](https://github.com/KBALAJI2212/DubTxt/issues/new/choose), or which don't. That is the most useful help right now. Pull requests are welcome.

See what changed in the [changelog](CHANGELOG.md).

## 📄 Licence

DubTxt is licensed under [Apache-2.0](LICENSE). It builds on [SenseVoice](https://github.com/FunAudioLLM/SenseVoice), [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), [quickmt](https://github.com/quickmt/quickmt), [CTranslate2](https://github.com/OpenNMT/CTranslate2), [voxnexus-mt.cpp](https://github.com/VoxNexusAI/voxnexus-mt.cpp) and more. Models have their own terms: see [THIRD_PARTY.md](THIRD_PARTY.md).
