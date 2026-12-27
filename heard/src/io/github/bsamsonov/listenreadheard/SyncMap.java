package io.github.bsamsonov.listenreadheard;

import java.util.Arrays;
import java.util.List;

/**
 * Which word of the book is heard at which moment of which audio file.
 * The words go forward in both (file, ms) and (block, offset). Made of what the phone has heard: {@link LiveMap}, {@link HeardBook}.
 */
public final class SyncMap {
    /** The voice reads on without a word of the map for longer than any pause of a reader: it says something else. */
    private static final long GAP_MS = 10_000;
    final String title;
    final List<String> names;
    private final long[] durations;
    private final int[] files, blocks, offsets;
    private final long[] times;
    private final int size;
    /** A map that is still being made: the words after which it knows nothing until the next one (indices of the next ones); else null. */
    private final int[] breaks;

    SyncMap(String title, List<String> names, long[] durations, int[] files, long[] times, int[] blocks, int[] offsets, int size,
            int[] breaks) {
        this.breaks = breaks;
        this.title = title;
        this.names = names;
        this.durations = durations;
        this.files = files;
        this.times = times;
        this.blocks = blocks;
        this.offsets = offsets;
        this.size = size;
    }

    /** Number of words in the map. */
    public int size() { return size; }

    /** The number of the last file with a word; -1 in an empty map. */
    int lastFile() { return size == 0 ? -1 : files[size - 1]; }

    /** The furthest block of the text with a word; -1 in an empty map. */
    int lastBlock() { return size == 0 ? -1 : blocks[size - 1]; }

    long duration(int file) { return file >= 0 && file < durations.length ? durations[file] : 0; }

    /** The time from the start of the book; -1 when the map does not give the length of a file before this one. */
    long bookTime(int file, long ms) {
        for (int i = 0; i < file; i++) {
            long length = duration(i);
            if (length <= 0) return -1;
            ms += length;
        }
        return ms;
    }

    /** The last word that starts at or before this moment, however long ago; null before the first. */
    public Position at(int file, long ms) {
        int i = last(file, ms);
        return i < 0 ? null : new Position(blocks[i], offsets[i]);
    }

    /** The word heard at this moment; null in a gap of the map: the last word is over 10 s ago or in another file. */
    public Position heardAt(int file, long ms) {
        int i = last(file, ms);
        return i < 0 || files[i] != file || ms - times[i] > GAP_MS ? null : new Position(blocks[i], offsets[i]);
    }

    /** The first word that starts at or after this moment, in whatever file; null after the last. */
    Position next(int file, long ms) {
        int i = last(file, ms - 1) + 1;
        return i == size ? null : new Position(blocks[i], offsets[i]);
    }

    /** {file, ms} of the first word at or after the position in its block, whatever is known around it; null if there is none. */
    long[] timeInBlock(Position p) {
        int i = indexFrom(p);
        return i == size || blocks[i] != p.block ? null : new long[]{files[i], times[i]};
    }

    /** The same up to the block end, not included. */
    long[] timeInBlocks(int block, int end) {
        int i = indexFrom(new Position(block, 0));
        return i == size || blocks[i] >= end ? null : new long[]{files[i], times[i]};
    }

    private int last(int file, long ms) {
        int low = 0, high = size;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (files[mid] < file || files[mid] == file && times[mid] <= ms) low = mid + 1;
            else high = mid;
        }
        return low - 1;
    }

    /** False for a map that is still being made. */
    public boolean complete() { return breaks == null; }

    /** Whether the audio around the position has been listened to: the first word at or after it is known, or known to be missing. */
    public boolean knows(Position p) { return knows(p, indexFrom(p)); }

    private boolean knows(Position p, int i) {
        if (breaks == null) return true;
        if (i < size && blocks[i] == p.block && offsets[i] == p.offset) return true;
        return i > 0 && i < size && Arrays.binarySearch(breaks, i) < 0;
    }

    /** {file, ms} of the first word at or after the position; null after the last, or if it is not known yet. */
    public long[] timeOf(Position p) {
        int i = indexFrom(p);
        return i == size || !knows(p, i) ? null : new long[]{files[i], times[i]};
    }

    /** The first word of the map at or after the position; null after the last, or if it is not known yet. */
    Position wordFrom(Position p) {
        int i = indexFrom(p);
        return i == size || !knows(p, i) ? null : new Position(blocks[i], offsets[i]);
    }

    /**
     * {file, ms} of the last word of the map before the position; null if the sound between it and the position was not listened to.
     * Before the first word of a complete map: a file before the first one.
     */
    long[] timeBefore(Position p) {
        int i = indexFrom(p);
        if (i == 0) return complete() ? new long[]{-1, 0} : null;
        return i == size || !complete() && Arrays.binarySearch(breaks, i) >= 0 ? null : new long[]{files[i - 1], times[i - 1]};
    }

    private int indexFrom(Position p) {
        int low = 0, high = size;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (blocks[mid] < p.block || blocks[mid] == p.block && offsets[mid] < p.offset) low = mid + 1;
            else high = mid;
        }
        return low;
    }
}
