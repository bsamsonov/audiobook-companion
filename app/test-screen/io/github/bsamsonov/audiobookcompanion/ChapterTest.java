package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The contents, "Play from here" and "Back to current". The book is the one the app comes with, its contents made of three of its
 * paragraphs. In app/demo/readalong.map.tsv they begin with the words 4 (3720 ms), 212 (103918 ms) and 435 (201588 ms) of the book;
 * the words before them are heard at 1580, 101278 and 199188 ms. A chapter is played from the pause before it: 700 ms after the
 * word before if that is less than 3 s before its first word - so at 2280, 101978 and 199888 ms.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
public class ChapterTest {
    private static final String FOLDER = "Chapters";
    private static final String FIRST = "The woman", SECOND = "Little of Holmes", THIRD = "One night";
    private static final long SECOND_MS = 101_978, THIRD_MS = 199_888;
    /** The sentences of the first two paragraphs by their first words, and the time the map has for the first word. */
    private static final Map<String, Long> SENTENCES = new LinkedHashMap<>();

    static {
        String[] first = {"To Sherlock Holmes", "I have seldom", "In his eyes", "It was not that", "All emotions", "He was, I take it",
                "He never spoke", "They were admirable", "But for the trained", "Grit in a sensitive", "And yet there was",
                "I had seen little", "My marriage had", "My own complete", "He was still, as ever", "From time to time", "Beyond these signs"};
        long[] ms = {3720, 8500, 13580, 19600, 25570, 35610, 48850, 55390, 64058, 79328, 91898, 103918, 107318, 111048, 147538, 167238, 190608};
        for (int i = 0; i < first.length; i++) SENTENCES.put(first[i], ms[i]);
    }

    private TestApp app;

    /** Words {@code from} to {@code to} (not with it) are not found in the sound. */
    private void open(int from, int to) throws IOException {
        app = new TestApp();
        File folder = app.folder(FOLDER, TestApp.SOUND);
        TestBooks.epub(new File(folder, TestApp.TEXT), (name, text) -> {
            if (name.endsWith("nav.xhtml")) return text.replaceFirst("<ol>.*</ol>", "<ol><li><a href=\"text.xhtml#a\">" + FIRST
                    + "</a></li><li><a href=\"text.xhtml#b\">" + SECOND + "</a></li><li><a href=\"text.xhtml#c\">" + THIRD + "</a></li></ol>");
            return text.replace("<p>To Sherlock", "<p id=\"a\">To Sherlock").replace("<p>I had seen", "<p id=\"b\">I had seen")
                    .replace("<p>One night", "<p id=\"c\">One night");
        });
        List<String> map = Files.readAllLines(Path.of("demo", TestApp.MAP)).stream().filter(line -> {
            if (line.startsWith("#")) return true;
            int word = Integer.parseInt(line.split("\t")[1]);
            return word < from || word >= to;
        }).toList();
        Files.write(folder.toPath().resolve(TestApp.MAP), map);
        app.lastBook(FOLDER);
        app.start();
    }

    private void open() throws IOException { open(0, 0); }

    private void chapter(String title) {
        app.press("☰ Contents");
        app.choose(title);
        app.pass(300);
    }

    private void assertHeading(String chapter, String firstWords) {
        assertTrue("the chapter over the text: " + app.shown(), app.shows(chapter));
        assertTrue("at the top: " + app.inSight(), app.inSight().startsWith(firstWords));
    }

    /** The time of the first sentence that begins in the text on the screen. */
    private long firstSentenceInSight() {
        String seen = app.inSight();
        int best = Integer.MAX_VALUE;
        long ms = -1;
        for (var sentence : SENTENCES.entrySet()) {
            int at = seen.indexOf(sentence.getKey());
            if (at >= 0 && at < best) {
                best = at;
                ms = sentence.getValue();
            }
        }
        assertTrue("a sentence in " + seen, ms >= 0);
        return ms;
    }

    /** READ-06: the times of the chapters are those of their first words. */
    @Test public void theContentsTellWhenTheChaptersStart() throws IOException {
        open();
        app.press("☰ Contents");
        assertTrue(app.shown().toString(), app.shows(FIRST) && app.shows(SECOND) && app.shows(THIRD));
        assertTrue(app.shown().toString(), app.shows("0:03") && app.shows("1:43") && app.shows("3:21"));
    }

