package io.github.bsamsonov.audiobookcompanion;

import java.util.List;

/**
 * What "Books" shows while its folder is read. The books of the last visit stay until the new list is whole; the first time those
 * that are known at once come before those whose files are yet to be read. So the rows change once, not book by book.
 */
final class LibraryList {
    private String folder = "", name = "";
    private List<LibraryCatalog.Entry> books = List.of();
    private boolean whole, reading, asked;

    /**
     * @param folder what the list is of; empty if there is nothing to keep it for
     * @param asked the reader has asked for it, and waits
     */
    void start(String folder, boolean asked) {
        if (folder.isEmpty() || !folder.equals(this.folder)) forget();
        this.folder = folder;
        this.asked = asked;
        reading = true;
    }

    /** The books known so far. False if there is a better list already. */
    boolean part(String name, List<LibraryCatalog.Entry> books) {
        if (!reading || whole) return false;
        this.name = name;
        this.books = List.copyOf(books);
        return true;
    }

    /** @param failed the folder did not answer: these are not its books, and the next visit starts anew */
    void done(String name, List<LibraryCatalog.Entry> books, boolean failed) {
        reading = false;
        if (failed) forget();
        else this.name = name;
        whole = !failed;
        this.books = List.copyOf(books);
    }

    private void forget() {
        folder = name = "";
        books = List.of();
        whole = false;
    }

    List<LibraryCatalog.Entry> books() { return books; }

    /** The name of the folder; empty while it is not known. */
    String name() { return name; }

    /** Whether there may be more books than are shown. */
    boolean reading() { return reading; }

    /** Whether to say that the folder is read. A list that was whole a while ago is only checked: no line comes and goes over it. */
    boolean saysReading() { return reading && (asked || !whole); }
}
