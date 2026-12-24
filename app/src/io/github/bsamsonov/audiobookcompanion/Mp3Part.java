package io.github.bsamsonov.audiobookcompanion;

/**
 * What the platform is given of an MP3: the file from a frame to its end, or to garbage too long for the platform. That looks for the
 * next frame only so far (128 KB) and then tells that the sound has ended, so the sound after the garbage is opened as a part of its own.
 *
 * @param ms     the time of the frame
 * @param offset where it starts in the audio file
 * @param length how many bytes from there
 * @param end    the time at which the sound of the part ends
 * @param next   the time at which the following part begins; -1: the file ends with this one
 */
record Mp3Part(long ms, long offset, long length, long end, long next) {
    /** The index and the decoder may measure the same sound a little differently. */
    private static final long EARLY_MS = 5000;

    static Mp3Part of(Mp3Index ix, int frame) {
        int end = ix.runEnd(frame);
        int next = ix.nextRun(frame);
        long bytes = end < ix.frames() ? ix.offset(end) : ix.audioEnd();
        return new Mp3Part(ix.timeMs(frame), ix.offset(frame), bytes - ix.offset(frame), ix.timeMs(end),
                next < ix.frames() ? ix.timeMs(next) : -1);
    }

    /** The sound has ended at this time, well before the end of the part and before {@code stop}: a failure, not the end. */
    boolean early(long at, long stop) { return at < Math.min(end, stop) - EARLY_MS; }
}
