package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Book;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * A book as it is opened: which text it has, the one added by the reader, the one of the folder or the words heard, and what is
 * known of the voice in it. {@link #open} decides that for a folder with audio; a book without audio has its text only.
 */
class OpenedBook {
    /** What the reader is told of the text. */
    enum Note {
        NONE,
        /** The text is there, its map is not looked at yet. */
        NO_SYNC,
        /** There is no text, and this phone cannot write it down from the voice. */
        NO_TEXT,
        /** The file of the text is damaged or not a book. */
        BROKEN,
        /** The folder did not give the file of the text. */
        UNREAD;

        /** The text is in the folder and is not shown: that is said once more, not only in the line of the status. */
        boolean trouble() { return this == BROKEN || this == UNREAD; }
    }

    interface Folder extends FolderCopy.Folder {
        /** The book is read with the added text, and this is its copy in the folder; null if it is not there. */
        void own(FolderCopy.Document copy);
    }

    /** What the app does for the book that is being opened. */
    interface App {
        /** Whether this phone can recognize speech. */
        boolean recognizes();
        HeardBook.Labels labels();
        /** {@link FolderCopy#restore} and {@link FolderCopy#leaveOtherText}, in turn with the saves of the book open now. */
        void restore(FolderCopy copy, Listened<?> sound) throws IOException;
        void leaveOtherText(FolderCopy copy) throws IOException;
        /** error: null if it is no trouble. */
        void log(String what, Exception error);
    }

    record Assembled(HeardBook text, Sentences sentences) {}

    /** folder: the name. */
    String key, folder, title;
    Note told = Note.NONE;
    Book book;
    Sentences sentences;
    SyncMap map;
    /** The map made on this phone, when the book comes without one. */
    LiveMap live;
    /** The first words of the chapters, to be found in the sound; only with live. */
    int[] chapters;
    /** The words heard, when there is no text; book, sentences and map are made of them and replaced as they grow. */
    HeardText heard;
    HeardBook heardBook;
    /** The reader has added the text; it is read from inside the app. */
    boolean added;
    /** The added text is to be copied to the folder, see {@link TextCopy}. */
    boolean toCopy;
    /** How the text file of the folder was read; null if there is none, or the reader's own text took its place. */
    FolderText.State folderText;
    /** Where live or heard is kept. */
    File liveFile;
    FolderCopy folderCopy;
    /** See {@link TextChange#print}. */
    long textPrint;
    List<String> names = List.of();
    long[] sizes = {};

    /**
     * Key and folder are set before. Not on the main thread. A text that cannot be read and a map that cannot be written are no
     * errors: the sound opens without them.
     * @param files the audio and the text among listed
     * @param inside the folder of the app for its files, noBackup: the one for what stays on this phone
     */
    final void open(BookFiles.Folder files, List<FolderCopy.Document> listed, Folder documents, File inside, File noBackup, App app) {
        names = files.names();
        sizes = files.sizes();
        File texts = KeptFiles.texts(inside, key);
        TextCopy.Found found = new TextCopy(documents, texts, noBackup).look(listed);
        File own = found.look() == TextCopy.Look.INSIDE || found.look() == TextCopy.Look.OWN ? AddedFile.of(texts) : null;
        if (own != null) readAdded(own, app);
        if (!added) readFolder(files.text(), documents, app);
        textPrint = TextChange.print(book);
        if (added && found.look() == TextCopy.Look.OWN) documents.own(found.copy());
        toCopy = added && found.look() == TextCopy.Look.INSIDE;

        Kept kept = new Kept(documents, inside, noBackup, app);
        if (book != null) {
            told = Note.NO_SYNC;
            BookWords words = AddedFile.words(book);
            if (words.english()) follow(words, kept);
            else kept.leaveOtherText(words);
        } else {
            if (files.text() == null && own == null) kept.leaveOtherText(new BookWords(List.of()));
            if ((folderText == null || folderText.writesDown()) && app.recognizes()) writeDown(kept);
        }
        titled();
    }

    /** The added text of this open book is taken away: the map made with it is put by. Not on the main thread. */
    final void leaveText(Folder documents, File inside, File noBackup, App app) {
        new Kept(documents, inside, noBackup, app).leaveOtherText(new BookWords(List.of()));
    }

    /** The title of the book, or the name of its folder. */
    final void titled() { title = book == null || book.title == null || book.title.isBlank() ? folder : book.title; }

    private void readAdded(File text, App app) {
        try (InputStream in = new FileInputStream(text)) {
            Book read = FolderText.open(in, text.getName());
            sentences = Sentences.of(read);
            book = read;
            added = true;
            app.log("the text was added by the reader", null);
        } catch (IOException | RuntimeException e) {
            app.log("added text", e);
        }
    }

    private void readFolder(BookFiles.Document text, Folder documents, App app) {
        if (text == null) {
            if (!app.recognizes()) told = Note.NO_TEXT;
            return;
        }
        FolderText.Result read = FolderText.read(() -> documents.open(text.id()), text.name());
        folderText = read.state();
        book = read.book();
        sentences = read.sentences();
        if (book != null) return;
        app.log("text of the folder", read.error());
        told = folderText == FolderText.State.BROKEN ? Note.BROKEN : Note.UNREAD;
    }

    /** The voice is looked for in the text. */
    private void follow(BookWords words, Kept kept) {
        LiveMap made = kept.empty(words);
        live = made;
        chapters = Chapters.words(words, book.toc);
        liveFile = KeptFiles.map(kept.inside, key);
        folderCopy = new FolderCopy(kept.documents, liveFile, kept.noBackup, () -> new LiveMap(words, folder, names, made.sizes));
        kept.restore(folderCopy, live);
        kept.leaveOtherText(folderCopy);
        if (folderCopy.takesHeard(live)) kept.addHeard(words);
        // Nothing can be added to it here, but a map that is there already serves this phone too
        if (!kept.app.recognizes() && live.snapshot().size() == 0) {
            live = null;
            liveFile = null;
            folderCopy = null;
            chapters = null;
        }
    }

    /** The words heard are the text. */
    private void writeDown(Kept kept) {
        HeardText made = new HeardText(folder, names, sizes);
        heard = made;
        liveFile = KeptFiles.heard(kept.inside, key);
        folderCopy = new FolderCopy(kept.documents, liveFile, kept.noBackup, () -> new HeardText(folder, names, made.sizes));
        kept.restore(folderCopy, heard);
        put(assemble(kept.app.labels()));
    }

    /** The files of the map and of the words heard, beside the book and inside the app. */
    private final class Kept {
        final Folder documents;
        final File inside, noBackup;
        final App app;

        Kept(Folder documents, File inside, File noBackup, App app) {
            this.documents = documents;
            this.inside = inside;
            this.noBackup = noBackup;
            this.app = app;
        }

        LiveMap empty(BookWords words) { return new LiveMap(words, folder, names, sizes); }

        void restore(FolderCopy copy, Listened<?> sound) {
            try { app.restore(copy, sound); }
            catch (IOException e) { app.log("saved map", e); }
        }

        /** The map of the text the book had before is not kept as its map any more. words: of the text now, empty if there is none. */
        void leaveOtherText(BookWords words) {
            leaveOtherText(new FolderCopy(documents, KeptFiles.map(inside, key), noBackup, () -> empty(words)));
        }

        void leaveOtherText(FolderCopy copy) {
            try { app.leaveOtherText(copy); }
            catch (IOException e) { app.log("map of the earlier text", e); }
        }

        /** What was heard before the text came is found in it at once. */
        void addHeard(BookWords words) {
            HeardText before = new HeardText(folder, names, sizes);
            try {
                app.restore(new FolderCopy(documents, KeptFiles.heard(inside, key), noBackup, () -> new HeardText(folder, names, sizes)), before);
                LiveMap filled = TextChange.withHeard(live, before, empty(words));
                if (filled != live) {
                    app.log("words heard before: " + filled.snapshot().size() + " of " + before.wordCount() + " found in the text", null);
                    live = filled;
                    synchronized (FolderCopy.lock(liveFile)) { KeptFiles.write(filled, liveFile, noBackup); }
                }
                folderCopy.heardTaken();
            } catch (IOException e) { app.log("words heard before", e); }
        }
    }

    /** What is made on this phone while the voice is recognized; null if nothing is. */
    final Listened<?> sound() { return live != null ? live : heard; }

    /** The text of the words heard so far; only with heard. On any thread. */
    final Assembled assemble(HeardBook.Labels labels) {
        long[] durations = new long[names.size()];
        for (int i = 0; i < durations.length; i++) durations[i] = heard.duration(i);
        HeardBook text = HeardBook.of(folder, names, durations, heard.snapshot(), labels);
        return new Assembled(text, Sentences.of(text.book));
    }

    final void put(Assembled made) {
        heardBook = made.text;
        book = made.text.book;
        map = made.text.map;
        sentences = made.sentences;
    }

    /** {@link SyncMap#timeOf}; in a text made of the sound also of a sentence whose first word follows a place not heard yet. */
    final long[] timeOf(Position p) {
        return heardBook == null ? map.timeOf(p) : heardBook.gapOf(p.block) != null ? null : heardBook.timeOf(p);
    }
}
