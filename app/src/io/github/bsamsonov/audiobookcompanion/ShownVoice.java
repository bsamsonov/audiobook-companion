package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Position;

/**
 * The voice of the book on the screen: the sound of its files ({@link SoundVoice}) or the reading aloud ({@link ReadVoice}). The
 * buttons and the highlight need not know which. Main thread only.
 */
interface ShownVoice {
    /** The book is there to be played. */
    boolean ready();
    /** Whether the voice can be sent to a sentence. */
    boolean canSeek();
    /** It plays or is about to. */
    boolean wanted();
    /** What must be fetched before {@link #play}; null when nothing is missing. */
    AloudVoice.Download missing();
    void play();
    void pause();
    /** Goes a sentence on or back by itself; false: the screen has to move it. */
    boolean skip(int direction);

    /** Whether it can be told what is heard; false: the text and the voice go on their own. */
    boolean synced();
    /** The word heard now; null in a gap and while the voice tells none. */
    Position word();
    /** The place in the text: the last word before now, also in a gap; null when there is none. */
    Position place();
    /** Where the text is highlighted while {@code word} is heard; null: nowhere. */
    Position marked(Position word);

    /** Why it is silent, for the reader; empty when all is well. */
    String error();

    float speed();
    /** The last step of {@link PlaybackSpeed} it can do. */
    int speedSteps();
    /** Heard at once, not kept. */
    void previewSpeed(float speed);
    void setSpeed(float speed);
}
