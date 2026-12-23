package io.github.bsamsonov.audiobookcompanion;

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
        notListened();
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

    private static LiveMap live() {
        LiveMap live = new LiveMap(BOOK, "Book", List.of("a", "b"), new long[]{1000, 1000});
        live.setDuration(0, 600_000);
        return live;
    }

    private static void hear(LiveMap live, long from, long ms, String text) {
        HeardWords heard = new HeardWords();
        for (String word : text.split(" ")) heard.add(BOOK.id(word), ms + heard.size * 500L);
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
