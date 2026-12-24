package io.github.bsamsonov.audiobookcompanion;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** How far the sound counts as listened to (REC-07, REC-10): what was heard is not heard again, what was not is not left out. */
final class HeardRunTest {
    private static final int RATE = 1000;
    private static final BookWords BOOK = new BookWords(List.of(
            "It was a bright cold day in April and the clocks were striking thirteen",
            "The hallway smelt of boiled cabbage and old rag mats at one end of it"));

    public static void main(String[] args) {
        for (boolean text : new boolean[]{true, false}) {
            pieces(text);
            broken(text);
            nextStretch(text);
            endOfFile(text);
            nothingAfter(text);
        }
        places();
        latest();
        silenceInTheMiddle();
        noSilence();
        wordAfterThePlace();
        stoppedBeforeTheStart();
        stretchFromTheStart();
        titleAfterSilence();
        System.out.println("HeardRunTest: OK");
    }

    private static Listened<?> book(boolean text) {
        List<String> names = List.of("a.mp3", "b.mp3");
        long[] sizes = {10, 20};
        return text ? new LiveMap(BOOK, "Book", names, sizes) : new HeardText("Book", names, sizes);
    }

    /** A piece of so much sound; the words come at these times of the file. */
    private static boolean hear(HeardRun run, long start, long at, long length, String words, long... times) {
        String[] tokens = words.isEmpty() ? new String[0] : words.split(" ");
        float[] seconds = new float[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            tokens[i] = " " + tokens[i];
            seconds[i] = (times.length == 1 ? times[0] + i * 200 : times[i]) / 1000f - at / 1000f;
        }
        return run.hear(start, tokens, seconds, new float[(int) (length * RATE / 1000)], RATE, at);
    }

    private static Listened.Point at(int file, long ms) { return new Listened.Point(file, ms); }

    private static String words(HeardText.Part part) {
        StringBuilder all = new StringBuilder();
        for (HeardText.Word w : part.words()) all.append(all.length() == 0 ? "" : " ").append(w.text());
        return all.toString();
    }

    /** Each piece is kept with the place it reaches to; the MP3 frame before the place asked for belongs to the stretch. */
    private static void pieces(boolean text) {
        Listened<?> sound = book(text);
        HeardRun run = new HeardRun(sound, 0, 5_000, -1);
        eq(0L, sound.covered());
        hear(run, 4_980, 4_980, 3_000, "It was a bright", 5_000);
        eq(at(0, 7_980), sound.missing(0, 4_980));
        hear(run, 4_980, 7_980, 2_000, "cold day in April", 8_000);
        eq(at(0, 9_980), sound.missing(0, 4_980));
        eq(5_000L, sound.covered());
        eq(1, sound.stretches.size());
        eq(at(0, 0), sound.missing(0, 0));
    }

    private static void broken(boolean text) {
        Listened<?> sound = book(text);
        HeardRun run = new HeardRun(sound, 0, 5_000, -1);
        hear(run, 5_000, 5_000, 3_000, "It was a bright", 5_000);
        run.broken(8_000);
        eq(at(0, 8_000), sound.missing(0, 5_000));
        eq(false, sound.stretches.get(0).toEnd);
    }

    /** Without a hole before the next stretch, and that one stays as it was. */
    private static void nextStretch(boolean text) {
        Listened<?> sound = book(text);
        HeardRun next = new HeardRun(sound, 0, 10_000, -1);
        hear(next, 10_000, 10_000, 2_000, "The hallway smelt of boiled cabbage", 10_000);
        HeardRun run = new HeardRun(sound, 0, 5_000, -1);
        hear(run, 5_000, 5_000, 4_000, "It was a bright cold day", 5_000);
        eq(at(0, 9_000), sound.missing(0, 5_000));
        Listened.Stretch neighbour = sound.stretches.get(1);
        run.joined(10_000);
        eq(at(0, 12_000), sound.missing(0, 5_000));
        eq(10_000L, sound.stretches.get(0).to);
        eq(false, sound.stretches.get(0).toEnd);
        eq(2, sound.stretches.size());
        eq(true, neighbour == sound.stretches.get(1));
        eq(10_000L, neighbour.from);
        eq(12_000L, neighbour.to);
        if (sound instanceof HeardText heard) eq("The hallway smelt of boiled cabbage", words(heard.snapshot().get(1)));
        if (sound instanceof LiveMap map) eq(at(0, 10_300), map.timeOf(BOOK.size() - 15));
    }

