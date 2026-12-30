# Changelog

## 0.16.0 (2026-12-30)

- A translation that has come from ChatGPT is marked on the word card, "Added from ChatGPT", and **Undo** beside it takes it back with
  one tap. If the word had your own translation already, it is shown under the field with the new one.

## 0.15.0 (2026-12-30)

- **Translations copied in ChatGPT can come back to the card.** Tap ChatGPT, copy the short translation and return to the card.
  If the word already has your own translation, Done or Cancel decides. You can turn this off in Settings.

## 0.14.2 (2026-12-30)

- The two boxes of the filter in **Books** are square on every phone. On Samsung they were round, as if only one of them could be chosen.
- **Books**: when two books have a folder or a file of the same name, the line under the title tells where each of them is, "Books/Emma", and not a long address of the system.

## 0.14.1 (2026-12-27)

- A text you add to a book is copied to its folder. If you put another text of the very same size in its place, the app could miss it when the phone had not told the date of the copy at first. It notices now.
- An empty text file next to the audio, one that is still being copied for example, no longer opens as a book with an empty screen: the text is written down from the voice, as for a book without a text.
- A book without a text no longer waits for the text of the long book opened before it: "Preparing the text…" could stay up to half a minute too long.
- **A chapter at the end that nobody reads aloud** is marked "Text only" once all the sound has been listened to, and choosing it says "No sound for this part". Before, the app said it was not known yet where the part is.

## 0.14.0 (2026-12-27)

- **Books opens much faster with many books without audio.** The first pages of a book tell its language now, not all of it. The books already known are there at once and can be opened while new ones are looked at, and the list of your last visit is on the screen at once, also after the app was closed.
- **Reading aloud finds English books whose file names another language.** The words of the book decide now, so such a book is in **Books** too. A tap on a word opens the card in it, also when the book has audio.
- **Books** has no grey band behind the clock at the top of the screen.

## 0.13.0 (2026-12-26)

- **Words are saved to AnkiDroid only.** The app no longer keeps a file of words of its own: "To file" on the card and "Transfer to Anki" in the settings are gone. Without AnkiDroid the card has no save button, and **Settings** offers to install it. If AnkiDroid refuses a word, the card says why and you can tap **To Anki** again. **Before you update:** words saved only to the file go to Anki with Settings → "Transfer to Anki" of version 0.11.0 or 0.12.0. The update deletes nothing: `audiobook_companion_words.tsv` in Downloads stays, and AnkiDroid can import it (Import, "Text file"; its first line, the names of the columns, comes as a note too).
- **A recognized audiobook opens faster**, the more so the more of it has been recognized.

## 0.12.0 (2026-12-26)

- **Four voices to read aloud.** **Settings**, "Read aloud", "Voice": two American and two British, a woman and a man each, with a sample to hear. A voice is 0.3 MB more, and the one you had reads until the new one is here. It takes over from the sentence you hear.
- The files of the voices can be deleted there.
- The voices are a little louder, and all four equally loud.
- The translation copied in ChatGPT no longer comes to the card by itself, and its setting is gone: the app does not read the clipboard. The **ChatGPT** button and the short block to copy in its answer stay: tap the pencil on the card and paste it.
- The question to **ChatGPT** is shorter and easier to take in before you send it. The block to copy in the answer now has up to four main translations, the one that fits the sentence first.

## 0.11.0 (2026-12-26)

- **Books without audio are read aloud.** Turn it on in **Settings**, "Read aloud": English EPUB and FB2 files of your folder that have no audio appear in **Books**, and a voice on the phone reads them on the same screen, with the sentence highlighted, the word underlined and the card one tap away. The voice (65 MB) is downloaded once and then works without a network. Your place is kept on the phone and in a small file beside the book. It is off at first, and then the app is as before.
- With reading aloud on, a funnel in **Books** hides the books with audio or those without.
- **Sync maps are made on the phone only.** A `*.sync.tsv` map made on a computer with the tool of version 0.1.0 is no longer read: the phone recognizes such a book itself, and your place in it stays. The file is left alone.
- The map of the sample book is made by the app itself.

