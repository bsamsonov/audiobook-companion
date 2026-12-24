package io.github.bsamsonov.audiobookcompanion;

import java.util.Arrays;

public final class WayBackTest {
    private static void eq(Object want, Object is) {
        if (!want.equals(is)) throw new AssertionError("want " + want + ", is " + is);
    }

    private static long[] at(long file, long ms) { return new long[]{file, ms}; }

    private static void same(long[] want, long[] is) {
        if (!Arrays.equals(want, is)) throw new AssertionError("want " + Arrays.toString(want) + ", is " + Arrays.toString(is));
    }

    public static void main(String[] args) {
        WayBack w = new WayBack();
        eq(false, w.offered(0));
        same(null, w.take());

        // Ten seconds, not more: the button lies over the text
        w.jumped(at(2, 5000), at(3, 0), 1000);
        eq(true, w.offered(1000));
        eq(true, w.offered(10_999));
        eq(false, w.offered(11_000));
        same(null, w.take());

        // In the same file only a jump further than a minute, forward or back
        w.jumped(at(2, 100_000), at(2, 160_000), 0);
        eq(false, w.offered(0));
        w.jumped(at(2, 100_000), at(2, 160_001), 0);
        eq(true, w.offered(0));
        w.forget();
        eq(false, w.offered(0));
        w.jumped(at(2, 100_000), at(2, 39_999), 0);
        eq(true, w.offered(0));

        // Taken once
        same(at(2, 100_000), w.take());
        eq(false, w.offered(0));
        same(null, w.take());

        // A short jump after a long one: still back to the first place, for the time that is left
        w.jumped(at(1, 7000), at(5, 0), 0);
        w.jumped(at(5, 0), at(5, 20_000), 6000);
        eq(true, w.offered(9999));
        same(at(1, 7000), w.take());
        w.jumped(at(1, 7000), at(5, 0), 0);
        w.jumped(at(5, 0), at(5, 20_000), 6000);
        eq(false, w.offered(10_000));

        // Another long one: the time begins again, back to where it was made
        w.jumped(at(1, 7000), at(5, 0), 0);
        w.jumped(at(5, 3000), at(6, 0), 8000);
        eq(true, w.offered(17_999));
        same(at(5, 3000), w.take());
        System.out.println("WayBackTest: OK");
    }
}
