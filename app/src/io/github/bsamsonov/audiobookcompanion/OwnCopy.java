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

    private State state = State.NONE;

    synchronized void copying() {
        if (state == State.NONE) state = State.COPYING;
    }

    /** there: the folder has our copy of the text the book is read with. */
    synchronized void have(boolean there) { state = there ? State.MADE : State.NONE; }

    /** The copying is over and has left no copy of its own. */
    synchronized void ended() {
        if (state == State.COPYING) state = State.NONE;
    }

    /** For the maps and the place kept in the folder. */
    synchronized View check(BookDocuments.Document opened, List<FolderCopy.Document> files) {
        if (state == State.NONE) return new View(opened, files);
        BookDocuments.Document text = state == State.COPYING ? null : opened;
        return new View(text, TextChange.withoutOtherTexts(text, files));
    }

    /**
     * For the list that says whether the book is to be read again. opened: the text file the book was read from, or the copy.
     * Until the copy has been in such a list, its absence is not a deletion.
     */
    synchronized View listed(BookDocuments.Document opened, List<FolderCopy.Document> files) {
        if (state == State.MADE) {
            if (opened != null && files.stream().anyMatch(d -> d.name().equals(opened.name()))) state = State.SEEN;
            else return new View(null, TextChange.withoutOtherTexts(null, files));
        }
        return check(opened, files);
    }
}
