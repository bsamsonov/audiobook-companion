package io.github.bsamsonov.audiobookcompanion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.IntPredicate;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The chapters of a made-up book of 6000 words, read in 3 files of 1000 s, now faster and now slower. */
final class ChapterSearchTest {
    private static final int WORDS = 6000, PER_BLOCK = 50;
    private static final long FILE_MS = 1_000_000;
    private static final IntPredicate NONE = f -> false;
    private static final String[] TEXT = new String[WORDS];
    private static BookWords book;

    public static void main(String[] args) throws Exception {
        Random random = new Random(11);
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < WORDS; i += PER_BLOCK) {
            for (int k = i; k < i + PER_BLOCK; k++) TEXT[k] = "w" + Integer.toString(random.nextInt(300), 36);
            texts.add(String.join(" ", Arrays.copyOfRange(TEXT, i, i + PER_BLOCK)));
        }
        book = new BookWords(texts);
        eq(WORDS, book.size());
        findsAll();
        order();
        voiceBeforeFirstWord();
        wrongLength();
        fileStarts();
        otherSideOfFoundWord();
        notRead();
        hopeless();
        nothingToGoBy();
        introduction();
        otherBook();
        firstPlaces();
        introductionOfEveryFile();
        brokenFile();
        endOfProbe();
        lengths();
        quotedBefore();
        System.out.println("ChapterSearchTest: ok");
    }

    /** A quotation at the start of the sound leaves no room for the chapters before it. Once it is given up they are looked for. */
    private static void quotedBefore() {
        Sound sound = new Sound(3, 0, 60_000);
        LiveMap map = sound.map();
        MapRun run = map.run(0, 0);
        LiveMap.Stretch s = map.begin(0, 0);
        HeardWords quotation = new HeardWords();
        for (int i = 0; i < 40; i++) quotation.add(book.id(TEXT[5900 + i]), i * 500L);
        run.add(quotation);
        map.update(s, run, 60_000, false);
        ChapterSearch search = new ChapterSearch(map, new int[]{0, 1500, 3000, 4500});
        eq(null, search.next(0, 30_000, NONE));
        sound.listen(map, new Listened.Point(0, 60_000), -1, 120_000);
        eq(1, map.givenUp());
        ChapterSearch.Target target = search.next(0, 100_000, NONE);
        eq(1500, target.word());
        for (int i = 0; target != null && i < 40; i++) {
            sound.listen(map, target.from(), target.word(), 0);
            target = search.next(0, 100_000, NONE);
        }
        for (int word : new int[]{1500, 3000, 4500}) eq(true, map.timeOf(word) != null);
    }

    // ---------------------------------------------------------------- the sound

    /** When the words are read: the first ones may be left out, and something else said for so long before the rest. */
    private static final class Sound {
        final long[] at = new long[WORDS];
        final int files, unread;
        /** Something else is said for so long at the start of every third of the book. */
        long everyMs;

        Sound(int files, int unread, long otherMs) {
            this.files = files;
            this.unread = unread;
            Random random = new Random(3);
            double[] ends = new double[WORDS + 1];
            double pace = 1;
            for (int i = 0; i < WORDS; i++) {
                if (i % 100 == 0) pace = 0.6 + random.nextDouble() * 0.8;
                ends[i + 1] = ends[i] + pace;
            }
            int perFile = WORDS / 3;
            for (int i = 0; i < WORDS; i++) {   // every third of the book takes as long as the others
                int first = i / perFile * perFile;
                long skip = first == 0 ? otherMs : 0;
                int from = first == 0 ? unread : first;
                double share = (ends[i] - ends[from]) / (ends[first + perFile] - ends[from]);
                at[i] = first / perFile * FILE_MS + skip + (long) (share * (FILE_MS - skip));
            }
        }

        static Sound introduced(long everyMs) {
            Sound sound = new Sound(3, 0, 0);
            sound.everyMs = everyMs;
            for (int i = 0; i < WORDS; i++) {
                long in = sound.at[i] % FILE_MS;
                sound.at[i] += everyMs - in * everyMs / FILE_MS;
            }
            return sound;
        }

        LiveMap map() {
            LiveMap map = new LiveMap(book, "Book", List.of("a", "b", "c").subList(0, files), sizes(files));
            for (int f = 0; f < files; f++) map.setDuration(f, length());
            return map;
        }

        long length() { return 3 * FILE_MS / files; }

        /** One word in ten is misheard; what is not in the text is heard as words of no book. */
        HeardWords hear(long from, long to) {
            HeardWords heard = new HeardWords();
            Random random = new Random(from);
            for (long ms = from; ms < Math.min(to, at[unread]); ms += 500) heard.add(-1, ms);
            for (long ms = from; ms < to && ms % FILE_MS < everyMs; ms += 500) heard.add(-1, ms);
            for (int i = unread; i < WORDS; i++) {
                if (at[i] >= from && at[i] < to) heard.add(random.nextInt(10) == 0 ? -1 : book.id(TEXT[i]), at[i]);
            }
            return heard;
        }

        /** As MapMaker listens to it: in pieces, up to the next stretch. word: of the chapter, -1: for so long. */
        void listen(LiveMap map, Listened.Point from, int word, long forMs) {
            int file = from.file(), lost = 0;
            long shift = file * length(), stop = Math.min(length(), map.nextFrom(file, from.ms()));
            if (word < 0) stop = Math.min(stop, from.ms() + forMs);
            MapRun run = map.run(file, from.ms());
            LiveMap.Stretch s = map.begin(file, from.ms());
            long at = from.ms();
            for (boolean first = true; at < stop; first = false) {
                long end = Math.min(stop, at + (first ? 9_000 : 25_000));
                HeardWords heard = hear(shift + at, shift + end);
                for (int i = 0; i < heard.size; i++) heard.times[i] -= shift;
                if (!run.add(heard)) lost++;
                map.update(s, run, end, end >= length());
                at = end;
                int last = run.size() == 0 ? -1 : run.place(run.size() - 1);
                if (word >= 0 && ChapterSearch.over(word, last, lost, at - from.ms())) break;
            }
        }
    }

    private static long[] sizes(int files) {
        long[] sizes = new long[files];
        Arrays.fill(sizes, 3000 / files);
        return sizes;
    }

    /** Gives every probe its sound; the probes of every chapter. */
    private static TreeMap<Integer, Integer> run(ChapterSearch search, LiveMap map, Sound sound, int file, long ms) {
        TreeMap<Integer, Integer> probes = new TreeMap<>();
        for (ChapterSearch.Target t; (t = search.next(file, ms, NONE)) != null;) {
            int n = probes.merge(t.word(), 1, Integer::sum);
            check(n <= 6, "chapter " + t.word() + ": probe " + n);
            sound.listen(map, t.from(), t.word(), 0);
        }
        return probes;
    }

    // ---------------------------------------------------------------- the checks

    private static void findsAll() {
        int[] files = {0, 2000, 4000}, many = new int[20];
        for (int i = 0; i < many.length; i++) many[i] = i * 300;
        for (int[] words : new int[][]{files, many}) for (int count : new int[]{3, 1}) for (int voice : new int[]{0, 2600, 5900}) {
            Sound sound = new Sound(count, 0, 0);
            LiveMap map = sound.map();
            int file = (int) (sound.at[voice] / sound.length());
            long ms = sound.at[voice] % sound.length();
            sound.listen(map, new Listened.Point(file, ms), -1, 40_000);
            run(new ChapterSearch(map, words), map, sound, file, ms + 10_000);
            for (int word : words) {
                String chapter = "chapter " + word + " of " + words.length + ", files " + count + ", voice " + voice;
                Listened.Point p = map.timeOf(word);
                check(p != null, chapter + " is not found");
                long off = Math.abs(p.file() * sound.length() + p.ms() - sound.at[word]);
                check(off <= 15_000, chapter + ": " + off + " ms off");
            }
        }
    }

    /** The probes find nothing and leave nothing here: only the order and the number are seen. */
    private static void order() {
        Sound sound = new Sound(3, 0, 0);
        LiveMap map = sound.map();
        long ms = sound.at[3000] - FILE_MS;
        sound.listen(map, new Listened.Point(1, ms), -1, 40_000);
        ChapterSearch search = new ChapterSearch(map, new int[]{500, 1500, 2500, 3500, 4500, 5500});
        List<Integer> got = new ArrayList<>();
        for (ChapterSearch.Target t; got.size() < 100 && (t = search.next(1, ms + 20_000, NONE)) != null;) got.add(t.word());
        List<Integer> want = new ArrayList<>();
        for (int round = 0; round < 2; round++) {
            for (int word : new int[]{3500, 4500, 5500, 2500, 1500, 500}) want.addAll(List.of(word, word, word));
        }
        eq(want, got);
        // The voice has gone on meanwhile
        search = new ChapterSearch(map, new int[]{500, 3500});
        eq(500, search.next(0, 0, NONE).word());
        eq(3500, search.next(1, ms + 20_000, NONE).word());
    }

    /** The voice stands at the number of a chapter, just before the first word found: the last chapter is behind it, not all are ahead. */
    private static void voiceBeforeFirstWord() {
        Sound sound = new Sound(3, 0, 0);
        LiveMap map = sound.map();
        long ms = sound.at[3000] - FILE_MS;
        sound.listen(map, new Listened.Point(1, ms), -1, 40_000);
        int[] words = {500, 1500, 2500, 3500, 4500};
        eq(3500, new ChapterSearch(map, words).next(1, ms - 2_000, NONE).word());
        eq(2500, new ChapterSearch(map, new int[]{500, 1500, 2500}).next(1, ms - 2_000, NONE).word());
        // Words found far ahead tell nothing about the place of the voice
        eq(500, new ChapterSearch(map, words).next(1, ms - 200_000, NONE).word());
    }

    /** One file joined from several: it tells the length of the first of them, and nothing further can be found until it is counted. */
    private static void wrongLength() {
        Sound sound = new Sound(1, 0, 0);
        int[] words = {0, 1500, 3000, 4500, 5700};
        for (boolean counted : new boolean[]{false, true}) {
            LiveMap map = sound.map();
            map.setDuration(0, 120_000);
            if (counted) check(map.counted(0, sound.length()), "the length is not corrected");
            sound.listen(map, new Listened.Point(0, 0), -1, 40_000);
            run(new ChapterSearch(map, words), map, sound, 0, 10_000);
            for (int i = 1; i < words.length; i++) eq(counted, map.timeOf(words[i]) != null);
        }
        LiveMap map = sound.map();
        check(!map.counted(0, sound.length() + 900), "a little difference is a new length");
        eq(sound.length(), map.duration(0));
    }

    private static void fileStarts() {
        Sound sound = new Sound(3, 0, 0);
        int moved = 0;
        for (int unknown = -1; unknown < 3; unknown++) for (int word = 200; word < WORDS; word += 10) {
            LiveMap map = sound.map();
            sound.listen(map, new Listened.Point(0, 0), -1, 40_000);
            if (unknown >= 0) map.setDuration(unknown, 0);
            Listened.Point guess = map.guess(word, map::duration), want = guess;
            if (guess == null) continue;
            long at = guess.file() * FILE_MS + guess.ms();
            // The start of the first file is listened to
            for (int f = 1; f < 3; f++) {
                boolean known = unknown < 0 || unknown >= Math.max(f, guess.file());
                if (known && Math.abs(at - f * FILE_MS) < 120_000) want = new Listened.Point(f, 0);
            }
            if (unknown < 0 && !want.equals(guess)) moved++;
            ChapterSearch search = new ChapterSearch(map, new int[]{word});
            eq(want, search.next(0, 0, NONE).from());
            eq(want, search.next(0, 0, NONE).from());   // until it is listened to
            sound.listen(map, want, -1, 20_000);
            ChapterSearch.Target third = search.next(0, 0, NONE);
            check(third == null || !third.from().equals(want), "the same place again: " + want);
        }
        check(moved > 80, "probes at the start of a file: " + moved);
    }

    /** The voice began near the start of a file: what comes after it is not looked for before it. */
    private static void otherSideOfFoundWord() {
        Sound sound = new Sound(3, 0, 0);
        LiveMap map = sound.map();
        sound.listen(map, new Listened.Point(1, 20_000), -1, 40_000);
        int after = 2000;
        while (sound.at[after] < FILE_MS + 70_000) after++;
        Listened.Point from = new ChapterSearch(map, new int[]{after}).next(1, 30_000, NONE).from();
        check(from.file() == 1 && from.ms() >= 60_000, "after the voice: " + from);
        eq(new Listened.Point(1, 0), new ChapterSearch(map, new int[]{2000}).next(1, 30_000, NONE).from());
    }

    /** The preface is not read, something else is said for ten minutes in its place. */
    private static void notRead() throws Exception {
        Sound sound = new Sound(3, 600, 600_000);
        LiveMap map = sound.map();
        sound.listen(map, new Listened.Point(0, 610_000), -1, 40_000);
        int[] words = {100, 600, 2000, 4000};
        TreeMap<Integer, Integer> probes = run(new ChapterSearch(map, words), map, sound, 0, 620_000);
        eq(6, probes.get(100));
        eq(null, map.timeOf(100));
        for (int word : new int[]{600, 2000, 4000}) check(map.timeOf(word) != null, "chapter " + word);
        check(map.guess(100, map::duration) != null, "there is sound left in its place");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        map.write(out);
        LiveMap again = sound.map();
        check(again.read(new ByteArrayInputStream(out.toByteArray())), "read");
        eq(null, new ChapterSearch(again, words).next(0, 620_000, NONE));
    }

    /** Three stretches of something else around a chapter, and only when the book is opened. */
    private static void hopeless() {
        Sound sound = new Sound(3, 600, 600_000);
        LiveMap map = sound.map();
        sound.listen(map, new Listened.Point(0, 650_000), -1, 40_000);
        for (int i = 0; i < 2; i++) sound.listen(map, new Listened.Point(0, i * 100_000), -1, 9_000);
        ChapterSearch search = new ChapterSearch(map, new int[]{100});
        eq(100, search.next(0, 655_000, NONE).word());
        sound.listen(map, new Listened.Point(0, 300_000), -1, 9_000);
        eq(3, map.emptyAround(100));
        eq(100, search.next(0, 655_000, NONE).word());
        eq(null, new ChapterSearch(map, new int[]{100}).next(0, 655_000, NONE));
        // The book was closed while the first of several chapters was looked for: the others are still to be looked for
        check(new ChapterSearch(map, new int[]{100, 300, 500}).next(0, 655_000, NONE) != null, "closed early");
        // Behind the words found they are not around it
        eq(0, map.emptyAround(3000));
        eq(3000, new ChapterSearch(map, new int[]{100, 3000}).next(0, 655_000, NONE).word());
    }

    private static void nothingToGoBy() {
        Sound sound = new Sound(3, 600, 600_000);
        LiveMap map = sound.map();
        ChapterSearch search = new ChapterSearch(map, new int[]{2000});
        eq(null, search.next(0, 0, NONE));
        sound.listen(map, new Listened.Point(0, 0), -1, 40_000);
        eq(null, search.next(0, 0, NONE));   // listened to, but not a word of the text
        sound.listen(map, new Listened.Point(0, 650_000), -1, 40_000);
        eq(2000, search.next(0, 0, NONE).word());
        eq(null, new ChapterSearch(map, new int[0]).next(0, 0, NONE));
    }

    /** The sound begins with something that is not in the text: a word of it is found further on, then the chapters. */
    private static void introduction() {
        for (int files : new int[]{3, 1}) for (long other : new long[]{70_000, 400_000}) {
            Sound sound = new Sound(files, 0, other);
            LiveMap map = sound.map();
            sound.listen(map, new Listened.Point(0, 0), -1, 60_000);
            eq(0, map.snapshot().size());
            int[] words = {0, 1000, 3000, 5000};
            ChapterSearch search = new ChapterSearch(map, words);
            eq(null, search.next(0, 0, NONE));
            int probes = 0;
            for (ChapterSearch.Target t; (t = search.first(1, NONE)) != null; probes++) sound.listen(map, t.from(), t.word(), 0);
            eq(1, probes);
            check(map.snapshot().size() > 0, "a word of the text");
            run(search, map, sound, 0, 0);
            for (int i = 1; i < words.length; i++) near(sound, map, words[i]);
            if (other == 70_000) near(sound, map, 0);
        }
        // A file that cannot be read is passed over
        LiveMap map = new Sound(3, 0, 70_000).map();
        eq(0, new ChapterSearch(map, new int[]{0}).first(1, f -> f > 0).from().file());
        ChapterSearch again = new ChapterSearch(map, new int[]{0});
        eq(null, again.first(1, f -> true));
        eq(3000, again.first(1, NONE).word());   // it can be read now
        // Listened to here and there in a long introduction before: that tells nothing about the rest of the book
        Sound sound = new Sound(3, 0, 600_000);
        map = sound.map();
        for (int i = 0; i < 12; i++) sound.listen(map, new Listened.Point(0, i * 40_000), -1, 9_000);
        eq(3000, new ChapterSearch(map, new int[]{0}).first(1, NONE).word());
    }

    /** The text is of another book: a few probes, and not again and again when the book is opened. */
    private static void otherBook() {
        Sound sound = new Sound(3, WORDS - 1, 990_000);
        sound.at[WORDS - 1] = Long.MAX_VALUE;
        LiveMap map = sound.map();
        sound.listen(map, new Listened.Point(0, 0), -1, 60_000);
        int all = 0;
        for (int open = 0; open < 5; open++) {
            ChapterSearch search = new ChapterSearch(map, new int[]{0, 3000});
            int probes = 0;
            for (ChapterSearch.Target t; (t = search.first(1, NONE)) != null; probes++) {
                check(!map.covers(t.from().file(), t.from().ms()), "listened to already: " + t);
                sound.listen(map, t.from(), t.word(), 0);
            }
            check(probes <= 5, "probes: " + probes);
            eq(null, search.next(0, 0, NONE));
            eq(null, search.first(2, NONE));   // Play once more
            all += probes;
        }
        eq(0, map.snapshot().size());
        eq(5, all);
        // A probe that leaves no trace, a file that cannot be read, is repeated only when another place is chosen
        ChapterSearch search = new ChapterSearch(sound.map(), new int[]{0});
        for (int i = 0; i < 5; i++) check(search.first(1, NONE) != null, "probe " + i);
        eq(null, search.first(1, NONE));
        eq(3000, search.first(2, NONE).word());
    }

    /** What was listened to at a place or before it does not count as a try of the place itself, unless it was enough. */
    private static void firstPlaces() {
        Sound sound = new Sound(3, WORDS - 1, 990_000);
        sound.at[WORDS - 1] = Long.MAX_VALUE;
        // A probe broken off after a few seconds: it goes on from there
        LiveMap map = sound.map();
        ChapterSearch.Target t = new ChapterSearch(map, new int[]{0}).first(1, NONE);
        sound.listen(map, t.from(), -1, 5_000);
        ChapterSearch.Target more = new ChapterSearch(map, new int[]{0}).first(1, NONE);
        eq(t.word(), more.word());
        eq(new Listened.Point(t.from().file(), t.from().ms() + 5_000), more.from());
        // The same while the book stays open: the screen went dark, and nobody pressed anything
        map = sound.map();
        ChapterSearch open = new ChapterSearch(map, new int[]{0});
        t = open.first(1, NONE);
        sound.listen(map, t.from(), -1, 5_000);
        eq(more, open.first(1, NONE));
        check(open.first(1, NONE).word() != t.word(), "nothing more is heard there: not again");
        // Files of unknown length: a place in another file is its start, not listened to yet
        map = new LiveMap(book, "Book", List.of("a", "b", "c"), sizes(3));
        sound.listen(map, new Listened.Point(0, 0), -1, 180_000);
        eq(new Listened.Point(1, 0), new ChapterSearch(map, new int[]{0}).first(1, NONE).from());
        // The end of the book is listened to: not the start of it instead
        map = sound.map();
        sound.listen(map, new Listened.Point(2, 100_000), -1, 900_000);
        ChapterSearch search = new ChapterSearch(map, new int[]{0});
        int probes = 0;
        for (; (t = search.first(1, NONE)) != null; probes++) {
            check(t.from().file() != 2 && t.from().ms() > 0, "a place of its own: " + t);
            sound.listen(map, t.from(), t.word(), 0);
        }
        eq(4, probes);
    }

    /** "This is a recording of...", in every file. */
    private static void introductionOfEveryFile() {
        for (long ms : new long[]{8_000, 30_000, 55_000, 90_000}) {
            Sound sound = Sound.introduced(ms);
            LiveMap map = sound.map();
            sound.listen(map, new Listened.Point(0, 0), -1, 60_000);
            int[] words = {0, 2000, 4000};
            ChapterSearch search = new ChapterSearch(map, words);
            for (ChapterSearch.Target t; (t = search.first(1, NONE)) != null;) sound.listen(map, t.from(), t.word(), 0);
            run(search, map, sound, 0, 0);
            for (int word : words) near(sound, map, word);
        }
    }

    /** The chapter is found: at its first words, or at the start of the file they come in. */
    private static void near(Sound sound, LiveMap map, int word) {
        Listened.Point p = map.timeOf(word);
        check(p != null, "chapter " + word + " is not found");
        long at = p.file() * sound.length() + p.ms();
        boolean start = p.ms() == 0 && sound.at[word] / sound.length() == p.file();
        check(start || at >= sound.at[word] && at < sound.at[word] + 30_000, "chapter " + word + ": " + at + ", not " + sound.at[word]);
    }

    private static void brokenFile() {
        Sound sound = new Sound(3, 0, 0);
        LiveMap map = sound.map();
        sound.listen(map, new Listened.Point(0, 0), -1, 40_000);
        ChapterSearch search = new ChapterSearch(map, new int[]{1000, 3000, 5000});
        List<Integer> got = new ArrayList<>();
        for (ChapterSearch.Target t; got.size() < 100 && (t = search.next(0, 0, f -> f == 1)) != null;) {
            check(t.from().file() != 1, "a broken file");
            got.add(t.word());
        }
        eq(List.of(1000, 1000, 1000, 5000, 5000, 5000, 1000, 1000, 1000, 5000, 5000, 5000), got);
        eq(3000, search.next(0, 0, NONE).word());   // another place is chosen: the file is tried again
        // Near the start of a broken file: the place itself
        int near = 1900;
        Listened.Point guess = map.guess(near, map::duration);
        eq(0, guess.file());
        eq(new Listened.Point(1, 0), new ChapterSearch(map, new int[]{near}).next(0, 0, NONE).from());
        eq(guess, new ChapterSearch(map, new int[]{near}).next(0, 0, f -> f == 1).from());
    }

    private static void endOfProbe() {
        eq(false, ChapterSearch.over(1000, -1, 0, 9_000));
        eq(true, ChapterSearch.over(1000, 1000, 0, 9_000));
        eq(false, ChapterSearch.over(1000, 999, 0, 9_000));
        eq(false, ChapterSearch.over(1000, 850, 2, 59_999));
        eq(true, ChapterSearch.over(1000, 849, 0, 9_000));
        eq(true, ChapterSearch.over(1000, -1, 3, 9_000));
        eq(true, ChapterSearch.over(1000, 990, 0, 60_000));
    }

    /** The screen counts from the start of the book as soon as the lengths are in the map it is given. */
    private static void lengths() {
        Sound sound = new Sound(3, 0, 0);
        LiveMap map = sound.map();
        map.setDuration(0, 0);
        sound.listen(map, new Listened.Point(1, 0), -1, 40_000);
        eq(-1L, map.snapshot().bookTime(1, 0));
        map.setDuration(0, FILE_MS);
        map.rebuild();
        eq(FILE_MS, map.snapshot().bookTime(1, 0));
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
