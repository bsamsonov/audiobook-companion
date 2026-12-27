package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadheard.SyncMap;

import java.util.function.Function;

/** The voice stopped by a word card: whether it plays on when the card closes, and from where. Main thread only. */
final class CardPause {
    /** Continue goes back to the sentence start no further than this: more is a gap in the map. */
    private static final long RESTART_MAX_MS = 60_000;

    private boolean resumes;
    private Stop stop;

    /** @param stop null: the card must not move the voice back */
    void opened(boolean resumes, Stop stop) {
        this.resumes = resumes;
        this.stop = stop;
    }

    /** Whether the voice plays on after the card. */
    boolean resumes() { return resumes; }

    void stayStopped() { resumes = false; }

    /** Somebody else decides from now on where the voice is and whether it plays. */
    void forget() { opened(false, null); }

    /** For once. */
    Stop takeStop() {
        Stop was = stop;
        stop = null;
        return was;
    }

    /** Where the voice stopped; moves: {@link ReadAlongPlayer#moves} then. */
    record Stop(int file, long ms, int moves) {
        /**
         * Whether the voice is still there. Played on or moved with the card open (headset, notification): the reader has already
         * chosen the place. A failed jump puts the place back without a move; the end may come just after the card opened.
         */
        boolean holds(int file, long ms, int moves, boolean ended) {
            return moves == this.moves && !ended && file == this.file && Math.abs(ms - this.ms) <= 1000;
        }

        /**
         * {file, ms} of the start of the sentence the voice stopped in; null if it is not known, too far back or the very place.
         *
         * @param sound what has been listened to, only for a map that is not complete
         * @param times when a place of the text is heard
         */
        long[] sentenceStart(SyncMap map, Sentences sentences, Listened<?> sound, Function<Position, long[]> times) {
            Position p = map.heardAt(file, ms);   // in a gap of the map nobody knows the sentence
            if (p == null || !map.complete() && !sound.follows(map.timeOf(p), file, ms)) return null;
            int s = sentences.indexOf(p);
            if (s < 0) return null;
            long[] start = Sentences.restart(new long[]{file, ms}, times.apply(sentences.start(s)), RESTART_MAX_MS);
            return start == null || start[1] == ms ? null : start;
        }
    }
}
