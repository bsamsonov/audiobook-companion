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
 * <p>
 * The voice may say something that is not in the book, or leave a part of it out. So between two anchors far from each other, and
 * before the first and after the last one, only the words close to what is found already are matched: among many words some pairs
 * always fit by chance.
 * <p>
 * What is found may be a quotation, as in an introduction, and the book begins after it. So a voice that is lost is also followed
 * from any other place of the book. When many more words are found there than contradict it, those are given up.
 */
final class MapRun {
    private static final int N = BookWords.N;
    /** Votes for one place that are enough to believe it: as many anchors in a row are 6 words that occur together once. */
    private static final int VOTES = 3;
    /** Words the reader or the recogniser may add or lose between two anchors that still belong together. */
    private static final int DRIFT = 12;
    /** Beside an anchor the next words found are at most so many words away, in the sound and in the book. */
    private static final int REACH = 12;
    /** A piece of fewer words may have none that can be found. */
    private static final int FEW = 8;
    /** Words not found yet that are kept to be matched with the next piece. */
    private static final int PENDING = 200;
    /** Another place is believed when so many words are found there, and so many times more than are given up for it. */
    private static final int ENOUGH = 30, OUTWEIGHS = 2;
    /** Words of other stretches are given up only for a longer text than a quotation: they may be short samples of many chapters. */
    static final int ENOUGH_FOR_OTHERS = 200;
    /** A quotation may be followed by others, each from an earlier place: so many are followed at a time. */
    private static final int PLACES = 16;

    /** The words found in the sound around this stretch. */
    interface Others {
        /** How many of them, found for certain, cannot be right if the stretch has the words of the book from first to last. */
        int against(int first, int last);
        /** How many more there are that may be wrong themselves: they need not be outweighed so much. */
        int doubtful(int first, int last);
        /** As the first one, without the words that are among these places, in order. */
        int against(int first, int last, int[] places, int size);
        /** The first word heard after the stretch that comes after this one in the book; the size of the book if there is none. */
        int after(int last);
        /** Gives up those that cannot be right. */
        void giveUp(int first, int last);
    }

    private static final Others NONE = new Others() {
        @Override public int against(int first, int last) { return 0; }
        @Override public int doubtful(int first, int last) { return 0; }
        @Override public int against(int first, int last, int[] places, int size) { return 0; }
        @Override public int after(int last) { return Integer.MAX_VALUE; }
        @Override public void giveUp(int first, int last) {}
    };

    private final BookWords book;
    /** The words must be in this part of the book: the rest is known to be heard before or after. */
    private final int low;
    private int high;
    private final Others others;
    /** So many places may be followed at a time, with this one. */
    private final int follow;
    /** The voice followed from another place since it was lost here; null if it is not lost. */
    private MapRun other;
    /** The number of words found here when it was lost. */
    private int lostAt;
    /** The other place will be believed when enough words are found there. */
    private boolean waiting;
    private boolean moved;
    /** The next word expected; -1 when the place is not known. */
    private int next;
    /** Heard words after the last anchor. */
    private final HeardWords pending = new HeardWords();
    private long[] times = new long[256];
    private int[] places = new int[256];
    private int size, settled;
    /** So many of the pending words are up to the last one found, which may still change. */
    private int tail;

    /** expected: the word that should come first, or -1. */
    MapRun(BookWords book, int low, int high, int expected) {
        this(book, low, high, expected, NONE);
    }

    MapRun(BookWords book, int low, int high, int expected, Others others) {
        this(book, low, high, expected, others, PLACES);
    }

