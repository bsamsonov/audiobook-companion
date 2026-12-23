package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the words heard in one stretch of audio in the book, piece by piece, as they are recognised.
 * <p>
 * The first piece is looked for near the expected place, then in the whole book; the next ones follow on from the last place
 * found, and are looked for in the whole book again when they do not. Inside a window,
 * 4-word sequences that occur once anchor the text, the words between two anchors are matched by their longest common runs.
 * What follows the last anchor is matched anew together with the next piece, so the last few marks may still change.
 */
final class MapRun {
    private static final int N = BookWords.N;
    /** Votes for one place that are enough to believe it: as many anchors in a row are 6 words that occur together once. */
    private static final int VOTES = 3;
    /** Words the reader or the recogniser may add or lose between two anchors that still belong together. */
    private static final int DRIFT = 12;
    /** Words not found yet that are kept to be matched with the next piece. */
    private static final int PENDING = 200;

    private final BookWords book;
    /** The words must be in this part of the book: the rest is known to be heard before or after. */
    private final int low, high;
    /** The next word expected; -1 when the place is not known. */
    private int next;
    /** Heard words after the last anchor. */
    private final HeardWords pending = new HeardWords();
    private long[] times = new long[256];
    private int[] places = new int[256];
    private int size, settled;

    /** expected: the word that should come first, or -1. */
    MapRun(BookWords book, int low, int high, int expected) {
        this.book = book;
        this.low = Math.max(0, low);
        this.high = Math.min(book.size(), high);
        this.next = expected;
    }

    /** Number of words found so far. */
    int size() { return size; }
    /** The first so many marks will not change any more. */
    int settled() { return settled; }
    long time(int i) { return times[i]; }
    /** The number of the word in the book. */
    int place(int i) { return places[i]; }

    /** Adds the words of the next piece; returns whether any of them were found. */
    boolean add(HeardWords piece) {
        pending.addAll(piece);
        int old = pending.size - piece.size;
        if (next >= 0 && match(next, Math.min(high, next + 2 * pending.size + 60), false, old, piece.size)) return true;
        // Lost, or the first piece: the whole book
        int[] found = locate();
        if (found != null && match(found[0], found[1], true, old, piece.size)) return true;
        if (pending.size > PENDING) pending.removeFirst(pending.size - PENDING);
        return false;
    }

    /** {from, to} of the part of the book where most of the unique sequences of the pending words are; null if too few. */
    private int[] locate() {
        int min = settled > 0 ? places[settled - 1] + 1 : low;   // the reader does not go back
        List<int[]> votes = new ArrayList<>();
        for (int i = 0; i + N <= pending.size; i++) {
            int j = book.only(pending.ids, i);
            if (j >= min && j + N <= high) votes.add(new int[]{j - i, i, j});
        }
        votes.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
        int best = 0, bestStart = 0;
        for (int start = 0, end = 0; start < votes.size(); start++) {
            while (end < votes.size() && votes.get(end)[0] - votes.get(start)[0] <= DRIFT) end++;
            // The later place wins a draw: it is nearer to what comes next
            if (end - start >= best) {
                best = end - start;
                bestStart = start;
            }
        }
        if (best < VOTES) return null;
        int from = Integer.MAX_VALUE, to = 0;
        for (int[] vote : votes.subList(bestStart, bestStart + best)) {
            from = Math.min(from, vote[2] - 2 * vote[1] - 10);
            to = Math.max(to, vote[2] + 2 * (pending.size - vote[1]) + 10);
        }
        return new int[]{Math.max(min, from), Math.min(high, to)};
    }

    /** Matches the pending words with book words from..to; false (and nothing changed) if too few of the new ones fit. */
    private boolean match(int from, int to, boolean first, int old, int added) {
        int[] heard = pending.ids;
        int count = pending.size;
        List<int[]> chain = anchors(heard, count, from, to, first);
        List<int[]> pairs = new ArrayList<>();
        int lastI = 0, lastJ = from;
        int settledPairs = 0, anchorI = 0, anchorJ = -1;
        for (int k = 0; k <= chain.size(); k++) {
            boolean end = k == chain.size(), start = first && lastI == 0;
            int i = end ? count : chain.get(k)[0], j = end ? to : chain.get(k)[1];
            if (i < lastI || j < lastJ) continue;   // overlaps the previous anchor
            int a = lastJ;
            if (start && !end) a = Math.max(a, j - 2 * (i - lastI) - 10);
            if (end) j = Math.min(j, lastJ + 2 * (i - lastI) + 10);
            boolean small = i - lastI <= 10 && j - a <= 10 && !start && !end;
            common(heard, lastI, i, a, j, small ? 1 : 2, pairs);
            if (end) break;
            for (int n = 0; n < N; n++) pairs.add(new int[]{i + n, j + n});
            lastI = i + N;
            lastJ = j + N;
            settledPairs = pairs.size();
            anchorI = lastI;
            anchorJ = lastJ;
        }
        int fresh = 0;
        for (int[] pair : pairs) if (pair[0] >= old) fresh++;
        // A few common words fit anywhere; a short piece may well have no anchor of its own
        if (added >= 8 ? fresh * 4 < added || anchorJ < 0 && fresh * 2 < added : first && anchorJ < 0) return false;
        // A short piece with nothing new: what is found stays, unless an old sequence has become unique and none of it is lost
        if (fresh == 0 && (anchorJ < 0 || settled + pairs.size() < size)) return true;
        size = settled;   // the words after the last anchor are among the pending ones and matched anew
        for (int[] pair : pairs) put(pending.times[pair[0]], pair[1]);
        if (anchorJ >= 0) {
            settled += settledPairs;
            next = anchorJ;
            pending.removeFirst(anchorI);
        }
        return true;
    }

