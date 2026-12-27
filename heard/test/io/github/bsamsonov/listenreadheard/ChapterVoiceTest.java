package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.listenreadkit.text.TocEntry;

import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class ChapterVoiceTest {
    private static final TocEntry AUTHOR = new TocEntry("By the author", 1, 0), COPYRIGHT = new TocEntry("Copyright", 1, 1);
    private static final TocEntry ONE = new TocEntry("One", 1, 2), PLATE = new TocEntry("Plate", 1, 4), TWO = new TocEntry("Two", 1, 5);
    private static final TocEntry THANKS = new TocEntry("Acknowledgments", 1, 7);
    /** As a contents may have them: not in the order of the text. */
    private static final List<TocEntry> TOC = List.of(AUTHOR, COPYRIGHT, TWO, ONE, PLATE, THANKS);
    private static final BookWords BOOK = new BookWords(List.of("Books of this very author", "Copyright published by nobody", "Chapter One",
            "red blue green gold white black pink gray brown silver", "A plate with some fruit", "Chapter Two",
            "north south east west near far high low left right", "Thanks to all of them"));

    public static void main(String[] args) {
        whole();
        fromTheStart();
        toTheEnd();
        notListened();
        firstWordsMissed();
        sameWords();
        System.out.println("ChapterVoiceTest: ok");
    }

    private static void whole() {
        SyncMap map = new SyncMap("Book", List.of("a"), new long[]{600_000}, new int[]{0, 0}, new long[]{40_000, 300_000}, new int[]{3, 6},
                new int[]{0, 0}, 2, null);
        eq("One 32000", go(map, null, AUTHOR, false));
        eq("One 32000", go(map, null, COPYRIGHT, false));
        eq("One 32000", go(map, null, ONE, false));
        eq("Two 292000", go(map, null, PLATE, false));
        eq("null", go(map, null, THANKS, false));   // nothing after it is heard
        eq(true, ChapterVoice.silent(map, null, TOC, THANKS, List.of()));
        eq("null", go(null, null, ONE, false));
        // A map that is not being made knows all there is to know
        eq(false, Chapters.textOnly(map, null, TOC, ONE));
        eq(false, Chapters.textOnly(null, live(), TOC, ONE));
    }

    private static void fromTheStart() {
        LiveMap live = live();
        eq(-1, live.firstHeard());
        hear(live, 0, 20_000, "red blue green gold white black pink gray brown silver");
        SyncMap map = live.snapshot();
        // The sound has been listened to from its start: what is before the first word heard is not looked for
        eq(BOOK.indexFrom(3, 0), live.firstHeard());
        eq(true, Chapters.textOnly(map, live, TOC, AUTHOR));
        eq(true, Chapters.textOnly(map, live, TOC, COPYRIGHT));
        // Also when the next one begins right with that word, without a heading
        eq(true, Chapters.textOnly(map, live, List.of(COPYRIGHT, new TocEntry("The first paragraph", 1, 3)), COPYRIGHT));
        eq(false, Chapters.textOnly(map, live, TOC, ONE));
        eq(false, Chapters.textOnly(map, live, TOC, TWO));
        eq("One", name(ChapterVoice.of(map, live, TOC, AUTHOR, true, List.of())));
        eq(true, ChapterVoice.of(map, live, TOC, AUTHOR, true, List.of()).at() != null);
        // Not listened to yet: looked for; not found, the next one is
        eq("Plate ?", go(map, live, PLATE, true));
        eq(false, ChapterVoice.silent(map, live, TOC, PLATE, List.of()));
        eq("Two ?", go(map, live, PLATE, true, PLATE));
        eq(true, ChapterVoice.silent(map, live, TOC, PLATE, List.of(PLATE)));
        eq("null", go(map, live, PLATE, true, PLATE, TWO));
        eq("null", go(map, live, PLATE, false));   // no model to look for it with
        hear(live, 100_000, 100_000, "north south east west near far high low left right");
        eq("Two", name(ChapterVoice.of(live.snapshot(), live, TOC, PLATE, true, List.of(PLATE))));
    }

    /** What is after the last word heard is not read aloud, once the sound has been listened to up to its end. */
    private static void toTheEnd() {
        LiveMap live = live();
        live.setDuration(0, 40_000);
        eq(-1, live.lastHeard());
        hear(live, 0, 20_000, "red blue green gold white black pink gray brown silver");
        eq(-1, live.lastHeard());   // the rest may have the other parts
        eq(false, Chapters.textOnly(live.snapshot(), live, TOC, TWO));
        live.update(live.begin(0, 25_000), live.run(0, 25_000), 40_000, true);
        eq(-1, live.lastHeard());   // and so may the next file
        eq(false, Chapters.textOnly(live.snapshot(), live, TOC, THANKS));
        live.update(live.begin(1, 0), live.run(1, 0), 1000, true);
        SyncMap map = live.snapshot();
        eq(BOOK.indexFrom(4, 0) - 1, live.lastHeard());
        eq(false, Chapters.textOnly(map, live, TOC, ONE));
        eq(false, Chapters.textOnly(map, live, TOC, new TocEntry("The paragraph of the last word", 1, 3)));
        eq(true, Chapters.textOnly(map, live, TOC, PLATE));
        eq(true, Chapters.textOnly(map, live, TOC, TWO));
        eq(true, Chapters.textOnly(map, live, TOC, THANKS));
        // Nothing is looked for, and it is not said that the place is not known yet
        eq("null", go(map, live, TWO, true));
        eq("null", go(map, live, TWO, false));
        eq(true, ChapterVoice.silent(map, live, TOC, TWO, List.of()));
        eq("One", name(ChapterVoice.of(map, live, TOC, COPYRIGHT, true, List.of())));

        // Too few words for so much sound: they may be a quotation, and tell nothing of what is around them
        live = live();
        hear(live, 0, 20_000, "red blue green gold white black pink gray brown silver");
        live.update(live.begin(0, 25_000), live.run(0, 25_000), 600_000, true);
        live.update(live.begin(1, 0), live.run(1, 0), 1000, true);
        eq(-1, live.lastHeard());
        eq(false, Chapters.textOnly(live.snapshot(), live, TOC, TWO));
    }

    private static void notListened() {
        LiveMap live = live();
        hear(live, 15_000, 20_000, "red blue green gold white black pink gray brown silver");
        eq(-1, live.firstHeard());   // the start may have the first parts
        eq(false, Chapters.textOnly(live.snapshot(), live, TOC, COPYRIGHT));
        eq("Copyright ?", go(live.snapshot(), live, COPYRIGHT, true));
        // The silence at the start is listened to later
        live.update(live.begin(0, 0), live.run(0, 0), 15_000, false);
        eq(BOOK.indexFrom(3, 0), live.firstHeard());
        LiveMap empty = live();
        empty.update(empty.begin(0, 0), empty.run(0, 0), 15_000, true);
        eq(-1, empty.firstHeard());
    }

    /** Too many words of a chapter were not made out for its heading to have a time, and there is nothing left to listen to. */
    private static void firstWordsMissed() {
        BookWords book = new BookWords(List.of("Copyright", "a b c d e f g h i j k l m n o p q r s t u v w x y z",
                "red blue green gold white black pink gray brown silver", "north south east west near far high low left right"));
        TocEntry copyright = new TocEntry("Copyright", 1, 0), one = new TocEntry("One", 1, 1), two = new TocEntry("Two", 1, 3);
        List<TocEntry> toc = List.of(copyright, one, two);
        LiveMap live = new LiveMap(book, "Book", List.of("a"), new long[]{1000});
        live.setDuration(0, 600_000);
        hear(live, book, 0, 9000, "red blue green gold white black pink gray brown silver");
        hear(live, book, 100_000, 100_000, "north south east west near far high low left right");
        SyncMap map = live.snapshot();
        eq(null, Chapters.timeOf(map, live, toc, one));
        ChapterVoice.Goal goal = ChapterVoice.of(map, live, toc, copyright, true, List.of());
        eq("One", name(goal));
        eq(null, goal.at());
        goal = ChapterVoice.of(map, live, toc, copyright, true, List.of(one));
        eq("One", name(goal));
        eq("[0, 0]", Arrays.toString(goal.at()));
        eq("One", name(ChapterVoice.of(map, live, toc, one, true, List.of(one))));
    }

    /** A picture has no words: looking for it is looking for the part after it. */
    private static void sameWords() {
        BookWords book = new BookWords(Arrays.asList("red blue green gold white black pink gray brown silver", null, "For my mother",
                "north south east west near far high low left right"));
        TocEntry picture = new TocEntry("Picture", 1, 1), mother = new TocEntry("Dedication", 1, 2), two = new TocEntry("Two", 1, 3);
        LiveMap live = new LiveMap(book, "Book", List.of("a"), new long[]{1000});
        eq("Two", name(ChapterVoice.of(live.snapshot(), live, List.of(picture, mother, two), picture, true, List.of(picture))));
    }

    private static LiveMap live() {
        LiveMap live = new LiveMap(BOOK, "Book", List.of("a", "b"), new long[]{1000, 1000});
        live.setDuration(0, 600_000);
        return live;
    }

    private static void hear(LiveMap live, long from, long ms, String text) { hear(live, BOOK, from, ms, text); }

    private static void hear(LiveMap live, BookWords book, long from, long ms, String text) {
        HeardWords heard = new HeardWords();
        for (String word : text.split(" ")) heard.add(book.id(word), ms + heard.size * 500L);
        MapRun run = live.run(0, from);
        eq(true, run.add(heard));
        live.update(live.begin(0, from), run, ms + 5000, false);
    }

    private static String go(SyncMap map, LiveMap live, TocEntry chosen, boolean canSearch, TocEntry... missed) {
        ChapterVoice.Goal goal = ChapterVoice.of(map, live, TOC, chosen, canSearch, Arrays.asList(missed));
        return goal == null ? "null" : goal.chapter().title + " " + (goal.at() == null ? "?" : "" + goal.at()[1]);
    }

    private static String name(ChapterVoice.Goal goal) { return goal.chapter().title; }
}
