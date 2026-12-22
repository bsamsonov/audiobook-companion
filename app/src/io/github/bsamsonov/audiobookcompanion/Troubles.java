package io.github.bsamsonov.audiobookcompanion;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Files whose sound could not be read. A failure may pass by itself, or be a damaged place on which the decoder gives up: the
 * place is tried once more, then the sound a little further. A file is given up only when nothing of this helps, and until the
 * reader chooses another place.
 */
final class Troubles {
    /** How far from the place of the failure listening begins after the first failure there, the second and so on. */
    private static final long[] SKIP_MS = {0, 500, 2000, 10_000, 30_000};
    /** After so much sound without a failure the next one is another trouble. */
    private static final long PROGRESS_MS = 10_000;
    private static final long NEAR_MS = 1000;

    /** ms: where it failed; moves: {@link ReadAlongPlayer#moves} at that time. */
    private record Trouble(long ms, int count, int moves, String why) {
        long skip() { return count <= SKIP_MS.length ? SKIP_MS[count - 1] : 0; }
        boolean last() { return count > SKIP_MS.length; }
    }

    private final Map<Integer, Trouble> files = new ConcurrentHashMap<>();

    void failed(int file, long ms, int moves, String why) {
        Trouble t = files.get(file);
        boolean again = t != null && !(t.last() && t.moves != moves)
                && ms >= t.ms - NEAR_MS && ms <= t.ms + t.skip() + PROGRESS_MS;
        files.put(file, new Trouble(ms, again ? Math.min(t.count, SKIP_MS.length) + 1 : 1, moves, why));
    }

    /** Nothing is left to try after the damaged place: it is not listened to, but not again until another place is chosen. */
    void giveUp(int file) {
        files.computeIfPresent(file, (f, t) -> new Trouble(t.ms, SKIP_MS.length + 1, t.moves, t.why));
    }

    /** Where to begin instead of this place. */
    long start(int file, long ms) {
        Trouble t = files.get(file);
        return t == null || ms < t.ms - NEAR_MS || ms > t.ms + t.skip() ? ms : Math.max(ms, t.ms + t.skip());
    }

    boolean gaveUp(int file, int moves) {
        Trouble t = files.get(file);
        return t != null && t.last() && t.moves == moves;
    }

    /** What happened in the file last; null if nothing did. */
    String why(int file) {
        Trouble t = files.get(file);
        return t == null ? null : t.why;
    }
}