    /** SEEK-05, READ-07. */
    @Test public void aPlayedBookGoesOnFromTheChapter() throws IOException {
        open();
        app.press("Play");
        app.pass(5_000);
        chapter(SECOND);
        assertTrue(app.player().playing());
        assertEquals(SECOND_MS + 300, app.player().ms(), 200);
        assertHeading(SECOND, "I had seen little");
        app.pass(1_000);
        assertEquals("the voice goes on", SECOND_MS + 1_300, app.player().ms(), 200);
    }

    /** SEEK-05, READ-07. */
    @Test public void aPausedBookStaysPausedAtTheChapter() throws IOException {
        open();
        chapter(THIRD);
        assertFalse(app.player().playing());
        assertEquals(THIRD_MS, app.player().ms(), 60);
        assertHeading(THIRD, "One night");
        app.pass(2_000);
        assertEquals(THIRD_MS, app.player().ms(), 60);
    }

    /** READ-07: nobody reads the second paragraph, so the voice goes to the third and the text stays at the second. */
    @Test public void aChapterWithoutSoundIsPlayedFromTheNextOne() throws IOException {
        open(212, 435);
        app.press("Play");
        app.pass(5_000);
        chapter(SECOND);
        assertTrue(app.player().playing());
        assertEquals("3000 ms before the first word of the third", 198_588 + 300, app.player().ms(), 200);
        assertHeading(THIRD, "I had seen little");   // over the text: the chapter of the voice
        assertEquals("No sound for this part. Playing from “" + THIRD + "”", ShadowToast.getTextOfLatestToast());
    }

    /** READ-07: all the sound has been listened to, nothing from the chapter on is in it, and the voice stays. */
    @Test public void aLastChapterNotFoundLeavesTheVoice() throws IOException {
        open(435, 700);
        app.press("Play");
        app.pass(5_000);
        app.press("☰ Contents");
        assertTrue("marked: " + app.shown(), app.shows("Text only"));
        app.choose(THIRD);
        app.pass(300);
        assertTrue(app.player().playing());
        assertEquals(5_300, app.player().ms(), 200);
        assertHeading(FIRST, "One night");
        assertEquals("No sound for this part", ShadowToast.getTextOfLatestToast());
    }

    private void scrollAway() {
        assertFalse(app.shows("Play from here"));
        app.scroll(1.2f);
        assertTrue(app.shown().toString(), app.shows("Back to current") && app.shows("Play from here"));
        assertFalse("the first sentence has left the screen", app.inSight().contains("To Sherlock Holmes"));
    }

    /** READ-01. */
    @Test public void playFromHereGoesToTheFirstSentenceOnTheScreen() throws IOException {
        open();
        app.press("Play");
        app.pass(5_000);
        scrollAway();
        long expected = firstSentenceInSight();
        assertTrue("far from the voice: " + expected, expected > 20_000);
        app.press("Play from here");
        assertTrue(app.player().playing());
        assertEquals(expected, app.player().ms(), 400);
        assertFalse(app.shows("Play from here"));
    }

    /** READ-01. */
    @Test public void playFromHereStartsAPausedBook() throws IOException {
        open();
        scrollAway();
        long expected = firstSentenceInSight();
        app.press("Play from here");
        assertTrue(app.player().playing());
        app.pass(1_000);
        assertEquals(expected + 1_000, app.player().ms(), 400);
    }

    /** READ-01. */
    @Test public void backToCurrentBringsTheTextAndLeavesTheVoice() throws IOException {
        open();
        app.press("Play");
        app.pass(5_000);
        app.press("Pause");
        long place = app.player().ms();
        scrollAway();
        app.press("Back to current");
        app.pass(1_000);
        assertFalse(app.shows("Back to current"));
        assertTrue("the sentence heard is back: " + app.inSight(), app.inSight().contains("To Sherlock Holmes"));
        assertEquals(place, app.player().ms());
        assertFalse(app.player().playing());
    }
}
