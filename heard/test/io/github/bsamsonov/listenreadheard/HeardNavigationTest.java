package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.listenreadkit.core.Words;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.TocEntry;
import io.github.bsamsonov.listenreadkit.text.TocTree;

import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class HeardNavigationTest {
    private static final List<String> NAMES = List.of("first.mp3", "second.mp3", "third.mp3");

    private static final HeardBook.Labels LABELS = new HeardBook.Labels() {
        @Override public String file(int number) { return "Track " + number; }
        @Override public String gap(long ms) { return "Gap"; }
    };

    public static void main(String[] args) {
        textAndGapsInDifferentFiles();
        laterChapterInTheSameFile();
        listeningAfterDamage();
        firstContentsWithoutAnOldRow();
        selectWithinOneSentence();
        skipBeforeTheFirstWordAndOverUnheardSentences();
        System.out.println("HeardNavigationTest: OK");
    }

    private static void textAndGapsInDifferentFiles() {
        var first = new HeardText.Part(0, 0, 3000, true, List.of(word("First", 1000)));
        var second = new HeardText.Part(1, 1000, 3000, false, List.of(word("Second", 2000)));
        var book = HeardBook.of("Book", NAMES, new long[]{3000, 0, 0}, List.of(first, second), LABELS);

        eq(Long.MAX_VALUE, book.ahead(0, 0));
        eq(1000L, book.ahead(1, 2000));
        eq(null, book.gapAt(0, 2000));
        eq(null, book.gapAt(1, 2000));
        HeardBook.Gap open = book.gapAt(1, 8000);
        eq(3000L, open.from());
        eq(true, book.unmade(1, 8000));
        eq(false, book.unmade(0, 2000));

        int secondEntry = book.entryAt(new long[]{1, 0});
        eq(true, secondEntry > book.entryAt(new long[]{0, 2000}));
        long[] time = book.timeOf(book.book.toc.get(secondEntry));
        eq(true, Arrays.equals(new long[]{1, 0}, time));
        time[0] = 0;
        eq(true, Arrays.equals(new long[]{1, 0}, book.timeOf(book.book.toc.get(secondEntry))));
        eq(null, book.timeOf(new TocEntry("Another book", 1, 100)));
        Position noTime = new Position(book.book.blocks.size(), 0);
        eq(noTime, book.move(book, noTime));
    }

    private static void laterChapterInTheSameFile() {
        List<HeardText.Word> first = List.of(word("Some", "", 100), word("words", ".", 200),
                word("CHAPTER", "", 1200), word("TWO", ".", 1300), word("A", "", 1400), word("TITLE", ".", 1500));
        List<HeardText.Word> second = List.of(word("CHAPTER", "", 100), word("TWO", ".", 200),
                word("A", "", 300), word("TITLE", ".", 400), word("The", "", 1200), word("story", ".", 1300));
        var book = HeardBook.of("Book", NAMES.subList(0, 2), new long[]{3000, 3000}, List.of(
                new HeardText.Part(0, 0, 3000, true, first),
                new HeardText.Part(1, 0, 3000, true, second)), LABELS);
        TocEntry chapter = book.book.toc.get(1);
        long[] start = book.timeOf(chapter);
        eq(0L, start[0]);
        eq(true, start[1] > 200);
        eq(0, book.entryAt(new long[]{0, start[1] - 1}));
        eq(1, book.entryAt(start));
    }

    private static void listeningAfterDamage() {
        var sound = new HeardText("Book", NAMES, new long[]{10, 20, 30});
        sound.add(sound.begin(0, 0), List.of(), 500, false);
        eq(-1L, EndTitle.by(sound, 0, 1000, 500));
        eq(-1L, EndTitle.by(sound, 0, 500, 500));
        eq(Long.MAX_VALUE, EndTitle.by(sound, 0, 900, 900));

        var run = new HeardRun(sound, 0, 500, 1000, 500);
        run.hear(1000, new String[]{" Door"}, new float[]{0.1f}, new float[500], 1000, 1000);
        var part = sound.snapshot().get(1);
        eq(1000L, part.from());
        eq("Door", part.words().get(0).text());

        run = new HeardRun(sound, 2, 1000, 1020, 1000);
        run.hear(1020, new String[]{" Word"}, new float[]{0}, new float[500], 1000, 1020);
        eq(1000L, sound.snapshot().get(2).from());

        run = new HeardRun(sound, 1, 1000, 1200);
        run.hear(1000, new String[]{" One", " word"}, new float[]{0.1f, 0.3f}, new float[500], 1000, 1000);
        part = sound.snapshot().get(2);
        eq(List.of("One", "word"), part.words().stream().map(HeardText.Word::text).toList());
    }

    private static void firstContentsWithoutAnOldRow() {
        var entries = List.of(new TocEntry("Track", 1, 0), new TocEntry("Chapter", 2, 1));
        var after = new TocTree(entries, 0);
        eq(0, Chapters.refold(List.of(), 0, after, entry -> entries.indexOf(entry)));
    }

    private static void selectWithinOneSentence() {
        String passage = "The door opened. The woman waited.";
        var sentences = Sentences.of(new Book("Book", "", null, List.of(
                new Block(Block.PARAGRAPH, 0, "", null), new Block(Block.PARAGRAPH, 0, passage, null)), List.of()));
        eq(2, sentences.size());
        eq(new Position(1, 0), sentences.start(0));
        var anchor = Words.at(passage, passage.indexOf("woman"));
        eq("The woman", sentences.selection(passage, 1, anchor, new Position(0, 0)).word());
        eq("woman waited", sentences.selection(passage, 1, anchor, new Position(2, 0)).word());
        var between = Words.range(passage, passage.indexOf("opened"), passage.indexOf("woman") + "woman".length());
        eq(between, sentences.selection(passage, 1, between, new Position(2, 0)));
        eq(anchor, sentences.selection(passage, 0, anchor, new Position(1, 0)));
    }

    private static void skipBeforeTheFirstWordAndOverUnheardSentences() {
        String passage = "The door opened. No one spoke. The woman waited.";
        var sentences = Sentences.of(new Book("Book", "", "en", List.of(
                new Block(Block.PARAGRAPH, 0, passage, null)), List.of()));
        var start = new long[]{0, 1000};
        var complete = new SyncMap("Book", NAMES, new long[]{10_000, 10_000, 10_000}, new int[]{0, 0},
                new long[]{1000, 5000}, new int[]{0, 0}, new int[]{0, passage.indexOf("The woman")}, 2, null);
        eq(true, Arrays.equals(start, sentences.skip(complete, complete::timeOf, null, 0, 500, -1)));
        eq(true, Arrays.equals(start, sentences.skip(complete, p -> p.equals(sentences.start(1)) ? null : complete.timeOf(p),
                null, 0, 5000, -1)));
    }

    private static HeardText.Word word(String word, long ms) { return word(word, ".", ms); }

    private static HeardText.Word word(String word, String after, long ms) {
        return new HeardText.Word(" ", word, after, ms, ms, ms);
    }
}