## 0.10.1 (2026-12-26)

- **Opus and Ogg files with a cover play.** A cover inside such a file is a second stream beside the sound, and Android then found no sound at all: "Cannot play the file", and no text from it. The app now reads the sound past the cover; the file itself is not changed.

## 0.10.0 (2026-12-26)

- **The translation from ChatGPT comes to the card by itself.** Tap **ChatGPT** on the card, tap **Copy** at the short translation there and go back: it stands first on the card, chosen, and is kept as your own translation. **Undo** beside it brings the card back. The app looks at the clipboard only after you tap **ChatGPT** and leaves alone what does not look like a translation. You can turn this off in **Settings**, "Translation copied in ChatGPT".

## 0.9.3 (2026-12-26)

- **ChatGPT gives a short translation to copy.** After the explanation, as before, its answer ends with a small block with nothing but the translation and a **Copy** button: copy it, go back to the card, tap the pencil and paste it.

## 0.9.2 (2026-12-26)

- If a book chosen in **Books** does not open, a window over the list names the book and the reason. Before, a line above the text of the earlier book said so.

## 0.9.1 (2026-12-26)

- The header of **Books** is as it was before 0.9.0: icons for the order, a refresh and the folder, and one small line with the folder and the order. The folder icon is the one button for a book or a folder of books.
- If the chosen folder has no audio or cannot be read, a window over **Books** says so and offers to choose another. The books you had stay. Before, the earlier book came back with a line of text that was easy to miss.
- **Books** lists only the books of the chosen folder. A book chosen from elsewhere stays open and keeps its place, but is no longer added to the list.

## 0.9.0 (2026-12-26)

- **One button to choose a folder**, on the first screen and in **Books**. Choose the folder of one book, and it opens; choose a folder of books, and they are listed. The app tells one from the other, so the wrong button can no longer hide your books.
- **Books** lists the books of your folder and the book that is open. A book from elsewhere leaves the list when you open another one. Your place in it is kept: choose its folder again to go on.
- The folder of your books stands above the list: tap it to choose another folder or a book from elsewhere.
- If the chosen folder has no audio, nothing changes and the app says so.

## 0.8.2 (2026-12-26)

- If you correct a translation while AnkiDroid is still taking the word, the card no longer says "Added" beside the new translation: the earlier one went to Anki.

## 0.8.1 (2026-12-25)

- If you unplug the headphones, or press Pause on a headset, while the app looks for a chapter in the sound, the book no longer starts to play from the loudspeaker when the chapter is found.

## 0.8.0 (2026-12-25)

- **Cancel the edit of a translation.** While you correct a translation, the card has two buttons below: **Cancel** and **Done**. Cancel brings everything back as it was before the pencil, even if you left the app in between. **To Anki** and the other buttons are back after the edit.
- **Back** from an empty field for your translation returns to the card and no longer closes it.

## 0.7.0 (2026-12-25)

- **Google Translate** can be chosen in Settings, **Words not in the dictionary**, for words and phrases the dictionary lacks. MyMemory stays the first choice. The access to Google is unofficial and may stop working; the build for Google Play does not have it.
- **Correct any translation.** The pencil in the word card opens the translation, from the dictionary too, in a field: change it, copy it or clear it. Yours is saved to Anki and is shown the next time. It takes the place of the **Own translation**, **Edit** and **Delete** buttons.
- A word or a phrase without a translation has the field for yours in the card at once.
- **Done** on the keyboard and **Back** return from the field to the card. **Done** no longer saves the word: **To Anki** does.
- **About** says that words and phrases the dictionary lacks are sent to MyMemory, and where to turn it off. Since 0.6.0 it still said that the network is used only for downloads.
- An own translation that could not be written, for example on a full phone, is not lost: the card shows it again, and it is written when there is room.
- The temporary file of own translations does not go to the Android backup.
- A word changed in the editor of Anki (a non-breaking space, a typographic apostrophe) is recognized, and no second note is made.
- No technical texts on the screen when the sound of a file, the dictionary or a file of the app fails, and no texts of errors in the log, which may name your books.

