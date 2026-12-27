package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.ChapterSearch;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardRun;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/**
 * REC-07: the sound passed over after a failure does not count as listened to, but is not tried again and again either:
 * it is kept in mind until the reader chooses another place.
 */
final class SkippedSoundTest {
    private static final int RATE = 1000;
    private static final long LENGTH = 60_000;
    private static final BookWords BOOK = new BookWords(List.of(
            "It was a bright cold day in April and the clocks were striking thirteen",
            "The hallway smelt of boiled cabbage and old rag mats at one end of it"));

    public static void main(String[] args) throws IOException {
        for (boolean text : new boolean[]{true, false}) {
            for (long skip : new long[]{500, 10_000}) skipped(text, skip);
            brokenAndJoined(text);
            frameBefore(text);
            adjacent(text);
            beforeNextStretch(text);
            upToNextStretch(text);
            endOfFile(text);
            saved(text);
            listeningEnds(text);
            afterTheSkip(text);
        }
        notConfirmed();
        wordsBeforeTheSkip();
        leadBack();
        chapters();
        beforeTheSkip();
        nothingRead();
        System.out.println("SkippedSoundTest: OK");
    }

    private static Listened<?> book(boolean text) {
        List<String> names = List.of("a.mp3", "b.mp3");
        long[] sizes = {10, 20};
        return text ? new LiveMap(BOOK, "Book", names, sizes) : new HeardText("Book", names, sizes);
    }

    private static boolean hear(HeardRun run, long at, long length, String words, long... times) {
        String[] tokens = words.isEmpty() ? new String[0] : words.split(" ");
        float[] seconds = new float[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            tokens[i] = " " + tokens[i];
            seconds[i] = (times.length == 1 ? times[0] + i * 200 : times[i]) / 1000f - at / 1000f;
        }
        return run.hear(at, tokens, seconds, new float[(int) (length * RATE / 1000)], RATE, at);
    }

    private static Listened.Point at(int file, long ms) { return new Listened.Point(file, ms); }

    /** The place is tried until the failures there take listening so far. */
    private static void fail(Troubles t, long ms, long skip, int moves) {
        for (int i = 0; i < 10 && t.start(0, ms) < ms + skip; i++) t.failed(0, ms, moves, "bad");
        eq(ms + skip, t.start(0, ms));
    }

    /** Sound from 0 to the damaged place, then from past it. */
    private static Listened<?> damaged(boolean text, Troubles t, long place, long skip) {
        Listened<?> sound = book(text);
        HeardRun run = new HeardRun(sound, 0, 0, -1);
        hear(run, 0, place, "It was a bright", 0);
        run.broken(place);
        fail(t, place, skip, 1);
        run = new HeardRun(sound, 0, place, t.start(0, place), -1);
        hear(run, place + skip, 3_000, "cold day in April", place + skip);
        t.skipped(0, place, place + skip, 1);
        return sound;
    }

    private static void skipped(boolean text, long skip) {
        Troubles t = new Troubles();
        Listened<?> sound = damaged(text, t, 5_000, skip);
        eq(false, sound.covers(0, 5_000));
        eq(false, sound.covers(0, 5_000 + skip - 100));
        eq(true, sound.covers(0, 5_000 + skip));
        eq(8_000L, sound.covered());
        eq(at(0, 5_000), sound.missing(0, 0));
        // The next place is after what was heard, not the one passed over
        eq(at(0, 8_000 + skip), t.missing(sound, 0, 0, 1));
        eq(at(0, 8_000 + skip), t.missing(sound, 0, 5_000 + skip / 2, 1));
        eq(true, t.covers(sound, 0, 5_000, 1));
        // Another place chosen: it is tried again, the place itself first, and the failures count anew
        eq(at(0, 5_000), t.missing(sound, 0, 0, 2));
        eq(false, t.covers(sound, 0, 5_000, 2));
        eq(5_000L, t.start(0, 5_000));
        t.failed(0, 5_000, 2, "bad");
        eq(5_000L, t.start(0, 5_000));
        t.failed(0, 5_000, 2, "bad");
        eq(5_500L, t.start(0, 5_000));
        eq(false, t.gaveUp(0, 2));
    }

    private static void brokenAndJoined(boolean text) {
        for (int end = 0; end < 3; end++) {
            Listened<?> sound = book(text);
            HeardRun run = new HeardRun(sound, 0, 5_000, 15_000, -1);
            hear(run, 15_000, 2_000, "It was a bright", 15_000);
            if (end == 0) run.broken(17_000);
            else if (end == 1) run.joined(18_000);
            else run.fileEnded(17_000, LENGTH);
            eq(at(0, 5_000), sound.missing(0, 5_000));
            eq(15_000L, HeardInsides.stretchStart(sound, 0));
        }
    }

