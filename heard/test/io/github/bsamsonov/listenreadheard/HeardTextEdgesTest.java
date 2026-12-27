package io.github.bsamsonov.listenreadheard;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class HeardTextEdgesTest {
    public static void main(String[] args) throws Exception {
        whiteSpaceInSpeech();
        readingReplacesEarlierWords();
        readingKeepsAnEmptyEnd();
        System.out.println("HeardTextEdgesTest: OK");
    }

    private static void whiteSpaceInSpeech() {
        var words = HeardText.words(new String[]{"Go!\t\tRun.\u00a0Stop."}, new float[]{0}, 0);
        eq(List.of(
                new HeardText.Word("", "Go", "!", 0, 0, 0),
                new HeardText.Word(" ", "Run", ".", 0, 0, 0),
                new HeardText.Word(" ", "Stop", ".", 0, 0, 0)), words);
    }

    private static void readingReplacesEarlierWords() throws Exception {
        HeardText saved = heard(), open = heard();
        open.add(open.begin(0, 0), List.of(new HeardText.Word("", "old", "", 0, 0, 0)), 1000, false);
        saved.add(saved.begin(0, 1000), List.of(new HeardText.Word("", "new", "", 1000, 1000, 1000)), 2000, false);
        eq(true, read(open, saved));
        eq(saved.snapshot(), open.snapshot());
    }

    private static void readingKeepsAnEmptyEnd() throws Exception {
        HeardText saved = heard(), open = heard();
        saved.add(saved.begin(0, 0), List.of(), 0, true);
        eq(true, read(open, saved));
        eq(null, open.missing(0, 0));
    }

    private static HeardText heard() {
        return new HeardText("Book", List.of("chapter.mp3"), new long[]{100});
    }

    private static boolean read(HeardText open, HeardText saved) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        saved.write(out);
        return open.read(new ByteArrayInputStream(out.toByteArray()));
    }
}