## 0.6.3 (2026-12-24)

- **Own translation** under an answer of MyMemory too, for a word or a phrase the dictionary lacks: the answer may be wrong. Your translation is saved instead of it and is shown first the next time.
- A word saved from one place in a book is recognized in another whichever apostrophe the book has there, `don’t` or `don't`. Before, it could be saved twice.

## 0.6.2 (2026-12-24)

- The buttons **Translate word**, **Translate phrase** and **Translate sentence** open the same small Google Translate window over the book for every translation language. Before, with any language but Russian the app opened empty. Choose the language in that window: it keeps its own setting.

## 0.6.1 (2026-12-24)

- Fewer right translations of MyMemory are hidden: scientific and invented words made of known parts (“protomolecule”, “spectrographic”) and words that several of its entries translate alike are shown now.
- When MyMemory has only a single entry that nothing confirms, the card shows it apart, “nobody has checked it”. It is not chosen: the word is saved without it unless you tap it.

## 0.6.0 (2026-12-24)

- A word that the dictionary lacks is looked up online in the free service MyMemory: up to five variants, the first one is chosen. The card says that it is a machine translation and may be wrong. Only the word is sent, without its sentence; a name inside a sentence is not. It is on, and can be turned off in Settings, **Words not in the dictionary**.
- A selected phrase that the dictionary lacks is translated in the same way, and can be saved with its translation.
- Without a network or an answer the card shows the parts of the word: `shirt` and `-less` for `shirtless`. A meaning of a part can be saved.
- The dictionary finds more words written another way: `lookin'` as `look`, `aluminum` as `aluminium`.

## 0.5.6 (2026-12-24)

- Books with audio only: letters like é, ô and ç, the sign ° and some dashes are shown as they are. Before, the text had codes in their place, “caf<0xC3><0xA9>”. Books already recognized are corrected when they are opened.
- Books with a text: words with such letters are matched to the sound too.

## 0.5.5 (2026-12-24)

- Books of stories with audio only: when the chapters of each story count from one, the contents show them inside the story, “The Finder” and under it “1. In The Dark Time”. A story can be folded.
- A number with a name in the last words of the book is no longer taken for a chapter.

## 0.5.4 (2026-12-24)

- Books with audio only: the numbers of chapters in the contents have one form, “12. Avasarala”, however they were written down by the speech model: “Chapter XII.”, “Chapter Thirteen.”, “Chapter 8”. A chapter without a title is “Chapter 7”, a part is “Part 2. The River”.
- A chapter number heard wrong is corrected by the order of the chapters in the whole book, also when two or more in a row are wrong. Before, only one between two right ones was.
- What the publisher says before the book (“This is Audible…”) is no longer taken for the title of the first chapter: the title or the first words after it are shown.

## 0.5.3 (2026-12-24)

- Books with audio only: the title of a chapter said at the end of the file before is shown in the contents, with its number. Before, the line was “File 12” and the first words of the file. In books already recognized the app listens to the ends of such files once more by itself, a few seconds each.
- A title followed at once by the first chapter, as in a book of stories, makes two lines of the contents: “The Finder” and “Chapter I. In The Dark Time”. Before, it was “File 2: The Finder Chapter I.”

## 0.5.2 (2026-12-24)

- When a book or a text to add does not open, the app says why in its own language. Before, it could show a technical message of Android.
- The place in the book is not lost when its last file has been copied only in part. The app keeps the place, says that the file ends before it, and goes on from there once the rest has arrived. Before, the place moved to the end of the part, and the next Play started the book from the beginning.

## 0.5.1 (2026-12-24)

- Sound passed over because it could not be read no longer counts as listened to: the app tries it again after you choose another place or open the book again.
- An MP3 with something else than sound in the middle (a cover left by joining files, a hole from a broken download) is played and recognized to its end. Before, the voice went from that place to the next file, and the rest counted as listened to.

