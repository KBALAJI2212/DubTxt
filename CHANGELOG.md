# Changelog

## 0.2.0 (2026-12-28)

### Faster and easier to read
- **Live text.** English appears while a sentence is still being spoken and grows without flicker. In tests, the first words came after 3 to 4 seconds instead of 6 to 7.
- **Pausing the video keeps the subtitles.** Late text is added below, and a line that closed just before the pause comes back.
- **Instant rewind.** DubTxt recognizes sound it has already heard and shows the saved subtitles again, without translating twice.
- **Tap to pin** the last lines, and **swipe sideways** to close the box.
- **Subtitle history** to reread, copy or share the lines of this session.
- Subtitles that wait for a paused video close when you leave it with Home or Recents. With optional Usage access, this works for every app change and they return with the video.

### Better translations
- **quickmt**, a new recommended offline translator: much closer to human translations than ML Kit in our tests, at about 0.2 seconds per sentence.
- **More offline translators:** VoxNexus-MT, Hy-MT3, Hy-MT2 and LFM2, each with its pros, cons and licence in the app.
- **Gemini Live**, an optional online translator that uses your own API key. If it fails, DubTxt continues with a translator on your phone when one is downloaded.
- **Nemotron 3.5** speech recognition as an option for English videos.
- **Speaker changes**, an optional pack that puts a dash before a different person's words.

### Controls and looks
- Notification buttons, a floating button and a Quick Settings tile, all customizable.
- Background colour and strength, text colour and an extra-large size, with a live preview.
- The Start button is now at the top.

### Fixed
- The "No sound" notice only appears while something is playing.
- Subtitles use the full width in landscape.

### Good to know
- Google ML Kit is still the selected translator after updating. Download quickmt and choose it for better results.
- Nothing downloads unless you tap it.

## 0.1.0 (2026-12-27)

First public release: live English subtitles over other apps, with speech recognition and translation on the phone.
