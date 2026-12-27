package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The quick question whether a text is English has the answer of the slow one. */
final class EnglishWordsTest {
    public static void main(String[] args) {
        String[] pieces = {"the", "The", "THE", "and", "of", "to", "To", "the's", "of’x", "'the'", "to'", "others", "дом", "Ёж", "été", "x²", "_the", "𝒜b", "𝒜",
                "7", "word", "lamp", "river", "stone", "’", "'", "—", "😀"};
        String[] between = {" ", " ", " ", " ", "", "-", ", ", "\n", "'", "’"};
        Random random = new Random(159);
        int yes = 0;
        for (int i = 0; i < 20_000; i++) {
            List<String> texts = new ArrayList<>();
            int from = random.nextInt(8);
            for (int k = random.nextInt(4); k >= 0; k--) {
                StringBuilder text = new StringBuilder();
                for (int n = random.nextInt(30); n > 0; n--) {
                    int piece = random.nextInt(6) == 0 ? from : 7 + random.nextInt(pieces.length - 7);
                    text.append(pieces[piece]).append(between[random.nextInt(between.length)]);
                }
                texts.add(random.nextInt(9) == 0 ? null : text.toString());
            }
            boolean slow = new BookWords(texts).english();
            if (slow) yes++;
            if (slow != BookWords.english(texts)) throw new AssertionError(slow + " is the answer for " + texts);
        }
        eq(true, yes > 2000 && yes < 18_000);
        threshold();
        System.out.println("EnglishWordsTest: OK");
    }

    /** ALOUD-02: more than one word in twenty, by both ways of counting. */
    private static void threshold() {
        for (int common : new int[]{50, 51}) {
            List<String> texts = List.of("the and ".repeat(10) + "the ".repeat(common - 20), "lamp ".repeat(1000 - common));
            eq(common > 50, new BookWords(texts).english());
            eq(common > 50, BookWords.english(texts));
        }
    }
}
