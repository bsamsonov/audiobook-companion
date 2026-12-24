package io.github.bsamsonov.audiobookcompanion;

/** The place left by a jump far away, offered for a short time: enough to see and hear that the new place is not the one meant. */
final class WayBack {
    static final long SHOWN_MS = 10_000;
    /** A jump inside a file not further than this is easily undone without it. */
    private static final long FAR_MS = 60_000;

    /** {file, ms}; null: nothing to offer. */
    private long[] place;
    private long until;

    /** from, to: {file, ms}. After a short jump the place offered before stays, for the rest of its time. */
    void jumped(long[] from, long[] to, long now) {
        if (from[0] == to[0] && Math.abs(from[1] - to[1]) <= FAR_MS) return;
        place = from.clone();
        until = now + SHOWN_MS;
    }

    boolean offered(long now) {
        if (now >= until) place = null;
        return place != null;
    }

    /** The place to go back to, once; null if there is none. */
    long[] take() {
        long[] at = place;
        place = null;
        return at;
    }

    void forget() { place = null; }
}
