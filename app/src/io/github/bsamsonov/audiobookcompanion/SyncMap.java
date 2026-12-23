package io.github.bsamsonov.audiobookcompanion;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntToLongFunction;

import io.github.bsamsonov.listenreadkit.text.Book;

/**
 * Which word of the book is heard at which moment of which audio file.
 * Lines: {@code #sync 1}, {@code #book title words}, {@code #audio name duration_ms} (in playing order), then
 * {@code file \t ms \t block \t offset} per word, increasing in both (file, ms) and (block, offset). Broken lines are skipped.
 */
final class SyncMap {
    /**
     * Players estimate the length of a VBR MP3 without a header differently, and older maps give the end of the last
     * spoken word instead of the length of the file: a few seconds, or 2 % of a long file up to 15 s, still mean the same audio.
     */
    private static final long DURATION_TOLERANCE_MS = 2000;
    private static final long DURATION_TOLERANCE_MAX_MS = 15000;
    private static final double DURATION_TOLERANCE_SHARE = 0.02;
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

    private SyncMap(String title, List<String> names, long[] durations, int[] files, long[] times, int[] blocks, int[] offsets, int size) {
        this(title, names, durations, files, times, blocks, offsets, size, null);
    }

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

    static final class HeaderException extends IOException {
        final boolean version;

        HeaderException(boolean version, String message) {
            super(message);
            this.version = version;
        }
    }

    static SyncMap read(InputStream in) throws IOException {
        return read(in, null);
    }

    static SyncMap read(InputStream in, Book book) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String title = "";
        List<String> names = new ArrayList<>();
        List<Long> lengths = new ArrayList<>();
        int capacity = 1024;
        int[] files = new int[capacity], blocks = new int[capacity], offsets = new int[capacity];
        long[] times = new long[capacity];
        int n = 0;
        int lastFile = -1, lastBlock = -1, lastOffset = -1;
        long lastTime = -1;
        for (String line; (line = reader.readLine()) != null;) {
            if (line.startsWith("#")) {
                String[] p = line.split("\t");
                String[] header = line.split("\\s+", 2);
                if (header[0].equals("#sync")) {
                    if (header.length != 2 || !header[1].trim().equals("1")) {
                        throw new HeaderException(true, "Unsupported sync map version: " + line);
                    }
                } else if (line.startsWith("#book") && p.length > 1) {
                    title = p[1];
                    String[] fields = line.split("\t", -1);
                    if (book != null && fields.length > 2 && number(fields[2]) != wordCount(book)) {
                        throw new HeaderException(false, "Sync map word count does not match the book: " + fields[2]);
                    }
                } else if (line.startsWith("#audio") && p.length > 1) {
                    names.add(p[1]);
                    lengths.add(p.length > 2 ? number(p[2]) : 0);
                }
                continue;
            }
            String[] p = line.split("\t");
            if (p.length < 4) continue;
            long file = number(p[0]), ms = number(p[1]), block = number(p[2]), offset = number(p[3]);
            if (file < 0 || ms < 0 || block < 0 || offset < 0 || !names.isEmpty() && file >= names.size()) continue;
            // They are narrowed to int below: a number that does not fit would wrap to a negative one
            if (file > Integer.MAX_VALUE || block > Integer.MAX_VALUE || offset > Integer.MAX_VALUE) continue;
            // Words go forward in both: what does not is a misread line.
            if (file < lastFile || file == lastFile && ms < lastTime) continue;
            if (block < lastBlock || block == lastBlock && offset < lastOffset) continue;
            if (n == files.length) {
                capacity = n * 2;
                files = Arrays.copyOf(files, capacity);
                times = Arrays.copyOf(times, capacity);
                blocks = Arrays.copyOf(blocks, capacity);
                offsets = Arrays.copyOf(offsets, capacity);
            }
            files[n] = (int) file;
            times[n] = ms;
            blocks[n] = (int) block;
            offsets[n] = (int) offset;
            n++;
            lastFile = (int) file;
            lastTime = ms;
            lastBlock = (int) block;
            lastOffset = (int) offset;
        }
        long[] durations = new long[lengths.size()];
        for (int i = 0; i < durations.length; i++) durations[i] = lengths.get(i);
        return new SyncMap(title, List.copyOf(names), durations, files, times, blocks, offsets, n);
    }

    /** Words are Unicode letters, numbers and underscores, with internal apostrophes: the count in {@code #book} of every map. */
    static long wordCount(Book book) {
        long count = 0;
        for (var block : book.blocks) {
            var words = BookWords.WORD.matcher(block.text);
            while (words.find()) count++;
        }
        return count;
    }

    private static long number(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Number of words in the map. */
    int size() { return size; }

    /** The number of the last file with a word; -1 in an empty map. */
    int lastFile() { return size == 0 ? -1 : files[size - 1]; }

    /** The furthest block of the text with a word; -1 in an empty map. */
    int lastBlock() { return size == 0 ? -1 : blocks[size - 1]; }

    long duration(int file) { return file >= 0 && file < durations.length ? durations[file] : 0; }

    /** Indices of the actual files in map order. A duration reader is required for a map outside the book folder. */
    List<Integer> audioOrder(List<String> actualNames, IntToLongFunction actualDuration) {
        if (names.isEmpty() || names.size() != actualNames.size()) return null;
        List<Integer> order = new ArrayList<>();
        for (String name : names) {
            int index = actualNames.indexOf(name);
            if (index < 0 || order.contains(index)) return null;
            order.add(index);
        }
        if (actualDuration != null) {
            boolean verified = false, unreadable = false;
            for (int i = 0; i < order.size(); i++) {
                long expected = duration(i);
                if (expected < 0) return null;
                if (expected == 0) continue;
                long actual = actualDuration.applyAsLong(order.get(i));
                if (actual <= 0) {   // could not be read: enough if another file of the book is the same
                    unreadable = true;
                    continue;
                }
                long tolerance = Math.max(DURATION_TOLERANCE_MS,
                        Math.min(DURATION_TOLERANCE_MAX_MS, Math.round(actual * DURATION_TOLERANCE_SHARE)));
                if (Math.abs(actual - expected) > tolerance) return null;
                verified = true;
            }
            if (unreadable && !verified) return null;
        }
        return order;
    }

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
    Position at(int file, long ms) {
        int i = last(file, ms);
        return i < 0 ? null : new Position(blocks[i], offsets[i]);
    }

    /** The word heard at this moment; null in a gap of the map: the last word is over 10 s ago or in another file. */
    Position heardAt(int file, long ms) {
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
    boolean complete() { return breaks == null; }

    /** Whether the audio around the position has been listened to: the first word at or after it is known, or known to be missing. */
    boolean knows(Position p) { return knows(p, indexFrom(p)); }

    private boolean knows(Position p, int i) {
        if (breaks == null) return true;
        if (i < size && blocks[i] == p.block && offsets[i] == p.offset) return true;
        return i > 0 && i < size && Arrays.binarySearch(breaks, i) < 0;
    }

    /** {file, ms} of the first word at or after the position; null after the last, or if it is not known yet. */
    long[] timeOf(Position p) {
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
