package io.github.bsamsonov.audiobookcompanion;

import java.util.function.BooleanSupplier;

/** When the text made of the sound is made anew: it costs time, and what is read must not change often. */
final class RemakePace {
    /** Once a minute; sooner when the voice or the screen is near the end of the text, and when there is no text at the voice. */
    static final long USUAL_MS = 60_000, NEAR_MS = 5000, COVERED_MS = 1000;
    /** Making it takes no more than one part in so many of the time. */
    static final int SHARE = 10;

    /** More has been heard since the last making began. */
    private boolean grown;
    private boolean running;
    private long endedAt, took;

    void grown() { grown = true; }

    /** Another book is on the screen, its text does not wait for the one before. */
    void forget() { endedAt = took = 0; }

    /** The text made is of a book that has gone. */
    void dropped() { running = false; }

    /** @param near asked only if it matters: whether the end of the text is near */
    boolean due(boolean covered, BooleanSupplier near, long now) {
        if (!grown || running) return false;
        long wait = covered ? COVERED_MS : near.getAsBoolean() ? NEAR_MS : USUAL_MS;
        return now - endedAt >= Math.max(wait, took * SHARE);
    }

    void began() {
        running = true;
        grown = false;
    }

    /** took: without the time it waited for its turn. */
    void ended(long now, long took) {
        running = false;
        endedAt = now;
        this.took = took;
    }
}
