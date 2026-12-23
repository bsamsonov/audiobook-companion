# Audiobook Companion

Audiobook Companion is an Android app for listening to English audiobooks while following their text.
Tap an unfamiliar word to look it up in an offline dictionary and save it for study.

## What it does

- Plays your local audio files in natural filename order by default, at 0.5× to 2.5× speed. Playback continues with the screen off.
- Highlights the current sentence and underlines the current word when a sync map is available.
  Scroll freely, return with **Back to current**, or use **Play from here**.
- Builds a sync map on the phone using an English speech recognition model. It can also display recognized text when you have only the audio.
- Pauses playback for word lookups. The dictionary finds base forms and common expressions, such as *flew* → *fly* and *gave up* → *give up*.
  Select a phrase to look it up. **Continue** resumes playback, from the start of the sentence by default.
- Saves words with selected meanings and an example sentence to a local TSV file. It exports a copy to Downloads as
  `audiobook_companion_words.tsv` when possible and adds cards with translations to AnkiDroid when available.
- Opens Google Translate or ChatGPT when you tap the respective button in the word card.
- Provides a searchable library, a table of contents, playback controls in the notification, font size and day/night themes.

The Russian dictionary is bundled with the app. English–Ukrainian, German, French, Spanish and Polish dictionaries
can be downloaded in Settings. The interface is available in English and Russian.

## Install

