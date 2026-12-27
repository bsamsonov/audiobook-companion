package io.github.bsamsonov.listenreadheard;

import java.util.Arrays;
import java.util.function.IntPredicate;
import java.util.function.UnaryOperator;

/**
 * Where to listen next for the starts of the chapters that are not found yet: those after the voice first, then back from it.
 * Every chapter gets a few probes, and a few more when its neighbours are known. Not thread-safe.
 */
public final class ChapterSearch {
    /** word: the first one of the chapter. */
    public record Target(int word, Listened.Point from) {}

    /** Probes of one chapter in the first round and in both. */
    private static final int[] ROUNDS = {3, 6};
    /** In place of the number of probes: found, or nowhere left to look. */
    private static final int DONE = Integer.MAX_VALUE;
    /** A chapter often begins with a file: so near to the start of one, the start is likelier. */
    private static final long FILE_START_MS = 120_000;
    /** A word so near after the voice tells where it is. */
    private static final long SOON_MS = 60_000;
    /** So many probes without a word of the text for each chapter between the same words found tell that they are not read aloud. */
    private static final int HOPELESS = 3;
    /** So many pieces in a row without a word of the text, and a probe is over. */
    public static final int PROBE_PIECES = 3;
    private static final long PROBE_MS = 60_000;
    /** The word is further than a probe can reach: the next guess will be nearer. */
    private static final int WALK_WORDS = 150;
    /**
     * Where in the text to listen while not a word of it is found, in sixteenths of it. Not near its start: there the sound may
     * tell about the recording and the text about the publisher.
     */
    private static final int[] FIRST = {8, 4, 12, 6, 10};
    /** So much listened to at such a place is a try of it; less is left by a probe that was broken off. */
    private static final long TRIED_MS = 15_000;

    private final LiveMap live;
    private final int[] words, probes;
    private boolean begun;
    /** {@link LiveMap#givenUp} when it was looked at last. */
    private int givenUp;
    /** Where to listen for each place of {@link #FIRST}, as it was given last for {@link #firstMoves}. */
    private final Listened.Point[] given = new Listened.Point[FIRST.length];
    private int firstMoves = -1;

    /** words: the first one of every chapter, in the order of the text, each once. */
    public ChapterSearch(LiveMap live, int[] words) {
        this.live = live;
        this.words = words.clone();
        probes = new int[words.length];
    }

    /**
     * The next probe for a voice at this place, null if there is none. It counts from the moment it is given, whatever comes of
     * it: a probe that leaves no trace in the map is not repeated for ever. broken: files not to listen to. Reads no files.
     */
    Target next(int file, long ms, IntPredicate broken) {
        return next(file, ms, broken, p -> p);
    }

    /** past: the place itself, or the first one after it where listening makes sense, null if there is none. */
    public Target next(int file, long ms, IntPredicate broken, UnaryOperator<Listened.Point> past) {
        SyncMap map = live.snapshot();
        if (map.size() == 0) return null;   // the text and the sound may not belong together
        if (!begun) {
            begun = true;
            hopeless();
        }
        if (live.givenUp() != givenUp) {   // looked for beside words that were found in a wrong place
            givenUp = live.givenUp();
            Arrays.fill(probes, 0);
        }
        Position voice = map.at(file, ms);
        if (voice == null) voice = soon(map, file, ms);
        int ahead = 0;
        if (voice != null) {
            int at = Arrays.binarySearch(words, live.book().indexFrom(voice.block, voice.offset));
            ahead = at < 0 ? -1 - at : at + 1;
        }
        for (int limit : ROUNDS) {
            for (int k = 0; k < words.length; k++) {
                int i = ahead + k < words.length ? ahead + k : words.length - 1 - k;
                if (probes[i] >= limit) continue;
                // Neither changes once it is so, unless words are given up: later the map only knows more
                Listened.Point from = live.timeOf(words[i]) != null ? null : live.guess(words[i], live::duration, past);
                if (from == null) {
                    // Nothing but what was passed over is left: it may be tried another time
                    if (live.timeOf(words[i]) != null || live.guess(words[i], live::duration) == null) probes[i] = DONE;
                    continue;
                }
                from = fileStart(words[i], from, broken, past);
                if (broken.test(from.file())) continue;
                probes[i]++;
                return new Target(words[i], from);
            }
        }
        return null;
    }

