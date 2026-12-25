package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

public final class MissingWordsTest {
    public static void main(String[] args) {
        // Nothing chosen yet: the switch of MyMemory is on from the start.
        eq(MissingWords.MYMEMORY, MissingWords.of(true, false));
        eq(MissingWords.GOOGLE, MissingWords.of(false, true));
        // Turned off in 0.6.3, which had no Google: it stays off.
        eq(MissingWords.OFF, MissingWords.of(false, false));
        // Turned on again in a build without Google.
        eq(MissingWords.MYMEMORY, MissingWords.of(true, true));
        System.out.println("MissingWordsTest: OK");
    }
}