    /** The frame before the place is not a skip. */
    private static void frameBefore(boolean text) {
        Listened<?> sound = book(text);
        HeardRun run = new HeardRun(sound, 0, 5_000, 5_000 + Listened.JOIN_MS, -1);
        hear(run, 5_040, 1_000, "It was a bright", 5_040);
        run.broken(6_040);
        eq(at(0, 6_040), sound.missing(0, 5_000));
        Troubles t = new Troubles();
        t.skipped(0, 5_000, 5_000 + Listened.JOIN_MS, 1);
        eq(at(0, 5_000), t.past(sound, at(0, 5_000), 1));
    }

    private static void adjacent(boolean text) {
        Listened<?> sound = book(text);
        Troubles t = new Troubles();
        t.skipped(0, 8_000, 10_000, 1);
        t.skipped(0, 5_000, 8_000, 1);
        eq(at(0, 10_000), t.missing(sound, 0, 5_000, 1));
        // A skip begins a little after the place: still the same one
        eq(at(0, 10_000), t.missing(sound, 0, 4_960, 1));
        eq(at(0, 4_000), t.missing(sound, 0, 4_000, 1));
        eq(5_000L, t.nextSkip(0, 4_000, 1));
        eq(8_000L, t.nextSkip(0, 5_000, 1));
        eq(Long.MAX_VALUE, t.nextSkip(0, 4_000, 2));
        eq(Long.MAX_VALUE, t.nextSkip(1, 0, 1));
    }

    private static void beforeNextStretch(boolean text) {
        Listened<?> sound = book(text);
        hear(new HeardRun(sound, 0, 20_000, -1), 20_000, 2_000, "The hallway smelt", 20_000);
        Troubles t = new Troubles();
        HeardRun run = new HeardRun(sound, 0, 5_000, 15_000, -1);
        hear(run, 15_000, 5_000, "It was a bright", 15_000);
        t.skipped(0, 5_000, 15_000, 1);
        run.joined(20_000);
        eq(at(0, 5_000), sound.missing(0, 5_000));
        eq(at(0, 22_000), t.missing(sound, 0, 5_000, 1));
    }

    /** The skip reaches the next stretch: the file is not given up, the sound up to it is passed over. */
    private static void upToNextStretch(boolean text) {
        Listened<?> sound = book(text);
        hear(new HeardRun(sound, 0, 12_000, -1), 12_000, 2_000, "The hallway smelt", 12_000);
        eq(12_000L, HeardRun.passedOver(sound, 0, 5_000, 15_000, Long.MAX_VALUE));
        eq(12_000L, HeardRun.passedOver(sound, 0, 5_000, 12_000, Long.MAX_VALUE));
        eq(-1L, HeardRun.passedOver(sound, 0, 5_000, 11_999, Long.MAX_VALUE));
        eq(-1L, HeardRun.passedOver(sound, 0, 12_000, 12_000, Long.MAX_VALUE));
        // Up to sound passed over before; its far side has been heard
        eq(9_000L, HeardRun.passedOver(sound, 0, 5_000, 10_000, 9_000));
        // Too near to be passed over: nothing would be remembered, and the place tried again and again
        eq(-1L, HeardRun.passedOver(sound, 0, 11_950, 12_500, Long.MAX_VALUE));
        eq(-1L, HeardRun.passedOver(sound, 1, 5_000, 15_000, Long.MAX_VALUE));
        Troubles t = new Troubles();
        t.skipped(0, 5_000, 12_000, 1);
        eq(at(0, 14_000), t.missing(sound, 0, 5_000, 1));
    }

    /** Heard to the end after a skip: the file is not listened to as a whole, and nothing is left to try in it. */
    private static void endOfFile(boolean text) {
        Listened<?> sound = book(text);
        Troubles t = new Troubles();
        hear(new HeardRun(sound, 0, 0, -1), 0, 30_000, "", 0);
        HeardRun run = new HeardRun(sound, 0, 30_000, 59_000, -1);
        hear(run, 59_000, 1_000, "It was a bright", 59_000);
        t.skipped(0, 30_000, 59_000, 1);
        run.fileEnded(LENGTH, LENGTH);
        eq(at(0, 30_000), sound.missing(0, 0));
        eq(at(1, 0), t.missing(sound, 0, 0, 1));
        eq(at(0, 30_000), t.missing(sound, 0, 0, 2));
    }