    /**
     * While not a word of the text is found for certain: the next place to look for any; null if all are listened to, now or when the book
     * was open before. After it {@link #next} knows what to go by. A probe broken off early is given again from where it stopped;
     * one that left no trace, its sound could not be read, only for other moves ({@code PlayerPlace#moves}), as everywhere.
     * Reads no files.
     */
    Target first(int moves, IntPredicate broken) {
        return first(moves, broken, p -> p);
    }

    /** past: as in {@link #next}. */
    public Target first(int moves, IntPredicate broken, UnaryOperator<Listened.Point> past) {
        if (live.tells()) return null;
        if (moves != firstMoves) Arrays.fill(given, null);
        firstMoves = moves;
        for (int i = 0; i < FIRST.length; i++) {
            int word = (int) ((long) live.book().size() * FIRST[i] / 16);
            Listened.Point at = live.evenly(word, live::duration), from = past.apply(live.missing(at.file(), at.ms()));
            if (broken.test(at.file()) || from == null || from.file() != at.file() || from.ms() - at.ms() >= TRIED_MS) continue;
            if (from.equals(given[i])) continue;   // it left no trace
            given[i] = from;
            begun = true;   // nobody has looked for the chapters yet: what is empty around them tells nothing
            return new Target(word, from);
        }
        // With words in doubt the chapters were looked for when the book was open before; without a word there was nothing to go by
        if (live.snapshot().size() == 0) begun = true;
        return null;
    }

    /** The first word found, if the voice is just before it: at the title of a chapter, which is not in the map. */
    private static Position soon(SyncMap map, int file, long ms) {
        Position first = map.next(file, ms);
        long[] time = first == null ? null : map.timeInBlock(first);
        return time != null && time[0] == file && time[1] - ms < SOON_MS ? first : null;
    }

    /** Chapters looked for enough when the book was open before. */
    private void hopeless() {
        for (int i = 0, end; i < words.length; i = end) {
            int before = live.foundBefore(words[i]), lost = 0;
            for (end = i; end < words.length && live.foundBefore(words[end]) == before; end++) {
                if (live.timeOf(words[end]) == null) lost++;
            }
            // Fewer: the search was cut short, and nobody has looked for some of them
            for (int k = i; k < end; k++) if (live.emptyAround(words[k]) >= HOPELESS * Math.max(1, lost)) probes[k] = DONE;
        }
    }

    /** The nearest start of a file not listened to yet, if the place is near to one; else the place itself. */
    private Listened.Point fileStart(int word, Listened.Point place, IntPredicate broken,
            UnaryOperator<Listened.Point> past) {
        Listened.Point best = place;
        long nearest = FILE_START_MS, at = place.ms();
        for (int f = 0; f < place.file(); f++) {
            if (live.duration(f) <= 0) return place;
            at += live.duration(f);
        }
        long start = 0;
        for (int f = 0; f < live.files(); f++) {
            Listened.Point p = new Listened.Point(f, 0);
            long far = Math.abs(start - at);
            // Not a start on the other side of a word found: the chapter cannot be there
            if (far < nearest && !broken.test(f) && p.equals(past.apply(live.missing(f, 0))) && live.fits(word, p)) {
                nearest = far;
                best = p;
            }
            if (live.duration(f) <= 0) break;
            start += live.duration(f);
        }
        return best;
    }

    /** Whether the probe has told all it can. last: the last word found in it, -1 if none; lost: pieces without a word of the text. */
    public static boolean over(int word, int last, int lost, long heardMs) {
        return last >= word || last >= 0 && word - last > WALK_WORDS || lost >= PROBE_PIECES || heardMs >= PROBE_MS;
    }
}
