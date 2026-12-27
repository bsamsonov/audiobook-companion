package io.github.bsamsonov.listenreadheard;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class MapRunEdgesTest {
    private static final BookWords BOOK = new BookWords(IntStream.range(0, 400).mapToObj(i -> "word" + i).toList());

    public static void main(String[] args) {
        keepsAFullPrefixWhenTheVoiceGoesOn();
        keepsFollowingAShortAlternative();
        anAlternativeMustOutweighAQuotation();
        spacedPhrasesVoteForOnePlace();
        anchorsCanBridgeTheFullGap();
        distantCoincidenceBeforeTheFirstAnchorIsIgnored();
        isolatedPhraseFarFromTheExpectedWordIsIgnored();
        System.out.println("MapRunEdgesTest: OK");
    }

    private static void keepsAFullPrefixWhenTheVoiceGoesOn() {
        MapRun run = new MapRun(BOOK, 0, 256, -1);
        for (int i = 0; i < 256; i += 32) run.add(words(i, range(i, 32)));
        run.add(words(256, range(300, 30)));
        eq(286, run.size());
        eq(255, run.place(255));
        eq(300, run.place(256));
        eq(128_000L, run.time(256));
    }

    private static void keepsFollowingAShortAlternative() {
        MapRun run = new MapRun(BOOK, 50, BOOK.size(), -1);
        run.add(words(0, range(100, 10)));
        run.add(words(10, range(0, 20)));
        eq(10, run.size());
        // A long aside follows. The first words must survive until the voice returns.
        int[] aside = new int[32];
        Arrays.fill(aside, -1);
        for (int i = 30; i < 254; i += aside.length) run.add(words(i, aside));
        run.add(words(254, range(20, 10)));
        eq(30, run.size());
        eq(0, run.place(0));
        eq(5000L, run.time(0));
    }

    private static void anAlternativeMustOutweighAQuotation() {
        MapRun run = new MapRun(BOOK, 50, BOOK.size(), -1);
        run.add(words(0, range(100, 15)));
        run.add(words(15, range(0, 30)));
        eq(15, run.size());
        eq(100, run.place(0));
        run.add(words(45, range(30, 1)));
        eq(31, run.size());
        eq(0, run.place(0));
    }

    private static void spacedPhrasesVoteForOnePlace() {
        MapRun run = new MapRun(BOOK, 0, BOOK.size(), -1);
        eq(true, run.add(words(0, 80, 81, 82, 83, -1, -1, -1, -1, -1, -1,
                90, 91, 92, 93, -1, -1, -1, -1, -1, -1, 100, 101, 102, 103)));
        eq(12, run.size());
        eq(80, run.place(0));
        eq(103, run.place(11));
    }

    private static void anchorsCanBridgeTheFullGap() {
        MapRun run = new MapRun(BOOK, 0, BOOK.size(), -1);
        run.add(words(0, range(0, 8)));
        int[] gap = IntStream.range(8, 40).map(i -> i == 19 || i == 20 || i >= 32 ? i : -1).toArray();
        eq(true, run.add(words(8, gap)));
        eq(18, run.size());
        eq(19, run.place(8));
        eq(20, run.place(9));
    }

    private static void distantCoincidenceBeforeTheFirstAnchorIsIgnored() {
        MapRun run = new MapRun(BOOK, 0, BOOK.size(), -1);
        int[] heard = IntStream.range(0, 28).map(i -> i < 2 || i >= 20 ? i : -1).toArray();
        eq(true, run.add(words(0, heard)));
        eq(8, run.size());
        eq(20, run.place(0));
    }

    private static void isolatedPhraseFarFromTheExpectedWordIsIgnored() {
        MapRun run = new MapRun(BOOK, 0, BOOK.size(), 0);
        eq(false, run.add(words(0, -1, -1, -1, -1, 30, 31, 32, 33)));
        eq(0, run.size());
    }

    private static int[] range(int first, int count) {
        return IntStream.range(first, first + count).toArray();
    }

    private static HeardWords words(int at, int... places) {
        HeardWords heard = new HeardWords();
        for (int i = 0; i < places.length; i++) {
            int place = places[i];
            heard.add(place < 0 ? -1 : BOOK.id("word" + place), 500L * (at + i));
        }
        return heard;
    }
}
