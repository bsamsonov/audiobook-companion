# Sound files

A module of the app for its audio files. It knows nothing of the app, of books or of the kit: `app/build.sh test` compiles it without them.

- `SoundFile` — the one way to open a file for `MediaPlayer`, for `MediaExtractor` and for the title, author and length. It decides what
  Android is given: an MP3 from a frame found with an index, an Ogg without the cover beside the sound, any other file as it is.
  The player and the recognition open files here, so a word has the same time for both.
- `FilePlayer` — plays one opened file with `MediaPlayer`, on the main thread: the time in the file, a jump, the speed, what ended or failed.
  Which file is next, the wish to play and the audio focus are the app's.
- `SoundReader` — decodes a file to mono samples, faster than it plays.
- `AudioPieces` — cuts those samples into pieces for a recognizer, in the quiet places.
- `Mp3Index`, `Mp3Part`, `OggAudio` — the formats themselves, plain Java.

Not here: playing with the place in a book (`ReadAlongPlayer`), the speech model (`SpeechModel`) and the voice (`speech/`).
