package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Position;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The text waits at the place the voice was sent to (SEEK-05), and not at the word before it. */
final class AwaitedPlaceTest {
    private static final Position GOAL = new Position(5, 10), BEFORE = new Position(5, 9), AFTER = new Position(6, 0);

    public static void main(String[] args) {
        AwaitedPlace a = new AwaitedPlace();
        eq(null, a.get(0, true, () -> AFTER));
        eq(false, a.arrived());

        a.send(GOAL, 1);
        eq(GOAL, a.get(1, false, () -> AFTER));   // on the way it tells the time asked for already
        eq(GOAL, a.get(1, true, () -> BEFORE));   // landed a little before
        eq(GOAL, a.get(1, true, () -> null));   // no word is known there yet
        eq(false, a.arrived());
        eq(null, a.get(1, true, () -> GOAL));   // the word itself is enough
        eq(null, a.get(1, true, () -> BEFORE));   // once there, it does not wait again
        eq(true, a.arrived());
        eq(false, a.arrived());

        a.send(GOAL, 2);
        eq(null, a.get(3, false, () -> null));   // sent elsewhere before it came
        eq(true, a.arrived());

        a.send(GOAL, 4);
        a.move(p -> new Position(p.block + 2, p.offset));
        eq(new Position(7, 10), a.get(4, true, () -> AFTER));   // the text above has grown
        eq(null, a.get(4, true, () -> new Position(8, 0)));
        eq(true, a.arrived());

        a.send(GOAL, 5);
        a.forget();   // another book
        eq(null, a.get(5, true, () -> null));
        eq(false, a.arrived());

        a.send(null, 6);   // back to where the reader was: only the time is known
        a.move(p -> { throw new AssertionError(); });
        eq(null, a.get(6, true, () -> AFTER));
        eq(false, a.arrived());

        a.send(GOAL, 7);
        eq(null, a.get(7, true, () -> GOAL));
        a.send(GOAL, 8);   // before anyone asked about the arrival
        eq(false, a.arrived());
        eq(null, a.get(8, true, () -> GOAL));
        a.forget();
        eq(false, a.arrived());
        System.out.println("AwaitedPlaceTest: OK");
    }
}