    private static void endOfFile(boolean text) {
        Listened<?> sound = book(text);
        HeardRun run = new HeardRun(sound, 0, 5_000, -1);
        hear(run, 5_000, 5_000, 3_000, "It was a bright", 5_000);
        run.fileEnded(8_000, 8_100);
        eq(at(1, 0), sound.missing(0, 5_000));
        eq(8_100L, sound.duration(0));
        if (sound instanceof LiveMap map) eq(8_100L, map.snapshot().duration(0));

        // Nothing but a rest too short for a decoder
        sound = book(text);
        new HeardRun(sound, 0, 7_900, -1).fileEnded(7_900, 8_000);
        eq(at(1, 0), sound.missing(0, 7_900));
        eq(at(0, 0), sound.missing(0, 0));
    }

    /** REC-07: the skip went past the end of the file or into the next stretch. */
    private static void nothingAfter(boolean text) {
        Listened<?> sound = book(text);
        eq(false, HeardRun.nothingAfter(sound, 0, 5_000, 15_000, 60_000));
        eq(false, HeardRun.nothingAfter(sound, 0, 5_000, 15_000, 0));
        eq(false, HeardRun.nothingAfter(sound, 0, 5_000, 15_000, 15_201));
        eq(true, HeardRun.nothingAfter(sound, 0, 5_000, 15_000, 15_200));
        eq(true, HeardRun.nothingAfter(sound, 0, 5_000, 15_000, 9_000));
        // Nothing is passed over: the file simply ends here
        eq(false, HeardRun.nothingAfter(sound, 0, 15_000, 15_000, 15_000));

        hear(new HeardRun(sound, 0, 15_000, -1), 15_000, 15_000, 2_000, "", 0);
        eq(true, HeardRun.nothingAfter(sound, 0, 5_000, 15_000, 60_000));
        eq(true, HeardRun.nothingAfter(sound, 0, 5_000, 15_000, 0));
        eq(false, HeardRun.nothingAfter(sound, 0, 5_000, 14_999, 60_000));
        eq(false, HeardRun.nothingAfter(sound, 1, 5_000, 15_000, 60_000));
        eq(2_000L, sound.covered());
    }

    private static void places() {
        LiveMap map = (LiveMap) book(true);
        HeardRun run = new HeardRun(map, 0, 0, -1);
        eq(-1, run.lastPlace());
        eq(false, hear(run, 0, 0, 3_000, "nobody wrote these words here", 0));
        eq(at(0, 3_000), map.missing(0, 0));
        eq(0, run.size());
        eq(true, hear(run, 0, 3_000, 4_000, "It was a bright cold day in April and the clocks were striking thirteen", 3_000));
        eq(14, run.size());
        eq(13, run.lastPlace());
        eq(List.of(), run.latest());
    }

    /** The words of each piece are given once: they tell whether the voice is English. */
    private static void latest() {
        HeardRun run = new HeardRun(book(false), 0, 5_000, 9_000);
        eq(true, hear(run, 5_000, 5_000, 1_000, "It was a", 5_000));
        eq(3, run.latest().size());
        hear(run, 5_000, 6_000, 1_000, "bright cold", 6_000);
        eq("bright", run.latest().get(0).text());
        eq(2, run.latest().size());
        hear(run, 5_000, 7_000, 1_000, "", 0);
        eq(0, run.latest().size());
        eq(5, run.size());
        eq(-1, run.lastPlace());
    }

