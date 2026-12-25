package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Headphones unplugged while a chapter is looked for in the sound: the voice must not start from the loudspeaker. */
final class PlayWhenFoundTest {
    public static void main(String[] args) {
        PlayWhenFound w = new PlayWhenFound();
        eq(false, w.get(0));   // nothing asked for

        w.set(true, 3);
        eq(true, w.get(3));   // the book played before the search
        eq(true, w.take(3));   // found: it plays on
        eq(false, w.take(3));   // only once

        w.set(true, 3);
        eq(false, w.get(4));   // paused from outside during the search
        eq(false, w.take(4));   // found after the pause: it stays silent

        w.set(true, 3);
        w.set(w.get(4), 4);
        eq(false, w.get(4));   // another chapter chosen after the pause does not start it either

        w.set(!w.get(4), 4);
        eq(true, w.take(4));   // Play pressed on the screen after the pause counts again

        w.set(false, 5);
        eq(false, w.take(5));   // a paused book stays paused
        System.out.println("PlayWhenFoundTest: OK");
    }
}
