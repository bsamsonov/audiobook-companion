package io.github.bsamsonov.audiobookcompanion;

import java.util.List;

/**
 * What the list of the folder says about the text of the open book while the copy of the added text is made (see {@link TextCopy}),
 * and once it is there: our own file must not have the book read again. Asked and told from several threads.
 */
final class OwnCopy {
    /** The text file to compare with and the files to compare it with, see {@link TextChange}. */
    record View(BookDocuments.Document opened, List<FolderCopy.Document> files) {}

    private enum State {
        NONE,
        /** No text in a list counts: it may be our own, half done. */
        COPYING,
        /** Made, but not yet in any list that came to the screen: such a list may be an earlier one. */
        MADE,
        SEEN
    }

    /** The text file the book was read from, as it was then, or our copy of the added text; and how far that copy is. */
    private record Now(State state, BookDocuments.Document text) {}

    /** Changed by one assignment only, under the lock. */
    private volatile Now now;

    /** The added text is being removed: the folder and the book do not agree for a while. */
    private volatile boolean removing;

    OwnCopy() { this(null); }

    /** text: the text file the book was read from; null if there was none. */
    OwnCopy(BookDocuments.Document text) { now = new Now(State.NONE, text); }

    BookDocuments.Document text() { return now.text; }

    /** False if a removal is under way already. */
    synchronized boolean removing() {
        if (removing) return false;
        removing = true;
        return true;
    }

    synchronized void removed() { removing = false; }

    /** The same file, told in another way. */
    synchronized void text(BookDocuments.Document text) { now = new Now(now.state, text); }

    /** The book is read with the added text, and this is its copy in the folder; null if it is not there. */
    synchronized void own(FolderCopy.Document copy) {
        now = new Now(copy == null ? State.NONE : State.MADE, copy == null ? null : copy.file());
    }

    synchronized void copying() {
        if (now.state == State.NONE) now = new Now(State.COPYING, now.text);
    }

    /** there: the folder has our copy of the text the book is read with. */
    synchronized void have(boolean there) { now = new Now(there ? State.MADE : State.NONE, now.text); }

    /** The copying is over and has left no copy of its own. */
    synchronized void ended() {
        if (now.state == State.COPYING) now = new Now(State.NONE, now.text);
    }

    synchronized View check(List<FolderCopy.Document> files) { return check(now.text, files); }

    /** Null while the text is being removed: the list says nothing then. */
    synchronized View listed(List<FolderCopy.Document> files) { return removing ? null : listed(now.text, files); }

    /** For the maps and the place kept in the folder. */
    synchronized View check(BookDocuments.Document opened, List<FolderCopy.Document> files) {
        if (now.state == State.NONE) return new View(opened, files);
        BookDocuments.Document text = now.state == State.COPYING ? null : opened;
        return new View(text, TextChange.withoutOtherTexts(text, files));
    }

    /**
     * For the list that says whether the book is to be read again. opened: the text file the book was read from, or the copy.
     * Until the copy has been in such a list, its absence is not a deletion.
     */
    synchronized View listed(BookDocuments.Document opened, List<FolderCopy.Document> files) {
        if (now.state == State.MADE) {
            if (opened != null && files.stream().anyMatch(d -> d.name().equals(opened.name()))) now = new Now(State.SEEN, now.text);
            else return new View(null, TextChange.withoutOtherTexts(null, files));
        }
        return check(opened, files);
    }
}
