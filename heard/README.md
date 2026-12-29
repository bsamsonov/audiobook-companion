# The text of a book and the times it is heard at

A module of the app: which word is heard when, the text made of a sound without a book, sentences and chapters. Plain Java. It knows
no Android and nothing of the app; of the kit it takes only the words (`core`) and the books (`text`). `app/build.sh test` compiles it
with nothing else, so a wrong import is an error of the build.

Its package is `io.github.bsamsonov.listenreadheard`; what the app, `folder/` and `ahead/` do not call is not `public`, and the compiler keeps it closed.
What they call:

- `Position` — a place in the text. `SyncMap` — the times of the words, ready to be asked; `LiveMap` — the one being made while the
  book is listened to, `snapshot()` gives a `SyncMap`. `Listened` — which parts of the sound have been listened to; both ways of
  making a text or a map keep them.
- `HeardText` — the words made out of a sound without a text, `HeardBook` — the book made of them. `HeardRun` — takes the recognized
  words of one stretch and gives them to either.
- `Sentences` — sentences of the text and the way from one to another by the voice. `Chapters`, `ChapterVoice` — when a chapter starts
  and where to send the voice for it.
- `ChapterSearch` — where `ahead/` listens for the start of a chapter that was not heard.
- `BookWords` — the words of a book, numbered. `HeardBytes.decoded` — for the model. `EndTitle` — where `ahead/` listens for titles.

Inside, for nobody else: `MapRun`, `WordTimes`, `HeardWords`, `HeardContents`, `ChapterStart`.

Not here: files and folders (`FolderCopy`, `HeardKeeper`), the queue of the recognition (`MapMaker`), the player and the screen.
The saved files are written and read here, as streams: `LiveMap`, `HeardText`.

Tests of the module are in `heard/test`. Tests in `folder/test`, `ahead/test` and `app/test` also use it.
