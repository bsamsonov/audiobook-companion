package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Reads the text file of a folder. A file that does not open leaves the book without its text, never without its sound. The maps
 * made on the phone are not touched then: they wait for a day when the text opens.
 */
final class FolderText {
    enum State {
        READ,
        /** The file has arrived as a whole and is damaged or not a book. */
        BROKEN,
        /** The provider of the folder did not give the file: the next opening may go well. */
        UNREAD;

        /**
         * Whether the book is one without text, to be written down from the voice. Not after an error that may pass: the same
         * book has a text and, maybe, a map for it.
         */
        boolean writesDown() { return this == BROKEN; }
    }

    interface Source { InputStream open() throws IOException; }

    /** book and sentences: null unless the state is READ, then error is null. */
    record Result(State state, Book book, Sentences sentences, Exception error) {}

    private FolderText() {}

    /** A silent folder keeps the caller waiting here (ADR 029): it is not an error of the text. */
    static Result read(Source source, String name) {
        boolean[] failed = {false};
        try (InputStream in = source.open()) {
            if (in == null) throw new IOException("Cannot open the file");
            try {
                Book book = Books.open(watched(in, failed), name);
                return new Result(State.READ, book, Sentences.of(book), null);
            } catch (IOException | RuntimeException e) {
                return new Result(failed[0] ? State.UNREAD : State.BROKEN, null, null, e);
            }
        } catch (IOException | RuntimeException e) {
            return new Result(State.UNREAD, null, null, e);
        }
    }

    /** Notes whether an error came from the file itself and not from what is in it. */
    private static InputStream watched(InputStream in, boolean[] failed) {
        return new FilterInputStream(in) {
            @Override public int read() throws IOException {
                try { return super.read(); }
                catch (IOException | RuntimeException e) { failed[0] = true; throw e; }
            }

            @Override public int read(byte[] to, int at, int length) throws IOException {
                try { return super.read(to, at, length); }
                catch (IOException | RuntimeException e) { failed[0] = true; throw e; }
            }
        };
    }
}