    /** Begun in the middle of a word: the stretch starts with the first word after a silence. */
    private static void silenceInTheMiddle() {
        HeardText heard = (HeardText) book(false);
        HeardRun run = new HeardRun(heard, 0, 5_000, 9_000);
        hear(run, 5_000, 5_000, 1_000, "alf word", 5_000, 5_500);
        eq(0, heard.stretches.size());
        hear(run, 5_000, 6_000, 2_000, "Then comes this", 6_100, 6_500, 6_900);
        HeardText.Part part = heard.snapshot().get(0);
        eq("Then comes this", words(part));
        eq(6_100L, part.from());
        eq(at(0, 8_000), heard.missing(0, 6_100));
        eq(at(0, 5_000), heard.missing(0, 5_000));
    }

    /** The place of the voice is reached without a silence: all but the first word, which may be cut in two. */
    private static void noSilence() {
        HeardText heard = (HeardText) book(false);
        HeardRun run = new HeardRun(heard, 0, 5_000, 6_000);
        hear(run, 5_000, 5_000, 900, "alf a", 5_000, 5_400);
        eq(0, heard.stretches.size());
        hear(run, 5_000, 5_900, 1_000, "word is", 5_950, 6_400);
        HeardText.Part part = heard.snapshot().get(0);
        eq("a word is", words(part));
        eq(5_400L, part.from());
        eq(at(0, 6_900), heard.missing(0, 5_400));
    }

    /** A silence at the place of the voice: the stretch reaches back to that place, not only to the word after it. */
    private static void wordAfterThePlace() {
        HeardText heard = (HeardText) book(false);
        HeardRun run = new HeardRun(heard, 0, 5_000, 6_000);
        hear(run, 5_000, 5_000, 3_000, "Then comes", 7_000, 7_400);
        HeardText.Part part = heard.snapshot().get(0);
        eq("Then comes", words(part));
        eq(6_000L, part.from());
        eq(at(0, 8_000), heard.missing(0, 6_000));

        // Whole words before that silence are kept too
        heard = (HeardText) book(false);
        hear(new HeardRun(heard, 0, 5_000, 6_000), 5_000, 5_000, 3_000, "alf word Then", 5_000, 5_400, 7_000);
        eq("word Then", words(heard.snapshot().get(0)));
        eq(5_400L, heard.snapshot().get(0).from());

        // The sound ends before the place of the voice, and it counts as reached
        heard = (HeardText) book(false);
        run = new HeardRun(heard, 0, 5_000, 9_000);
        hear(run, 5_000, 5_000, 1_000, "alf word", 5_000, 5_400);
        run.settle(8_999);
        eq(0, heard.stretches.size());
        run.settle(9_000);
        eq("word", words(heard.snapshot().get(0)));
        eq(5_400L, heard.snapshot().get(0).from());
    }

    /** The listening ends before the start of the stretch is known: what is heard is kept all the same. */
    private static void stoppedBeforeTheStart() {
        for (boolean ended : new boolean[]{false, true}) {
            Listened.Point next = ended ? at(1, 0) : at(0, 8_000);

            HeardText heard = (HeardText) book(false);
            HeardRun run = new HeardRun(heard, 0, 5_000, 9_000);
            hear(run, 5_000, 5_000, 3_000, "alf a word", 5_000, 5_400, 5_800);
            stop(run, ended);
            eq("a word", words(heard.snapshot().get(0)));
            eq(5_400L, heard.snapshot().get(0).from());
            eq(next, heard.missing(0, 5_400));

            // One word, perhaps cut in two: it is left out, with a little of the silence after it
            heard = (HeardText) book(false);
            run = new HeardRun(heard, 0, 5_000, 9_000);
            hear(run, 5_000, 5_000, 3_000, "alf", 5_000);
            stop(run, ended);
            eq("", words(heard.snapshot().get(0)));
            eq(5_600L, heard.snapshot().get(0).from());
            eq(next, heard.missing(0, 5_600));

            heard = (HeardText) book(false);
            run = new HeardRun(heard, 0, 5_000, 9_000);
            hear(run, 5_000, 5_000, 3_000, "", 0);
            stop(run, ended);
            eq(5_000L, heard.snapshot().get(0).from());
            eq(next, heard.missing(0, 5_000));
        }
    }