    private static void saved(boolean text) throws IOException {
        Listened<?> sound = damaged(text, new Troubles(), 5_000, 10_000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        sound.write(out);
        Listened<?> read = book(text);
        eq(true, read.read(new ByteArrayInputStream(out.toByteArray())));
        eq(at(0, 5_000), read.missing(0, 0));
        eq(false, read.covers(0, 5_000));
        eq(8_000L, read.covered());
        eq(at(0, 5_000), new Troubles().missing(read, 0, 0, 1));
    }

    /** Choose a place and listen, over and over: with damage in the middle of the file it comes to an end. */
    private static void listeningEnds(boolean text) {
        Listened<?> sound = book(text);
        Troubles t = new Troubles();
        long damageFrom = 20_000, damageTo = 26_000;
        for (int moves = 1; moves <= 3; moves++) {
            int tries = 0;
            for (Listened.Point p; (p = t.missing(sound, 0, 0, moves)) != null && p.file() == 0; ) {
                if (++tries > 30) throw new AssertionError("again and again at " + p);
                long from = p.ms(), start = t.start(0, from), skip = t.nextSkip(0, from, moves);
                long passed = HeardRun.passedOver(sound, 0, from, start, skip);
                if (passed >= 0) {
                    t.reached(0, from, passed, moves);
                    continue;
                }
                eq(false, HeardRun.nothingAfter(sound, 0, from, start, LENGTH));
                if (start >= damageFrom && start < damageTo) {
                    t.failed(0, from, moves, "bad");
                    continue;
                }
                long stop = Math.min(sound.nextFrom(0, from), t.nextSkip(0, from, moves));
                HeardRun run = new HeardRun(sound, 0, from, start, -1);
                long to = Math.min(Math.min(stop, LENGTH), start < damageFrom ? damageFrom : LENGTH);
                hear(run, start, to - start, "", 0);
                if (start - from > Listened.JOIN_MS) t.skipped(0, from, start, moves);
                if (to == stop) {
                    run.joined(stop);
                } else if (to == LENGTH) {
                    run.fileEnded(to, LENGTH);
                } else {
                    run.broken(to);
                    t.failed(0, to, moves, "bad");
                }
            }
            eq(false, t.gaveUp(0, moves));
            eq(at(0, damageFrom), sound.missing(0, 0));
            eq(false, sound.covers(0, damageTo - 1_000));
            eq(true, sound.covers(0, 40_000));
        }
    }

    /** The skip ended at a stretch heard before: the sound after that stretch is nearer than the skip was to reach, and not passed over. */
    private static void afterTheSkip(boolean text) {
        Listened<?> sound = book(text);
        hear(new HeardRun(sound, 0, 30_000, -1), 30_000, 17_000, "The hallway smelt", 30_000);
        Troubles t = new Troubles();
        fail(t, 20_000, 30_000, 1);
        t.reached(0, 20_000, HeardRun.passedOver(sound, 0, 20_000, t.start(0, 20_000), Long.MAX_VALUE), 1);
        eq(at(0, 47_000), t.missing(sound, 0, 20_000, 1));
        eq(47_000L, t.start(0, 47_000));
        eq(false, HeardRun.nothingAfter(sound, 0, 47_000, t.start(0, 47_000), 50_100));
        // Damaged there too: another trouble, with all its tries
        for (int i = 0; i < 5; i++) t.failed(0, 47_000, 1, "bad");
        eq(false, t.gaveUp(0, 1));
        eq(77_000L, t.start(0, 47_000));
    }

    /** Nothing but a skip from the likely place of the word to the next words found: it is looked for before the skip. */
    private static void beforeTheSkip() {
        StringBuilder words = new StringBuilder();
        for (int i = 0; i < 600; i++) words.append("w").append((char) ('a' + i / 26)).append((char) ('a' + i % 26)).append(' ');
        String all = words.toString();
        LiveMap map = new LiveMap(new BookWords(List.of(all)), "Book", List.of("a.mp3"), new long[]{10});
        map.setDuration(0, LENGTH);
        hear(new HeardRun(map, 0, 0, -1), 0, 4_000, all.substring(0, 40), 0);
        hear(new HeardRun(map, 0, 50_000, -1), 50_000, 4_000, all.substring(560 * 4, 570 * 4), 50_000);
        int word = 400;
        Listened.Point likely = HeardInsides.guess(map, word, map::duration);
        eq(true, likely.ms() > 10_000 && likely.ms() < 40_000);
        Troubles t = new Troubles();
        t.skipped(0, likely.ms() - 1_000, 50_000, 1);
        eq(at(0, 4_000), map.guess(word, map::duration, p -> t.past(map, p, 1)));
        eq(at(0, 4_000), new ChapterSearch(map, new int[]{word}).next(0, 0, f -> false, p -> t.past(map, p, 1)).from());
        eq(likely, map.guess(word, map::duration, p -> t.past(map, p, 2)));
        // Nothing but the skip is left: not done for ever, another place chosen lets it be tried
        t.skipped(0, 4_000, 50_000, 1);
        ChapterSearch search = new ChapterSearch(map, new int[]{word});
        eq(true, search.next(0, 0, f -> false, p -> t.past(map, p, 1)) == null);
        eq(likely, search.next(0, 0, f -> false, p -> t.past(map, p, 2)).from());
    }

    /** Until sound is read past the place, the rules of the tries are as before. */
    /** The frame opened after the damaged place is already in the sound known: that is no reason to give up the file. */
    private static void nothingRead() {
        Listened<?> sound = book(false);
        Troubles t = new Troubles();
        fail(t, 5_000, 10_000, 1);
        t.nothingRead(0, 5_000, 15_100, 1);
        eq(false, t.gaveUp(0, 1));
        eq(at(0, 15_100), t.missing(sound, 0, 5_000, 1));
        fail(t, 5_000, 10_000, 2);
        t.nothingRead(0, 5_000, -1, 2);   // the file ends there
        eq(true, t.gaveUp(0, 2));
    }

    private static void notConfirmed() {
        Troubles t = new Troubles();
        Listened<?> sound = book(false);
        fail(t, 5_000, 2_000, 1);
        eq(at(0, 5_000), t.missing(sound, 0, 5_000, 1));
        eq(7_000L, t.start(0, 5_000));
    }

    /** A book without a text: listening began before the voice, and the words must not reach back into the skip. */
    private static void wordsBeforeTheSkip() {
        for (long silence : new long[]{0, 1_000}) {
            HeardText heard = (HeardText) book(false);
            HeardRun run = new HeardRun(heard, 0, 5_000, 15_000, 9_000);
            hear(run, 15_000, 3_000, "alf word then", 15_000, 15_200 + silence, 15_400 + silence);
            run.settle(18_000);
            eq(true, HeardInsides.stretchStart(heard, 0) >= 15_000);
            eq(at(0, 5_000), heard.missing(0, 5_000));
        }
        // Stopped before the start of the stretch is known
        HeardText heard = (HeardText) book(false);
        HeardRun run = new HeardRun(heard, 0, 5_000, 15_000, 30_000);
        hear(run, 15_000, 3_000, "alf", 15_100);
        run.broken(18_000);
        eq(true, HeardInsides.stretchStart(heard, 0) >= 15_000);
    }

    /** Without a text listening begins a little before the voice, but not in what was passed over. */
    private static void leadBack() {
        Troubles t = new Troubles();
        t.skipped(0, 5_000, 15_000, 1);
        eq(at(0, 15_000), t.after(at(0, 8_000), at(0, 18_000), 1));
        eq(at(0, 16_000), t.after(at(0, 16_000), at(0, 18_000), 1));
        eq(at(0, 1_000), t.after(at(0, 1_000), at(0, 4_000), 1));
        eq(at(0, 8_000), t.after(at(0, 8_000), at(0, 18_000), 2));
    }

    /** The probes for the chapters go round what was passed over. */
    private static void chapters() {
        for (boolean first : new boolean[]{true, false}) {
            Listened.Point plain = probe(new Troubles(), first, 1).from();
            Troubles t = new Troubles();
            long from = Math.max(0, plain.ms() - 1_000), to = plain.ms() + 2_000;
            t.skipped(plain.file(), from, to, 1);
            Listened.Point round = probe(t, first, 1).from();
            eq(false, round.file() == plain.file() && round.ms() >= from && round.ms() < to);
            eq(plain, probe(t, first, 2).from());
        }
    }

    /** The first probe: for any word of the text, or for a chapter once some words are found. */
    private static ChapterSearch.Target probe(Troubles t, boolean first, int moves) {
        LiveMap map = (LiveMap) book(true);
        map.setDuration(0, LENGTH);
        map.setDuration(1, LENGTH);
        if (!first) hear(new HeardRun(map, 0, 0, -1), 0, 4_000, "It was a bright cold day in April", 0);
        ChapterSearch search = new ChapterSearch(map, new int[]{0, 14});
        java.util.function.UnaryOperator<Listened.Point> past = p -> t.past(map, p, moves);
        return first ? search.first(moves, f -> false, past) : search.next(0, 0, f -> false, past);
    }
}
