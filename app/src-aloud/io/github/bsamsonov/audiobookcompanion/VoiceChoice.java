package io.github.bsamsonov.audiobookcompanion;

import java.util.function.IntConsumer;

/**
 * Which of the voices reads. All of them need one large download and each a small one of its own: once the large one is here, a voice
 * reads only when its own files have come, so that a failed download never leaves the reader without the voice there was.
 */
final class VoiceChoice {
    /** The files of the voices, by the numbers of these. */
    interface Files {
        /** The large ones, of all voices. */
        boolean shared();
        /** All that this voice needs. */
        boolean ready(int voice);
        boolean running(int voice);
        /** May call {@link #changed} at once, as may the one below. */
        void start(int voice);
        void cancel(int voice);
    }

    private static final int NONE = 0;

    private final Files files;
    private final IntConsumer chose;
    private int chosen, coming, failed;

    /** @param chose keeps the new choice and lets it read */
    VoiceChoice(int chosen, Files files, IntConsumer chose) {
        this.chosen = chosen;
        this.files = files;
        this.chose = chose;
    }

    /** The one that reads. */
    int chosen() { return chosen; }
    /** What the reader sees as the choice: the one on its way, else the one that reads. */
    int wanted() { return coming == NONE ? chosen : coming; }
    /** Whether it will read when its files come. */
    boolean coming(int voice) { return voice != NONE && coming == voice; }
    /** Whether it was chosen last and its files did not come. */
    boolean failed(int voice) { return voice != NONE && failed == voice; }

    void choose(int voice) {
        failed = NONE;
        if (wanted() == voice) return;
        cancel();
        if (voice == chosen) return;
        if (files.ready(chosen) && !files.ready(voice)) {
            coming = voice;
            files.start(voice);
            return;
        }
        int before = chosen;
        boolean running = files.running(before);
        take(voice);
        if (running) files.cancel(before);
        // The large download the reader agreed to goes on with the other voice; once it is over, only a small one is left
        if ((running || files.shared()) && !files.ready(voice)) files.start(voice);
    }

    /** The one on its way is not wanted any more. */
    void cancel() {
        int voice = coming;
        coming = NONE;   // first: the end of its download is not a failure
        if (voice != NONE) files.cancel(voice);
    }

    /** What failed before is not news for a screen that has just been opened. */
    void forget() { failed = NONE; }

    /** A download has moved or ended. */
    void changed() {
        if (coming == NONE || files.running(coming)) return;
        int voice = coming;
        coming = NONE;
        if (files.ready(voice)) take(voice);
        else failed = voice;
    }

    private void take(int voice) {
        chosen = voice;
        chose.accept(voice);
    }
}
