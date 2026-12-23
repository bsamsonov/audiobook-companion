package io.github.bsamsonov.audiobookcompanion;

/** The text chosen in the system window belongs to the book it was opened for: the app may be closed or another book opened meanwhile. */
final class PendingText {
    enum Step {
        /** The book is still being opened. */
        WAIT,
        ADD,
        /** The book has it already: the app was closed after the text was added. */
        DONE,
        /** Another book is open, or this one did not open or has a text of its own now. */
        LOST
    }

    private PendingText() {}

    /**
     * @param book the key of the book the text was chosen for; null if it is not known
     * @param open the key of the book on the screen; null if there is none
     * @param loading some book, this or another, is being opened
     * @param outdated the book on the screen is to be read again
     * @param noText the book on the screen can take a text
     * @param added the text of the book on the screen was added by the reader
     */
    static Step step(String book, String open, boolean loading, boolean outdated, boolean noText, boolean added) {
        if (book == null) return Step.LOST;
        if (book.equals(open) && !outdated) {
            if (noText) return Step.ADD;
            if (added) return Step.DONE;
        }
        return loading || outdated ? Step.WAIT : Step.LOST;
    }
}
