package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.audiobookcompanion.AppInsides;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadsound.AudioPieces;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The map made on the device, on a made-up book of 6000 words read at 2 words a second in 3 files of 1000 s. */
public final class LiveMapTest {
    static final int WORDS = 6000, PER_BLOCK = 50;
    static final List<String> texts = new ArrayList<>();
    static final String[] words = new String[WORDS];
    static BookWords book;

    public static void main(String[] args) throws Exception {
        Random random = new Random(5);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < WORDS; i++) {
            words[i] = "w" + Integer.toString(random.nextInt(300), 36);
            text.append(words[i]).append(i % 7 == 6 ? ". " : " ");
            if (i % PER_BLOCK == PER_BLOCK - 1) {
                texts.add(text.toString());
                texts.add(null);
                text.setLength(0);
            }
        }
        book = new BookWords(texts);
        check(book.size() == WORDS, "words");
        words();
        times();
        pieces();
        followsAndFinds();
        skips();
        noWayBack();
        tailStays();
        notInTheText();
        shortPieceAfterGap();
        otherWordsInstead();
        goesOnAfterTail();
        rejectedStaysRejected();
        goesOnInShortPieces();
        goesOnOverPieces();
        phraseAgain();
        quotedBefore();
        quotedInOtherStretches();
        repeated();
        agreement();
        shortFile();
        search();
        searchInPart();
        firstWordsUnheard();
        rounds();
        roundLength();
        System.out.println("LiveMapTest: OK");
    }

    /** REC-09: a round of a playing voice ends with a quarter of an hour ahead of it. */
    static void roundLength() {
        java.util.function.IntPredicate none = f -> false;
        for (long ahead : new long[]{15 * 60_000 - 1, 15 * 60_000}) {
            LiveMap live = new LiveMap(book, "b", List.of("a"), new long[]{60 * 60_000});
            live.update(live.begin(0, 0), live.run(0, 0), ahead, false);
            check((AppInsides.next(live, 0, 0, true, true, true, none) != null) == (ahead < 15 * 60_000), "a round with " + ahead);
        }
    }

    /** When the next stretch is wanted: rounds for a playing voice, a little for a paused one, nothing behind a dark screen. */
    static void rounds() {
        LiveMap live = new LiveMap(book, "b", List.of("a", "b"), new long[]{1000, 1000});
        java.util.function.IntPredicate none = f -> false;
        check(new LiveMap.Point(0, 500).equals(AppInsides.next(live, 0, 500, true, false, false, none)), "nothing known");
        check(AppInsides.next(live, 0, 500, false, false, true, none) == null, "paused in the dark");
        check(AppInsides.next(live, 0, 500, true, true, false, f -> f == 0) == null, "broken file");
        live.update(live.begin(0, 0), live.run(0, 0), 4 * 60_000, false);
        check(AppInsides.next(live, 0, 0, true, true, false, none) == null, "enough ahead");
        check(AppInsides.next(live, 0, 0, true, true, true, none).ms() == 4 * 60_000, "the round goes on");
        check(AppInsides.next(live, 0, 0, false, true, true, none) == null, "paused: enough");
        check(AppInsides.next(live, 0, 90_000, true, false, false, none).ms() == 4 * 60_000, "a new round");
        check(live.follows(new long[]{0, 1000}, 0, 5000) && !live.follows(new long[]{0, 1000}, 0, 5 * 60_000)
                && !live.follows(null, 0, 0), "follows");
        check(new BookWords(List.of("The cat and the dog went to the end of the road")).english()
                && !new BookWords(List.of("Der Hund und die Katze gingen ans Ende der Straße")).english(), "english");
    }

    static void words() {
        BookWords b = new BookWords(List.of("Mr. Smith had two dogs, didn’t he?"));
        HeardWords w = HeardWords.of(new String[]{" Mister", " Smith", " had", " 2", " _dog", "s_,", " didn", "'t", " he", "?"},
                new float[]{0, 1, 2, 3, 4, 4.5f, 5, 5.2f, 6, 6.1f}, 500, b);
        check(w.size == 7, "size " + w.size);
        for (int i = 0; i < 7; i++) check(w.ids[i] == b.word(i) && w.times[i] == 500 + i * 1000, "word " + i);
        check(b.id("cat") == -1, "unknown word");
    }

    static void times() {
        int rate = 16000;
        float[] sound = new float[rate * 4];   // loud, silent from 1 s to 2 s
        for (int i = 0; i < sound.length; i++) sound[i] = i >= rate && i < 2 * rate ? 0 : (float) Math.sin(i * .3) * .3f;
        HeardWords w = new HeardWords();
        w.add(1, 100);
        w.add(2, 1300);
        w.add(3, 1900);
        w.add(4, 3000);
        WordTimes.correct(w, sound, rate, 10_000);
        check(w.times[0] == 10_400 && w.times[1] == 12_000 && w.times[2] == 12_000 && w.times[3] == 13_300, "corrected times");
        // A piece begins with the rest of the pause it is cut in, however short
        float[] cut = new float[2000];
        java.util.Arrays.fill(cut, 140, 2000, 1);
        HeardWords first = new HeardWords();
        first.add(1, 100);
        first.add(2, 300);
        WordTimes.correct(first, cut, 1000, 0);
        check(first.times[0] == 140 && first.times[1] == 600, "the first word of a piece");
        first = new HeardWords();
        first.add(1, 0);
        first.add(2, 80);
        WordTimes.correct(first, cut, 1000, 0);
        check(first.times[0] == 140 && first.times[1] == 380, "the second word of a piece");
    }

    static void pieces() {
        int rate = 1000;
        AudioPieces p = new AudioPieces(rate);
        float[] sound = new float[40 * rate];
        java.util.Arrays.fill(sound, 1);
        for (int i = 6800; i < 7000; i++) sound[i] = 0;
        p.add(sound, 8000);
        check(p.take(false) == null, "too little sound");
        p.add(sound, 32000);
        check(p.take(false).length == 6900 && p.startMs() == 6900, "cut in the pause");
        check(p.take(false).length >= 12500 && p.take(false) == null, "long piece");
        check(p.take(true).length > 0 && p.take(true) == null && p.startMs() == 40000, "the rest");
    }

    /** What is heard from a place: every tenth word misheard. */
    static HeardWords hear(int file, long from, long to) {
        HeardWords w = new HeardWords();
        for (int i = file * 2000 + (int) ((from + 499) / 500); i < WORDS && i < (file + 1) * 2000 && i * 500L - file * 1_000_000L < to; i++) {
            w.add(i % 10 == 3 ? -1 : book.id(words[i]), i * 500L - file * 1_000_000L);
        }
        return w;
    }

    static void listen(LiveMap map, int file, long from, long to) {
        MapRun run = map.run(file, from);
        LiveMap.Stretch s = map.begin(file, from);
        for (long at = from; at < to; at += 20_000) {
            long end = Math.min(to, at + 20_000);
            run.add(hear(file, at, end));
            map.update(s, run, end, end >= 1_000_000);
        }
    }

    static LiveMap map() {
        LiveMap map = new LiveMap(book, "Book", List.of("a", "b", "c"), new long[]{1000, 1000, 1000});
        for (int f = 0; f < 3; f++) map.setDuration(f, 1_000_000);
        return map;
    }

    static Position position(int word) { return new Position(book.block(word), book.offset(word)); }

    /** A sentence is 7 words, 3.5 s. The voice has gone on for minutes since the map was taken. */
    static void skips() {
        List<Block> blocks = new ArrayList<>();
        for (String t : texts) blocks.add(new Block(t == null ? Block.EMPTY : Block.PARAGRAPH, 0, t == null ? "" : t.replace(". w", ". W"), null));
        Sentences sentences = Sentences.of(new Book("Book", "", "en", blocks, List.of()));
        LiveMap map = map();
        listen(map, 1, 0, 100_000);
        SyncMap old = map.snapshot();
        listen(map, 1, 100_000, 300_000);
        SyncMap m = map.snapshot();
        long[] back = sentences.skip(m, m::timeOf, map, 1, 250_000, -1), next = sentences.skip(m, m::timeOf, map, 1, 250_000, 1);
        check(back[0] == 1 && back[1] < 250_000 && back[1] > 242_000, "back by a sentence");
        check(next[0] == 1 && next[1] > 250_000 && next[1] < 254_000, "on by a sentence");
        check(sentences.skip(old, old::timeOf, map, 1, 250_000, -1)[1] < 100_000, "an old map leads minutes back: a new one is taken first");
        check(sentences.skip(m, m::timeOf, map, 1, 350_000, -1) == null, "not listened to: by seconds");
        check(sentences.skip(m, m::timeOf, map, 1, 299_900, 1) == null, "the next sentence is not heard yet: by seconds");
        check(sentences.skip(m, m::timeOf, map, 0, 5_000, 1) == null, "before everything heard");
    }

    static void followsAndFinds() throws Exception {
        LiveMap map = map();
        check(!map.snapshot().complete() && map.missing(0, 5).equals(new LiveMap.Point(0, 5)), "empty");
        listen(map, 1, 100_000, 200_000);
        SyncMap m = map.snapshot();
        check(m.heardAt(1, 150_000).equals(position(2300)), "word heard");
        check(map.covers(1, 150_000) && !map.covers(1, 200_000) && !map.covers(1, 99_000), "covers");
        check(m.timeOf(position(2300))[1] == 150_000, "time");
        check(m.timeOf(position(1000)) == null && !m.knows(position(1000)), "not known before");
        check(m.timeOf(position(2500)) == null && !m.knows(position(2500)), "not known after");
        check(map.nextFrom(1, 0) == 100_000, "next");
        listen(map, 1, 0, 100_000);
        listen(map, 0, 900_000, 1_000_000);
        m = map.snapshot();
        check(m.knows(position(1900)) && m.knows(position(2003)) && m.timeOf(position(2003))[1] == 2000, "joined over the files");
        check(map.missing(0, 950_000).equals(new LiveMap.Point(1, 200_000)), "missing after three stretches");
        check(map.between(0, 950_000, new LiveMap.Point(1, 200_000)) == 250_000, "ahead");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        map.write(out);
        LiveMap copy = map();
        check(copy.read(new ByteArrayInputStream(out.toByteArray())), "read");
        check(copy.snapshot().size() == m.size() && copy.missing(0, 950_000).equals(new LiveMap.Point(1, 200_000)), "the same map");
        check(!copy.read(new ByteArrayInputStream(out.toByteArray(), 0, out.size() - 20)), "cut file");
        LiveMap other = new LiveMap(book, "Book", List.of("a", "b", "c"), new long[]{1000, 1001, 1000});
        check(!other.read(new ByteArrayInputStream(out.toByteArray())) && other.snapshot().size() == 0, "other audio");
        List<String> swapped = new java.util.ArrayList<>(List.of(String.join(" ", words)));
        String text = swapped.get(0);
        swapped.set(0, text.substring(text.indexOf(' ') + 1) + " " + words[0]);
        other = new LiveMap(new BookWords(swapped), "Book", List.of("a", "b", "c"), new long[]{1000, 1000, 1000});
        check(other.book().size() == book.size() && !other.read(new ByteArrayInputStream(out.toByteArray())), "as many other words");
    }

    /** A passage from before the place reached does not put the words out of order. */
    static void noWayBack() {
        LiveMap map = map();
        MapRun run = map.run(0, 0);
        run.add(hear(0, 500_000, 520_000));
        int size = run.size();
        run.add(hear(0, 100_000, 120_000));
        for (int i = 1; i < run.size(); i++) check(run.place(i) > run.place(i - 1), "in order");
        run.add(hear(0, 520_000, 540_000));
        check(run.size() > size && run.place(run.size() - 1) > 1060, "goes on");
    }

    /** What the voice says after the text, as at the end of a file, does not take the last words found away. */
    static void tailStays() {
        MapRun run = map().run(0, 0);
        run.add(hear(0, 0, 20_000));
        int size = run.size();
        check(run.settled() < size && run.place(size - 1) == 39, "words after the last anchor");
        for (int piece = 0; piece < 10; piece++) {   // more than is kept to be matched anew
            HeardWords other = new HeardWords();
            for (int i = 0; i < 30; i++) other.add(-1, 20_000 + piece * 15_000 + i * 500);
            check(!run.add(other), "not in the text");
            check(run.size() == size && run.place(size - 1) == 39 && run.time(size - 1) == 19_500, "the tail stays");
        }
        HeardWords one = new HeardWords();
        one.add(-1, 175_000);
        for (HeardWords last : List.of(one, new HeardWords())) {   // a short piece, silence
            run.add(last);
            check(run.size() == size && run.place(size - 1) == 39, "the tail stays after a short piece");
        }
        // A longer piece looks at more of the book, where another sequence is the unique one
        BookWords small = new BookWords(List.of("one two three four five nine ten red blue green gray pink black white gold sand one two three four five"));
        for (int more = 0; more < 4; more++) {
            run = new MapRun(small, 0, small.size(), 0);
            HeardWords heard = new HeardWords();
            int at = 0;
            for (String word : "nine ten red blue green gray pink black white gold sand lost one two three four five".split(" "))
                heard.add(word.equals("lost") ? -1 : small.id(word), 500L * at++);
            run.add(heard);
            size = run.size();
            check(size > 0, "found");
            for (int i = 0; i < more; i++) {
                one = new HeardWords();
                one.add(-1, 500L * at++);
                run.add(one);
                check(run.size() == size, "nothing is lost after " + (i + 1) + " unknown words: " + run.size() + " of " + size);
            }
        }
        // The end which has become unique is settled: it outlives the words kept to be matched anew
        small = new BookWords(List.of("red blue green gold one two three four five six seven eight red blue green gold silver copper"));
        run = new MapRun(small, 0, small.size(), 0);
        long at = 0;
        for (String piece : List.of("one two three four five six seven eight lost red blue green gold", "lost", "lost ".repeat(210).trim(), "silver copper")) {
            HeardWords heard = new HeardWords();
            for (String word : piece.split(" ")) heard.add(word.equals("lost") ? -1 : small.id(word), at += 500);
            run.add(heard);
        }
        check(run.size() == 14 && run.place(13) == 17, "goes on after a long stretch of unknown words: " + run.size());
        run = map().run(0, 0);
        run.add(hear(0, 0, 20_000));
        HeardWords other = new HeardWords();
        for (int i = 0; i < 10; i++) other.add(-1, 20_000 + i * 500);
        run.add(other);
        HeardWords on = hear(0, 20_000, 40_000);
        for (int i = 0; i < on.size; i++) on.times[i] += 5000;
        check(run.add(on), "goes on after it");
        for (int i = 1; i < run.size(); i++) check(run.place(i) > run.place(i - 1) && run.time(i) >= run.time(i - 1), "each word once");
        check(run.size() > size && run.place(run.size() - 1) == 79, "up to the last word");
    }

    /**
     * Another text is read in the middle of the book, with a few words that happen to follow each other in the book too: none of it
     * gets a time, and the words before and after it keep theirs. Next to the text such words cannot be told from it. skipped: words of the book that are not read after it.
     */
    static void notInTheText() {
        for (int pieces : new int[]{1, 3, 6, 12}) for (int skipped : new int[]{0, 100, 240}) {
            String what = pieces + " other pieces, " + skipped + " words left out: ";
            MapRun run = map().run(0, 0);
            run.add(hear(0, 0, 20_000));
            run.add(hear(0, 20_000, 39_000));
            check(run.place(run.size() - 1) == 77, what + "up to the other text");
            int before = run.size();
            for (int piece = 0; piece < pieces; piece++) {
                HeardWords other = new HeardWords();
                for (int i = 0; i < 40; i++) {
                    // Pairs of words from the part left out, and from what follows
                    int pair = 78 + (piece * 37 + i / 10 * 23) % (skipped + 40);
                    boolean known = i > 12 && i < 28 && (i % 10 == 4 || i % 10 == 5);
                    other.add(known ? book.id(words[pair + i % 10 - 4]) : -1, 100_000 + piece * 20_000 + i * 500);
                }
                run.add(other);
            }
            for (int piece = 0; piece < 3; piece++) {
                HeardWords on = hear(0, 39_000 + skipped * 500 + piece * 20_000, 59_000 + skipped * 500 + piece * 20_000);
                for (int i = 0; i < on.size; i++) on.times[i] += 1_000_000;
                check(run.add(on), what + "goes on after it");
            }
            int after = 0;
            for (int i = 0; i < run.size(); i++) {
                long time = run.time(i);
                check(time < 39_000 || time >= 1_000_000, what + "word " + run.place(i) + " in the other text at " + time);
                check(run.place(i) == (time < 1_000_000 ? time : time - 1_000_000) / 500, what + "word " + run.place(i) + " at " + time);
                if (time >= 1_000_000) after++;
            }
            check(run.size() - after == before, what + "words before it: " + (run.size() - after) + " of " + before);
            check(after >= 104, what + "words after it: " + after);
        }
    }

    /** The voice leaves out a part of the text, and a piece of a few words is the last one: it is looked for in the whole book too. */
    static void shortPieceAfterGap() {
        MapRun run = map().run(0, 0);
        run.add(hear(0, 0, 20_000));
        int size = run.size();
        HeardWords last = new HeardWords();
        check(run.add(last), "silence is not another text");
        for (int i = 1004; i < 1011; i++) last.add(book.id(words[i]), i * 500);
        check(run.add(last) && run.size() == size + 7 && run.place(size) == 1004, "a short piece after a gap: " + run.size() + " of " + (size + 7));
    }

    /** Words of the book, and unknown ones for the numbers below zero. */
    static HeardWords said(long at, int... places) {
        HeardWords w = new HeardWords();
        for (int place : places) w.add(place < 0 ? -1 : book.id(words[place]), at += 500);
        return w;
    }

    static int[] places(int from, int to) { return java.util.stream.IntStream.range(from, to).toArray(); }

    /** As many other words are said instead of a part of the text. */
    static void otherWordsInstead() {
        int[] heard = places(0, 100);
        for (int i = 30; i < 70; i++) heard[i] = -1;
        heard[50] = 44;
        heard[51] = 45;
        MapRun run = map().run(0, 0);
        run.add(said(0, heard));
        check(run.size() == 60, "none of the other words has a time: " + run.size());
        for (int i = 0; i < run.size(); i++) check(run.time(i) == (run.place(i) + 1) * 500L, "word " + run.place(i) + " at " + run.time(i));
    }

    /** The last words found are not settled yet, something else is said, and the text goes on with two words. */
    static void goesOnAfterTail() {
        for (int cut : new int[]{0, 15, 16}) {   // the piece ends before the other words, after them, between the two words
            int[] other = new int[17];
            java.util.Arrays.fill(other, -1);
            other[15] = 38;
            other[16] = 39;
            MapRun run = map().run(0, 0);
            run.add(said(0, places(0, 38)));
            if (cut > 0) run.add(said(20_000, java.util.Arrays.copyOf(other, cut)));
            run.add(said(20_000 + cut * 500, java.util.Arrays.copyOfRange(other, cut, 17)));
            int size = run.size();
            // Two words are too few for a long piece, and one is not looked for: they are found with the next piece
            check(size == (cut == 15 ? 40 : 38) || cut == 16 && size == 40, "goes on after " + cut + ": " + size);
            run.add(said(30_000, places(40, 60)));
            check(run.size() == 60, "and on: " + run.size());
        }
    }

    /** A few words of a piece that does not belong to the book are like a place far on: silence or a word after it do not confirm it. */
    static void rejectedStaysRejected() {
        MapRun run = map().run(0, 0);
        run.add(said(0, places(0, 20)));
        int[] other = new int[40];
        java.util.Arrays.fill(other, -1);
        for (int i = 0; i < 6; i++) other[20 + i] = 1000 + i;
        check(!run.add(said(20_000, other)), "another text");
        run.add(new HeardWords());
        run.add(said(41_000, -1));
        run.add(said(42_000, -1, -1, -1));
        check(run.size() == 20 && run.place(19) == 19, "still another text: " + run.size());
        run.add(said(50_000, places(20, 40)));
        check(run.size() == 40, "goes on");
        // The same with a place so near that it is looked for without the whole book
        run = map().run(0, 0);
        run.add(said(0, places(0, 20)));
        for (int i = 0; i < 6; i++) other[20 + i] = 60 + i;
        check(!run.add(said(20_000, other)), "another text with near words");
        run.add(new HeardWords());
        check(run.size() == 20, "silence after near words: " + run.size());
        // The words before it are not settled yet
        run = map().run(0, 0);
        run.add(said(0, places(0, 20)));
        run.add(said(10_000, 20, 21, -1, -1, 22, 23, -1, -1, 24, 25, -1, -1, 26, 27, -1, -1, 28, 29, -1, -1, 30, 31, -1, -1, 32, 33, -1, -1, 34, 35,
                -1, -1, 36, 37, 38, 39));
        int size = run.size();
        int[] third = new int[20];
        java.util.Arrays.fill(third, -1);
        third[0] = 40;
        third[1] = 41;
        check(!run.add(said(40_000, third)), "a third text");
        run.add(new HeardWords());
        check(run.size() == size, "silence after two words that fit: " + run.size() + " of " + size);
    }

    /** The text goes on with the last two words of a piece of other words, and with one word of the next piece. */
    static void goesOnOverPieces() {
        MapRun run = map().run(0, 0);
        run.add(said(0, places(0, 20)));
        int[] other = new int[17];
        java.util.Arrays.fill(other, -1);
        other[15] = 20;
        other[16] = 21;
        check(!run.add(said(10_000, other)), "two words of a long piece");
        run.add(said(18_500, 22));
        check(run.size() == 23 && run.place(22) == 22, "three words in two pieces: " + run.size());
    }

    /** After other words the text goes on in short pieces; what they bring is not lost with the next long one. */
    static void goesOnInShortPieces() {
        MapRun run = map().run(0, 0);
        run.add(said(0, places(0, 40)));
        int[] other = new int[100];
        java.util.Arrays.fill(other, -1);
        run.add(said(20_000, other));
        run.add(said(70_000, -1, 40, 41, -1, -1, -1));
        check(run.size() == 40, "two of six words: " + run.size());
        run.add(said(73_000, 40, 41, 42));
        check(run.size() == 43, "a short piece: " + run.size());
        run.add(said(74_500, 43, 44, 45));
        check(run.size() == 46, "one more: " + run.size());
        int[] on = places(46, 90);
        java.util.Arrays.fill(on, 0, 15, -1);
        run.add(said(76_000, on));
        check(run.size() >= 46 + 28, "a long piece: " + run.size());   // the last word may wait for the next piece
        for (int i = 1; i < run.size(); i++) check(run.place(i) > run.place(i - 1) && run.time(i) > run.time(i - 1), "in order");
    }

    /** A phrase of the words found last comes again further on: it does not hide the place where the text goes on. */
    static void phraseAgain() {
        StringBuilder text = new StringBuilder("one two three four five six seven eight nine ten one two three four five six seven eight nine");
        for (int i = 0; i < 200; i++) text.append(" left").append(Integer.toString(i, 36)).append('x');
        text.append(" red blue green gold silver copper iron");
        text.append(" lead tin one two three four five six seven eight nine");
        BookWords b = new BookWords(List.of(text.toString()));
        MapRun run = new MapRun(b, 0, b.size(), 0);
        long at = 0;
        for (String piece : List.of("one two three four five six seven eight nine", "red blue green gold silver copper iron")) {
            HeardWords heard = new HeardWords();
            for (String word : piece.split(" ")) heard.add(b.id(word), at += 500);
            run.add(heard);
        }
        check(run.size() == 16 && run.place(15) == b.size() - 12, "the text goes on: " + run.size());
    }

    /** The words from..to of the book, said from this moment on. */
    static HeardWords say(int from, int to, long at) {
        HeardWords w = new HeardWords();
        for (int i = from; i < to; i++) w.add(i % 10 == 3 ? -1 : book.id(words[i]), at + (i - from) * 500L);
        return w;
    }

    static HeardWords unknown(int count, long at) {
        HeardWords w = new HeardWords();
        for (int i = 0; i < count; i++) w.add(-1, at + i * 500L);
        return w;
    }

    static void inOrder(MapRun run) {
        for (int i = 1; i < run.size(); i++) check(run.place(i) > run.place(i - 1) && run.time(i) > run.time(i - 1), "in order");
    }

    /** An introduction that is not in the text quotes the book, once or more; then the book is read from its start. */
    static void quotedBefore() {
        for (int[] quotes : new int[][]{{5000}, {4000, 5000}, {5000, 4000}, {5000, 3000, 4000, 2000}, {5000, 4000, 3000, 2000},
                {5800, 5000, 4500, 4000, 3500, 3000, 2500, 2000}, {50}, {5000, 15}}) {
            MapRun run = map().run(0, 0);
            long at = 0;
            for (int quote : quotes) {
                run.add(unknown(40, at));
                run.add(say(quote, quote + 40, at + 20_000));
                check(run.size() > 0, "a quotation is found");
                run.add(unknown(40, at + 40_000));
                at += 60_000;
            }
            for (int i = 0; i < 1000; i += 40) run.add(say(i, i + 40, at + i * 500L));
            inOrder(run);
            check(run.time(0) >= at && run.place(0) < 5, "from the first words on: " + run.place(0));
            check(run.size() >= 880, "as many as without the quotations: " + run.size());
            for (int i = 0; i < run.size(); i++) check(run.time(i) == at + run.place(i) * 500L, "times");
            check(run.settled() > 800, "settled");
        }
    }

    /** The quotation is in a stretch heard at another time: before the place in the sound, or, from a part read already, after it. */
    static void quotedInOtherStretches() throws Exception {
        LiveMap map = map();
        MapRun run = map.run(2, 900_000);
        LiveMap.Stretch s = map.begin(2, 900_000);
        run.add(say(10, 50, 900_000));
        map.update(s, run, 940_000, false);
        check(map.find(10) != null, "a quotation at the end");
        s = map.begin(0, 0);
        run = new MapRun(book, 0, book.size(), -1);   // both are found only if the second one was not bounded by the first
        run.add(say(5000, 5040, 0));
        map.update(s, run, 40_000, false);
        check(map.find(5000) != null && map.givenUp() == 0, "found as said");
        run = map.run(0, 40_000);
        s = map.begin(0, 40_000);
        for (int i = 0; i < 1000; i += 40) {
            run.add(say(i, i + 40, 40_000 + i * 500L));
            map.update(s, run, 60_000 + i * 500L, false);
        }
        check(map.snapshot().size() >= 880 && map.snapshot().size() == run.size(), "only the words of this stretch: " + map.snapshot().size());
        check(map.find(5000) == null && map.givenUp() > 0 && map.find(10).at().file() == 0, "the quotations have no time");
        for (int word : new int[]{0, 30, 500, 990}) check(map.timeOf(word).equals(new LiveMap.Point(0, 40_000 + word * 500L)), "time of " + word);
        check(map.missing(0, 0).equals(new LiveMap.Point(0, 540_000)), "all the sound is listened to");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        map.write(out);
        LiveMap copy = map();
        check(copy.read(new ByteArrayInputStream(out.toByteArray())) && copy.snapshot().size() == run.size(), "read again");
        // The next words found in the sound after it still bound what comes before them
        map = map();
        listen(map, 0, 600_000, 700_000);
        run = map.run(1, 0);
        s = map.begin(1, 0);
        for (int i = 100; i < 1500; i += 40) run.add(say(i, i + 40, i * 500L));
        map.update(s, run, 750_000, false);
        SyncMap snapshot = map.snapshot();
        check(snapshot.size() == run.size(), "one of the two places is given up");
        map = map();
        listen(map, 2, 0, 100_000);
        run = map.run(0, 0);
        run.add(say(3950, 3990, 0));
        for (int i = 3600; i < 4120; i += 40) run.add(say(i, i + 40, (i - 3500) * 500L));
        inOrder(run);
        check(run.moved() && run.size() > 330 && run.place(run.size() - 1) < 4000, "up to the words after it: " + run.place(run.size() - 1));
        // Samples of the first chapters; a long quotation from the third one is not a reason to give them up
        map = map();
        listen(map, 1, 0, 20_000);
        run = map.run(0, 0);
        s = map.begin(0, 0);
        for (int i = 3000; i < 3160; i += 40) {
            run.add(say(i, i + 40, (i - 3000) * 500L));
            map.update(s, run, (i - 2960) * 500L, false);
        }
        check(map.find(2005) != null && map.givenUp() == 0, "the sample stays");
    }

    /** Both places the voice is followed from come together: which one is right is told by the words before that. */
    static void agreement() {
        // A quotation heard before, from near the start: the book is read from its first word on
        LiveMap map = map();
        LiveMap.Stretch s = map.begin(0, 0);
        MapRun run = map.run(0, 0);
        run.add(say(100, 140, 0));
        map.update(s, run, 40_000, false);
        run = map.run(0, 40_000);
        s = map.begin(0, 40_000);
        for (int i = 0; i < 1000; i += 40) {
            run.add(say(i, i + 40, 40_000 + i * 500L));
            map.update(s, run, 60_000 + i * 500L, false);
        }
        check(map.givenUp() > 0 && run.size() >= 880 && map.snapshot().size() == run.size(), "the book from its start: " + run.size());
        check(!run.lost(), "followed from one place");
        // The same with a quotation in this stretch, and one heard after it that bounds the text
        for (int end : new int[]{100, 105, 120}) {
            map = map();
            s = map.begin(2, 0);
            run = map.run(2, 0);
            run.add(say(end, end + 40, 0));
            map.update(s, run, 20_000, false);
            run = map.run(0, 0);
            s = map.begin(0, 0);
            run.add(say(40, 80, 0));
            for (int i = 0; i < 600; i += 40) {
                run.add(say(i, i + 40, 20_000 + i * 500L));
                map.update(s, run, 40_000 + i * 500L, false);
            }
            for (int word : new int[]{0, 50, 110, 500}) {
                check(new LiveMap.Point(0, 20_000 + word * 500L).equals(map.timeOf(word)), end + ": time of " + word + ": " + map.timeOf(word));
            }
        }
        // A sample that the text goes on after: the words both places share say nothing against it, whatever pieces they come in
        for (int piece : new int[]{20, 40}) {
            map = map();
            s = map.begin(0, 0);
            run = map.run(0, 0);
            run.add(say(170, 190, 0));
            map.update(s, run, 10_000, false);
            run = map.run(0, 10_000);
            s = map.begin(0, 10_000);
            for (int i = 0; i < 160; i += 40) run.add(say(i, i + 40, 10_000 + i * 500L));
            for (int i = 190; i < 390; i += piece) {
                run.add(say(i, i + piece, 10_000 + i * 500L));
                map.update(s, run, 20_000 + i * 500L, false);
            }
            check(map.givenUp() == 0 && map.timeOf(170).equals(new LiveMap.Point(0, 0)), piece + ": the sample stays");
        }
        // A quotation from the very start, a few words after the first one
        for (int quote : new int[]{4, 10, 12}) {
            run = map().run(0, 0);
            run.add(say(quote, quote + 40, 0));
            run.add(unknown(40, 20_000));
            for (int i = 0; i < 400; i += 40) run.add(say(i, i + 40, 40_000 + i * 500L));
            inOrder(run);
            check(run.time(0) == 40_000 && run.place(0) == 0 && !run.lost(), quote + ": from the first word on");
        }
        // Said again at once, and made out a little better or worse, or with another last word: the first time stays
        for (int missed : new int[]{0, 1, 2, 3}) {
            for (int again : new int[]{920, 960, 990}) {
                run = map().run(0, 0);
                for (int i = 0; i < 1000; i += 40) run.add(i >= 920 ? without(say(i, i + 40, i * 500L), 7, missed) : say(i, i + 40, i * 500L));
                long at = 500_000;
                for (int i = again; i < 1000; i += 40) run.add(say(i, Math.min(1000, i + 40), at + (i - again) * 500L));
                at += (1000 - again) * 500L;
                for (int i = 1000; i < 1200; i += 40) run.add(say(i, i + 40, at + (i - 1000) * 500L));
                inOrder(run);
                check(!run.moved() && !run.lost(), missed + ", " + again + ": the first time stays");
            }
        }
    }

    /** The same words, some of them not made out: so many of each {@code every}. */
    static HeardWords without(HeardWords w, int every, int count) {
        HeardWords left = new HeardWords();
        for (int i = 0; i < w.size; i++) left.add(i % every < count && i % every % 2 == 0 ? -1 : w.ids[i], w.times[i]);
        return left;
    }

    /** The first file of the book ends before it outweighs a quotation heard earlier: its words have no time. Those of the next one have. */
    static void shortFile() {
        for (int quote : new int[]{5000, 300}) {
            LiveMap map = map();
            LiveMap.Stretch s = map.begin(0, 0);
            MapRun run = map.run(0, 0);
            run.add(say(quote, quote + 40, 0));
            map.update(s, run, 100_000, true);
            run = map.run(1, 0);
            s = map.begin(1, 0);
            for (int i = 0; i < 120; i += 40) {
                run.add(say(i, i + 40, i * 500L));
                map.update(s, run, 20_000 + i * 500L, i == 80);
            }
            check(map.givenUp() == 0 && map.find(quote) != null, "not enough yet");
            run = map.run(2, 0);
            s = map.begin(2, 0);
            for (int i = 120; i < 1000; i += 40) {
                run.add(say(i, i + 40, (i - 120) * 500L));
                map.update(s, run, 20_000 + (i - 120) * 500L, false);
            }
            check(map.givenUp() > 0, "the quotation is given up");
            check(map.timeOf(50) == null, "no wrong time for the words of the first file: " + map.timeOf(50));
            check(new LiveMap.Point(2, 190_000).equals(map.timeOf(500)), "and of the next: " + map.timeOf(500));
        }
    }

    /** A part of the text read already is said again: it is not a reason to give anything up, and the book goes on. */
    static void repeated() {
        for (int again : new int[]{0, 700, 900}) {
            LiveMap map = map();
            MapRun run = map.run(0, 0);
            for (int i = 0; i < 1000; i += 40) run.add(say(i, i + 40, i * 500L));
            int size = run.size();
            for (int i = again; i < again + 80; i += 40) run.add(say(i, i + 40, (1000 + i - again) * 500L));
            check(run.size() == size && !run.moved(), "nothing changes: " + run.size() + " of " + size);
            for (int i = 1000; i < 1200; i += 40) run.add(say(i, i + 40, (80 + i) * 500L));
            inOrder(run);
            check(run.size() >= size + 175 && !run.moved(), "goes on: " + run.size());
            check(!run.lost(), "followed from one place again");
        }
    }

    /** As MapMaker looks for a chapter. */
    static void search() {
        for (int word : new int[]{0, 700, 1999, 2000, 4321, 5990}) {
            LiveMap map = map();
            listen(map, 1, 500_000, 520_000);
            int tries = 0;
            for (; map.timeOf(word) == null; tries++) {
                check(tries < 6, "found after " + tries);
                LiveMap.Point p = map.guess(word, f -> 1_000_000);
                check(p != null, "a guess");
                listen(map, p.file(), p.ms(), Math.min(1_000_000, Math.min(p.ms() + 40_000, map.nextFrom(p.file(), p.ms()))));
            }
            LiveMap.Point at = map.timeOf(word);
            check(Math.abs(at.file() * 1_000_000L + at.ms() - word * 500L) <= 1500, "place of " + word + ": " + at);
        }
    }

    /** The first words after the start of a file or of a probe are not made out. */
    static void firstWordsUnheard() {
        LiveMap map = map();
        for (long from : new long[]{0, 500_000}) {
            MapRun run = map.run(1, from);
            run.add(hear(1, from + 2500, from + 40_000));
            map.update(map.begin(1, from), run, from + 40_000, false);
        }
        LiveMap.Point at = map.timeOf(2000);
        check(at != null && at.file() == 1 && at.ms() == 0, "the start of a file: " + at);
        check(map.timeOf(3000) == null, "may be before the probe");
        check(map.timeOf(1980) == null, "in the file before");
    }

    /** The folder has only the first file of the book, or only a file from its middle. */
    static void searchInPart() {
        for (int word : new int[]{900, 1500, 1950}) {
            LiveMap map = new LiveMap(book, "Book", List.of("a"), new long[]{1000});
            listen(map, 0, 0, 100_000);
            int tries = 0;
            for (; map.timeOf(word) == null; tries++) {
                check(tries < 3, "found in a part after " + tries);
                LiveMap.Point p = map.guess(word, f -> 1_000_000);
                check(p != null, "a guess in a part");
                listen(map, 0, p.ms(), Math.min(1_000_000, Math.min(p.ms() + 40_000, map.nextFrom(0, p.ms()))));
            }
        }
        LiveMap map = new LiveMap(book, "Book", List.of("a"), new long[]{1000});
        listen(map, 0, 0, 100_000);
        for (int tries = 0; ; tries++) {   // a chapter that is not in the audio
            check(tries < 5, "gives up");
            LiveMap.Point p = map.guess(5000, f -> 1_000_000);
            if (p == null) break;
            listen(map, 0, p.ms(), Math.min(1_000_000, p.ms() + 40_000));
        }
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
