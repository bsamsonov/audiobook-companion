package io.github.bsamsonov.listenreadahead;

import io.github.bsamsonov.listenreadheard.Listened;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Files whose sound could not be read. A failure may pass by itself, or be a damaged place on which the decoder gives up: the
 * place is tried once more, then the sound a little further. A file is given up only when nothing of this helps, and until the
 * reader chooses another place.
 * <p>
 * The sound passed over is not listened to, so the map and the words know nothing of it. It is kept in mind here, and whoever
 * looks for the next place goes round it, or the sound after it would be heard again and again.
 */
public final class Troubles {
    /** How far from the place of the failure listening begins after the first failure there, the second and so on. */
    private static final long[] SKIP_MS = {0, 500, 2000, 10_000, 30_000};
    /** After so much sound without a failure the next one is another trouble. */
    private static final long PROGRESS_MS = 10_000;
    private static final long NEAR_MS = 1000;

    /**
     * ms: where it failed; moves: the number of Plays and jumps at that time; passed: sound was read after it, then moves are
     * those of the reading.
     */
    private record Trouble(long ms, int count, int moves, String why, boolean passed) {
        long skip() { return count <= SKIP_MS.length ? SKIP_MS[count - 1] : 0; }
        boolean last() { return count > SKIP_MS.length; }
    }

    /** The sound [from, to) of a file, passed over for these moves. */
    private record Skip(long from, long to, int moves) {}

    private final Map<Integer, Trouble> files = new ConcurrentHashMap<>();
    /** The lists are never changed, only replaced. */
    private final Map<Integer, List<Skip>> skips = new ConcurrentHashMap<>();

    public void failed(int file, long ms, int moves, String why) {
        Trouble t = files.get(file);
        boolean again = t != null && !((t.last() || t.passed) && t.moves != moves)
                && ms >= t.ms - NEAR_MS && ms <= t.ms + t.skip() + PROGRESS_MS;
        files.put(file, new Trouble(ms, again ? Math.min(t.count, SKIP_MS.length) + 1 : 1, moves, why, false));
    }

    /** Nothing is left to try after the damaged place: it is not listened to, but not again until another place is chosen. */
    void giveUp(int file) {
        files.computeIfPresent(file, (f, t) -> new Trouble(t.ms, SKIP_MS.length + 1, t.moves, t.why, false));
    }

    /**
     * Where to begin instead of this place. Once sound was read after the damaged place, the place itself: it is after what was
     * passed over, or that is tried again because the reader has chosen another place.
     */
    long start(int file, long ms) {
        Trouble t = files.get(file);
        return t == null || t.passed || ms < t.ms - NEAR_MS || ms > t.ms + t.skip() ? ms : Math.max(ms, t.ms + t.skip());
    }

    /** Sound was read after [from, to), which was passed over. A frame before the place is not passing over. */
    void skipped(int file, long from, long to, int moves) {
        if (to - from <= Listened.JOIN_MS) return;
        skips.compute(file, (f, old) -> {
            List<Skip> list = new ArrayList<>();
            if (old != null) for (Skip s : old) if (s.moves == moves) list.add(s);
            list.add(new Skip(from, to, moves));
            return List.copyOf(list);
        });
        files.computeIfPresent(file, (f, t) -> t.last() ? t : new Trouble(t.ms, t.count, moves, t.why, true));
    }

    /** The same, but the sound from {@code to} on was known before: a failure after that is another trouble. */
    void reached(int file, long from, long to, int moves) {
        skipped(file, from, to, moves);
        files.remove(file);
    }

    /** No sound came from beyond the damaged place. known: where the sound known already begins, if that is why; -1: it is not. */
    void nothingRead(int file, long from, long known, int moves) {
        if (known - from > Listened.JOIN_MS) reached(file, from, known, moves);
        else giveUp(file);
    }

    /** This place, or the first one after it that is neither listened to nor passed over; null if there is none. */
    public Listened.Point past(Listened<?> sound, Listened.Point p, int moves) {
        while (p != null) {
            long end = -1;
            for (Skip s : skips.getOrDefault(p.file(), List.of())) {
                if (s.moves == moves && p.ms() >= s.from - Listened.JOIN_MS && p.ms() < s.to) end = Math.max(end, s.to);
            }
            if (end < 0) break;
            p = sound.missing(p.file(), end);
        }
        return p;
    }

    /** {@link Listened#missing}, without what was passed over. */
    Listened.Point missing(Listened<?> sound, int file, long ms, int moves) {
        return past(sound, sound.missing(file, ms), moves);
    }

    /** {@link Listened#covers}: what was passed over is not to be listened to either. */
    boolean covers(Listened<?> sound, int file, long ms, int moves) {
        Listened.Point p = missing(sound, file, ms, moves);
        return p == null || p.file() > file || p.ms() > ms;
    }

    /** Where the next sound passed over begins, after this place. */
    long nextSkip(int file, long ms, int moves) {
        long next = Long.MAX_VALUE;
        for (Skip s : skips.getOrDefault(file, List.of())) if (s.moves == moves && s.from > ms) next = Math.min(next, s.from);
        return next;
    }

    /** A place a little before {@code upTo} to begin at, moved out of what was passed over up to there. */
    Listened.Point after(Listened.Point from, Listened.Point upTo, int moves) {
        long ms = from.ms();
        for (Skip s : skips.getOrDefault(from.file(), List.of())) {
            if (s.moves == moves && s.to <= upTo.ms()) ms = Math.max(ms, s.to);
        }
        return new Listened.Point(from.file(), ms);
    }

    public boolean gaveUp(int file, int moves) {
        Trouble t = files.get(file);
        return t != null && t.last() && t.moves == moves;
    }

    /** What happened in the file last; null if nothing did. */
    String why(int file) {
        Trouble t = files.get(file);
        return t == null ? null : t.why;
    }
}
