package io.github.bsamsonov.audiobookcompanion;

/**
 * Whether the voice, stopped while a place is looked for in the sound, plays when the search ends. A pause from outside the screen
 * (a headset, the notification, headphones unplugged) finds the voice stopped already, but it takes the wish back.
 * {@code pauses} is {@link ReadAlongPlayer#pauses} at that moment. Main thread only.
 */
final class PlayWhenFound {
    private boolean play;
    private int pauses;

    void set(boolean play, int pauses) {
        this.play = play;
        this.pauses = pauses;
    }

    boolean get(int pauses) { return play && this.pauses == pauses; }

    /** The answer, for once: the search is over, or somebody else decides from now on. */
    boolean take(int pauses) {
        boolean wanted = get(pauses);
        play = false;
        return wanted;
    }
}
