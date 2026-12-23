package io.github.bsamsonov.audiobookcompanion;

/**
 * Where the book stands in the player, and which place may be saved: jumps on their way, the way back after a file that did not
 * open, the end of the book. {@link ReadAlongPlayer} asks it and does the playing; {@code here} is what the player tells of its
 * own place. Main thread only.
 */
final class PlayerPlace {
    private int files;
    /** The file in the player (or being prepared) and the place in it that is yet to be reached. */
    private int file;
    private long ms;
    /**
     * Set: the place is given relative to a file whose length is not known yet; the jumps made meanwhile add up in it.
     * Only ever set together with {@link #rollback}.
     */
    private Relative pending;
    /**
     * Set by a jump into another file until that file is prepared: the place is not saved meanwhile, and if the file cannot be
     * played the book goes back to where it stood before the jump ({@link #settledFile}, {@link #settledMs}).
     */
    private boolean rollback;
    private int settledFile;
    private long settledMs;
    /** The last file has ended: Play starts the book from the beginning. */
    private boolean ended;
    /** The place is as it was saved, not played on or moved by the reader: if it is the end of the book, the book has ended earlier. */
    private boolean kept;
    private int moves;
    private int jumps;

    /** Another book, at its saved place. */
    void open(BookPlaces.Place place, int files) {
        this.files = files;
        file = place.file();
        ms = place.ms();
        pending = null;
        rollback = false;
        ended = false;
        kept = true;
    }

    /** No book. */
    void close() { open(new BookPlaces.Place(0, 0), 0); }

    int file() { return file; }
    /** The place asked for; the player itself knows the one it has reached. */
    long ms() { return ms; }
    boolean ended() { return ended; }
    /** Counts the commands that move the voice (play, seeks): the card tells by it if the reader moved the book meanwhile. */
    int moves() { return moves; }
    /** Counts only the changes of the place, also the one back after a file that did not open; a play from the same place is none. */
    int jumps() { return jumps; }
    /** The distance of a jump that waits for the length of the file, null if there is none. */
    Relative pending() { return pending; }

    /** The place to save; null while a jump is on its way: it is not known or not playable yet. */
    BookPlaces.Place toSave(long here) { return files == 0 || rollback ? null : new BookPlaces.Place(file, here); }

    /** The player goes away or starts over at this place of the file. */
    void at(long here) { ms = here; }

    /** Play is pressed. True: the book starts from the beginning, and its first file is to be opened. {@code length} is 0 while not known. */
    boolean play(long here, long length) {
        moves++;
        return startOver(here, length);
    }

    /** The same for a Play that came before the length was known. */
    boolean startOver(long here, long length) {
        // A length far from the place is of a player that does not know the whole file: not the end
        boolean over = ended || kept && file == files - 1 && here > 0 && length > 0 && Math.abs(here - length) < FolderPlace.SAME_MS;
        if (over || length > 0) kept = false;
        if (!over) return false;
        jumps++;
        ended = false;
        file = 0;
        ms = 0;
        pending = null;
        return true;
    }

    /** {@code saved}: the place is already the saved one and stays also if its file cannot be opened now. */
    void seek(int f, long to, long here, boolean saved) {
        moves++;
        jumps++;
        ended = false;
        pending = null;
        if (saved && (f != file || rollback)) {   // also with a jump into this file still on its way
            settledFile = f;
            settledMs = to;
            rollback = true;
        } else if (f != file) {   // the same file still opening: its place is the one asked for now
            markJump(here);
        }
        file = f;
        ms = to;
        kept = saved;
    }

    /** To a place in the file of {@code r} that is found when its length is known (see {@link #resolve}). */
    void seek(Relative r, long here) {
        moves++;
        jumps++;
        ended = false;
        markJump(here);
        file = r.file;
        ms = 0;
        pending = r;
        kept = false;
    }

    /** One more jump before the file of the last one is ready; false if none is waiting. */
    boolean add(long delta) {
        if (pending == null) return false;
        moves++;
        jumps++;
        pending = pending.by(delta);
        return true;
    }

    /** Remembers where the book stands before a jump into another file (the first of the jumps made before it is prepared). */
    private void markJump(long here) {
        if (rollback) return;
        settledFile = file;
        settledMs = here;
        rollback = true;
    }

    /** The length of the file is known. False: the file is short and the rest of the jump is in another one, to be opened now. */
    boolean resolve(long length) {
        if (pending == null) return true;
        Relative r = pending.settle(length, files);
        file = r.file;
        ms = r.isDone() ? r.ms() : 0;
        pending = r.isDone() ? null : r;
        return r.isDone();
    }

    /** The file is ready to play. True: it is the one of a jump, whose place may be kept now. */
    boolean opened() {
        boolean jumped = rollback;
        rollback = false;
        return jumped;
    }

    /** The file has been played to its end. True: the next one is to be opened; false: the place stays at the end of the book. */
    boolean finished(long length) {
        pending = null;
        kept = false;
        if (file + 1 < files) {
            file++;
            ms = 0;
            return true;
        }
        ms = length;
        ended = true;
        return false;
    }

    /** The file cannot be played, so the jump into it was never made: back to the place before it. */
    void failed() {
        if (rollback) {
            jumps++;
            file = settledFile;
            ms = settledMs;
            rollback = false;
        }
        pending = null;
    }
}
