package io.github.bsamsonov.listenreadfolder;

/**
 * Where the book stands in the player, and which place may be saved: jumps on their way, the way back after a file that did not
 * open, the end of the book. {@code ReadAlongPlayer} asks it and does the playing; {@code here} is what the player tells of its
 * own place. Main thread only.
 */
public final class PlayerPlace {
    /** Another player or phone may measure the same file a little longer or shorter. */
    private static final long END_MS = 100;
    private static final long MOVED = -1;
    private static final long NONE = -1;
    /** The player does not know its own place: it is on the way there, or gone. */
    public static final long ON_THE_WAY = -1;

    /** Where the book stood before a jump. */
    private record Stand(int file, long ms, boolean ended, long saved, long shortEnd) {}

    private int files;
    /** The file in the player (or being prepared) and the place in it that is yet to be reached. */
    private int file;
    private long ms;
    /**
     * Set: the place is given relative to a file whose length is not known yet; the jumps made meanwhile add up in it.
     * Only ever set together with {@link #before}.
     */
    private Relative pending;
    /**
     * Set by a jump into another file until that file is prepared: the place is not saved meanwhile, and if the file cannot be
     * played the book goes back there.
     */
    private Stand before;
    /** The last file has ended: Play starts the book from the beginning. */
    private boolean ended;
    /**
     * The time as it was saved, {@link #MOVED} once the book has gone to another file or been moved by the reader: if it is the end of the book,
     * the book has ended earlier. The player may have brought {@link #ms} within a shorter length since.
     */
    private long saved = MOVED;
    /**
     * The end of a file that is shorter than {@link #ms}, not all copied yet: the player stands there, and the place is kept. Else {@link #NONE}.
     */
    private long shortEnd = NONE;
    private int moves;
    private int jumps;

    /** Another book, at its saved place. */
    public void open(SavedPlaces.Place place, int files) {
        this.files = files;
        file = place.file();
        ms = place.ms();
        pending = null;
        before = null;
        ended = false;
        saved = ms;
        shortEnd = NONE;
    }

    /** No book. */
    public void close() { open(new SavedPlaces.Place(0, 0), 0); }

    public int file() { return file; }
    /** The place asked for; the player itself knows the one it has reached. */
    public long ms() { return ms; }
    /** The book stands at its end, also since an earlier run of the app. {@code length} is 0 while not known. */
    public boolean ended(long length) {
        // A length far from the place is of a file not all there, or of a player that does not know all of it: not the end
        return ended || saved > 0 && length > 0 && file == files - 1 && Math.abs(saved - length) <= END_MS;
    }
    /** Counts the commands that move the voice (play, seeks): the card tells by it if the reader moved the book meanwhile. */
    public int moves() { return moves; }
    /** Counts only the changes of the place, also the one back after a file that did not open; a play from the same place is none. */
    public int jumps() { return jumps; }
    /** The distance of a jump that waits for the length of the file, null if there is none. */
    public Relative pending() { return pending; }

    /** The place to save; null while a jump is on its way: it is not known or not playable yet. */
    public SavedPlaces.Place toSave(long here) { return files == 0 || before != null ? null : new SavedPlaces.Place(file, reached(here)); }

    /** Where in the file of this length (0: not known) the player is to stand. The place itself is kept if the file ends before it. */
    public long start(long length) {
        shortEnd = length > 0 && ms - length >= FolderPlace.SAME_MS ? length : NONE;
        return length > 0 ? Math.min(ms, length) : ms;
    }

    /**
     * The place is beyond the end of what there is of the last file, and nothing was played from there: the end of the file is not the end of
     * the book. {@code here} may be {@link #ON_THE_WAY}.
     */
    public boolean unreached(long here) { return file == files - 1 && kept(here); }

    /** False when the voice has gone on from the end of a short file: the player did not know its whole length, and that is the place then. */
    private boolean kept(long here) { return shortEnd != NONE && here - shortEnd < FolderPlace.SAME_MS; }

