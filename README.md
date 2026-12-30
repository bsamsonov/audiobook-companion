# Audiobook Companion

Audiobook Companion is an Android app that plays your English audiobooks and shows their text along with the voice.

It is for people who listen to books in English and also want to see the words.
An ordinary audiobook player gives you the sound. Here the text is on the screen, and one tap on a word
pauses the book and opens the dictionary. Open source, no account, no ads, no analytics.

[Download the latest APK](https://github.com/bsamsonov/audiobook-companion/releases/latest) (Android 10 or newer)

| ![Text following the voice](docs/images/reading.png) | ![Word card](docs/images/word-card.png) | ![Text made from audio](docs/images/recognized.png) |
|---|---|---|
| Read along | Look up a word | Audio without a book |

## Why use it

- **No preparation on a computer.** Put the audio files and an EPUB or FB2 of the book in one folder.
  The phone matches the text with the voice while the book plays.
- **No text? The phone writes it down.** The app shows the recognized speech in paragraphs, with a table of contents.
  You can add the EPUB or FB2 later.
- **Easy to read along.** The sentence is highlighted and the word is underlined. A tap on a word pauses the voice,
  and **Continue** goes back to the start of the sentence.
- **Words and translations.** The offline dictionary finds base forms and expressions, such as *gave up* → *give up*.
  Save words to AnkiDroid. Correct any translation, or type your own for what the dictionary lacks.
- **A book without audio is read aloud.** Turn this on in Settings, and the English EPUB and FB2 books of your folder that have no audio
  appear in the list too. A voice on the phone reads them on the same screen, also without a network.
- **Offline at heart.** On a run, on a plane or in the metro, everything you need works on the phone itself: the voice, the text that
  follows it, the dictionary and your saved words. Only the speech model, the voice for books
  without audio and extra languages are downloaded, once.
- **Online is a bonus.** With a network, the app also translates rare words and phrases that the dictionary lacks. This is on from the
  start and can be turned off in Settings. Google Translate and ChatGPT are one tap away. No network? The book goes on, the dictionary
  still answers, and many rare words are explained by their parts: *shirtless* is *shirt* and *-less*.

## Limits

- Books and speech recognition: English only. Recognized text has some mistakes.
- Translations: Russian is built in. Ukrainian, German, French, Spanish and Polish are downloaded once.
- The speech model (71 MB) is downloaded once. It is needed for matching text with voice and for audio without text.
- Reading aloud: English only, four voices (65 MB, downloaded once). It needs a 64-bit ARM processor of about 2018 or newer; on others
  the setting is not shown.
- Offline translation covers words and expressions from the dictionary. For sentences,
  the translation buttons open Google Translate or ChatGPT, which need a network.
- The online translation of a word or a phrase the dictionary lacks is a machine translation or a line of a shared memory. It may be wrong,
  and the free service answers a limited number of words a day.
- Matching and recognition need a 64-bit ARM processor. On other processors the app plays the audio and shows
  the text, and the text follows the voice only with a map made on another phone, or in the sample book.
- For a book with text, the app matches the part around the place you listen to, not the whole book in advance.

## Install

Download `audiobook-companion-<version>.apk` from the [latest release](https://github.com/bsamsonov/audiobook-companion/releases/latest),
open it on the phone and allow the installation from this source. A newer version installs over the old one and keeps your data.
Android 10 or newer is required.

## Put a book on the phone

1. Copy the audio files of a book into a folder on your phone. Put an EPUB or FB2 (also zipped FB2) of the same book there if you have it.
   For several books, use one subfolder per book inside a folder of books.
2. Open the app and tap **Choose folder**: the folder of one book, which opens at once, or a folder of books, which the app
   remembers. Later, use **Books** to switch books or choose another folder. The list has only the books of that folder.
   Android restricts access to some locations, including the Downloads root. A subfolder of Downloads works.
3. Select a book and press Play. To create a map or recognized text on the phone, download the speech model (71 MB) when offered,
   or through Settings → **Speech model**.

To try the app without copying files, tap **Try a sample book**. The app includes five minutes of Arthur Conan Doyle's
*A Scandal in Bohemia*, read by Ruth Golding for [LibriVox](https://librivox.org/); both the recording and the text are in the
public domain ([sources](docs/sample-book.md)). The sample is read-only. It keeps your listening position like any other book.

If a folder has only audio, you can add the text later: **Contents** → **+ Add the book: EPUB or FB2**. The book must be
in English. The app keeps its own copy and also puts the file into the folder of the audiobook, so that the folder can be
copied to another phone. **Remove the added book** in the same place deletes both; a file you put there yourself is never
changed. If the folder has a book file already or cannot be written to, nothing is put there.

If something does not work, open a bug report on GitHub and add the text from Settings → **About** → **Details for a report**.

## Books without audio

1. Turn on Settings → **Read aloud** → **Read books without audio**. It is off at first.
2. Put English EPUB or FB2 files (also zipped FB2) right into your folder of books, or into a subfolder without audio. They appear in
   **Books** with the words "Read aloud". The funnel beside the order hides the books with audio or those without.
3. Open one and press Play. The first time, the app offers to download the voice (65 MB).
4. Settings → **Read aloud** → **Voice** has four voices, American and British, each with a sample to hear. Another voice adds 0.3 MB
   and takes over at once, also in the middle of a book. **Voice files** there deletes them all.

A tap on a word, the card, the speed and the controls in the notification work as with an audiobook. The speed of the voice is kept
apart from that of the recordings.

## Other features

- Speed from 0.5× to 2.5×. Playback continues with the screen off, with controls in the notification.
- Select a phrase with a long press to look it up.
- Save a word to [AnkiDroid](https://github.com/ankidroid/Anki-Android), a free flashcard app, with its translation and sentence. Without AnkiDroid the card has no such button.
- Your own translations are shown first next time, with a copy in Downloads as `audiobook_companion_own_translations.tsv` when possible.
- A searchable and sortable library, font size, day and night themes. The interface is in English and Russian.
- The table of contents shows when each chapter starts, also for chapters not listened to yet, once the phone has found them in the sound.

## Sync maps

A sync map connects word positions in the book with times in the audio files. Without a map, playback and text
scrolling work independently, and the previous/next buttons skip 15 seconds.

The app uses [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) and a
[Zipformer model trained on LibriHeavy](https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-en-libriheavy-20230830-large-punct-case).
It recognizes English audio locally, ahead of playback, and matches the words to the supplied text.
Recognition progress is saved and can continue later.

With write access to the book folder, the app saves its own files there:

- `readalong.map.tsv` — sync map for audio with text.
- `readalong.heard.tsv` — recognized words for audio without text.
- `readalong.place.tsv` — listening position.
- `<name of the book>.place.tsv` — your place in a book without audio, beside its file.
- the book you have added with **Add the book**, under the name of its file.
- `readalong.map.tmp.tsv`, `readalong.heard.tmp.tsv` and `readalong.text.tmp.tsv` — temporary files used while saving.

Copy the book folder, or keep it synchronized between devices, to take the recognition progress and the listening position with you.
The app also keeps these data in its own storage. The file holds one position, written by the device that listened last: a book
opened on another device goes on from it.

To start over, pause the book and delete the file: the app forgets the recognized words or the listening position too.

Maps are made on the phone only. A `*.sync.tsv` map made with the PC tool of version 0.1.0 is no longer read; the file can stay in the folder.

## Permissions and privacy

- The Android folder picker grants access to the book or library folder you choose. Write access allows saving maps,
  recognized text and the listening position.
- Notification permission on Android 13 and later allows playback controls in the notification. Foreground service permissions
  allow background audio playback. The wake lock permission keeps the processor on during playback with the screen off and while
  the app searches the audio for a place in the text.
- Internet access is used for dictionary downloads from GitHub and for downloads of the speech model and of the voices
  for books without audio, with their samples, from Hugging Face when requested. The voice works on the phone: the text of the book is not sent anywhere.
- When you tap a word or select a phrase the dictionary lacks, the app sends this text and the translation language to
  [MyMemory](https://mymemory.translated.net), a free translation service. The sentence around it and the book are not sent, and a tapped
  name inside a sentence is not asked. A selected phrase is sent as it is. MyMemory keeps the texts it gets. You can turn this off in Settings, **Words not in the dictionary**,
  or choose Google Translate there: then the same text goes to Google instead. That access is unofficial and may stop working.
  The build for Google Play (`app/build.sh bundle`) has no such choice.
- When you tap a translation button, the word, phrase or sentence is passed to Google Translate. The ChatGPT button passes the word
  or phrase and its sentence to ChatGPT. The app opens the external app or its website in a browser.
- After you tap ChatGPT, and only then, the app looks at the clipboard when you come back. A short translation you copied
  there can be put on the same card. The text goes nowhere else. Settings, "Translation copied in ChatGPT", turns this off.
- AnkiDroid database access is requested when you save a word. Saved words are kept only there. Your own translations are stored in
  the app's `own_translations.tsv` and copied to Downloads when possible. The default Anki deck for Russian is
  `English::Audiobooks`. You can change the deck in Settings.

There is no account, advertising or analytics. The app reads local books and stores listening progress locally. It does not upload them.
Android may back up app data. External apps have their own privacy policies.

## Build from source

The build uses Android SDK tools directly. Install JDK 17 or newer, Python 3, `curl`, `zip`, `unzip` and
the Android SDK (set `ANDROID_HOME` or use `~/Android/Sdk`). Install SDK platforms 36, 35 (tests of the kit)
and 29, build-tools 35.0.0, and platform-tools for USB installation.

```bash
git clone --recursive https://github.com/bsamsonov/audiobook-companion.git
cd audiobook-companion
app/build.sh test                          # kit and app tests
app/build.sh screen                        # tests of the screen on the computer (Java 21, a download of 400 MB)
app/build.sh update-api                    # after a wanted change of what a module shows to the app: heard|folder|sound|ahead|ai/signatures.txt
app/build.sh                               # signed debug APK at app/build/app.apk
app/build.sh api29                         # debug build and Android 10 API check
app/build.sh install                       # build and install the debug APK over adb
app/build.sh release                       # app/build/app-release-unsigned.apk
app/build.sh bundle                        # app/build/audiobook-companion-<version>.aab for Google Play
app/build.sh sources                       # app/build/audiobook-companion-<version>-sources.tar.gz
```

In a clone made without `--recursive`, and after a pull, run `git submodule update --init`.
The first build downloads the bundled dictionary, the pinned sherpa-onnx libraries and the native libraries of the voice.
To include the speech engine for an x86_64 emulator, use `SPEECH_ABIS="arm64-v8a x86_64" app/build.sh`.
Debug builds use a locally generated debug key. The release APK is zipaligned and unsigned.
To sign it, set `RELEASE_KEYSTORE` to a keystore and `RELEASE_KEYSTORE_PASS_FILE` to a file with its password.
A signed build needs a clean tree and tagged versions of the submodules (`git submodule foreach git fetch --tags`). It is saved as
`app/build/audiobook-companion-<version>.apk`. The same variables sign the bundle.
A build signed with another key does not install over a released version; removing that version deletes its data.

The shared Java sources are in `kit/`, a submodule with the [Listen Read Kit](https://github.com/bsamsonov/listen-read-kit).
The app sources are in `app/src` and `app/src-public`. The work with audio files, the text with its times, the folder of a book with
the places, listening ahead of the voice and taking answers copied in ChatGPT have their own modules,
[`sound/`](sound/README.md), [`heard/`](heard/README.md), [`folder/`](folder/README.md), [`ahead/`](ahead/README.md) and [`ai/`](ai/README.md).

### Optional extension

For an extension with a translation source of your own, set `APP_EXTENSION` to the directory containing
`extension.sh`. The build sources that file. It may set the following variables using absolute paths:

- `SEAM_SRC` — Java root replacing `app/src-public`, with the app package's `Translators` class.
- `EXTENSION_SOURCES` — shell array of additional Java source roots.
- `EXTENSION_RES` — shell array of additional Android resource directories.
- `EXTENSION_MANIFEST` — file containing XML lines to insert immediately before `<application` in the build's manifest.

The same configuration works for the debug build, tests, API 29 check and release build.

### Without reading aloud

The voice for books without audio comes from [Listen Read Speech](https://github.com/bsamsonov/listen-read-speech-english), the submodule `speech/`.
`SPEECH_DIR=none app/build.sh` leaves it out, for any of the commands above: `app/src-silent` is used instead of `app/src-aloud`,
and the name of a signed APK ends with `-silent`.

## Licenses

The app code is under the [MIT license](LICENSE).

The dictionaries use Wiktionary data from WikDict via DBnary, and for Ukrainian from Kaikki via Wiktextract with additions
by Reader Companion. The data is licensed under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
See the [dictionary documentation](docs/dictionary.md) and the [kit notice](https://github.com/bsamsonov/listen-read-kit/blob/main/notices/NOTICE.txt).

The [speech engine notices](app/notices/third-party-licenses.txt) describe the libraries and model licenses,
and [the notices of ONNX Runtime](app/notices/onnxruntime-third-party-notices.txt) those of its own dependencies.
The notices are packaged in the APK and can be read in Settings → About → Licenses.
