package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.BookWords;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The beginning of a book tells its language, or that all of it is to be read; it does not tell otherwise than all of it. */
final class QuickLanguageTest {
    private static final String ENGLISH = "<p>The door of the house was open and the man went to the garden.</p>";
    private static final String RUSSIAN = "<p>Дверь дома была открыта, и человек вышел в сад, где его давно ждали.</p>";
    /** More than the beginning. */
    private static final int LONG = 1000;

    public static void main(String[] args) {
        AloudAbout yes = new AloudAbout(1, 2, true, "Emma", "Jane Austen"), no = new AloudAbout(1, 2, false, "Emma", "Jane Austen");
        eq(yes, quick("en", ENGLISH.repeat(LONG)));
        eq(yes, quick("en-GB", ENGLISH.repeat(LONG)));
        eq(no, quick("ru", RUSSIAN.repeat(LONG)));
        eq(no, quick("", RUSSIAN.repeat(LONG)));   // the letters tell it
        // A short book that is all in the beginning
        eq(yes, quick("en", ENGLISH.repeat(40)));

        // What the file names and what the beginning is do not agree: a preface in another language, or a wrong name
        eq(null, quick("en", RUSSIAN.repeat(LONG)));
        eq(null, quick("ru", ENGLISH.repeat(LONG)));
        // Two languages, and too few words
        eq(null, quick("en", (ENGLISH + RUSSIAN.repeat(5)).repeat(LONG)));
        eq(null, quick("ru", (ENGLISH + RUSSIAN.repeat(9)).repeat(LONG)));
        eq(null, quick("en", ENGLISH.repeat(10)));
        eq(null, quick("en", ""));
        // English comes after the beginning: only a book that says it is English is read on
        eq(null, quick("en", RUSSIAN.repeat(LONG) + ENGLISH.repeat(3 * LONG)));
        eq(no, quick("ru", RUSSIAN.repeat(LONG) + ENGLISH.repeat(3 * LONG)));

        // The limits: 500 words, and one word in ten or in a hundred
        eq(null, surely(50, 449));
        eq(null, surely(50, 450));
        eq(true, surely(51, 449));
        eq(null, surely(5, 495));
        eq(false, surely(4, 496));
        eq(false, surely(0, 500));
        eq(null, surely(0, 499));
        eq(null, surely(499, 0));

        // The rest of the file is not looked at, so damage there is met when the book is opened
        eq(yes, quick(fb2("en", ENGLISH.repeat(LONG)).replaceAll("</p></section>.*", "<broken")));
        eq(null, AloudAbout.quick(() -> { throw new IOException("offline"); }, "Emma.fb2", 1, 2));
        eq(null, AloudAbout.quick(() -> null, "Emma.fb2", 1, 2));
        eq(null, quick("%PDF-1.7"));
        boolean[] closed = {false};
        AloudAbout.quick(() -> new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            @Override public void close() { closed[0] = true; }
        }, "Emma.fb2", 1, 2);
        eq(true, closed[0]);
        System.out.println("QuickLanguageTest: OK");
    }

    /** So many times "the" among other words. */
    private static Boolean surely(int the, int others) { return BookWords.surelyEnglish(List.of("the ".repeat(the) + "word ".repeat(others))); }

    private static AloudAbout quick(String lang, String text) { return quick(fb2(lang, text)); }

    private static AloudAbout quick(String file) {
        InputStream in = new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8));
        return AloudAbout.quick(() -> in, "Emma.fb2", 1, 2);
    }

    private static String fb2(String lang, String text) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><FictionBook><description><title-info><author><first-name>Jane</first-name>"
                + "<last-name>Austen</last-name></author><book-title>Emma</book-title><lang>" + lang
                + "</lang></title-info></description><body><section>" + text + "</section></body></FictionBook>";
    }
}