    private void put(long ms, int place) {
        if (size == times.length) {
            times = Arrays.copyOf(times, size * 2);
            places = Arrays.copyOf(places, size * 2);
        }
        times[size] = ms;
        places[size++] = place;
    }

    /** The longest chain of sequences that occur once in from..to, going forward in both; without the ones that stand alone. */
    private List<int[]> anchors(int[] heard, int count, int from, int to, boolean first) {
        Map<Long, Integer> where = new HashMap<>();
        for (int j = from; j + N <= to; j++) {
            Integer before = where.put(key(j), j);
            if (before != null) where.put(key(j), -1);
        }
        List<int[]> pairs = new ArrayList<>();
        for (int i = 0; i + N <= count; i++) {
            if (heard[i] < 0 || heard[i + 1] < 0 || heard[i + 2] < 0 || heard[i + 3] < 0) continue;
            Integer j = where.get(key(heard[i], heard[i + 1], heard[i + 2], heard[i + 3]));
            if (j != null && j >= 0) pairs.add(new int[]{i, j});
        }
        int[] tails = new int[pairs.size()], previous = new int[pairs.size()];
        int length = 0;
        for (int k = 0; k < pairs.size(); k++) {
            int lo = 0, hi = length;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (pairs.get(tails[mid])[1] < pairs.get(k)[1]) lo = mid + 1;
                else hi = mid;
            }
            previous[k] = lo > 0 ? tails[lo - 1] : -1;
            tails[lo] = k;
            if (lo == length) length++;
        }
        int[][] chain = new int[length][];
        for (int k = length > 0 ? tails[length - 1] : -1, n = length - 1; k >= 0; k = previous[k]) chain[n--] = pairs.get(k);
        // A phrase that happens to occur further on would throw the rest of the piece away
        List<int[]> kept = new ArrayList<>();
        for (int k = 0; k < length; k++) {
            boolean near = k > 0 ? near(chain[k - 1], chain[k]) : !first && near(new int[]{0, from}, chain[k]);
            if (near || k + 1 < length && near(chain[k], chain[k + 1])) kept.add(chain[k]);
        }
        return kept;
    }

    private static boolean near(int[] a, int[] b) {
        return Math.abs((b[1] - a[1]) - (b[0] - a[0])) <= DRIFT;
    }

    private long key(int j) {
        return key(book.word(j), book.word(j + 1), book.word(j + 2), book.word(j + 3));
    }

    private static long key(long a, long b, long c, long d) {
        return ((a * 0x9E3779B97F4A7C15L ^ b) * 0xC2B2AE3D27D4EB4FL ^ c) * 0x165667B19E3779F9L ^ d;
    }

    /** Adds the pairs of the longest common run of heard a..b and book c..d of at least so many words, and of what is left on both sides. */
    private void common(int[] heard, int a, int b, int c, int d, int least, List<int[]> pairs) {
        if (a >= b || c >= d) return;
        int best = 0, bestI = 0, bestJ = 0;
        int[] runs = new int[d - c + 1];
        for (int i = a; i < b; i++) {
            for (int j = d - 1; j >= c; j--) {
                int run = heard[i] >= 0 && heard[i] == book.word(j) ? runs[j - c] + 1 : 0;
                runs[j - c + 1] = run;
                if (run > best || run == best && run > 0 && i - run + 1 == bestI && j - run + 1 < bestJ) {
                    best = run;
                    bestI = i - run + 1;
                    bestJ = j - run + 1;
                }
            }
        }
        if (best < least) return;
        common(heard, a, bestI, c, bestJ, least, pairs);
        for (int k = 0; k < best; k++) pairs.add(new int[]{bestI + k, bestJ + k});
        common(heard, bestI + best, b, bestJ + best, d, least, pairs);
    }
}
