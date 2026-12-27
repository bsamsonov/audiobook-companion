# The folder of a book and what is kept of it

A module of the app: which files in a folder are a book, what the app writes beside it and reads back, the place in the book and the
list of the books. Plain Java. It knows no Android and nothing of the app: a folder is what `FolderCopy.Folder` says, the settings are
a map. Of the kit it takes the words and the list (`core`) and the books (`text`), and the module `heard/`. `app/build.sh test`
compiles it with nothing else, so a wrong import is an error of the build.

Its package is `io.github.bsamsonov.listenreadfolder`; what the app does not call is not `public`, and the compiler keeps it closed.
What the app calls:

- **The files.** `BookFiles` — what a file is to a book, by its name and type; `BookDocuments` of the app lists them. `FolderAnswers`,
  `FolderCalls` — a provider that is slow or says no. `FolderText` — the text of the folder, whole or damaged. `OpenedBook` — which text and which map a folder is opened with.
- **What is written beside the book.** `FolderCopy` — the map or the words heard; `HeardKeeper` — when they are saved; `TextCopy`,
  `OwnCopy`, `TextChange` — the text the reader has added and its copy; `TextRemoval` — what is said about taking it away.
- **Inside the app.** `KeptFiles` — where, by the key of the book; `AddedFile` — the added text; `Phone` — the number of this phone.
- **The place.** `SavedPlaces` — what is saved under the key of a book; `FolderPlace` — the file beside the book and who is right, the
  phone or the file; `PlayerPlace`, `PlayedSince`, `Relative` — the place while the voice plays.
- **A book without audio.** `AloudBooks`, `AloudAbout`, `AloudText`, `AloudPlace` — the same for a book that is read aloud.
- **The list.** `LibraryList` — what is shown while the folder is read; `KeptList` — the same from the disk, after a restart;
  `LibraryCatalog`, `LibraryFilter`, `BookState`, `SameBook`.

Not here: Android's documents and settings (`BookDocuments`, `DocumentFolder`, `BookPlaces`, `AloudShelf`), the player, who asks the
folder and when (`PlaceKeeper`, `AloudKeeper`, `MapMaker`), the screen.

Tests that need only the module are in `folder/test`, those that need the app too in `app/test`.