## 0.5.0 (2026-12-24)

- A book added with **Add the book** is copied into the folder of the audiobook, under the name of its file, so the folder taken to another phone has the text, the map and the place. A new file appears in your folder. The app writes it only if the folder has no book file, and never writes over or deletes a file of yours. **Remove the added book** deletes the copy too; deleting the copy from the folder removes the added book from the app. Books added before get their copy when you open them.
- `readalong.place.tsv` holds one place, written by the phone that listened last. A book opened on another phone goes on from it without a question; before, the app could ask where to continue. If a phone starts playing before the file of the other one has arrived, its place replaces that one. Files and settings of earlier versions are read.
- A chapter chosen in the contents is played from the pause before its title, or from the start of its file. Before, the title was often cut or missed: when it was not made out word for word, or was said at the end of the file before. Works with the maps already made.
- A part that is not read aloud (a copyright page, a dedication), chosen in the contents: the text shows it, and the voice goes to the nearest chapter after it that is heard. Before, the app looked for it in the sound and said that it was not found. The parts before the first words of the voice are marked “Text only” at once.
- A few words quoted in an introduction no longer hide the chapters before the quoted place: they are looked for in all of the sound and are found. Before, they stayed without a time until the voice had read a few minutes of the book in one go. Works with the maps already made.
- The words of a book with audio only are not lost when the phone has no room for them while another book is opened: they are written as soon as there is room.
- The map and the recognized words are no longer forgotten when the folder of the book is listed without some of its audio files, for example while a sync application is still bringing them. Only a file missing beside all the audio counts as deleted.
- A text file added to the folder of an open book, deleted or replaced there is noticed when you return to the app, pause or choose the book again. The book is read again, the voice plays on and the place stays. The words recognized before give the new text its map at once; the map of the earlier text goes out of the folder and comes back with that text.
- A chapter chosen in the contents always gets an answer: when its place in the sound is not known and cannot be looked for (no speech model, a text that is not English), the app says so. A search interrupted because the book is read again no longer leaves the voice paused.
- The folder of the book that is playing, chosen again, no longer stops the voice.
- “Back to where I was” goes away 10 seconds after the jump; it was 30.

## 0.4.1 (2026-12-23)

- Deleting `readalong.place.tsv` from the folder of the book makes the app forget the place: the book starts from the beginning. Before, the app wrote the file again. If the book was listened to after the file was last written, the place stays.
- A ready map (`*.sync.tsv`) deleted from the folder goes from the open book too, when you return to it; before, the app had to be restarted.
- An introduction that quotes the book no longer keeps the text from being found: when the voice then reads from an earlier place, the times found in the quotation are given up. Before, nearly the whole book could stay without times.

## 0.4.0 (2026-12-23)

- A book left at its end starts from the beginning with the first Play also after the app has been closed; before, the first press played nothing.
- The contents show when each chapter starts, also for chapters not listened to yet: while a book with text plays or is open, the phone finds the chapters in the sound by short samples, and tapping such a chapter goes there at once. A chapter that is not found stays without a time.
- A long introduction that is not in the text, at the start of the book or of every file, no longer keeps the chapters from being found, and the app does not say too early that the text and the sound do not belong together.
- Where the voice says something that is not in the text, or leaves a part of the text out, sentences no longer get a false time inside that sound, so going forward leads to where the text goes on. The last sentence before such a place keeps its time.

## 0.3.1 (2026-12-23)

- The download of the speech model goes on by itself after a silent server or a broken connection, and waits longer for an answer; before, it could stop at 98 % and had to be started again by hand.
- Old text files with vertical tabs open again. A damaged file named as a web page gives a message instead of broken text.

## 0.3.0 (2026-12-23)

