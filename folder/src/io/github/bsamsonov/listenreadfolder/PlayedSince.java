package io.github.bsamsonov.listenreadfolder;

/** Whether the open book was really played since its place was last written into the folder. Main thread only. */
public final class PlayedSince {
    private boolean playing, heard;
    private int fromFile, plays;
    private long fromMs;

    public void started(int file, long ms) {
        playing = true;
        fromFile = file;
        fromMs = ms;
    }

    public void stopped(int file, long ms) {
        if (since(file, ms)) heard = true;
        playing = false;
        plays++;
    }

    /** The voice is at this place now. A player that was asked to play and could not has not moved. */
    public boolean since(int file, long ms) {
        return heard || playing && (file != fromFile || Math.abs(ms - fromMs) >= FolderPlace.SAME_MS);
    }

    /** To be given to {@link #written} when the writing that begins now is over. */
    public int mark() { return plays; }

    /** Also if it has failed: another phone may write in the meantime, and then it was the last one. What was played since the mark stays. */
    public void written(int mark) { if (mark == plays) heard = false; }

    /** Another book. */
    public void reset() {
        playing = heard = false;
        plays++;
    }
}
