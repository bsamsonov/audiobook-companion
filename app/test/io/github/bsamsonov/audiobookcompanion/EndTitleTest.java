package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Which ends of files are listened to once more for the number of the next chapter (REC-10). */
final class EndTitleTest {
    private static final long END = 90_000, START = END - 10_000;

    public static void main(String[] args) {
        whichEnds();
        whereFrom();
        onceIsEnough();
        nothingTwice();
        afterKnownSound();
        nothingBefore();
        System.out.println("EndTitleTest: OK");
    }

    private static HeardText book() { return new HeardText("Novel", List.of("a.mp3", "b.mp3"), new long[]{10, 20}); }

    /** The words come 400 ms one after another. */
    private static void add(HeardText book, int file, long from, long to, boolean toEnd, String text) {
        List<HeardText.Word> words = new ArrayList<>();
        long ms = from;
        if (!text.isEmpty()) for (String w : text.split(" ")) {
            String word = w.replaceAll("[.\"]", "");
            words.add(new HeardText.Word(" ", word, w.endsWith(".") ? "." : "", ms, ms, ms + 200));
            ms += 400;
        }
        book.add(book.begin(file, from), words, to, toEnd);
    }

    private static long again(String text) {
        HeardText book = book();
        add(book, 0, 0, 15_000, false, "Some words of the text.");
        add(book, 0, 87_000, END, true, text);
        return EndTitle.again(book.snapshot(), 0, START);
    }

    private static void whichEnds() {
        for (String text : List.of("HOLDEN.", "OF A SARALA.", "HOLDEN Gr.", "A DRAGON.")) eq(START, again(text));
        // The number is there, or it is no title
        for (String text : List.of("XX. BOBBY.", "THIRTY FOUR. HOLDEN.", "CHAPTER X. PRACKS.", "EPILOGUE. HOLDEN.", "Holden smiled at him.", "Well.", "I", "",
                "THE WHITE CITY AT THE CENTER OF THE WORLD.")) eq(-1L, again(text));
        HeardText book = book();
        add(book, 0, 87_000, END, false, "HOLDEN.");
        eq(-1L, EndTitle.again(book.snapshot(), 0, START));   // the file goes on
        eq(-1L, EndTitle.again(book.snapshot(), 1, START));
        eq(-1L, EndTitle.again(List.of(), 0, START));
    }

    private static void whereFrom() {
        HeardText book = book();
        add(book, 0, 70_000, 83_000, false, "Some words of the text.");
        add(book, 0, 87_000, END, true, "HOLDEN.");
        eq(83_000L, EndTitle.again(book.snapshot(), 0, START));   // not what is listened to already
        book = book();
        add(book, 0, 70_000, 86_800, false, "Some words of the text.");
        add(book, 0, 87_000, END, true, "HOLDEN.");
        eq(-1L, EndTitle.again(book.snapshot(), 0, START));   // no room for a number
        book = book();
        add(book, 0, 0, END, true, "HOLDEN.");
        eq(-1L, EndTitle.again(book.snapshot(), 0, START));   // all of the file is heard
    }

    /** What the second listening adds is saved with the book, so the next opening does not ask for a third. */
    private static void onceIsEnough() {
        for (String[] gap : new String[][]{{"CHAPTER", "XI."}, {"She", "was", "gone."}, {}}) {
            HeardText book = book();
            add(book, 0, 87_000, END, true, "HOLDEN.");
            long from = EndTitle.again(book.snapshot(), 0, START);
            eq(START, from);
            HeardRun run = new HeardRun(book, 0, from, Long.MAX_VALUE);
            float[] seconds = new float[gap.length];
            String[] tokens = new String[gap.length];
            for (int i = 0; i < gap.length; i++) {
                tokens[i] = " " + gap[i];
                seconds[i] = gap[0].equals("She") ? i * 0.3f : 4 + i * 0.4f;
            }
            run.hear(from, tokens, seconds, new float[7100], 1000, from);
            run.joined(87_000 + EndTitle.OVER_MS);
            eq(-1L, EndTitle.again(book.snapshot(), 0, START));
            HeardBook b = HeardBook.of("Novel", book.names, new long[]{END, END}, book.snapshot(), new HeardBook.Labels() {
                @Override public String file(int number) { return "File " + number; }
                @Override public String gap(long ms) { return "[gap]"; }
            });
            if (gap.length == 2) eq("Chapter XI. Holden", b.book.toc.get(1).title);
        }
    }

    private static String joined(HeardText book, String[] tokens, float[] seconds) {
        long from = EndTitle.again(book.snapshot(), 0, START);
        eq(START, from);
        HeardRun run = new HeardRun(book, 0, from, EndTitle.by(book, 0, from, START));
        run.upTo(87_000);
        run.hear(from, tokens, seconds, new float[7100], 1000, from);
        run.joined(87_000 + EndTitle.OVER_MS);
        StringBuilder words = new StringBuilder();
        for (HeardText.Part p : book.snapshot()) for (HeardText.Word w : p.words()) if (w.start() >= START) words.append(w.text()).append(' ');
        return words.toString().trim();
    }

    /** The sound goes a little into the words known, and the first of them may be heard again. */
    private static void nothingTwice() {
        HeardText book = book();
        add(book, 0, 87_000, END, true, "HOLDEN.");
        eq("CHAPTER XI HOLDEN", joined(book, new String[]{" CHAPTER", " XI.", " HOLDEN."}, new float[]{4, 4.5f, 6.95f}));
    }

    /** Where the sound before was listened to up to this very place, the first word is whole. */
    private static void afterKnownSound() {
        HeardText book = book();
        add(book, 0, 70_000, START, false, "Some words of the text.");
        add(book, 0, 87_000, END, true, "HOLDEN.");
        eq("CHAPTER XI HOLDEN", joined(book, new String[]{" CHAPTER", " XI."}, new float[]{0.2f, 0.5f}));
    }

    /** One word, maybe cut in two, and a silence up to the name: there is no number, and the next opening does not look for it again. */
    private static void nothingBefore() {
        HeardText book = book();
        add(book, 0, 87_000, END, true, "HOLDEN.");
        eq("HOLDEN", joined(book, new String[]{" gone."}, new float[]{0}));
        eq(-1L, EndTitle.again(book.snapshot(), 0, START));
    }
}
