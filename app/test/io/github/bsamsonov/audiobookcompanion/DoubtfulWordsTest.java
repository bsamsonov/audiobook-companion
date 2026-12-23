package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.TocEntry;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/**
 * An introduction that is not in the text quotes the book, and nothing else of the text is heard around the quotation. The book of
 * 6000 words has six chapters, one in a file, 2 words a second; the introduction is the first file, of 600 s.
 */
final class DoubtfulWordsTest {
    private static final int WORDS = 6000, PER_CHAPTER = 1000;
    private static final long FILE_MS = 500_000, INTRODUCTION_MS = 600_000;
    private static final String[] TEXT = new String[WORDS];
    private static final List<TocEntry> TOC = new ArrayList<>();
    private static BookWords book;

    public static void main(String[] args) throws Exception {
        Random random = new Random(5);
        List<String> blocks = new ArrayList<>();
        for (int chapter = 0; chapter < WORDS / PER_CHAPTER; chapter++) {
            TOC.add(new TocEntry("Chapter " + (chapter + 1), 1, chapter));
            StringBuilder text = new StringBuilder();
            for (int i = chapter * PER_CHAPTER; i < (chapter + 1) * PER_CHAPTER; i++) {
                TEXT[i] = "w" + Integer.toString(random.nextInt(300), 36);
                text.append(TEXT[i]).append(' ');
            }
            blocks.add(text.toString());
        }
        book = new BookWords(blocks);
        for (int words : new int[]{6, 40}) {
            notTextOnly(words);
            chaptersBefore(words);
            chaptersAfter(words);
        }
        readAgain();
        chapterAfterIntroduction();
        shortSamples();
        moreWordsStay();
        moreDoubtfulWordsStay();
        quotationInALaterRun();
        twoQuotations();
        inDoubtLater();
        openedAgain();
        otherBookOpenedAgain();
        gapBeforeSilence();
        System.out.println("DoubtfulWordsTest: ok");
    }

    /** What is before the quotation in the text is not known to be missing in the sound. */
    private static void notTextOnly(int words) {
        LiveMap map = quoted(3500, words);
        eq(-1, map.firstHeard());
        for (TocEntry chapter : TOC) eq(false, Chapters.textOnly(map.snapshot(), map, TOC, chapter));
    }

    /** The chapters before the quotation in the text are after it in the sound: when one is chosen, and by samples in advance. */
    private static void chaptersBefore(int words) {
        for (int word : new int[]{1000, 2000}) {
            LiveMap map = quoted(3500, words);
            search(map, word);
            eq(new Listened.Point(word / PER_CHAPTER + 1, 0), map.timeOf(word));
        }
        LiveMap map = quoted(3500, words);
        int[] starts = {0, 1000, 2000, 3000, 4000, 5000};
        ChapterSearch search = new ChapterSearch(map, starts);
        for (ChapterSearch.Target t; (t = search.next(0, 100_000, f -> false)) != null; ) probe(map, t.from());
        for (int word : starts) eq(new Listened.Point(word / PER_CHAPTER + 1, 0), map.timeOf(word));
    }

    /** A probe for a chapter after the quotation may come out before it in the text: its words count, not those of the quotation. */
    private static void chaptersAfter(int words) {
        LiveMap map = quoted(3500, words);
        listen(map, 2, 300_000, 345_000);
        eq(true, map.find(1610) != null);
        eq(null, map.find(3500));
        eq(true, map.snapshot().size() > 60);
        search(map, 5000);
        eq(new Listened.Point(6, 0), map.timeOf(5000));
    }

