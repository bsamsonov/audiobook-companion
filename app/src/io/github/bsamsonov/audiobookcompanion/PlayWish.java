package io.github.bsamsonov.audiobookcompanion;

/** Whether the reader wants the voice and whether the phone lets it sound. */
final class PlayWish {
    /** What the reader wants; the player may be unable to do it yet (preparing) or for a while (a call). */
    private boolean wantPlay;
    /** Paused by another app for a moment: goes on by itself when it ends. */
    private boolean lostTransient;
    /** Another app asked to be heard over the voice. */
    private boolean ducked;
    /** The last Play did not get the audio focus. */
    private boolean refused;
    private int pauses;

    boolean playing() { return wantPlay && !lostTransient; }
    boolean wanted() { return wantPlay; }
    boolean refused() { return refused; }
    int pauses() { return pauses; }
    float volume() { return ducked ? 0.25f : 1f; }

    /** A refusal leaves an earlier wish in place. */
    void focusRequestResult(boolean granted) { refused = !granted; }

    void play() {
        wantPlay = true;
        lostTransient = false;
    }

    /** False: there is nothing to pause. */
    boolean pause() {
        if (!wantPlay && !lostTransient) return false;
        stop();
        return true;
    }

    boolean pauseFromOutside() {
        pauses++;
        return pause();
    }

    void headphonesUnplugged() { pauses++; }

    /** After a transient loss, a Pause still saves and reports the place. */
    void voiceEnded() { wantPlay = false; }

    void stop() {
        wantPlay = false;
        lostTransient = false;
    }

    /** True: the voice goes on now. */
    boolean focusGained() {
        ducked = false;
        if (!lostTransient || !wantPlay) return false;
        lostTransient = false;
        return true;
    }

    /** True: the voice is to be paused now. */
    boolean focusLostTransiently() {
        if (!playing()) return false;
        lostTransient = true;
        return true;
    }

    void askedToBeQuiet() { ducked = true; }

    void focusAbandoned() { ducked = false; }
}