    private MapRun(BookWords book, int low, int high, int expected, Others others, int follow) {
        this.others = others;
        this.follow = follow;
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
    /** Whether the voice is followed from another place too. */
    boolean lost() { return other != null; }
    /** Whether a place believed before was given up: then words of the other stretches may contradict those found here. */
    boolean moved() { return moved; }
    /** Gives up the words of the other stretches that contradict those found here. */
    void giveUpOthers() { if (moved) others.giveUp(places[0], places[size - 1]); }

    /** Adds the words of the next piece; returns false if they are not in the book. A few words or silence after a place found tell nothing: true. */
    boolean add(HeardWords piece) {
        boolean found = find(piece);
        if (other != null) {
            other.add(piece);
        } else if (!found && piece.size > 0 && follow > 1 && (size > 0 || low > 0 || high < book.size())) {
            lostAt = size;
            other = new MapRun(book, 0, book.size(), -1, NONE, follow - 1);
            HeardWords rest = new HeardWords();
            rest.addAll(pending);
            rest.removeFirst(tail);
            other.add(rest);
        }
        if (other != null && (move() || found && back())) other = null;
        return found || next >= 0 && piece.size < FEW;
    }

    /** Whether the voice need not be followed from the other place any more. */
    private boolean back() {
        if (size - lostAt >= other.size) return true;
        // Both have come to the same word, and nothing keeps this one from going on
        return other.size > 0 && times[size - 1] == other.times[other.size - 1] && places[size - 1] == other.places[other.size - 1]
                && high - places[size - 1] > DRIFT && !waiting;
    }

    /**
     * Goes over to the other place if it outweighs all that contradicts it. Both may come to the same place: from the first word
     * they share on both are right, and only the words before it, and those one of them has after the other stopped, tell which is.
     */
    private boolean move() {
        waiting = false;
        if (other.size < ENOUGH) return false;
        int first = other.places[0], last = other.places[other.size - 1], keep = 0;
        while (keep < size && places[keep] < first && times[keep] < other.times[0]) keep++;
        int mine = size - keep, theirs = other.size;
        boolean earlier = false;
        for (int i = keep, j = 0; i < size && j < other.size;) {
            if (times[i] == other.times[j] && places[i] == other.places[j]) {
                long end = Math.min(times[size - 1], other.times[other.size - 1]);
                mine = i - keep + size - until(times, size, end);
                theirs = j + other.size - until(other.times, other.size, end);
                // Said again right after the words before it, the first few may only be made out better this time
                boolean again = keep > 0 && first - places[keep - 1] <= DRIFT;
                earlier = places[keep] - first > (again ? DRIFT : 0);
                break;
            }
            if (times[i] <= other.times[j]) i++;
            else j++;
        }
        int against = others.against(first, last);
        // No more words will tell which is right once both go on together. The one that has more before is, if it is not the same said again
        if (theirs < ENOUGH || theirs <= (earlier ? 1 : OUTWEIGHS) * mine + OUTWEIGHS * against + others.doubtful(first, last)) return false;
        if (against > 0 && theirs < ENOUGH_FOR_OTHERS) {
            // The words both share tell nothing against the others, unless those are heard here too
            if (2 * others.against(first, last, other.places, other.size) >= against) return false;
            waiting = other.size < ENOUGH_FOR_OTHERS;
            if (waiting) return false;
        }
        MapRun to = other;
        size = keep;
        for (int i = 0; i < to.size; i++) put(to.times[i], to.places[i]);
        settled = keep + to.settled;
        next = to.next;
        tail = to.tail;
        pending.size = 0;
        pending.addAll(to.pending);
        high = Math.min(book.size(), others.after(last));
        moved = true;
        return true;
    }

    /** So many of the times are not after this one. */
    private static int until(long[] times, int size, long ms) {
        int i = size;
        while (i > 0 && times[i - 1] > ms) i--;
        return i;
    }

    /** Looks for the words of the next piece; false if they are not found. */
    private boolean find(HeardWords piece) {
        pending.addAll(piece);
        int old = pending.size - piece.size;
        if (next >= 0 && match(next, Math.min(high, next + 2 * pending.size + 60), false, old, piece.size)) return true;
        // Lost, or the first piece: the whole book
        int[] found = locate();
        if (found != null && match(found[0], found[1], true, old, piece.size)) return true;
        if (pending.size > PENDING) {
            settle();   // what is found among the words that go would be lost with the next place
            if (pending.size > PENDING) pending.removeFirst(pending.size - PENDING);
        }
        return false;
    }

    /** The words found after the last anchor will not change any more. */
    private void settle() {
        if (size == settled) return;
        settled = size;
        next = places[size - 1] + 1;
        pending.removeFirst(tail);
        tail = 0;
    }

    /** {from, to} of the part of the book where most of the unique sequences of the pending words are; null if too few. */
    private int[] locate() {
        int min = size > 0 ? places[size - 1] + 1 : low;   // the reader does not go back
        List<int[]> votes = new ArrayList<>();
        for (int i = tail; i + N <= pending.size; i++) {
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
        List<int[]> pairs = new ArrayList<>();
        // At a new place what was found after the last anchor stays
        int kept = first ? size : settled;
        int[] last = {first ? tail : 0, from};
        List<int[]> chain = anchors(heard, last[0], count, from, to, first);
        boolean known = !first;   // the word before from is the last one found
        int settledPairs = 0, anchorI = 0, anchorJ = -1;
        for (int[] anchor : chain) {
            int i = anchor[0], j = anchor[1];
            if (i < last[0] || j < last[1]) continue;   // overlaps the previous anchor
            if (known && i - last[0] <= 2 * REACH && j - last[1] <= 2 * REACH) {
                common(heard, last[0], i, last[1], j, i - last[0] <= 10 && j - last[1] <= 10 ? 1 : 2, pairs);
            } else {
                int[] begin = known ? after(heard, last[0], i, last[1], j, pairs) : last;
                before(heard, begin[0], i, begin[1], j, pairs);
            }
            for (int n = 0; n < N; n++) pairs.add(new int[]{i + n, j + n});
            last = new int[]{i + N, j + N};
            known = true;
            settledPairs = pairs.size();
            anchorI = last[0];
            anchorJ = last[1];
        }
        boolean again = false;
        if (known) {
            last = after(heard, last[0], count, last[1], to, pairs);
            // The voice goes on after something else where it stopped
            for (int i = last[0]; i + 1 < count; i++) {
                int run = 0;
                while (i + run < count && last[1] + run < to && heard[i + run] == book.word(last[1] + run)) run++;
                if (run < 2 || i + run <= old) continue;   // too few, or known already and not enough
                after(heard, i, count, last[1], to, pairs);
                again = true;
                break;
            }
        }
        int fresh = 0;
        for (int[] pair : pairs) if (pair[0] >= old) fresh++;
        // A few common words fit anywhere; a long piece without an anchor, or a short one, needs more of them
        if (fresh * (added >= FEW && anchorJ >= 0 ? 4 : 2) < added || first && (anchorJ < 0 || fresh == 0)) return false;
        // Nothing new: what is found stays, unless one of its sequences has become unique and none of it is lost
        if (fresh == 0 && (anchorJ < 0 || pairs.get(pairs.size() - 1)[0] >= tail || kept + pairs.size() < size)) return false;
        settled = kept;
        size = kept;   // the words after the last anchor are among the pending ones and matched anew
        for (int[] pair : pairs) put(pending.times[pair[0]], pair[1]);
        if (anchorJ >= 0) {
            settled += settledPairs;
            next = anchorJ;
            pending.removeFirst(anchorI);
        }
        tail = pairs.isEmpty() ? 0 : Math.max(0, pairs.get(pairs.size() - 1)[0] + 1 - (anchorJ >= 0 ? anchorI : 0));
        if (again) settle();   // the other words before it would keep the next piece away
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
    private List<int[]> anchors(int[] heard, int start, int count, int from, int to, boolean first) {
        Map<Long, Integer> where = new HashMap<>();
        for (int j = from; j + N <= to; j++) {
            Integer before = where.put(key(j), j);
            if (before != null) where.put(key(j), -1);
        }
        List<int[]> pairs = new ArrayList<>();
        for (int i = start; i + N <= count; i++) {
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

    /** Adds the pairs that go on from heard a and book c, up to b and d; returns where they end. */
    private int[] after(int[] heard, int a, int b, int c, int d, List<int[]> pairs) {
        for (;;) {
            int found = pairs.size();
            common(heard, a, Math.min(b, a + REACH), c, Math.min(d, c + REACH), 2, pairs);
            if (pairs.size() == found) return new int[]{a, c};
            int[] last = pairs.get(pairs.size() - 1);
            a = last[0] + 1;
            c = last[1] + 1;
        }
    }

    /** Adds the pairs that lead up to heard b and book d, from a and c on. */
    private void before(int[] heard, int a, int b, int c, int d, List<int[]> pairs) {
        int at = pairs.size();
        for (;;) {
            List<int[]> found = new ArrayList<>();
            common(heard, Math.max(a, b - REACH), b, Math.max(c, d - REACH), d, 2, found);
            if (found.isEmpty()) return;
            pairs.addAll(at, found);
            b = found.get(0)[0];
            d = found.get(0)[1];
        }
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