    private static void readAgain() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        quoted(3500, 6).write(out);
        LiveMap map = map();
        eq(true, map.read(new ByteArrayInputStream(out.toByteArray())));
        eq(-1, map.firstHeard());
        search(map, 1000);
        eq(new Listened.Point(2, 0), map.timeOf(1000));
    }

    /** The book begins after a long introduction: soon there are enough words, however long it was. */
    private static void chapterAfterIntroduction() {
        LiveMap map = quoted(3500, 6);
        MapRun run = map.run(0, 220_000);
        map.update(map.begin(0, 220_000), run, INTRODUCTION_MS, true);
        listen(map, 1, 0, 40_000);
        eq(null, map.find(3500));   // given up for the words of the chapter
        listen(map, 1, 40_000, 120_000);
        eq(0, map.firstHeard());
    }

    /** Few words in a little sound are not in doubt: a sample of a chapter bounds what is looked for beside it. */
    private static void shortSamples() {
        LiveMap map = map();
        listen(map, 4, 0, 6_000);
        for (int word : new int[]{0, 1000, 2000}) eq(true, map.guess(word, map::duration).file() < 4);
        eq(false, map.fits(2000, new Listened.Point(5, 0)));
    }

    /** Few words of a chapter were made out, but more than a quotation has: they stay. */
    private static void moreWordsStay() {
        LiveMap map = map();
        for (int i = 0; i < 100; i += 10) say(map, 2, i * 5000L, i * 5000L + 50_000, 1000 + i, 10);
        eq(-1, map.firstHeard());
        eq(100, map.snapshot().size());
        say(map, 0, 0, 40_000, 3500, 40);
        eq(true, map.find(1000) != null && map.find(1090) != null);
    }

    /** The same when these words are in doubt themselves. */
    private static void moreDoubtfulWordsStay() {
        LiveMap map = map();
        say(map, 2, 0, 300_000, 1000, 40);
        eq(false, map.tells());
        say(map, 0, 0, 40_000, 3500, 35);
        eq(true, map.find(1000) != null && map.find(1039) != null);
        say(map, 0, 100_000, 140_000, 3500, 45);
        eq(null, map.find(1000));
    }

    /** A run that has outweighed one quotation meets another: a few words do not outweigh those of a later file. */
    private static void quotationInALaterRun() {
        LiveMap map = map();
        say(map, 0, 0, 200_000, 4000, 6);
        say(map, 3, 0, 300_000, 4100, 40);
        eq(false, map.tells());
        MapRun run = map.run(1, 0);
        run.add(words(1000, 40, 0));
        eq(true, run.moved());
        run.add(words(4500, 8, 60_000));
        map.update(map.begin(1, 0), run, 90_000, false);
        eq(false, map.find(4000) != null && map.find(4000).word() < 4100);
        eq(true, map.find(1000) != null);
        eq(true, map.find(4100) != null && map.find(4139) != null);
    }

    /** What is between two quotations in the text is not known to be missing in the sound. */
    private static void twoQuotations() {
        for (boolean one : new boolean[]{true, false}) {
            LiveMap map = map();
            if (one) {
                MapRun run = map.run(0, 0);
                run.add(words(500, 40, 0));
                run.add(words(4500, 40, 200_000));
                map.update(map.begin(0, 0), run, 500_000, false);
            } else {
                say(map, 0, 0, 200_000, 500, 40);
                say(map, 0, 200_000, 500_000, 4500, 40);
            }
            eq(80, map.snapshot().size());
            for (TocEntry chapter : TOC) eq(false, Chapters.textOnly(map.snapshot(), map, TOC, chapter));
            eq(false, map.snapshot().knows(new Position(2, 0)));
        }
    }

    /** The chapters given up beside a quotation are looked for when it comes to be in doubt. */
    private static void inDoubtLater() {
        LiveMap map = map();
        say(map, 0, 0, 60_000, 3500, 40);
        ChapterSearch search = new ChapterSearch(map, new int[]{1000, 2000});
        eq(null, search.next(0, 30_000, f -> false));
        map.update(map.begin(0, 60_000), map.run(0, 60_000), 260_000, false);
        eq(1, map.givenUp());
        eq(true, search.next(0, 100_000, f -> false) != null);
        map.update(map.begin(0, 260_000), map.run(0, 260_000), 300_000, false);
        eq(1, map.givenUp());
    }

    /** Listening to the introduction was not a search for the chapters. */
    private static void openedAgain() {
        LiveMap map = map();
        for (long at = 0; at < 200_000; at += 40_000) map.update(map.begin(0, at), map.run(0, at), at + 40_000, false);
        say(map, 0, 200_000, 240_000, 20, 6);
        ChapterSearch search = new ChapterSearch(map, new int[]{1000, 2000});
        for (ChapterSearch.Target t; (t = search.first(1, f -> false)) != null; ) probe(map, t.from());
        for (ChapterSearch.Target t; (t = search.next(0, 100_000, f -> false)) != null; ) probe(map, t.from());
        for (int word : new int[]{1000, 2000}) eq(new Listened.Point(word / PER_CHAPTER + 1, 0), map.timeOf(word));
    }

    /** A few words are found in the sound of another book: once it is searched, opening it again does not begin that anew. */
    private static void otherBookOpenedAgain() {
        LiveMap map = map();
        say(map, 0, 200_000, 240_000, 20, 6);
        int[] tries = new int[2];
        for (int i = 0; i < 2; i++) {
            ChapterSearch search = new ChapterSearch(map, new int[]{1000, 2000});
            for (ChapterSearch.Target t; (t = search.first(1, f -> false)) != null; ) silence(map, t.from());
            for (ChapterSearch.Target t; (t = search.next(0, 100_000, f -> false)) != null; tries[i]++) silence(map, t.from());
        }
        eq(true, tries[0] > 0);
        eq(0, tries[1]);
    }

    private static void silence(LiveMap map, Listened.Point at) {
        map.update(map.begin(at.file(), at.ms()), map.run(at.file(), at.ms()), at.ms() + 40_000, false);
    }

    /** A gap not listened to stays one when what follows it begins with a stretch without words. */
    private static void gapBeforeSilence() {
        LiveMap map = map();
        listen(map, 1, 0, 45_000);
        map.update(map.begin(1, 300_000), map.run(1, 300_000), 310_000, false);
        listen(map, 1, 310_000, 355_000);
        eq(true, map.find(620) != null);
        eq(false, map.snapshot().knows(new Position(0, book.offset(300))));
    }

    // ---------------------------------------------------------------- the sound

    private static HeardWords words(int from, int count, long ms) {
        HeardWords heard = new HeardWords();
        for (int i = 0; i < count; i++) heard.add(book.id(TEXT[from + i]), ms + i * 500L);
        return heard;
    }

    private static void say(LiveMap map, int file, long from, long to, int word, int count) {
        MapRun run = map.run(file, from);
        run.add(words(word, count, from));
        map.update(map.begin(file, from), run, to, false);
    }

    /** 220 s of the introduction, the last of them with so many words of the book. */
    private static LiveMap quoted(int from, int words) {
        LiveMap map = map();
        for (long at = 0; at < 160_000; at += 40_000) map.update(map.begin(0, at), map.run(0, at), at + 40_000, false);
        HeardWords quotation = new HeardWords();
        for (int i = 0; i < words; i++) quotation.add(book.id(TEXT[from + i]), 180_000 + i * 500L);
        MapRun run = map.run(0, 160_000);
        eq(true, run.add(quotation));
        map.update(map.begin(0, 160_000), run, 220_000, false);
        eq(words, map.snapshot().size());
        return map;
    }

    private static LiveMap map() {
        long[] sizes = {INTRODUCTION_MS, FILE_MS, FILE_MS, FILE_MS, FILE_MS, FILE_MS, FILE_MS};
        LiveMap map = new LiveMap(book, "Book", List.of("introduction", "1", "2", "3", "4", "5", "6"), sizes);
        for (int f = 0; f < sizes.length; f++) map.setDuration(f, sizes[f]);
        return map;
    }

    private static void search(LiveMap map, int word) {
        for (int probe = 0; probe < 7 && map.timeOf(word) == null; probe++) {
            Listened.Point p = map.guess(word, map::duration);
            if (p == null) return;
            probe(map, p);
        }
    }

    private static void probe(LiveMap map, Listened.Point p) {
        listen(map, p.file(), p.ms(), Math.min(p.ms() + 45_000, Math.min(map.duration(p.file()), map.nextFrom(p.file(), p.ms()))));
    }

    private static void listen(LiveMap map, int file, long from, long to) {
        MapRun run = map.run(file, from);
        LiveMap.Stretch s = map.begin(file, from);
        for (long at = from; at < to; at += 15_000) {
            HeardWords heard = new HeardWords();
            long end = Math.min(to, at + 15_000);
            for (long ms = (at + 499) / 500 * 500; ms < end; ms += 500) {
                heard.add(file == 0 ? -1 : book.id(TEXT[(file - 1) * PER_CHAPTER + (int) (ms / 500)]), ms);
            }
            run.add(heard);
            map.update(s, run, end, end >= map.duration(file));
        }
    }
}
