package io.github.bsamsonov.audiobookcompanion;

import java.util.Arrays;

/**
 * Corrects the word times of LibriHeavy with the sound itself. The model gives a word about 0.3 s before it is spoken, and the
 * first word after a silence anywhere in that silence. Measured against the times of another recogniser on 11,900 words:
 * within 0.2 s are 88 % of the words instead of 6 %, off by more than 0.5 s are 0.2 % instead of 15 %.
 */
final class WordTimes {
    private static final long EARLY_MS = 300;
    private static final int FRAME_MS = 20;
    /** Quieter than loud speech by so much is a pause, if it lasts. */
    private static final double QUIET = Math.pow(10, -2.5);
    private static final int PAUSE_FRAMES = 200 / FRAME_MS;

    private WordTimes() {}

    /** Times in words are from the start of the piece; startMs is added to them. */
    static void correct(HeardWords words, float[] piece, int rate, long startMs) {
        int frame = rate * FRAME_MS / 1000, frames = piece.length / frame;
        double[] power = new double[frames];
        for (int i = 0; i < frames; i++) {
            for (int k = i * frame, last = k + frame; k < last; k++) power[i] += piece[k] * piece[k];
        }
        double[] sorted = power.clone();
        Arrays.sort(sorted);
        double quiet = frames == 0 ? 0 : sorted[frames * 9 / 10] * QUIET;
        // For each frame of a pause, the frame it ends at
        int[] pauseEnd = new int[frames];
        int rest = 0;   // The sound is cut in a pause: at its start there may be only the rest of one, for the first word
        for (int i = 0; i < frames;) {
            int end = i;
            while (end < frames && power[end] < quiet) end++;
            if (end - i >= PAUSE_FRAMES) Arrays.fill(pauseEnd, i, end, end);
            else if (i == 0) rest = end;
            i = Math.max(end, i + 1);
        }
        long before = 0;
        for (int i = 0; i < words.size; i++) {
            long ms = words.times[i];
            int at = (int) (ms / FRAME_MS);
            int end = i == 0 && at < rest ? rest : at < frames ? pauseEnd[at] : 0;
            ms = end > 0 ? (long) end * FRAME_MS : ms + EARLY_MS;
            before = Math.max(before, ms);
            words.times[i] = startMs + before;
        }
    }
}
