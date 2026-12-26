package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.TocEntry;
import io.github.bsamsonov.listenreadkit.text.TocTree;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class ChaptersTest {
    private static final TocEntry PREFACE = new TocEntry("Preface", 1, 0);
    private static final TocEntry PART = new TocEntry("Part", 1, 5);
    private static final TocEntry ONE = new TocEntry("One", 2, 6);
    private static final TocEntry TWO = new TocEntry("Two", 2, 20);
    private static final TocEntry NOTES = new TocEntry("Notes", 1, 30);
    private static final TocEntry AFTER = new TocEntry("After", 1, 40);
    private static final List<TocEntry> TOC = List.of(PREFACE, PART, ONE, TWO, NOTES, AFTER);

    public static void main(String[] args) throws IOException {
        refold();
        eq(null, Chapters.current(TOC, -1));
        eq(PREFACE, Chapters.current(TOC, 4));
        eq(PART, Chapters.current(TOC, 5));
        eq(ONE, Chapters.current(TOC, 19));
        eq(TWO, Chapters.current(TOC, 20));
        eq(AFTER, Chapters.current(TOC, 100));

        // The preface, the part heading, the heading of chapter two and the notes are not read aloud.
        SyncMap map = map("#audio\ta.mp3\t3600000", "#audio\tb.mp3\t60000",
                "0\t65000\t6\t0", "0\t70000\t6\t8", "0\t900000\t21\t3", "1\t5000\t40\t0");
        eq(null, start(map, PREFACE));
        eq("[0, 65000]", start(map, PART));   // the part leads to its first chapter
        eq("[0, 65000]", start(map, ONE));
        eq("[0, 900000]", start(map, TWO));
        eq(null, start(map, NOTES));
        eq("[1, 5000]", start(map, AFTER));
        eq(null, start(map, new TocEntry("Past the last word", 1, 41)));

        eq("", Chapters.startClock(map, TOC, PREFACE));
        eq("1:05", Chapters.startClock(map, TOC, ONE));
        eq("15:00", Chapters.startClock(map, TOC, TWO));
        eq("1:00:05", Chapters.startClock(map, TOC, AFTER));   // counted from the start of the book
        eq("", Chapters.startClock(null, TOC, ONE));
        eq(true, Chapters.textOnly(map, TOC, PREFACE));
        eq(true, Chapters.textOnly(map, TOC, NOTES));
        eq(false, Chapters.textOnly(map, TOC, PART));
        eq(false, Chapters.textOnly(map, TOC, ONE));
        eq(false, Chapters.textOnly(null, TOC, ONE));
        eq(false, Chapters.textOnly(null, TOC, PREFACE));

        // Without the length of the first file the place of the second one in the book is not known.
        SyncMap unknown = map("#audio\ta.mp3", "#audio\tb.mp3\t60000", "0\t65000\t6\t0", "1\t5000\t40\t0");
        eq("1:05", Chapters.startClock(unknown, TOC, ONE));
        eq("", Chapters.startClock(unknown, TOC, AFTER));
        eq(false, Chapters.textOnly(unknown, TOC, AFTER));
        eq(true, Chapters.textOnly(unknown, TOC, NOTES));

        // Two entries on one block: the next one does not cut the first one off.
        TocEntry title = new TocEntry("Title", 1, 6), sub = new TocEntry("Subtitle", 1, 6);
        eq("[0, 65000]", Arrays.toString(Chapters.timeOf(map, List.of(title, sub, TWO), title)));
        // A contents out of the text order: the preface ends at the part, not at the notes listed right after it.
        eq("null", Arrays.toString(Chapters.timeOf(map, List.of(PREFACE, NOTES, PART, ONE), PREFACE)));
        whileMade(map);
        words();
        System.out.println("ChaptersTest: ok");
    }

    /** A map still being made: the headings are not made out, the words after them are. */
    private static void whileMade(SyncMap whole) {
        TocEntry title = new TocEntry("Title", 1, 0), part = new TocEntry("Part", 1, 1), one = new TocEntry("One", 2, 2);
        TocEntry two = new TocEntry("Two", 2, 4), end = new TocEntry("End", 1, 6);
        List<TocEntry> toc = List.of(title, part, one, two, end);
        BookWords book = new BookWords(List.of("The Road", "Part First", "Chapter One",
                "red blue green gold white black pink gray brown silver", "Chapter Two",
                "north south east west near far high low left right", "The End"));
        LiveMap live = new LiveMap(book, "Book", List.of("a", "b"), new long[]{1000, 1000});
        eq("", Chapters.startClock(live.snapshot(), live, toc, one));
        live.setDuration(0, 100_000);
        hear(live, book, 0, 0, 3000, "red blue green gold white black pink gray brown silver");
        hear(live, book, 1, 20_000, 20_000, "north south east west near far high low left right");
        SyncMap map = live.snapshot();
        eq(null, Chapters.timeOf(map, toc, one));   // by the words of the map alone nothing is known
        eq("[0, 3000]", Arrays.toString(Chapters.timeOf(map, live, toc, one)));
        eq("[0, 0]", Arrays.toString(Chapters.timeOf(map, live, toc, part)));   // more is not made out at the start of the file
        eq("[1, 20000]", Arrays.toString(Chapters.timeOf(map, live, toc, two)));
        eq("2:00", Chapters.startClock(map, live, toc, two));
        // The words found near the title are those of the first chapter
        eq("[0, 0]", Arrays.toString(new long[]{live.timeOf(0).file(), live.timeOf(0).ms()}));
        eq(null, Chapters.timeOf(map, live, toc, title));
        eq("", Chapters.startClock(map, live, toc, title));
        eq(null, Chapters.timeOf(map, live, toc, end));
        eq(null, Chapters.timeOf(null, live, toc, one));
        eq("", Chapters.startClock(null, live, toc, one));
        // A whole map, from a file: as without the other one
        for (TocEntry chapter : TOC) {
            eq(Arrays.toString(Chapters.timeOf(whole, TOC, chapter)), Arrays.toString(Chapters.timeOf(whole, null, TOC, chapter)));
            eq(Chapters.startClock(whole, TOC, chapter), Chapters.startClock(whole, null, TOC, chapter));
        }
    }

    private static void hear(LiveMap live, BookWords book, int file, long from, long ms, String text) {
        HeardWords heard = new HeardWords();
        for (String word : text.split(" ")) heard.add(book.id(word), ms + heard.size * 500L);
        MapRun run = live.run(file, from);
        eq(true, run.add(heard));
        live.update(live.begin(file, from), run, ms + 5000, false);
    }

    private static void words() {
        BookWords book = new BookWords(Arrays.asList("one two", null, "three", null, null, "four five", "", "six"));
        eq("[]", Arrays.toString(Chapters.words(book, List.of())));
        // A picture of a cover, two entries on one word, one out of the order of the text, one after the last word
        eq("[0, 2, 3, 5]", Arrays.toString(Chapters.words(book, List.of(new TocEntry("Six", 1, 7), new TocEntry("One", 1, 0),
                new TocEntry("Three", 1, 1), new TocEntry("Three again", 1, 2), new TocEntry("Picture", 1, 3),
                new TocEntry("Four", 1, 5), new TocEntry("After", 1, 8)))));
        // A part without words of its own has those of its chapter; the picture before a chapter of its level has none
        eq("[2, 3]", Arrays.toString(Chapters.words(book, List.of(new TocEntry("Part", 1, 1), new TocEntry("Three", 2, 2),
                new TocEntry("Picture", 2, 3), new TocEntry("Four", 2, 5)))));
    }

    private static String start(SyncMap map, TocEntry chapter) {
        long[] at = Chapters.timeOf(map, TOC, chapter);
        return at == null ? null : Arrays.toString(at);
    }

    private static SyncMap map(String... lines) throws IOException {
        return SyncMapText.read(new ByteArrayInputStream(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
    }

    /** The contents of a book being recognized grow while they are open: what is folded stays so. */
    private static void refold() {
        List<TocEntry> before = List.of(new TocEntry("Finder", 1, 0), new TocEntry("1", 2, 1), new TocEntry("2", 2, 5),
                new TocEntry("Dragonfly", 1, 9), new TocEntry("1", 2, 10));
        List<TocEntry> after = List.of(new TocEntry("Foreword", 1, 0), new TocEntry("Finder", 1, 2), new TocEntry("1", 2, 3), new TocEntry("2", 2, 7),
                new TocEntry("3", 2, 8), new TocEntry("Dragonfly", 1, 11), new TocEntry("1", 2, 12), new TocEntry("2", 2, 15));
        int[] moved = {1, 2, 3, 5, 6};
        eq("Foreword Finder 1 2 3 Dragonfly 1 2, first 2", refolded(before, -1, 1, after, moved));
        eq("Foreword Finder Dragonfly 1 2, first 2", refolded(before, 0, 1, after, moved));   // the first row is Dragonfly
        eq("Foreword Finder 1 2 3 Dragonfly, first 5", refolded(before, 3, 3, after, moved));
        // Found by its time, which the first chapter has too
        eq("Foreword Finder Dragonfly 1 2, first 1", refolded(before, 0, 0, after, new int[]{2, 2, 3, 5, 6}));
        // The chapters of the story are not known to be inside it any more
        List<TocEntry> flat = before.stream().map(e -> new TocEntry(e.title, 1, e.block)).toList();
        eq("Finder 1 2 Dragonfly 1, first 3", refolded(before, 0, 1, flat, new int[]{0, 1, 2, 3, 4}));
        // The first row turns out to be inside a folded story
        List<TocEntry> outside = List.of(before.get(0), before.get(1), new TocEntry("2", 1, 5), before.get(3), before.get(4));
        eq("Finder Dragonfly 1, first 0", refolded(outside, 0, 1, before, new int[]{0, 1, 2, 3, 4}));
    }

    private static String refolded(List<TocEntry> before, int folded, int first, List<TocEntry> after, int[] moved) {
        TocTree shown = new TocTree(before, 0), tree = new TocTree(after, 0);
        if (folded >= 0) shown.toggle(shown.visible().get(folded));
        int now = Chapters.refold(shown.visible(), first, tree, entry -> moved[before.indexOf(entry)]);
        StringBuilder rows = new StringBuilder();
        for (TocTree.Node node : tree.visible()) rows.append(node.entry.title).append(' ');
        return rows.toString().trim() + ", first " + now;
    }
}
