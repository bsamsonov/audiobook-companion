# Listening ahead of the voice

A plain Java module that chooses what to listen to, puts the words it hears into the book and keeps track of damaged sound.
It uses `heard/`, `sound/` and the words and books of the kit (`core` and `text`). `app/build.sh test` compiles it with just these.

Its package is `io.github.bsamsonov.listenreadahead`; what the app does not call is not `public`, and the compiler keeps it closed.
Android is not on the classpath of that compilation: `BookSounds` of the app opens the files.

## What the app calls

- `ListenPlan` — what sound is needed at the voice and ahead of it.
- `StretchListener` — reads one stretch, asks for its words and puts them into the book.
- `Troubles` — where a file failed, what to try again and what to pass over.
- `FileLengths` — measures and keeps the lengths of a book's audio files.
- `NextStep` — chooses the worker's next job or how long it should wait.

The thread, the locks, the model and the answers to the screen stay with `MapMaker`. `HeardKeeper` in `folder/` saves the work.

Tests are in `ahead/test`.
