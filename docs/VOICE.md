# Voice: Read Aloud, Voice Options and voice typing

Last updated 2026-11-30 (owner batch, slice B).

## Read Aloud engine

Read Aloud uses the phone's own text-to-speech engine (`android.speech.tts.TextToSpeech`). The app does not
ship a voice and does not call a voice service. Consequently:

- **Languages and voices are whatever the engine offers.** The app reads them at run time:
  `TextToSpeech.getAvailableLanguages()` and `TextToSpeech.getVoices()`. On most phones these come from Google's
  speech service; Samsung and other vendors may ship their own. Extra voices are installed in Android's
  text-to-speech settings. The Voice Options page lists exactly what the phone reports.
- **Offline voices first.** A voice that needs a network connection is listed after the offline ones. A network voice
  sends the reply text to its provider. When the listed voices include one, the Voice Options page says so under the voice squares.

## Privacy note (open)

`docs/PRIVACY-POLICY.md` says no microphone permission is requested. The manifest requests `RECORD_AUDIO` for voice
typing, so that sentence is out of date. The policy needs the owner's update before the next release.
- **The engine starts with the app** (`ReadAloud.warm`, called from `MainActivity`), so the first tap does not wait
  for it. Each reply is synthesised once to a cache file (`cacheDir/read-aloud`); replays start at once, and only
  the file for the current reply is kept.

### Microsoft TTS (investigation, not integrated)

Microsoft's cloud voice service is Azure AI Speech. Per a third-party benchmark it offers about 140 languages and
locales and 400+ prebuilt neural voices, and it has a free tier of 500k characters a month
([APIbenchmarks](https://apibenchmarks.com/tts/azure-ai-speech)).

It is **not** used in the app, for three reasons that need an owner decision:

1. It needs an Azure subscription key. A key shipped in the app is a secret in the APK; a key the user enters
   is one more thing to manage.
2. It sends the reply text to Microsoft's cloud, so the privacy policy would have to say so.
3. It needs a network connection to speak at all.

If the owner wants it, the integration point is `ReadAloud.start`: a second synthesis path that writes the same
cache file, so playback, the timeline and seeking would not change.

## Read Aloud behaviour (owner batch)

- **Only the reply's words are spoken** (`SpokenText.fromParts`): reasoning, tool calls and synthetic text parts are
  never read. Markdown marks are removed and links keep their label. Fenced code blocks are skipped.
- **Playback bubble** under the Read Aloud button: a play or pause control, a seekable timeline with the elapsed
  time, and an X on the right. Pause freezes the timeline and keeps the bubble. Only X stops the reading and
  removes the bubble.
- **Playback is never orphaned.** Regenerate, Undo, Retry, a removed message, or switching to another chat stops
  the reading (`keepOnly`, `stopFor`). Leaving the chat stops it. Leaving the app pauses it (ON_STOP).
- **Engines that cannot save audio** (rare): the reply is spoken straight through. The bubble then has Stop only; the
  timeline and pause are unavailable on that engine. This is shown in the bubble, not hidden.

## Voice Options (Settings > Voice Options)

- Language: the list the engine reports; the phone's language is chosen when the engine has it.
- Voices: rounded glass squares with a reflection and a single sheen when chosen. Opening the page, or tapping a
  square, speaks a short sentence in that voice. Each name has its own sentence.
- Reading speed: half to double speed (0.5x to 2x), applied to read-aloud playback and previews.
- Voice typing language: the language the phone's speech recogniser is asked for (see below).

## Voice typing

Voice typing uses the phone's `SpeechRecognizer` (Google's recognition service on most phones). The languages it accepts
come from the recogniser itself: the app sends `RecognizerIntent.ACTION_GET_LANGUAGE_DETAILS` and lists the
`EXTRA_SUPPORTED_LANGUAGES` it gets back. If the recogniser does not answer, the phone's own language is the only
choice, and the page says so.

The selected language is passed to recognition as `RecognizerIntent.EXTRA_LANGUAGE`, so recognition uses it. Before
this batch it always used the phone's default locale.

## Known limits

- The phone's speech engine decides which languages and voices exist. The app cannot add a language the engine lacks.
- Voice typing accuracy and language coverage depend on the recogniser service.
- A reply with no spoken text (only code, for example) gives nothing to read, and the button is hidden.
