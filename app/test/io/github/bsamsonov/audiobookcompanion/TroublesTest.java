package io.github.bsamsonov.audiobookcompanion;

public final class TroublesTest {
    private static void eq(Object want, Object is) {
        if (!want.equals(is)) throw new AssertionError("want " + want + ", is " + is);
    }

    public static void main(String[] args) {
        Troubles t = new Troubles();
        eq(5000L, t.start(3, 5000));
        eq(false, t.gaveUp(3, 1));

        // The same place once more, then further and further, then no more
        long[] starts = {5000, 5500, 7000, 15_000, 35_000};
        for (long start : starts) {
            t.failed(3, 5000, 1, "bad");
            eq(false, t.gaveUp(3, 1));
            eq(start, t.start(3, 5000));
            eq(1000L, t.start(3, 1000));
            eq(60_000L, t.start(3, 60_000));
        }
        t.failed(3, 5000, 1, "worse");
        eq(true, t.gaveUp(3, 1));
        eq("worse", t.why(3));
        eq(false, t.gaveUp(2, 1));
        // Another place chosen: all from the start
        eq(false, t.gaveUp(3, 2));
        eq(5000L, t.start(3, 5000));
        t.failed(3, 5000, 2, "bad");
        eq(false, t.gaveUp(3, 2));
        eq(5000L, t.start(3, 5000));
        t.failed(3, 5000, 2, "bad");
        eq(5500L, t.start(3, 5000));

        // Damage goes on a little further: still the same trouble; much later it is a new one
        t.failed(3, 7000, 2, "bad");
        eq(9000L, t.start(3, 7000));
        t.failed(3, 90_000, 2, "bad");
        eq(90_000L, t.start(3, 90_000));

        // Nothing left after the place: given up at once, for the place chosen then
        t.giveUp(3);
        eq(true, t.gaveUp(3, 2));
        eq(false, t.gaveUp(3, 3));
        eq("bad", t.why(3));
        t.giveUp(5);
        eq(false, t.gaveUp(5, 2));
        System.out.println("TroublesTest: OK");
    }
}
