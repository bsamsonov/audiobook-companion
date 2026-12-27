package io.github.bsamsonov.listenreadheard;

import java.util.List;
import java.util.stream.IntStream;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class LiveMapEdgesTest {
    private static final BookWords BOOK = new BookWords(IntStream.range(0, 300).mapToObj(i -> "word" + i).toList());

    public static void main(String[] args) {
        shortPieceAcrossAFileBoundary();
        shortPieceAfterAnUnheardEnd();
        placeFitsAWordOnItsOwnSideOfTheStretch();
        startIncludesTheTwelfthUnheardWord();
        searchUsesThePaceAfterTheLastKnownWord();
        repeatedBoundaryWordAppearsOnce();
        System.out.println("LiveMapEdgesTest: OK");
    }

    private static void shortPieceAcrossAFileBoundary() {
        LiveMap live = map();
        say(live, 0, 0, 4000, true, 0, 8);
        say(live, 1, 0, 2000, false, 8, 4);
        eq(new LiveMap.Point(1, 0), live.timeOf(8));
        eq(12, live.snapshot().size());
    }

    private static void shortPieceAfterAnUnheardEnd() {
        LiveMap live = map();
        say(live, 0, 0, 4000, false, 0, 8);
        say(live, 1, 0, 2000, false, 8, 4);
        eq(null, live.timeOf(8));
        eq(8, live.snapshot().size());
    }

    private static void placeFitsAWordOnItsOwnSideOfTheStretch() {
        LiveMap live = map();
        say(live, 0, 1000, 5000, false, 4, 8);
        eq(true, live.fits(3, new LiveMap.Point(0, 999)));
        eq(false, live.fits(3, new LiveMap.Point(0, 1000)));
        eq(false, live.fits(12, new LiveMap.Point(0, 999)));
        eq(true, live.fits(12, new LiveMap.Point(0, 1000)));
    }

    private static void startIncludesTheTwelfthUnheardWord() {
        LiveMap live = map();
        say(live, 0, 0, 5000, false, 13, 8);
        eq(new LiveMap.Found(13, new LiveMap.Point(0, 0)), live.find(1));
        eq(null, live.find(0));
    }

    private static void searchUsesThePaceAfterTheLastKnownWord() {
        LiveMap live = new LiveMap(BOOK, "Book", List.of("chapter.mp3"), new long[]{100_000});
        say(live, 0, 5000, 35_500, false, 40, 61);
        // Word 100 was heard at 35 s; the 30-word lead puts the search at word 130.
        eq(new LiveMap.Point(0, 50_000), live.guess(160, file -> 100_000));
    }

    private static void repeatedBoundaryWordAppearsOnce() {
        LiveMap live = map();
        MapRun first = live.run(0, 0);
        MapRun second = live.run(1, 0);
        first.add(words(0, 8, 0));
        second.add(words(7, 8, 0));
        live.update(live.begin(0, 0), first, 4000, true);
        live.update(live.begin(1, 0), second, 4000, false);
        eq(15, live.snapshot().size());
        eq(new Position(8, 0), live.snapshot().next(1, 0));
    }

    private static LiveMap map() {
        return new LiveMap(BOOK, "Book", List.of("first.mp3", "second.mp3"), new long[]{100_000, 100_000});
    }

    private static void say(LiveMap live, int file, long from, long to, boolean end, int word, int count) {
        MapRun run = live.run(file, from);
        run.add(words(word, count, from));
        live.update(live.begin(file, from), run, to, end);
    }

    private static HeardWords words(int first, int count, long from) {
        HeardWords words = new HeardWords();
        for (int i = 0; i < count; i++) words.add(BOOK.id("word" + (first + i)), from + 500L * i);
        return words;
    }
}
