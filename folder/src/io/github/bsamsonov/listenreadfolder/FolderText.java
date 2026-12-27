package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadkit.core.Words;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Reads the text file of a folder. A file that does not open leaves the book without its text, never without its sound. The maps
 * made on the phone are not touched then: they wait for a day when the text opens.
 */
public final class FolderText {
    public enum State {
        READ,
        /** The file has arrived as a whole and is damaged, empty or not a book. */
        BROKEN,
        /** The provider of the folder did not give the file: the next opening may go well. */
        UNREAD;

        /**
         * Whether the book is one without text, to be written down from the voice. Not after an error that may pass: the same
         * book has a text and, maybe, a map for it.
         */
        public boolean writesDown() { return this == BROKEN; }
    }

    public interface Source { InputStream open() throws IOException; }

    /** book and sentences: null unless the state is READ, then error is null. */
    public record Result(State state, Book book, Sentences sentences, Exception error) {}

    /** metadata: null unless the state is READ, then error is null. */
    public record Shown(State state, Books.Metadata metadata, Exception error) {}

    private interface Parser<T> { T parse(InputStream in) throws IOException; }

    private record Parsed<T>(State state, T value, Exception error) {}

    private FolderText() {}

    /** A silent folder keeps the caller waiting here (ADR 029): it is not an error of the text. */
    public static Result read(Source source, String name) {
        Parsed<Result> parsed = parse(source, in -> {
            Book book = open(in, name);
            if (book.blocks.isEmpty()) throw new IOException("There is no text in the file");
            return new Result(State.READ, book, Sentences.of(book), null);
        });
        return parsed.state == State.READ ? parsed.value : new Result(parsed.state, null, null, parsed.error);
    }

    /**
     * The book of the file. English words make it English whatever language the file names: the word card and the sentences go by
     * the language of the book.
     */
    public static Book open(InputStream in, String name) throws IOException {
        Book book = Books.open(in, name);
        if (Words.isEnglish(book.lang) || !AloudText.english(book)) return book;
        return new Book(book.title, book.author, "en", book.blocks, book.toc);
    }

    /** What the library shows: a book whose text does not open is there too, under the name of its folder. */
    public static Shown metadata(Source source, String name) {
        Parsed<Books.Metadata> parsed = parse(source, in -> Books.metadata(in, name));
        return new Shown(parsed.state, parsed.value, parsed.error);
    }

    private static <T> Parsed<T> parse(Source source, Parser<T> parser) {
        boolean[] failed = {false};
        try (InputStream in = source.open()) {
            if (in == null) throw new IOException("Cannot open the file");
            try {
                return new Parsed<>(State.READ, parser.parse(watched(in, failed)), null);
            } catch (IOException | RuntimeException e) {
                return new Parsed<>(failed[0] ? State.UNREAD : State.BROKEN, null, e);
            }
        } catch (IOException | RuntimeException e) {
            return new Parsed<>(State.UNREAD, null, e);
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
