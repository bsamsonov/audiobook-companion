package io.github.bsamsonov.audiobookcompanion;

import java.util.Random;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The checks without a pattern say the same as {@link BookWords#WORD}. */
final class WordCheckTest {
    private static final String[] PIECES = {"a", "Z", "é", "ж", "漢", "7", "٣", "Ⅷ", "½", "_", "'", "’", "\"", " ", ".", "-", "\t", "\u0301",
            "\uD835\uDC00", "\uD83D\uDE00", "\uD835", "\uDC00", "ʼ", "ª", "\u2581", "<", "0x"};

    private static void same(String s) {
        eq(BookWords.WORD.matcher(s).matches() + " " + s, BookWords.isWord(s) + " " + s);
        eq(BookWords.WORD.matcher(s).find() + " " + s, BookWords.hasWord(s) + " " + s);
    }

    public static void main(String[] args) {
        for (String s : new String[]{"", "word", "don't", "don’t", "rock'n'roll", "'tis", "dogs'", "a''b", "a b", "well-known", "3.14", ". \"", " — "}) same(s);
        for (int c = 0; c < 0x10000; c++) same(String.valueOf((char) c));
        for (int c = 0x10000; c < 0x110000; c += 7) same(new String(Character.toChars(c)));
        for (String a : PIECES) for (String b : PIECES) for (String c : PIECES) same(a + b + c);
        Random random = new Random(1);
        for (int i = 0; i < 100_000; i++) {
            StringBuilder s = new StringBuilder();
            for (int n = random.nextInt(8); n >= 0; n--) s.append(PIECES[random.nextInt(PIECES.length)]);
            same(s.toString());
        }
        System.out.println("WordCheckTest ok");
    }
}