- After a word card is closed without listening, another phone no longer asks where to continue only because the voice went back to the start of a long sentence.
- A damaged or unreadable text file in the book folder no longer keeps the audio from playing; the app says that the text was not read. The library shows such a book under the name of its folder.
- On a new installation the text of a book is 22 sp on every screen; before, it was much larger on tablets. A size already in use does not change.
- Back by a sentence also counts the time of a sentence that began in the previous file. Forward in the last sentence no longer leads back to its start: it goes on by 15 seconds.
- The list of books can be sorted: new first, recently opened, by title, author, folder or date added. The choice is kept.
- The library screen has icons in its header for sorting, refreshing and choosing the folder, and a button to clear the search. A book shows its author before the folder name.
- A phrase, or a word that is not in the dictionary, can be saved with a translation of your own: **Own translation** in the word card opens a field to type or paste it. It goes to the file and to AnkiDroid like a translation of the dictionary.
- A translation of your own is kept as soon as the card closes, also when the word is not saved. The next time the card of this word or phrase shows it first, with **Edit** and **Delete**, in every book. A copy of all of them is in Downloads as `audiobook_companion_own_translations.tsv`.

## 0.2.0 (2026-12-23)

- The listening position is also kept in the book folder: it survives a new installation and goes to another device with the folder.
- The contents dialog no longer saves the recognized text as a Markdown file. Files saved before stay where they are.
- Built for Android 16. On tablets the text keeps a readable width, and the word of an open card stays in sight when the screen is turned.
- The tool for making sync maps on a PC is removed. The app still reads `*.sync.tsv` maps made with it.
- When the access to the folder of a book is lost, the app says so and asks to choose the folder again.
- With the screen off the headset buttons go back and on by a sentence from the place of the voice; before, they could go minutes back.
- No pause between two files while the phone sleeps with the screen off.
- The message about a file that could not be played goes away when it plays again.
- When the speech model could not be loaded, the next Play or jump tries again.
- After the audio files of a book are renamed, the other phone takes the shared position without asking.
- Words the voice says after the end of the text no longer take the last recognized words out of the sync map.
- The dictionary finds abbreviations such as `etc.` and `et al.`; an English book with a few Russian letters and no declared language is no longer taken for a Russian one.
- A word whose accent is a separate character, such as `naïve` in some books, is selected as a whole and found in the dictionary. A PDF named as a book gives a message instead of broken text.
- A download of the speech model that was cut off goes on from where it stopped instead of starting over.
- A file that cannot be opened or played is reported in a short message, without technical details.
- Words are saved to AnkiDroid also when the note type has fields or card templates of your own. When it was changed so that this is not possible, the card names the note type.
- The word card no longer makes up a "not: ..." translation for a name such as `Unwin` inside a sentence.
- Android 12 and later: the day or night theme restored from a backup is applied again.
- Letters written in the book file as names, such as `&oacute;` in `C&oacute;rdoba`, are shown as letters; before, only the most common names were.
- The text chosen for a book without one is added also when Android closed the app behind the system window, and never to another book.
- When the app is closed while a chosen text is being compared with the voice, the next start says that the text was not added.
- A book folder that does not answer, for example on a network that is gone, no longer keeps other books from opening and playing, and the library shows the other books.

## 0.1.0 (2026-12-22)

The first public version.

- Plays audiobooks from a folder on the phone at 0.5× to 2.5× speed, with the screen off and with controls in the notification.
- Follows the text of an EPUB or FB2 book: the current sentence is highlighted, the current word is underlined.
- Makes the sync map on the phone with a downloadable English speech model, or takes a map made on a PC.
- Shows recognized text for a book without text.
- Offline dictionary with base forms, common expressions and phrases: Russian is bundled; Ukrainian, German, French, Spanish
  and Polish can be downloaded.
- Saves words with their sentence to a file and to AnkiDroid.
- Library with search; a book keeps its place when its folder moves.
- A first screen for choosing a book or library folder, with a five-minute sample book to try.
- Day and night themes, text size, English and Russian interface.
- **About** → **Details for a report**: versions, phone model and the recent log to copy into a bug report.