    private static void stop(HeardRun run, boolean ended) {
        if (ended) run.fileEnded(8_000, 8_000);
        else run.broken(8_000);
    }

    /** Begun between two words: nothing is left out. With a text the places tell the start, and nothing waits for a silence. */
    private static void stretchFromTheStart() {
        HeardText heard = (HeardText) book(false);
        hear(new HeardRun(heard, 0, 5_000, -1), 5_000, 5_000, 3_000, "Then comes this", 5_100, 6_000, 7_000);
        eq("Then comes this", words(heard.snapshot().get(0)));
        eq(5_000L, heard.snapshot().get(0).from());
        LiveMap map = (LiveMap) book(true);
        HeardRun run = new HeardRun(map, 0, 5_000, 9_000);
        hear(run, 5_000, 5_000, 1_000, "It was", 5_000);
        eq(at(0, 6_000), map.missing(0, 5_000));
        run.broken(6_000);
        eq(at(0, 6_000), map.missing(0, 5_000));
    }

    /**
     * The end of a file is listened to from the middle of a long silence before the title of the next chapter: the first word is
     * whole. The model puts the beginning of it at the start of the piece, or hears nothing at all in the piece before.
     */
    private static void titleAfterSilence() {
        HeardText heard = (HeardText) book(false);
        HeardRun run = new HeardRun(heard, 0, 80_000, Long.MAX_VALUE);
        run.hear(80_000, new String[]{" CHAPT", "ER", " XI", ".", " HOLDEN", "."}, new float[]{0, 5.1f, 5.5f, 5.6f, 7f, 7.4f},
                new float[8 * RATE], RATE, 80_000);
        run.fileEnded(88_000, 90_000);
        HeardText.Part end = heard.snapshot().get(0);
        eq("CHAPTER XI HOLDEN", words(end));
        eq(true, end.toEnd());
        eq(84_800L, end.from());   // the silence does not belong to the word
        eq(84_800L, end.words().get(0).first());
        eq(85_100L, end.words().get(0).last());
        eq(true, end.words().get(0).start() >= 84_800);

        heard = (HeardText) book(false);
        run = new HeardRun(heard, 0, 80_000, Long.MAX_VALUE);
        hear(run, 80_000, 80_000, 5_500, "", 0);
        hear(run, 80_000, 85_500, 4_500, "CHAPTER SEVENTEEN. PRACKS.", 85_500, 86_000, 87_000);
        run.fileEnded(90_000, 90_000);
        eq("CHAPTER SEVENTEEN PRACKS", words(heard.snapshot().get(0)));

        // Speech goes on where it begins: the first word may be cut, as before
        heard = (HeardText) book(false);
        run = new HeardRun(heard, 0, 80_000, Long.MAX_VALUE);
        hear(run, 80_000, 80_000, 10_000, "alf a word", 80_000, 80_400, 80_800);
        run.fileEnded(90_000, 90_000);
        eq("a word", words(heard.snapshot().get(0)));
        // The same up to a stretch known already: it is not to be listened to again
        heard = (HeardText) book(false);
        heard.begin(0, 87_000);
        run = new HeardRun(heard, 0, 80_000, Long.MAX_VALUE);
        hear(run, 80_000, 80_000, 7_000, "alf a word", 80_000, 80_400, 80_800);
        run.joined(87_000);
        eq("a word", words(heard.snapshot().get(0)));
        eq(at(0, 87_000), heard.missing(0, 80_400));
        // The start of a stretch at the voice is before a place known already: nothing changes there
        heard = (HeardText) book(false);
        run = new HeardRun(heard, 0, 5_000, 9_000);
        hear(run, 5_000, 5_000, 6_000, "one two three", 6_000, 6_400, 7_800);
        eq("three", words(heard.snapshot().get(0)));
    }
}
