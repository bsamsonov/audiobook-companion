package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.HeardText.Part;
import io.github.bsamsonov.audiobookcompanion.HeardText.Word;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.TocEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class HeardBookTest {
    private static final HeardBook.Labels LABELS = new HeardBook.Labels() {
        public String file(int n) { return "File " + n; }
        public String gap(long ms) { return "Gap " + ms; }
    };

    public static void main(String[] args) {
        paragraphs();
        tail();
        gaps();
        headings();
        capitals();
        firstWords();
        silence();
        contents();
        titleAtFileEnd();
        intro();
        names();
        fileNumbers();
        ownNames();
        places();
        growing();
        randomParts();
        timing();
        System.out.println("HeardBookTest: OK");
    }

    private static Word word(String text, String after, long ms) {
        return new Word(" ", text, after, ms, ms, ms);
    }

    /** Times of consecutive tokens, with one space before each. */
    private static List<Word> phrase(String text, long... gaps) {
        String[] tokens = text.split(" ");
        float[] seconds = new float[tokens.length];
        long ms = 0;
        for (int i = 0; i < tokens.length; i++) {
            tokens[i] = " " + tokens[i];
            if (i > 0) ms += i <= gaps.length ? gaps[i - 1] : 200;
            seconds[i] = ms / 1000f;
        }
        return HeardText.words(tokens, seconds, 0);
    }

    private static Part part(int file, List<Word> words) {
        return new Part(file, 0, words.isEmpty() ? 0 : words.get(words.size() - 1).last() + 500, true, words);
    }

    private static HeardBook single(List<Word> words) {
        return HeardBook.of("Novel", List.of("a.mp3"), new long[]{0}, List.of(part(0, words)), LABELS);
    }

    private static List<String> texts(HeardBook book) {
        List<String> texts = new ArrayList<>();
        for (Block b : book.book.blocks) texts.add(b.text);
        return texts;
    }

    private static List<String> titles(HeardBook book) {
        List<String> titles = new ArrayList<>();
        for (TocEntry e : book.book.toc) titles.add(e.title);
        return titles;
    }

    private static void paragraphs() {
        String[][] pairs = {{"hello", "world"}, {"hello.", "world"}, {"\"hello,\"", "\"world\""},
                {"hello.", "\"world\""}, {"\"hello.\"", "world"}};
        long[] thresholds = {100000, 1400, 0, 800, 1000};
        for (int k = 0; k < pairs.length; k++) {
            String phrase = String.join(" ", pairs[k]);
            eq(k == 0 ? 1 : 2, single(phrase(phrase, thresholds[k])).book.blocks.size());
            eq(1, single(phrase(phrase, thresholds[k] - 1)).book.blocks.size());
        }
        // The time corrected for highlighting does not decide paragraphs.
        eq(2, single(List.of(new Word(" ", "hello", ".", 0, 0, 100),
                new Word(" ", "world", "", 200, 1600, 1700))).book.blocks.size());
        List<Word> words = new ArrayList<>();
        for (int i = 0; i < 230; i++) {
            String after = i == 118 || i == 119 ? "." : "";
            words.add(word("w", after, i * 600L));
        }
        eq(120, count(single(words).book.blocks.get(0).text));
        words.clear();
        for (int i = 0; i < 230; i++) words.add(word("w", i == 198 || i == 199 ? "." : "", i * 100L));
        eq(200, count(single(words).book.blocks.get(0).text));
        words.clear();
        for (int i = 0; i < 250; i++) words.add(word("w", "", i * 2000L));
        eq(1, single(words).book.blocks.size());
    }

    private static int count(String text) {
        int n = 0;
        for (var m = BookWords.WORD.matcher(text); m.find();) n++;
        return n;
    }

    private static void tail() {
        List<Word> words = phrase("A sentence. unfinished words", 200, 200, 200);
        HeardBook b = HeardBook.of("Novel", List.of("a"), new long[]{0},
                List.of(new Part(0, 0, 1000, false, words)), LABELS);
        eq(List.of("A sentence.", "Gap -1"), texts(b));
        eq(2, b.map.size());
        eq(400L, b.gaps.get(0).from());   // from the first word left out
        eq(new Position(1, 0), b.place(0, 600));
        List<Word> incomplete = phrase("some unfinished words");
        b = HeardBook.of("Novel", List.of("a"), new long[]{0},
                List.of(new Part(0, 0, 1000, false, incomplete)), LABELS);
        eq(List.of("some unfinished words", "Gap -1"), texts(b));
        List<Word> later = List.of(word("finish", ".", 1100));
        b = HeardBook.of("Novel", List.of("a"), new long[]{1500},
                List.of(new Part(0, 0, 1000, false, words), new Part(0, 1050, 1500, true, later)), LABELS);
        eq(List.of("A sentence. unfinished words finish."), texts(b));
        eq(5, b.map.size());
        b = HeardBook.of("Novel", List.of("a", "b"), new long[]{1000, 1000},
                List.of(part(0, incomplete), part(1, later)), LABELS);
        eq(List.of("some unfinished words", "finish."), texts(b));
    }

    private static void gaps() {
        HeardBook b = HeardBook.of("Novel", List.of("a", "b", "c", "d"), new long[]{8000, 500, 0, 2500},
                List.of(new Part(0, 1500, 3500, false, List.of(word("first", ".", 1600))),
                        new Part(0, 5500, 6500, false, List.of(word("second", ".", 5600))),
                        new Part(3, 0, 2500, true, List.of(word("last", ".", 100)))), LABELS);
        eq(List.of("Gap 1500", "first.", "Gap 2000", "second.", "Gap 1500", "Gap 500", "Gap -1", "last."), texts(b));
        eq(List.of(new HeardBook.Gap(0, 0, 0, 1500), new HeardBook.Gap(2, 0, 3500, 5500),
                new HeardBook.Gap(4, 0, 6500, 8000), new HeardBook.Gap(5, 1, 0, 500), new HeardBook.Gap(6, 2, 0, -1)), b.gaps);
        // The voice is past the text made so far; the end of a file and the silence before a word count too
        for (long ms : new long[]{0, 1500, 4000, 5550, 7000, 8000, 8020}) eq(true, b.unmade(0, ms));
        for (long ms : new long[]{1600, 3400, 5600, 6400}) eq(false, b.unmade(0, ms));
        eq(true, b.unmade(3, 50));
        eq(false, b.unmade(3, 2500));
        for (HeardBook.Gap gap : b.gaps) {
            Position p = new Position(gap.block(), 0);
            eq(false, b.map.knows(p));
            eq(null, b.map.timeOf(p));
        }
        eq(3, b.map.size());
        eq(new Position(1, 0), b.map.at(0, 3000));
        eq(new Position(3, 0), b.map.at(0, 6000));
        eq(new Position(7, 0), b.map.at(3, 200));
        eq(5600L, b.map.timeOf(new Position(3, 0))[1]);
        eq(8000L, b.map.duration(0));
        for (int f = 0; f < 4; f++) {
            TocEntry entry = b.book.toc.get(f);
            eq(f, (int) b.timeOf(entry)[0]);
            eq(0L, b.timeOf(entry)[1]);
            eq(entry, Chapters.current(b.book.toc, entry.block));
        }
        // An ignored hole still separates the recognised stretches.
        b = HeardBook.of("Novel", List.of("a"), new long[]{3000},
                List.of(new Part(0, 0, 1000, false, List.of(word("first", "", 200))),
                        new Part(0, 1800, 3000, true, List.of(word("second", "", 1900)))), LABELS);
        eq(List.of("first", "second"), texts(b));
        eq(false, b.map.knows(new Position(0, 5)));
        eq(0, b.gaps.size());
    }

    private static void headings() {
        HeardBook b = single(phrase("CHAPTER THREE. THE CASTLE. It was cold", 100, 100, 100, 700, 100, 100));
        eq(List.of("Chapter Three. The Castle.", "It was cold"), texts(b));
        eq(List.of("3. The Castle"), titles(b));
        eq(Block.HEADING, b.book.blocks.get(0).kind);
        eq(7, b.map.size());
        eq(new Position(0, 8), b.map.at(0, 100));
        b = single(phrase("\"well-known,\" don’t stop."));
        eq(List.of("\"well-known,\" don’t stop."), texts(b));
        eq(new Position(0, 14), b.map.at(0, 200));
        eq(0L, b.map.timeOf(new Position(0, 6))[1]);
        eq(4, b.map.size());
        eq(List.of("Chapter 4"), titles(single(phrase("CHAPTER IV. It was cold and dark and the wind blew", 200, 700))));
        eq(List.of("4. The Gate"), titles(single(phrase("CHAPTER IV THE GATE. It was cold", 200, 800, 200, 700))));
        eq(List.of("Chapter 99"), titles(single(phrase("CHAPTER NINETY-NINE.", 200))));
        eq(List.of("Chapter 72"), titles(single(phrase("CHAPTER 72.", 200))));
        for (String name : List.of("Prologue", "Epilogue", "Introduction", "Foreword", "Afterword", "Interlude")) {
            b = single(phrase(name.toUpperCase(java.util.Locale.ROOT) + ". Some other words are spoken in the rest of this book", 700, 100));
            eq(List.of(name), titles(b));
            eq(Block.HEADING, b.book.blocks.get(0).kind);
        }
        eq(List.of("Part 2"), titles(single(phrase("PART TWO."))));
        eq(List.of("Book 10"), titles(single(phrase("BOOK X."))));
        for (String text : List.of("Chapter without number", "I am here", "We read chapter one", "Part of it", "Book of words",
                "Three people came and went and went again without further ado")) {
            b = single(phrase(text));
            eq(List.of("a"), titles(b));
            eq(Block.PARAGRAPH, b.book.blocks.get(0).kind);
        }
        eq(List.of("3. A Beginning"), titles(single(phrase("Three A Beginning The house", 100, 100, 700, 200))));
        b = single(phrase("Chapter One a b c d e f g h i j", 100));
        eq("Chapter One", b.book.blocks.get(0).text);
        eq("a b c d e f g h i j", b.book.blocks.get(1).text);
        b = single(phrase("Chapter One a b c d e f g h i", 100, 100, 100, 100, 100, 100, 100, 100, 100, 700));
        eq("Chapter One a b c d e f g h", b.book.blocks.get(0).text);
        b = single(phrase("some words chapter 2. More words are spoken in the remainder of this file", 100, 900, 100, 700, 100));
        eq(List.of("Chapter 2"), titles(b));
        eq("some words", b.book.blocks.get(0).text);
        eq(Block.HEADING, b.book.blocks.get(1).kind);
        b = single(phrase("some words chapter 2. More words are spoken in the remainder of this file", 100, 899, 100, 700, 100));
        eq(List.of("a"), titles(b));
        // With no pause after the number: a sentence that goes on is not a heading
        b = single(phrase("some words. Part one of the plan was to wait and see what the others do", 100, 900));
        eq(List.of("a"), titles(b));
        eq(1L, b.book.blocks.stream().filter(block -> block.kind == Block.PARAGRAPH).count());
        eq(List.of("a"), titles(single(phrase("some words. Part one of the plan failed. The others went on without it", 100, 900, 100, 100, 100, 100, 100, 900))));
        eq(List.of("Chapter 3"), titles(single(phrase("some words. Chapter three it was cold and dark and the wind blew hard again", 100, 900, 100, 1000))));
        for (String text : List.of("Chapter one. It was cold and dark and the wind blew hard again",
                "Chapter One It was cold and dark and the wind blew hard again")) {
            eq(1L, titles(single(phrase("some words. " + text, 100, 900))).stream().filter(x -> x.startsWith("Chapter")).count());
        }
        eq(List.of("Part 1"), titles(single(phrase("Part one of the plan was to wait and see what the others do"))));
        eq(List.of("Part 1"), titles(single(phrase("some words. Part one", 100, 900))));
    }

    /** The model writes titles in capitals. */
    private static void capitals() {
        HeardBook b = single(phrase("A PICNIC IN DOVELIN. Beyond the orchard", 100, 100, 100, 700));
        eq(List.of("A Picnic In Dovelin"), titles(b));
        eq(Block.HEADING, b.book.blocks.get(0).kind);
        eq(List.of("A Picnic In Dovelin.", "Beyond the orchard"), texts(b));
        eq(List.of("Mervin"), titles(single(phrase("MERVIN I missed the train", 1600))));
        eq(List.of("The Lost Kite"), titles(single(phrase("THE LOST KITE. I looked up", 100, 100, 900, 1400))));
        // Not a title: the first words of a sentence, something said, too short
        for (String text : List.of("WHEN Dalen fell everyone gasped", "WE HAD a small boat", "\"STOP RIGHT THERE.\" he said", "TV was on")) {
            b = single(phrase(text));
            eq(List.of("a"), titles(b));
            eq(Block.PARAGRAPH, b.book.blocks.get(0).kind);
        }
        // Only the start of a file: a cry in the middle is not a chapter
        eq(List.of("a"), titles(single(phrase("some words. GET OUT OF HERE. he said", 100, 2000, 100, 100, 100, 1000))));
        // The first word after the title does not belong to it, whatever the pauses are
        eq(List.of("20. Nella"), titles(single(phrase("CHAPTER XX NELLA The harbor committee", 100, 800, 600, 1800))));
        eq(List.of("9. If You Don't Lock That Gate The Goats Will Escape"), titles(single(phrase(
                "CHAPTER IX. IF YOU DON'T LOCK THAT GATE THE GOATS WILL ESCAPE. Early in 1906", 100, 500))).stream().map(t -> t.replace("IX.", "IX")).toList());
        b = single(phrase("PART TWO SIX LAMPS CHAPTER ONE LIGHT THEM ALL. Who lit the lamps", 100, 100, 100, 100, 100, 1000, 100, 100, 1000));
        eq(List.of("Part 2. Six Lamps", "1. Light Them All"), titles(b));
        // A chapter that begins right after the title of a story ends it, however short the pause is
        b = single(phrase("THE FINDER CHAPTER I. IN THE DARK TIME. This is the first page", 0, 440, 320, 1080, 0, 0, 200, 1830));
        eq(List.of("The Finder", "1. In The Dark Time"), titles(b));
        eq(List.of("The Finder", "Chapter I. In The Dark Time.", "This is the first page"), texts(b));
        eq(List.of("Otter", "2. The Ship"), titles(single(phrase("OTTER CHAPTER TWO. THE SHIP. He sat on the cart.", 300, 200, 900, 100, 2000))));
        // "Chapter" is a word of the sentence there
        eq(List.of("a"), titles(single(phrase("THE LAST chapter was long", 200, 200))));
    }

    /** A file without a title and with a name that says nothing. */
    private static void firstWords() {
        List<Part> parts = List.of(part(0, phrase("\"Where is my hat?\" the Gardener asked")),
                part(1, phrase("After opening this parcel, Mr. Penwick, the baker from a village smiled brightly")));
        HeardBook b = HeardBook.of("Novel", List.of("01.Novel.mp3", "02.Novel.mp3"), new long[2], parts, LABELS);
        eq(List.of("1. Where is my hat?", "2. After opening this parcel, Mr. Penwick, the baker\u2026"), titles(b));
        eq(Block.PARAGRAPH, b.book.blocks.get(0).kind);
        b = HeardBook.of("Novel", List.of("The Forest.mp3", "The River.mp3"), new long[2], parts, LABELS);
        eq(List.of("The Forest", "The River"), titles(b));
        // A title in small letters is known by the pause after it
        List<Word> vem = new ArrayList<>(List.of(word("Vem", "", 500), word("Lorth", "!", 900)));
        List<Word> fenn = new ArrayList<>(List.of(word("Fenn", "", 500), word("ran", ".", 900)));
        for (int i = 0; i < 9; i++) {
            vem.add(word("they", "", 2100 + i * 200));
            fenn.add(word("they", "", 2100 + i * 200));
        }
        b = HeardBook.of("Novel", List.of("1.mp3", "2.mp3"), new long[2], List.of(part(0, vem), part(1, fenn)), LABELS);
        eq(List.of("1. Vem Lorth", "2. Fenn ran"), titles(b));
        eq(Block.HEADING, b.book.blocks.get(0).kind);
        eq(Block.PARAGRAPH, b.book.blocks.get(2).kind);
        // So is one word, or a plain sentence if the pause is longer
        parts = List.of(part(0, phrase("Neralin Turning at the corner she saw", 1600)),
                part(1, phrase("She sat down. It felt quite warm", 100, 100, 1600)),
                part(2, phrase("Neralin turning at the corner she saw", 1600)),
                part(3, phrase("She sat down. It felt quite warm", 100, 100, 1300)));
        b = HeardBook.of("Novel", List.of("11.Novel.mp3", "12.Novel.mp3", "13.Novel.mp3", "14.Novel.mp3"), new long[4], parts, LABELS);
        eq(List.of("11. Neralin", "12. She sat down", "13. Neralin turning at the corner she saw\u2026",
                "14. She sat down"), titles(b));
        eq(Block.HEADING, b.book.blocks.get(0).kind);
        eq(Block.HEADING, b.book.blocks.get(2).kind);
        eq(Block.PARAGRAPH, b.book.blocks.get(5).kind);
        eq("She sat down.", b.book.blocks.get(2).text);
        // A short file with a title of its own does not announce the next one
        b = HeardBook.of("Novel", List.of("1.Novel.mp3", "2.Novel.mp3"), new long[2],
                List.of(part(0, phrase("Neralin. She sat down.", 1600)), part(1, phrase("the story goes on now"))), LABELS);
        eq(List.of("1. Neralin", "2. the story goes on now\u2026"), titles(b));
        // The start of the file is not heard yet
        b = HeardBook.of("Novel", List.of("1.mp3"), new long[]{9000},
                List.of(new Part(0, 5000, 9000, true, List.of(word("later", ".", 5100), word("words", ".", 5600)))), LABELS);
        eq(List.of("File 1"), titles(b));
    }

    /** A chapter is played from the silence before its title, not from the time its first word is highlighted at. */
    private static void silence() {
        List<Word> words = new ArrayList<>(List.of(new Word("", "THE", "", 406, 106, 226), new Word(" ", "KITES", "", 566, 266, 666)));
        for (int i = 0; i < 9; i++) words.add(word("they", "", 3500 + i * 200));
        HeardBook b = single(words);
        eq(List.of("The Kites"), titles(b));
        eq(0L, b.timeOf(b.book.toc.get(0))[1]);
        eq(new Position(0, 0), b.place(0, 0));
        eq(406L, b.map.timeOf(new Position(0, 0))[1]);
        // Not from inside the words before it
        words.clear();
        String[] said = "PART TWO SIX LAMPS CHAPTER ONE LIGHT THEM ALL".split(" ");
        for (int i = 0; i < said.length; i++) {
            long at = i * 300L + (i >= 4 ? 300 : 0);   // 600 ms from LAMPS to CHAPTER
            words.add(new Word(" ", said[i], i == said.length - 1 ? "." : "", at + 300, at, at));
        }
        words.add(word("Who", "", 5000));
        b = single(words);
        eq(List.of("Part 2. Six Lamps", "1. Light Them All"), titles(b));
        eq(1400L, b.timeOf(b.book.toc.get(1))[1]);
        // Not all of a long silence
        words.clear();
        words.add(new Word("", "Tavren", ".", 14210, 13910, 14390));
        words.add(new Word(" ", "CHAPTER", "", 17950, 16270, 17750));
        words.add(new Word(" ", "I", ".", 18410, 18110, 18110));
        for (int i = 0; i < 9; i++) words.add(word("they", "", 20000 + i * 200));
        b = single(words);
        eq(17350L, b.timeOf(b.book.toc.get(b.book.toc.size() - 1))[1]);
        // The model gave the word before the title in the silence before that word
        words.clear();
        words.add(new Word("", "on", ".", 1000, 100, 100));
        words.add(new Word(" ", "CHAPTER", "", 1400, 1100, 1100));
        words.add(new Word(" ", "TWO", ".", 1700, 1400, 1400));
        for (int i = 0; i < 9; i++) words.add(word("they", "", 3500 + i * 200));
        b = single(words);
        TocEntry two = b.book.toc.get(b.book.toc.size() - 1);
        eq("Chapter 2", two.title);
        eq(1200L, b.timeOf(two)[1]);
        eq(two.block, b.place(0, 1200).block);
        // The first word of the text has the time of the title
        words.clear();
        words.add(new Word("", "on", ".", 1000, 100, 100));
        words.add(new Word(" ", "PROLOGUE", ".", 1200, 1100, 1100));
        for (int i = 0; i < 9; i++) words.add(new Word(" ", "they", "", i == 0 ? 1200 : 3500 + i * 200, 3500 + i * 200, 3500 + i * 200));
        b = single(words);
        TocEntry same = b.book.toc.get(b.book.toc.size() - 1);
        long[] at = b.timeOf(same);
        eq("Prologue", same.title);
        eq(1199L, at[1]);
        eq(same.block, b.place(0, at[1]).block);
    }

    private static void contents() {
        List<String> names = List.of("a", "b", "c");
        List<Part> parts = List.of(part(0, phrase("Chapter One. a b c d e f g h i", 100, 700)),
                part(1, phrase("Chapter Seven. a b c d e f g h i", 100, 700)),
                part(2, phrase("Chapter III. a b c d e f g h i", 100, 700)));
        HeardBook b = HeardBook.of("Novel", names, new long[3], parts, LABELS);
        eq(List.of("Chapter 1", "Chapter 2", "Chapter 3"), titles(b));
        eq("Chapter Seven.", b.book.blocks.get(2).text);
        b = HeardBook.of("Novel", List.of("a", "b"), new long[2],
                List.of(part(0, phrase("some words CHAPTER TWO. A TITLE.", 100, 1000, 100, 100, 100)),
                        part(1, phrase("CHAPTER TWO. A TITLE. the story goes on now", 100, 100, 100, 700))), LABELS);
        eq(List.of("a", "2. A Title"), titles(b));
        TocEntry e = b.book.toc.get(1);
        eq(0L, b.timeOf(e)[0]);
        eq(900L, b.timeOf(e)[1]);   // a little before the word
        eq(new Position(e.block, 0), b.place(0, 900));
        eq(1, b.entryAt(new long[]{0, 900}));
        eq(e, Chapters.current(b.book.toc, b.book.blocks.size() - 1));
        b = HeardBook.of("Novel", List.of("a", "b"), new long[2],
                List.of(part(0, phrase("some words 2. TITLE", 100, 900, 100)),
                        part(1, phrase("the story goes on now"))), LABELS);
        eq(List.of("a", "2. Title"), titles(b));
        b = HeardBook.of("Novel", List.of("a", "b"), new long[2],
                List.of(part(0, phrase("some words I. got an idea", 100, 900, 100, 100, 100)),
                        part(1, phrase("the story goes on now"))), LABELS);
        eq(List.of("a", "b"), titles(b));
        b = HeardBook.of("Novel", List.of("a", "b"), new long[2],
                List.of(part(0, phrase("some words Chapter 3 a b c d", 100, 900, 100, 100, 100, 100, 100)),
                        part(1, phrase("the story goes on now"))), LABELS);
        eq(List.of("a", "3. a b c d"), titles(b));
        b = HeardBook.of("Novel", List.of("a", "b"), new long[2],
                List.of(part(0, phrase("some words Chapter 3 a b c d e", 100, 900, 100, 100, 100, 100, 100, 100)),
                        part(1, phrase("the story goes on now"))), LABELS);
        eq(List.of("3. a b c d e", "b"), titles(b));
        b = single(phrase("some words Chapter 3. a b c d e f g h i", 200, 61_000, 200, 700));
        eq(List.of("a", "Chapter 3"), titles(b));
    }

    /** Only the last seconds of the file are heard, and its end is the title of the next file: what was before it is not known. */
    private static void titleAtFileEnd() {
        long[] none = {};
        eq(List.of("File 1: I may go to bed.", "10. Pracks"), ending("CHAPTER X. PRACKS.", 200, 900));
        eq(List.of("File 1: I may go to bed.", "19. Colden"), ending("CHAPTER NINETEEN. COLDEN."));
        eq(List.of("File 1: I may go to bed.", "Epilogue. Holden"), ending("EPILOGUE. HOLDEN.", 1000));
        // The word "Chapter" is lost
        eq(List.of("File 1: I may go to bed.", "20. Bobby"), ending("XX. BOBBY.", 1000));
        eq(List.of("File 1: I may go to bed.", "34. Holden"), ending("THIRTY FOUR. HOLDEN.", 200, 1000));
        // Nothing but the name is heard of it
        eq(List.of("File 1: I may go to bed.", "Holden"), ending("HOLDEN."));
        eq(List.of("File 1: I may go to bed.", "Of A Sarala"), ending("OF A SARALA."));
        // The next file has a title of its own
        eq(List.of("File 1: I may go to bed.", "2. The Dragon"), titles(HeardBook.of("Novel", List.of("Novel 1.mp3", "Novel 2.mp3"),
                new long[]{90_000, 90_000}, List.of(new Part(0, 0, 3_000, false, phrase("I may go to bed.")),
                        new Part(0, 86_000, 90_000, true, moved(phrase("A DRAGON."), 86_000)),
                        part(1, phrase("CHAPTER II. THE DRAGON. He sat on the cart.", 200, 900, 200, 2000))), LABELS)));
        // After words of the text: only apart from them
        eq(List.of("File 1: I may go to bed.", "Holden"), ending("She was gone. HOLDEN.", 200, 200, 5000));
        // Words of the text
        List<String> plain = List.of("File 1: I may go to bed.", "File 2: He sat on the cart.");
        for (String text : new String[]{"Two people got off Eros.", "One.", "chapter ten.", "Part one of the plan.", "I", "Holden.", "She was gone. HOLDEN.",
                "THE WHITE CITY AT THE CENTER OF THE WORLD.",
                "Chapter ten was the last that he read to them."}) eq(plain, ending(text, none));
        // A chapter without a number between two others: their numbers do not tell the one of the third
        eq(List.of("40. Prax", "Holden", "42. Colden", "42. Bobby"), titles(HeardBook.of("Novel",
                List.of("Novel 1.mp3", "Novel 2.mp3", "Novel 3.mp3", "Novel 4.mp3"), new long[]{90_000, 90_000, 90_000, 90_000}, List.of(
                        part(0, phrase("CHAPTER FORTY. PRAX. I may go to bed.", 200, 900, 2000)),
                        new Part(0, 86_000, 90_000, true, moved(phrase("HOLDEN."), 86_000)),
                        part(1, phrase("He sat on the cart.")),
                        part(2, phrase("CHAPTER FORTY TWO. COLDEN. He sat on the cart.", 200, 200, 900, 2000)),
                        part(3, phrase("CHAPTER XLII. BOBBY. He sat on the cart.", 200, 900, 2000))), LABELS)));
        // A story and its first chapter are two titles there too
        eq(List.of("File 1: I may go to bed.", "The Finder", "Chapter 1"), ending("THE FINDER CHAPTER I."));
        // Nothing comes after the last file: these are its last words
        for (List<Word> last : List.of(phrase("THANK YOU FOR LISTENING."), phrase("XX. BOBBY."),
                phrase("She was gone. THANK YOU FOR LISTENING.", 200, 200, 3000))) {
            eq(List.of("a"), titles(HeardBook.of("Novel", List.of("a.mp3"), new long[]{90_000}, List.of(
                    new Part(0, 86_000, 90_000, true, moved(last, 86_000))), LABELS)));
        }
        eq(List.of("a"), titles(single(phrase("I may go to bed. She was gone. XX. BOBBY.", 200, 200, 200, 200, 200, 200, 200, 1000))));
        // The same words in the middle of the file are not at its end
        List<Word> words = phrase("CHAPTER X. PRACKS.");
        eq(plain, titles(HeardBook.of("Novel", List.of("Novel 1.mp3", "Novel 2.mp3"), new long[]{90_000, 90_000}, List.of(
                part(0, phrase("I may go to bed.")), new Part(0, 60_000, 62_000, false, moved(words, 60_000)),
                part(1, phrase("He sat on the cart."))), LABELS)));
    }

    /** The titles of a book of two files, the first of which ends with these words. */
    private static List<String> ending(String text, long... gaps) {
        Part start = new Part(0, 0, 3_000, false, phrase("I may go to bed."));
        Part end = new Part(0, 86_000, 90_000, true, moved(phrase(text, gaps), 86_000));
        Part next = part(1, phrase("He sat on the cart."));
        return titles(HeardBook.of("Novel", List.of("Novel 1.mp3", "Novel 2.mp3"), new long[]{90_000, 90_000}, List.of(start, end, next), LABELS));
    }

    private static List<Word> moved(List<Word> words, long ms) {
        List<Word> moved = new ArrayList<>();
        for (Word w : words) moved.add(new Word(w.before(), w.text(), w.after(), w.start() + ms, w.first() + ms, w.last() + ms));
        return moved;
    }

    /** What the publisher says before the book is not the title of its first chapter. */
    private static void intro() {
        List<Part> second = List.of(part(1, phrase("CHAPTER TWO. THE RIVER. He sat on the cart.", 200, 900, 200, 2000)));
        String publisher = "This is audible. Recorded books presents a novel. ";
        long[] apart = {200, 200, 900, 200, 200, 200, 200, 3000, 200, 200, 1500};
        HeardBook b = withIntro(phrase(publisher + "A BAD KITE. After the rain", apart), second);
        eq(List.of("1. A Bad Kite", "2. The River"), titles(b));
        eq(List.of("This is audible. Recorded books presents a novel.", "A Bad Kite.", "After the rain"), texts(b).subList(0, 3));
        eq(4900L, b.timeOf(b.book.toc.get(0))[1]);   // just before the title
        // The first words of the book, if it has no title there
        b = withIntro(phrase(publisher + "In the court the sun was high over the trees", apart), second);
        eq(List.of("1. In the court the sun was high over\u2026", "2. The River"), titles(b));
        eq(0L, b.timeOf(b.book.toc.get(0))[1]);
        eq(List.of("Chapter 1", "2. The River"), titles(withIntro(phrase(publisher + "CHAPTER ONE. It was dark and cold there and nobody came out of the house", 200, 200, 900,
                200, 200, 200, 200, 3000, 200, 1500), second)));
        // The silence after the title is longer than the one before it
        eq(List.of("Chapter 1", "2. The River"), titles(withIntro(phrase("This is audible. CHAPTER ONE. It was dark and cold there and nobody came out of the house",
                200, 200, 1000, 200, 2000), second)));
        // No silence heard yet
        eq(List.of("1. Recorded books presents a novel", "2. The River"), titles(withIntro(phrase(publisher.trim(), 200, 200, 900), second)));
        eq(List.of("File 1", "2. The River"), titles(withIntro(phrase("This is audible."), second)));
        // Only the first file has it
        eq(List.of("1. It was dark", "2. This is audible"), titles(HeardBook.of("Novel", List.of("01.Novel.mp3", "02.Novel.mp3"), new long[2],
                List.of(part(0, phrase("It was dark. he")), part(1, phrase("This is audible. He sat on the cart.", 200, 200, 2000))), LABELS)));
    }

    private static HeardBook withIntro(List<Word> words, List<Part> rest) {
        List<Part> parts = new ArrayList<>(rest);
        parts.add(part(0, words));
        return HeardBook.of("Novel", List.of("01.Novel.mp3", "02.Novel.mp3"), new long[2], parts, LABELS);
    }

    private static void names() {
        List<String> names = List.of("01 Novel.mp3", "Track_02.mp3", "003_The_Forest_Chapter_4.mp3",
                "Disc 2 - The River 9.mp3", "05 - Chapter 5.mp3", "file6.mp3");
        HeardBook b = HeardBook.of("Novel", names, new long[names.size()], List.of(), LABELS);
        eq(List.of("File 1", "File 2", "3. The Forest", "The River", "Chapter 5", "File 6"), titles(b));
        eq(List.of("Preface", "Chapter 1"), titles(HeardBook.of("Novel", List.of("01 - Preface.mp3", "02 - Chapter 1.mp3"),
                new long[2], List.of(), LABELS)));
        eq(List.of("File 1", "File 2"), titles(HeardBook.of("Novel", List.of("02.mp3", "Novel.mp3"), new long[2], List.of(), LABELS)));
        eq(List.of("Chapter 1: It was dark.", "Chapter 1: He walked on.", "3. The End"), titles(HeardBook.of("Novel",
                List.of("01 Chapter 1.mp3", "02 Chapter 1.mp3", "03 The End.mp3"), new long[3],
                List.of(part(0, phrase("It was dark. he")), part(1, phrase("He walked on. it"))), LABELS)));
        eq(List.of("7. The Forest"), titles(HeardBook.of("Novel", List.of("07 - The Forest.mp3"), new long[1],
                List.of(part(0, phrase("PART SEVEN. THE FOREST. The story goes on and on and on", 100, 100, 100, 1500))), LABELS)));
        b = HeardBook.of("Novel", List.of("01 Same.mp3", "02_same.mp3"), new long[2], List.of(), LABELS);
        eq(List.of("File 1", "File 2"), titles(b));
        // Even when the other files have spoken headings, the recognised file with no heading has its own entry.
        b = HeardBook.of("Novel", List.of("a", "b", "c"), new long[3],
                List.of(part(0, phrase("Chapter One. a b c d e f g h i", 100, 700)),
                        part(1, phrase("Chapter Two. a b c d e f g h i", 100, 700)),
                        part(2, phrase("some other words"))), LABELS);
        eq(List.of("Chapter 1", "Chapter 2", "c"), titles(b));
    }

    /** The number a name begins with is kept, unless the chapters have numbers of their own. */
    private static void fileNumbers() {
        List<Part> parts = List.of(part(0, phrase("PROLOGUE. a b c d e f g h i", 700)),
                part(1, phrase("CHAPTER TWO. THE RIVER. a b c d e f g h i", 100, 100, 100, 700)),
                part(2, phrase("THE DRY LAND a b c d e f g h i", 100, 100, 900)));
        List<String> names = List.of("01.Novel.mp3", "02.Novel.mp3", "03.Novel.mp3", "04.Novel.mp3");
        eq(List.of("1. Prologue", "2. The River", "3. The Dry Land", "File 4"),
                titles(HeardBook.of("Novel", names, new long[4], parts, LABELS)));
        // Chapter two is in file 3: two rows of numbers would be mixed up
        names = List.of("02.Novel.mp3", "03.Novel.mp3", "04.Novel.mp3", "05.Novel.mp3");
        eq(List.of("Prologue", "2. The River", "The Dry Land", "File 4"),
                titles(HeardBook.of("Novel", names, new long[4], parts, LABELS)));
        // The numbers in the names are those of the files, also with a file missing
        eq(List.of("7. The Forest", "9. The River", "File 10"), titles(HeardBook.of("Novel",
                List.of("07 The Forest.mp3", "09_The River.mp3", "10.mp3"), new long[3], List.of(), LABELS)));
        // Not one number for one file; chapters numbered in the names; a year
        eq(List.of("The Forest", "The River"), titles(HeardBook.of("Novel",
                List.of("1-01 The Forest.mp3", "1-02 The River.mp3"), new long[2], List.of(), LABELS)));
        eq(List.of("Preface", "The Forest", "The River"), titles(HeardBook.of("Novel",
                List.of("01 - Preface.mp3", "02 - 1. The Forest.mp3", "03 - 2. The River.mp3"), new long[3], List.of(), LABELS)));
        // A file called by its place and a number of another file are not to be mixed up
        eq(List.of("The Forest", "File 2", "Story"), titles(HeardBook.of("Novel",
                List.of("02 The Forest.mp3", "03.mp3", "Story.mp3"), new long[3], List.of(), LABELS)));
        eq(List.of("File 1: It was dark.", "File 2"), titles(HeardBook.of("Novel", List.of("02.mp3", "Novel.mp3"), new long[2],
                List.of(part(0, phrase("It was dark. he"))), LABELS)));
        eq(List.of("Intro", "1. The Forest", "2. The River"), titles(HeardBook.of("Novel",
                List.of("Intro.mp3", "01 The Forest.mp3", "02 The River.mp3"), new long[3], List.of(), LABELS)));
        eq(List.of("Odyssey"), titles(HeardBook.of("Novel", List.of("2001 Odyssey.mp3"), new long[1], List.of(), LABELS)));
    }

    private static void ownNames() {
        List<Part> parts = List.of(part(0, phrase("Introduction. a b c d e f g h i", 700)),
                part(1, phrase("CHAPTER ONE. THE FORREST. a b c d e f g h i", 100, 100, 100, 700)),
                part(2, phrase("CHAPTER TWO. THE RIVVER. a b c d e f g h i", 100, 100, 100, 700)));
        HeardBook b = HeardBook.of("Novel", List.of("01 - Foreword by X.mp3", "02 - 1. The Forest.mp3", "03 - 2. The River.mp3"),
                new long[3], parts, LABELS);
        eq(List.of("Foreword by X", "1. The Forest", "2. The River"), titles(b));
        eq("Chapter One. The Forrest.", b.book.blocks.get(b.book.toc.get(1).block).text);
        eq(1, b.entryAt(new long[]{1, 0}));
        eq(1, b.entryAt(new long[]{1, 99_000}));
        eq(0, b.entryAt(null));
        // Names shared by files or with nothing but a number leave what is heard.
        b = HeardBook.of("Novel", List.of("The Forest 1.mp3", "The Forest 2.mp3", "Chapter 2.mp3"), new long[3], parts, LABELS);
        eq(List.of("Introduction", "1. The Forrest", "2. The Rivver"), titles(b));
        b = HeardBook.of("Novel", List.of("02.Mend Nets.Part1.Ch1.mp3", "04.Carry The Basket.Part 1Ch3.2.mp3", "17.Find It.Part 3.Ch3.mp3", "5 March 5.mp3"),
                new long[4], List.of(), LABELS);
        eq(List.of("Mend Nets", "Carry The Basket", "Find It", "March"), titles(b));   // the chapters are numbered otherwise
        // Heard at the end of the file before.
        b = HeardBook.of("Novel", List.of("One Thing.mp3", "Other Thing.mp3"), new long[2],
                List.of(part(0, phrase("some words CHAPTER TWO.", 100, 1000, 100)), part(1, phrase("the story goes on now"))), LABELS);
        eq(List.of("One Thing", "2. Other Thing"), titles(b));
        eq(0L, b.timeOf(b.book.toc.get(1))[0]);
    }

    private static void places() {
        HeardBook b = HeardBook.of("Novel", List.of("a", "b"), new long[]{8000, 4000},
                List.of(new Part(0, 1500, 3500, false, List.of(word("first", ".", 1600), word("more", ".", 2600))),
                        new Part(0, 5500, 8000, true, List.of(word("second", ".", 5600)))), LABELS);
        eq(List.of("Gap 1500", "first. more.", "Gap 2000", "second.", "Gap 4000"), texts(b));
        eq(0, b.gapOf(0).block());
        eq(null, b.gapOf(1));
        eq(2, b.gapAt(0, 3500).block());
        eq(null, b.gapAt(0, 5500));
        eq(0L, b.ahead(0, 100));
        eq(1500L, b.ahead(0, 2000));
        eq(Long.MAX_VALUE, b.ahead(0, 6000));
        eq(new Position(0, 0), b.place(0, 700));
        eq(new Position(0, 0), b.place(0, 0));
        eq(new Position(1, 0), b.place(0, 1600));
        eq(new Position(1, 7), b.place(0, 2000));   // between two words: the next
        eq(new Position(2, 0), b.place(0, 4000));
        eq(new Position(4, 0), b.place(1, 3000));
        eq(new Position(4, 0), b.place(1, 9000));   // past the end
        for (int block = 0; block < b.book.blocks.size(); block++) {
            long[] at = b.timeOf(new Position(block, 0));
            eq(new Position(block, 0), b.place((int) at[0], at[1]));
        }
        // A silent end of a file: the gap after it, not a word far behind the gap, and not the end of the book
        List<Part> ends = List.of(new Part(0, 0, 8000, true, List.of(word("first", ".", 100))),
                new Part(2, 0, 4000, true, List.of(word("third", ".", 100))));
        b = HeardBook.of("Novel", List.of("a", "b", "c"), new long[]{8000, 4000, 4000}, ends, LABELS);
        eq(new Position(1, 0), b.place(0, 7900));
        b = HeardBook.of("Novel", List.of("a", "b", "c"), new long[]{8000, 4000, 4000}, ends.subList(0, 1), LABELS);
        eq(new Position(1, 0), b.place(0, 7900));
    }

    /** Whatever is heard later and wherever, a word stays the same word and a gap turns into what is heard at its start. */
    private static void growing() {
        Random random = new Random(7);
        for (int trial = 0; trial < 200; trial++) {
            List<Part> all = new ArrayList<>();
            int id = 0;
            for (int file = 0; file < 3; file++) {
                for (int p = 0; p < 5; p++) {
                    List<Word> words = new ArrayList<>();
                    for (int i = 0; i < 12; i++) {
                        words.add(word("w" + id++, random.nextInt(4) == 0 ? "." : "", p * 12_000L + i * 1000L + random.nextInt(900)));
                    }
                    all.add(new Part(file, p * 12_000L, (p + 1) * 12_000L, p == 4, words));
                }
            }
            java.util.Collections.shuffle(all, random);
            int n = 1 + random.nextInt(all.size() - 1), more = n + 1 + random.nextInt(all.size() - n);
            List<String> names = List.of("a", "b", "c");
            long[] durations = {60_000, 60_000, 60_000};
            HeardBook old = HeardBook.of("Novel", names, durations, all.subList(0, n), LABELS);
            HeardBook later = HeardBook.of("Novel", names, durations, all.subList(0, more), LABELS);
            for (int block = 0; block < old.book.blocks.size(); block++) {
                String text = old.book.blocks.get(block).text;
                HeardBook.Gap gap = old.gapOf(block);
                if (gap != null) {
                    Position p = later.move(old, new Position(block, 0));
                    HeardBook.Gap still = later.gapOf(p.block);
                    long[] at = later.timeOf(p);
                    eq(gap.file(), (int) at[0]);
                    eq(true, still != null && still.from() <= gap.from() && gap.from() < still.to() || still == null && at[1] >= gap.from() && at[1] < gap.from() + 1000);
                    continue;
                }
                for (var m = BookWords.WORD.matcher(text); m.find();) {
                    Position p = later.move(old, new Position(block, m.start()));
                    String moved = later.book.blocks.get(p.block).text;
                    // An unfinished sentence shown alone is left out again when text comes before it: the gap has its time
                    HeardBook.Gap into = later.gapOf(p.block);
                    long[] at = old.timeOf(new Position(block, m.start()));
                    eq(true, into == null ? moved.startsWith(m.group(), p.offset)
                            : into.file() == at[0] && into.from() <= at[1] && at[1] < into.to());
                }
            }
        }
    }

    private static void randomParts() {
        Random random = new Random(52);
        for (int trial = 0; trial < 50; trial++) {
            List<Part> parts = new ArrayList<>();
            List<Word> expected = new ArrayList<>();
            List<Integer> expectedFiles = new ArrayList<>();
            for (int file = 0; file < 3; file++) {
                long from = random.nextInt(2000);
                for (int p = 0; p < 4; p++) {
                    List<Word> words = new ArrayList<>();
                    long ms = from;
                    int n = 1 + random.nextInt(30);
                    for (int i = 0; i < n; i++) {
                        words.add(word("word" + expected.size(), i == n - 1 || random.nextInt(5) == 0 ? "." : "", ms));
                        expected.add(words.get(i));
                        expectedFiles.add(file);
                        ms += 100 + random.nextInt(1800);
                    }
                    parts.add(new Part(file, from, ms, p == 3, words));
                    from = ms + (random.nextBoolean() ? random.nextInt(61) : 1000 + random.nextInt(2000));
                }
            }
            List<String> names = List.of("a", "b", "c");
            long[] durations = new long[3];
            List<Part> shuffled = new ArrayList<>(parts);
            java.util.Collections.shuffle(shuffled, random);
            HeardBook full = HeardBook.of("Novel", names, durations, shuffled, LABELS);
            eq(expected.size(), full.map.size());
            List<String> actual = new ArrayList<>();
            for (int block = 0; block < full.book.blocks.size(); block++) {
                int at = block;
                if (full.gaps.stream().anyMatch(g -> g.block() == at)) continue;
                String text = full.book.blocks.get(block).text;
                eq(false, text.startsWith(" "));
                for (var m = BookWords.WORD.matcher(text); m.find();) {
                    Word w = expected.get(actual.size());
                    int file = (int) full.map.timeOf(new Position(block, m.start()))[0];
                    eq(expectedFiles.get(actual.size()), file);
                    eq(w.start(), full.map.timeOf(new Position(block, m.start()))[1]);
                    eq(new Position(block, m.start()), full.map.at(file, w.start()));
                    actual.add(m.group());
                }
            }
            eq(expected.stream().map(Word::text).collect(java.util.stream.Collectors.toList()), actual);
            for (int p = 1; p < parts.size(); p++) {
                HeardBook old = HeardBook.of("Novel", names, durations, parts.subList(0, p), LABELS);
                HeardBook later = HeardBook.of("Novel", names, durations, parts.subList(0, p + 1), LABELS);
                // All blocks before the last recognised paragraph are stable. The trailing gaps describe future audio.
                int tail = old.map.lastBlock();
                eq(texts(old).subList(0, tail), texts(later).subList(0, tail));
            }
        }
    }

    private static void timing() {
        List<Word> words = new ArrayList<>();
        for (int i = 0; i < 200_000; i++) words.add(word("word", i % 17 == 16 ? "." : "", i * 400L));
        long start = System.nanoTime();
        HeardBook b = single(words);
        System.out.printf(java.util.Locale.ROOT, "HeardBookTest: %,d words in %.1f ms%n", b.map.size(), (System.nanoTime() - start) / 1e6);
        eq(words.size(), b.map.size());
    }
}
