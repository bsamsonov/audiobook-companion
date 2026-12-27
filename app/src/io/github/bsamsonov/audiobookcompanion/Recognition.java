package io.github.bsamsonov.audiobookcompanion;

/** How the recognition of the speech is, for the lines that tell the reader of it ({@link LiveStatus}, {@link TextCover}). Main thread only. */
interface Recognition {
    /** This phone can do it. */
    boolean supported();
    /** The model is there. */
    boolean installed();
    boolean downloading();
    /** A place is looked for in the sound. */
    boolean finding();
    /** The model does not start. */
    boolean failed();
    /** The sound is not that of the text. */
    boolean mismatch();
    /** The file at the voice cannot be listened to. */
    boolean unreadable();
}
