package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.PlayedSince;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class PlayedSinceTest {
    public static void main(String[] args) {
        PlayedSince l = new PlayedSince();
        eq(false, l.since(1, 5000));   // a jump is not listening
        l.started(1, 5000);
        eq(false, l.since(1, 5300));
        eq(true, l.since(1, 9000));
        eq(true, l.since(2, 5000));
        l.stopped(1, 9000);
        eq(true, l.since(1, 9000));
        // Until the writing is over
        int mark = l.mark();
        eq(true, l.since(1, 9000));
        l.written(mark);
        eq(false, l.since(1, 9000));

        // Played on while it was being written
        l.started(1, 9000);
        l.stopped(1, 20_000);
        mark = l.mark();
        l.started(1, 20_000);
        l.stopped(1, 30_000);
        l.written(mark);
        eq(true, l.since(1, 30_000));
        l.written(l.mark());

        // The file could not be played
        l.started(1, 30_000);
        l.stopped(1, 30_000);
        eq(false, l.since(1, 30_000));

        // Another book, and the writing of the one before is over only then
        l.started(1, 30_000);
        l.stopped(1, 40_000);
        mark = l.mark();
        l.reset();
        eq(false, l.since(0, 0));
        l.started(0, 0);
        l.stopped(0, 7000);
        l.written(mark);
        eq(true, l.since(0, 7000));
        System.out.println("PlayedSinceTest: OK");
    }
}
