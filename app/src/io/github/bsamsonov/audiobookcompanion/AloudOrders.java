package io.github.bsamsonov.audiobookcompanion;

/** What the voice was told and has not done yet: its service obeys a moment later and tells the old place until then. */
final class AloudOrders {
    private boolean asked, sounded, finished;
    /** The sentence it was moved to and has not reached; -1: none. */
    private int aimed = -1;

    /** Told to read; it has not begun. */
    boolean asked() { return asked; }
    /** On its way to another sentence: what it tells of the word is about the one before. */
    boolean moving() { return aimed >= 0; }

    void play() {
        asked = true;
        finished = false;
        aimed = -1;
    }

    void move(int sentence) { aimed = sentence; }

    void stop() {
        asked = sounded = finished = false;
        aimed = -1;
    }

    /** It tells its sentence. False for the one it is about to leave: the place must not go back there. */
    boolean told(int sentence) {
        if (aimed >= 0 && sentence != aimed) return false;
        aimed = -1;
        return true;
    }

    /** @param reads whether the book is the one that was asked for */
    void changed(boolean idle, boolean reads, boolean paused, boolean failed) {
        if (idle || reads) asked = false;
        if (idle) {
            aimed = -1;
            if (sounded) finished = !failed;   // a pause that ends after a while was silent before
        }
        sounded = !idle && !paused;
    }

    /** Where to begin: a book that was read to its end begins anew, as one with audio does. */
    int from(int sentence, int size) { return finished && sentence == size - 1 ? 0 : sentence; }
}
