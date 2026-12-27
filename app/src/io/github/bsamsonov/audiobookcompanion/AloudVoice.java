package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Position;

/** Reads one book without audio aloud. Main thread only. The build without the voice has none. */
interface AloudVoice {
    /** The last step of {@link PlaybackSpeed} the voice can do: 1.5x. */
    int SPEED_STEPS = 20;

    /** It reads or is about to; the silence of a call does not count. */
    boolean wanted();
    /** The word heard now; null while the voice tells none. */
    Position word();

    /** Goes on where it was paused, else begins here. The voice must be there: {@link Download#ready}. */
    void play(Position from);
    void pause();
    /** A sentence on or back; false when nothing is read, then the place is moved by the screen. */
    boolean skip(int direction);
    /** The place was changed. Nothing when nothing is read. */
    void move(Position to);
    /** Why it is silent, for the reader; empty when all is well. */
    String error();

    float speed();
    /** Heard at once, not kept. */
    void previewSpeed(float speed);
    void setSpeed(float speed);

    Download download();

    /** The voice is fetched once, and only when the reader agrees. */
    interface Download {
        boolean ready();
        boolean running();
        /** How it goes or why it failed; empty when there is nothing to tell. */
        String text();
        void start();
        void cancel();
        void listen(Runnable changed);
        void unlisten(Runnable changed);
    }
}
