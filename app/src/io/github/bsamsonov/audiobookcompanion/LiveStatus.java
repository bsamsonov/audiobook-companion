package io.github.bsamsonov.audiobookcompanion;

/** What the status line tells of the recognition, and when it may: the line is shared with the notes of the book and the errors. */
final class LiveStatus {
    enum Says { NOTHING, OFFER, LOADING, MATCHING, FINDING, FAILED, MISMATCH }

    /** The voice is at a place not listened to yet for so long before it is told: after a jump the words come soon. */
    static final long UNKNOWN_MS = 1500;
    /** An error stays so long before the recognition takes the line. */
    static final long TROUBLE_MS = 8000;

    /** What the line tells now; NOTHING also when it belongs to somebody else. */
    private Says shown = Says.NOTHING;
    /** When the voice came to a place that has not been listened to, 0 when it is not at one. */
    private long unknownSince;
    private long troubleUntil;

    /** Another text is in the line. */
    void taken() {
        shown = Says.NOTHING;
        troubleUntil = 0;
    }

    /** Another book is on the screen: its place is not the one the voice waited at. */
    void forget() { unknownSince = 0; }

    /** An error is in the line, it has to be read first. */
    void trouble(long now) {
        taken();
        troubleUntil = now + TROUBLE_MS;
    }

    /** The progress of the download is in the line. */
    void loading() { shown = Says.LOADING; }

    boolean tellsOfLoading() { return shown == Says.LOADING; }

    /** Asked every tick while a book with a map is there. known: the place of the voice has been listened to. Null: the line stays as it is. */
    Says next(Recognition recognition, boolean known, long now) {
        if (recognition.downloading()) return null;   // the percents are written where they are counted
        if (known) unknownSince = 0;
        else if (unknownSince == 0) unknownSince = now;
        Says says = says(recognition, unknownSince > 0 && now - unknownSince > UNKNOWN_MS);
        if (says == shown || now < troubleUntil) return null;
        return shown = says;
    }

    private static Says says(Recognition r, boolean waited) {
        if (!r.installed()) return waited && r.supported() ? Says.OFFER : Says.NOTHING;
        if (r.finding()) return Says.FINDING;
        if (r.failed()) return Says.FAILED;
        if (r.mismatch()) return Says.MISMATCH;
        return waited ? Says.MATCHING : Says.NOTHING;
    }
}
