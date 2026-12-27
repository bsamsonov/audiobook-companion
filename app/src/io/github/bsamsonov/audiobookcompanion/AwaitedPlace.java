package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Position;

import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * The place in the text the voice was sent to, until its first word is heard: the text waits there and not at the last word
 * before it. Main thread only.
 */
final class AwaitedPlace {
    private Position goal;
    private int jumps;
    private boolean arrived;

    /** @param goal null: nobody knows it; jumps: {@link ReadAlongPlayer#jumps} after the voice was sent */
    void send(Position goal, int jumps) {
        this.goal = goal;
        this.jumps = jumps;
        arrived = false;   // that was another wait
    }

    void forget() { send(null, 0); }

    /** The text is made anew: the same place has another number in it. */
    void move(UnaryOperator<Position> to) {
        if (goal != null) goal = to.apply(goal);
    }

    /**
     * The place, or null when the voice has come there or was sent elsewhere.
     *
     * @param stands false while the player is on the way: it tells the time asked for already, but may land a little before it
     * @param heard  the last word heard where the voice is; may give null
     */
    Position get(int jumps, boolean stands, Supplier<Position> heard) {
        if (goal == null) return null;
        boolean over = jumps != this.jumps;
        if (!over && stands) {
            Position p = heard.get();
            over = p != null && p.compareTo(goal) >= 0;
        }
        if (over) {
            goal = null;
            arrived = true;
        }
        return goal;
    }

    /** For once: the wait has ended, and the voice may be at a place far below the one shown. */
    boolean arrived() {
        boolean now = arrived;
        arrived = false;
        return now;
    }
}