    private long reached(long here) { return kept(here) ? ms : here; }

    /** The player goes away or starts over at this place of the file. */
    public void at(long here) {
        if (kept(here)) return;
        ms = here;
        shortEnd = NONE;
    }

    /** Play is pressed. True: the book starts from the beginning, and its first file is to be opened. {@code length} is 0 while not known. */
    public boolean play(long length) {
        moves++;
        return startOver(length);
    }

    /** The same for a Play that came before the length was known. If the first file does not open, the book stays at its end. */
    public boolean startOver(long length) {
        if (!ended(length)) return false;
        ended = true;   // known now, and still so if the first file does not open
        markJump(ms);
        jumps++;
        ended = false;
        file = 0;
        ms = 0;
        shortEnd = NONE;
        saved = MOVED;
        return true;
    }

    /** {@code known}: the place is already the saved one and stays also if its file cannot be opened now. */
    public void seek(int f, long to, long here, boolean known) {
        moves++;
        jumps++;
        pending = null;
        if (known && (f != file || before != null)) {   // also with a jump into this file still on its way
            before = new Stand(f, to, false, to, NONE);
        } else if (f != file) {   // the same file still opening: its place is the one asked for now
            markJump(here);
        }
        ended = false;
        file = f;
        ms = to;
        shortEnd = NONE;
        saved = known ? to : MOVED;
    }

    /** To a place in the file of {@code r} that is found when its length is known (see {@link #resolve}). */
    public void seek(Relative r, long here) {
        moves++;
        jumps++;
        markJump(here);
        ended = false;
        file = r.file;
        ms = 0;
        shortEnd = NONE;
        pending = r;
        saved = MOVED;
    }

    /** One more jump before the file of the last one is ready; false if none is waiting. */
    public boolean add(long delta) {
        if (pending == null) return false;
        moves++;
        jumps++;
        pending = pending.by(delta);
        return true;
    }

    /**
     * A jump of {@code delta} from here, see {@link Relative#skip}. From a place that is not reached: back from the end of what there is, and
     * null for forward: there is nothing yet, and the place must not go back to that end.
     */
    public Relative skip(long here, long length, long delta, boolean unreached) {
        if (!unreached) return Relative.skip(file, here, length, delta, files);
        return delta > 0 ? null : Relative.skip(file, shortEnd, shortEnd, delta, files);
    }

    /** Remembers where the book stands before a jump into another file (the first of the jumps made before it is prepared). */
    private void markJump(long here) {
        if (before == null) before = new Stand(file, reached(here), ended, saved, kept(here) ? shortEnd : NONE);
    }

    /** The length of the file is known. False: the file is short and the rest of the jump is in another one, to be opened now. */
    public boolean resolve(long length) {
        if (pending == null) return true;
        Relative r = pending;
        if (file == files - 1 && before != null && before.file == file && !r.fromEnd && r.offset > length
                && length > 0 && before.ms - length >= FolderPlace.SAME_MS) {   // from a place that is not reached, see skip()
            long delta = r.offset - before.ms;
            if (delta >= 0) {
                ms = before.ms;
                saved = before.saved;
                pending = null;
                return true;
            }
            r = Relative.of(file, false, length + delta);
        }
        r = r.settle(length, files);
        file = r.file;
        ms = r.isDone() ? r.ms() : 0;
        pending = r.isDone() ? null : r;
        return r.isDone();
    }

    /** The file is ready to play. True: it is the one of a jump, whose place may be kept now. */
    public boolean opened() {
        boolean jumped = before != null;
        before = null;
        return jumped;
    }

    /** The file has been played to its end. True: the next one is to be opened; false: the place stays at the end of the book. */
    public boolean finished(long length) {
        pending = null;
        saved = MOVED;
        shortEnd = NONE;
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
    public void failed() {
        if (before != null) {
            jumps++;
            file = before.file;
            ms = before.ms;
            ended = before.ended;
            saved = before.saved;
            shortEnd = before.shortEnd;
            before = null;
        }
        pending = null;
    }
}
