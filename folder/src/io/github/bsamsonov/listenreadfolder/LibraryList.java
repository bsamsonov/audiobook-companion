package io.github.bsamsonov.listenreadfolder;

import java.util.List;

/**
 * What "Books" shows while its folder is read. The books of the last visit stay until the new list is whole; the first time those
 * that are known at once come before those whose files are yet to be read. So the rows change once, not book by book.
 */
public final class LibraryList {
    private String folder = "", name = "";
    private List<LibraryCatalog.Entry> books = List.of();
    private boolean whole, reading, asked;

    /**
     * @param folder what the list is of; empty if there is nothing to keep it for
     * @param asked the reader has asked for it, and waits
     */
    public void start(String folder, boolean asked) {
        if (folder.isEmpty() || !folder.equals(this.folder)) forget();
        this.folder = folder;
        this.asked = asked;
        reading = true;
    }

    /** Whether the list on the disk is of use: there is nothing to show yet. */
    public boolean wantsKept() { return reading && !whole && books.isEmpty() && !folder.isEmpty(); }

    /** The list of the last visit, from the disk: as good as one of this run. False if it is not wanted any more. */
    public boolean kept(KeptList list) {
        if (!wantsKept()) return false;
        name = list.name();
        books = list.books();
        whole = list.whole();
        return true;
    }

    /** The books known so far. False if there is a better list already. */
    public boolean part(String name, List<LibraryCatalog.Entry> books) {
        if (!reading || whole) return false;
        this.name = name;
        this.books = List.copyOf(books);
        return true;
    }

    /** @param failed the folder did not answer: these are not its books, and the next visit starts anew */
    public void done(String name, List<LibraryCatalog.Entry> books, boolean failed) {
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

    public List<LibraryCatalog.Entry> books() { return books; }

    /** The name of the folder; empty while it is not known. */
    public String name() { return name; }

    /** Whether there may be more books than are shown. */
    public boolean reading() { return reading; }

    /** Whether to say that the folder is read. A list that was whole a while ago is only checked: no line comes and goes over it. */
    public boolean saysReading() { return reading && (asked || !whole); }
}
