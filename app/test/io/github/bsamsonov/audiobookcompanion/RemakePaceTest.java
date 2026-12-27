package io.github.bsamsonov.audiobookcompanion;

import java.util.function.BooleanSupplier;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** How often the text made of the sound is made anew (TEXT-01). */
final class RemakePaceTest {
    private static final BooleanSupplier NEAR = () -> true, FAR = () -> false, NOT_ASKED = () -> { throw new AssertionError("asked in vain"); };

    public static void main(String[] args) {
        waits();
        onlyWhenGrown();
        slowOnes();
        anotherBook();
        System.out.println("RemakePaceTest: ok");
    }

    private static RemakePace made(long at, long took) {
        RemakePace p = new RemakePace();
        p.began();
        p.ended(at, took);
        p.grown();
        return p;
    }

    private static void waits() {
        RemakePace p = made(100_000, 0);
        eq(false, p.due(true, NOT_ASKED, 100_999));
        eq(true, p.due(true, NOT_ASKED, 101_000));   // the reader sees no text
        eq(false, p.due(false, NEAR, 104_999));
        eq(true, p.due(false, NEAR, 105_000));
        eq(false, p.due(false, FAR, 159_999));
        eq(true, p.due(false, FAR, 160_000));
    }

    private static void onlyWhenGrown() {
        RemakePace p = new RemakePace();
        eq(false, p.due(false, NOT_ASKED, 1_000_000));
        p.grown();
        eq(true, p.due(false, FAR, 1_000_000));
        p.began();
        p.grown();   // more is heard while it is made
        eq(false, p.due(false, NOT_ASKED, 2_000_000));   // one at a time
        p.ended(2_000_000, 0);
        eq(true, p.due(false, FAR, 2_060_000));
        p.began();
        p.ended(2_060_000, 0);
        eq(false, p.due(true, NOT_ASKED, 3_000_000));   // nothing new since
    }

    /** A long book on a slow phone. */
    private static void slowOnes() {
        RemakePace p = made(100_000, 700);
        eq(false, p.due(true, NOT_ASKED, 106_999));
        eq(true, p.due(true, NOT_ASKED, 107_000));
        eq(false, p.due(false, NEAR, 106_999));
        eq(true, p.due(false, NEAR, 107_000));
        eq(false, p.due(false, FAR, 107_000));
    }

    /** The long book before does not hold up the next one. */
    private static void anotherBook() {
        RemakePace p = made(100_000, 3000);
        p.forget();
        eq(true, p.due(true, NOT_ASKED, 101_000));
        p.began();
        p.forget();   // changed while the text is made
        p.grown();
        eq(false, p.due(true, NOT_ASKED, 102_000));
        p.dropped();
        eq(true, p.due(true, NOT_ASKED, 102_001));
    }
}
