package io.github.bsamsonov.listenreadai;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class CopiedTranslationTest {
    private static final String SENTENCE = "He stalked out.";

    public static void main(String[] args) {
        beforeReading();
        translations();
        otherTexts();
        System.out.println("CopiedTranslationTest: OK");
    }

    private static void beforeReading() {
        eq(true, CopiedTranslation.mayBe(1000, 1001, true, false));
        eq(false, CopiedTranslation.mayBe(0, 1001, true, false));      // ChatGPT was not asked
        eq(false, CopiedTranslation.mayBe(1000, 999, true, false));    // copied before
        eq(false, CopiedTranslation.mayBe(1000, 1000, true, false));
        eq(false, CopiedTranslation.mayBe(1000, 0, true, false));      // the time is not known
        eq(false, CopiedTranslation.mayBe(1000, 1001, false, false));  // a picture
        eq(false, CopiedTranslation.mayBe(1000, 1001, true, true));    // a password
    }

    private static void translations() {
        eq("weggehen", of("weggehen"));
        eq("weggehen", of("  weggehen\n"));
        eq("weggehen", of("weggehen\r\n"));
        eq("s'en aller; partir", of("s'en aller; partir"));
        eq("weggehen", of("\u00A0weggehen\u202F"));
        eq("sortir !", of("sortir\u00A0!"));
        eq("Stalked", of("Stalked"));   // German writes "computer" as "Computer"
        eq("a".repeat(80), of("a".repeat(80)));
        eq("\uD840\uDC00", of("\uD840\uDC00"));   // a letter of two chars
    }

    private static void otherTexts() {
        eq("", of(null));
        eq("", of(""));
        eq("", of(" \n "));
        eq("", of("a".repeat(81)));
        eq("", of("Here it means:\nto leave"));
        eq("", of("weggehen\u2028verlassen"));
        eq("", of("123 456"));
        eq("", of("https://example.com/a"));
        eq("", of("www.example.com"));
        eq("", of("reader@example.com"));
        eq("", of("stalked"));
        eq("", of(SENTENCE));
    }

    private static String of(String copied) { return CopiedTranslation.of(copied, "stalked", SENTENCE); }
}
