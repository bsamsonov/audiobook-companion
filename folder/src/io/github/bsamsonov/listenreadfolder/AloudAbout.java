package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadkit.core.Words;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.IOException;
import java.io.InputStream;

/**
 * What the file of a book without audio told when it was read, as the phone remembers it. A file that is no book at all is
 * remembered as one the voice does not read.
 *
 * @param modified the date of the file then; with its size it tells whether the file is still the one
 */
public record AloudAbout(long modified, long size, boolean english, String title, String author) {
    public AloudAbout {
        title = oneLine(title);
        author = oneLine(author);
    }

    private static String oneLine(String text) { return text == null ? "" : Words.strip(text.replaceAll("[\\t\\r\\n]+", " ")); }

    /** 2 is "not English". The versions up to 0.13.0 wrote 0 there and also for an English book whose file names another language. */
    public String line() { return modified + "\t" + size + "\t" + (english ? 1 : 2) + "\t" + title + "\t" + author; }

    /** Null if it is not one, or an old "no", which is to be asked again. */
    static AloudAbout ofLine(String line) {
        String[] f = line == null ? new String[0] : line.split("\t", -1);
        if (f.length != 5 || !f[2].matches("[12]") || line.indexOf('\n') >= 0) return null;
        try {
            return new AloudAbout(Long.parseLong(f[0]), Long.parseLong(f[1]), f[2].equals("1"), f[3], f[4]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** What can be taken from the settings without opening the file; null if it is to be read. */
    public static AloudAbout remembered(Object saved, long modified, long size, boolean refresh) {
        AloudAbout about = refresh || !(saved instanceof String line) ? null : ofLine(line);
        return about != null && about.modified == modified && about.size == size ? about : null;
    }

    /** The words of so many characters, some ten pages, tell the language of nearly every book. */
    private static final int BEGINNING = 30_000;

    /**
     * What the beginning of the file tells, many times faster than all of it. Null if all of it is to be read: the beginning is no
     * answer, or cannot be read, or its words and the language the book names do not agree.
     */
    public static AloudAbout quick(FolderText.Source source, String name, long modified, long size) {
        try (InputStream in = source.open()) {
            if (in == null) return null;
            Book book = Books.beginning(in, name, BEGINNING);
            Boolean english = AloudText.surelyEnglish(book);
            if (english == null || english != Words.isEnglish(book.lang)) return null;
            return new AloudAbout(modified, size, english, book.title, book.author);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** @throws IOException if there is nothing to remember: the file was not given, or it is a damaged book */
    public static AloudAbout of(FolderText.Result read, long modified, long size) throws IOException {
        if (read.state() == FolderText.State.READ) {
            return new AloudAbout(modified, size, AloudText.english(read.book()), read.book().title, read.book().author);
        }
        // An archive of something else. The kit tells it from a damaged book by the message only.
        if (read.state() == FolderText.State.BROKEN && "ZIP does not contain an FB2 book".equals(read.error().getMessage())) {
            return new AloudAbout(modified, size, false, "", "");
        }
        throw new IOException("Cannot read the book", read.error());
    }
}
