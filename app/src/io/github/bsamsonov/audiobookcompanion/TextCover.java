package io.github.bsamsonov.audiobookcompanion;

/** Whether a word stands in place of the text made of the sound, while there is no text at the voice, and which. */
final class TextCover {
    enum Says { LOADING, OFFER, FAILED, MISMATCH, UNREADABLE, PREPARING }

    /** So much text ahead of the voice fills the screen; with less, and the model at work, it is not shown yet. */
    static final long SCREEN_MS = 45_000;
    /** The voice has come by itself to a place not heard yet: the text before it stays so long. */
    static final long LINGER_MS = 3000;

    /** {@link ReadAlongPlayer#moves} at the last look: after a jump the screen must be full at once. */
    private int moves = -1;
    private long uncoveredSince;

    /** Another book is on the screen: the next look is as after a jump. */
    void forget() { moves = -1; }

    /**
     * Asked every tick while the text follows the voice.
     *
     * @param shown whether it covers the text now
     * @param ahead so much text there is from the voice on, see {@link HeardBook#ahead}
     */
    boolean covers(Recognition recognition, boolean shown, long ahead, int moves, long now) {
        boolean moved = this.moves != moves;
        this.moves = moves;
        if (ahead > 0) uncoveredSince = 0;
        else if (uncoveredSince == 0) uncoveredSince = now;
        if (recognition.installed() && recognition.mismatch()) return true;
        // Where nothing more comes, any text is better than none
        boolean works = recognition.installed() && !recognition.failed() && !recognition.unreadable();
        return shown || moved ? ahead < (works ? SCREEN_MS : 1) : ahead <= 0 && now - uncoveredSince > LINGER_MS;
    }

    static Says says(Recognition r) {
        if (r.downloading()) return Says.LOADING;
        if (!r.installed()) return Says.OFFER;
        if (r.failed()) return Says.FAILED;
        if (r.mismatch()) return Says.MISMATCH;
        return r.unreadable() ? Says.UNREADABLE : Says.PREPARING;
    }
}
