package io.github.bsamsonov.audiobookcompanion;

/** What the voice was told and has not done yet: its service obeys a moment later and tells the old place until then. */
final class AloudOrders {
    private boolean asked, sounded, finished;
    /** The book before was told to stop: its end says nothing of the one asked for after it. */
    private boolean stopping;
    /** Whether it should sound, while the service has not obeyed a pause or its end; null: it has. */
    private Boolean wish;
    /** The sentence it was moved to and has not reached; -1: none. */
    private int aimed = -1;

    /** Told to read; it has not begun. */
    boolean asked() { return asked; }
    /** On its way to another sentence: what it tells of the word is about the one before. */
    boolean moving() { return aimed >= 0; }

    /** Whether it reads or will in a moment; paused is what the service tells. */
    boolean sounds(boolean paused) { return wish == null ? !paused : wish; }

    /**
     * The same of one book, also before it has begun: a pause may be on its way already then.
     *
     * @param last  the book was told to play last
     * @param reads the service reads it
     */
    boolean sounds(boolean last, boolean reads, boolean paused) { return asked && last ? sounds(false) : reads && sounds(paused); }

    void play() {
        asked = true;
        finished = false;
        wish = null;
        aimed = -1;
    }

    /** A pause or the end of one was sent. */
    void wish(boolean sound) { wish = sound; }

    void move(int sentence) { aimed = sentence; }

    /** @param idle nothing is read, so nobody will tell of the end */
    void stop(boolean idle) {
        asked = sounded = finished = false;
        stopping = !idle;
        wish = null;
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
        if (idle && stopping) {
            stopping = false;
            return;
        }
        if (idle || reads) asked = false;
        if (idle || failed || reads && wish != null && wish != paused) wish = null;
        if (idle) {
            aimed = -1;
            if (sounded) finished = !failed;   // a pause that ends after a while was silent before
        }
        sounded = reads && !idle && !paused;
    }

    /** Where to begin: a book that was read to its end begins anew, as one with audio does. */
    int from(int sentence, int size) { return finished && sentence == size - 1 ? 0 : sentence; }
}
