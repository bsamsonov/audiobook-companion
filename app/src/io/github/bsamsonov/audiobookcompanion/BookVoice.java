package io.github.bsamsonov.audiobookcompanion;

/** The voice that reads the open book, for those who follow it: which book, where, and whether it sounds. Main thread only. */
interface BookVoice {
    interface Listener { void changed(); }

    /** Told of every change of the state: play and pause, another file, another book. */
    void addListener(Listener l);
    /** The key of the book; null while there is none. */
    String key();
    int file();
    long ms();
    boolean playing();
}