Download `audiobook-companion-<version>.apk` from the [latest release](https://github.com/bsamsonov/audiobook-companion/releases/latest),
open it on the phone and allow the installation from this source. A newer version installs over the old one and keeps your data.
Android 10 or newer is required; making maps on the phone needs a 64-bit ARM processor.

## Put a book on the phone

1. Copy the audio files of a book into a folder on your phone. Put an EPUB or FB2 (also zipped FB2) of the same book there if you have it.
   For several books, use one subfolder per book inside a library folder.
2. Open the app and tap **Choose a book folder**. For several books, tap **Choose a folder with several books**.
   You can also open a library folder from the first button. Later, use **Books** to switch books or choose another folder.
   Android restricts access to some locations, including the Downloads root. A subfolder of Downloads works.
3. Select a book and press Play. To create a map or recognized text on the phone, download the speech model (71 MB) when offered,
   or through Settings → **Speech model**.

To try the app without copying files, tap **Try a sample book**. The app includes five minutes of Arthur Conan Doyle's
*A Scandal in Bohemia*, read by Ruth Golding for [LibriVox](https://librivox.org/); both the recording and the text are in the
public domain ([sources](docs/sample-book.md)). The sample is read-only. It keeps your listening position like any other book.

If a folder has only audio, you can add the text later: **Contents** → **+ Add the book: EPUB or FB2**. The book must be
in English. The app keeps its own copy, and **Remove the added book** in the same place deletes it.

If something does not work, open a bug report on GitHub and add the text from Settings → **About** → **Details for a report**.

Android 10 (API 29) or newer is required. The default APK includes the speech engine for 64-bit ARM phones.
Other supported Android CPUs can play audio and use a map made on a PC.

## Sync maps

A sync map connects word positions in the book with times in the audio files. Without a map, playback and text
scrolling work independently, and the previous/next buttons skip 15 seconds.

### On the phone

The app uses [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) and a
[Zipformer model trained on LibriHeavy](https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-en-libriheavy-20230830-large-punct-case).
It recognizes English audio locally, ahead of playback, and matches the words to the supplied text.
With audio alone, it builds a readable transcript. Recognition progress is saved and can continue later.

With write access to the book folder, the app saves its own files there:

- `readalong.map.tsv` — sync map for audio with text.
- `readalong.heard.tsv` — recognized words for audio without text.
- `readalong.place.tsv` — listening position.
- `readalong.map.tmp.tsv` and `readalong.heard.tmp.tsv` — temporary files used while saving.

Copy the book folder, or keep it synchronized between devices, to take the recognition progress and the listening position with you.
The app also keeps these data in its own storage. If a book was listened to on two devices since the last exchange, the app asks
where to continue.

### On a PC

You can prepare a `*.sync.tsv` map with the included tool. It reads the book with the shared parser and aligns
speech recognition results with the text. Install FFmpeg and a JDK first,
and clone the repository with its submodule (see [Build from source](#build-from-source)).

For GigaAM, the default recognition engine:

```bash
python3 -m venv venv
venv/bin/pip install "onnx-asr[cpu,hub]"
venv/bin/python tools/align_book.py book.epub ch01.mp3 ch02.mp3 -o book.sync.tsv
```

For [whisper.cpp](https://github.com/ggml-org/whisper.cpp), set the paths to the CLI and model:

```bash
export WHISPER_CLI=~/whisper.cpp/build/bin/whisper-cli
export WHISPER_MODEL=~/whisper.cpp/models/ggml-small.bin
python3 tools/align_book.py book.epub ch01.mp3 ch02.mp3 -o book.sync.tsv --engine whisper
```

Place `book.sync.tsv` beside the audio and text. Use the same audio files as the ones passed to the tool.
A map made on a PC also allows synchronization for books in other languages.
If the book folder is read-only, use the app's `sync` directory instead and name the map after the book folder:

```bash
adb push book.sync.tsv "/sdcard/Android/data/io.github.bsamsonov.audiobookcompanion/files/sync/<folder name>.sync.tsv"
```

## Permissions and privacy

- The Android folder picker grants access to the book or library folder you choose. Write access allows saving maps,
  recognized text and the listening position.
- Notification permission on Android 13 and later allows playback controls in the notification. Foreground service permissions
  allow background audio playback. The wake lock permission keeps the processor on during playback with the screen off and while
  the app searches the audio for a place in the text.
- Internet access is used for dictionary downloads from GitHub and speech model downloads from Hugging Face when requested.
- When you tap a translation button, the word, phrase or sentence is passed to Google Translate. The ChatGPT button passes the word
  or phrase and its sentence to ChatGPT. The app opens the external app or its website in a browser.
- AnkiDroid database access is requested when saving or transferring cards. Saved words are stored in the app's `words.tsv` and
  exported to Downloads when possible. The default Anki deck for Russian is `English::Audiobooks`. You can change the deck in Settings.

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
python3 -m unittest discover -s tools      # tool tests
app/build.sh                               # signed debug APK at app/build/app.apk
app/build.sh api29                         # debug build and Android 10 API check
app/build.sh install                       # build and install the debug APK over adb
app/build.sh release                       # app/build/app-release-unsigned.apk
app/build.sh sources                       # app/build/audiobook-companion-<version>-sources.tar.gz
```

In a clone made without `--recursive`, and after a pull, run `git submodule update --init`.
The first build downloads the bundled dictionary and pinned sherpa-onnx libraries.
To include the speech engine for an x86_64 emulator, use `SPEECH_ABIS="arm64-v8a x86_64" app/build.sh`.
Debug builds use a locally generated debug key. The release APK is zipaligned and unsigned.
To sign it, set `RELEASE_KEYSTORE` to a keystore and `RELEASE_KEYSTORE_PASS_FILE` to a file with its password.
A signed build needs a clean tree and a tagged version of the kit (`git -C kit fetch --tags`). It is saved as
`app/build/audiobook-companion-<version>.apk`.
A build signed with another key does not install over a released version; removing that version deletes its data.

The shared Java sources are in `kit/`, a submodule with the [Listen Read Kit](https://github.com/bsamsonov/listen-read-kit).
The app sources are in `app/src` and `app/src-public`.

### Optional extension

For an extension with a translation source of your own, set `APP_EXTENSION` to the directory containing
`extension.sh`. The build sources that file. It may set the following variables using absolute paths:

- `SEAM_SRC` — Java root replacing `app/src-public`, with the app package's `Translators` class.
- `EXTENSION_SOURCES` — shell array of additional Java source roots.
- `EXTENSION_RES` — shell array of additional Android resource directories.
- `EXTENSION_MANIFEST` — file containing XML lines to insert immediately before `<application` in the build's manifest.

The same configuration works for the debug build, tests, API 29 check and release build.

## Licenses

The app code is under the [MIT license](LICENSE).

The dictionaries use Wiktionary data from WikDict via DBnary, and for Ukrainian from Kaikki via Wiktextract with additions
by Reader Companion. The data is licensed under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
See the [dictionary documentation](docs/dictionary.md) and the [kit notice](https://github.com/bsamsonov/listen-read-kit/blob/main/notices/NOTICE.txt).

The [speech engine notices](app/notices/third-party-licenses.txt) describe the libraries and model licenses,
and [the notices of ONNX Runtime](app/notices/onnxruntime-third-party-notices.txt) those of its own dependencies.
The notices are packaged in the APK and can be read in Settings → About → Licenses.
