package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.IOException;

/**
 * A tap on a word and the card of the word; the translations are those of test-screen/assets/dict.tsv. In app/demo/readalong.map.tsv
 * the sentences begin at 3720 ("To Sherlock Holmes"), 8500 ("I have seldom") and 13580 ms ("In his eyes").
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)   // the words stand where the fonts of the phone put them
@Config(qualifiers = "w411dp-h891dp-420dpi")   // a phone: the first sentences stay in sight
public class WordTest {
    private static final String FOLDER = "Scandal";
    private static final String WOMAN = "woman (noun, test)", HOLMES = "holmes (noun, test)";
    private static final long THIRD_SENTENCE_MS = 13_580;

    private TestApp app;

    @Before public void open() throws IOException {
        app = new TestApp();
        app.folder(FOLDER, TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        app.lastBook(FOLDER);
        app.start();
    }

    /** In the third sentence, more than a second past its start. */
    private void play() {
        app.press("Play");
        app.pass(15_000);
        assertEquals(15_000, app.player().ms(), 200);
    }

    /** At the start of the third sentence; the voice plays while the text scrolls, a few hundred ms of the clock. */
    private void assertBackInTheSentence() { assertEquals(THIRD_SENTENCE_MS, app.player().ms(), 500); }

    private void assertCard(String translation) {
        assertTrue("the card with " + translation + ": " + app.shown(), app.reads(translation));
        assertTrue(app.shows("Continue"));
        assertFalse("the voice waits", app.player().playing());
    }

    private void assertNoCard() {
        assertFalse("no card: " + app.shown(), app.shows("Continue"));
        assertFalse(app.reads(WOMAN));
    }

    /** WORD-01, WORD-05, WORD-06: the word tapped is of the first sentence, the voice goes back to the one it stopped in. */
    @Test public void theVoiceGoesOnFromTheSentenceItStoppedIn() {
        play();
        app.tap("woman");
        assertCard(WOMAN);
        long stopped = app.player().ms();
        app.pass(5_000);
        assertEquals("stands while the card is read", stopped, app.player().ms(), 60);
        app.press("Continue");
        assertNoCard();
        assertTrue(app.player().playing());
        assertBackInTheSentence();
        long back = app.player().ms();
        app.pass(1_000);
        assertEquals("the voice goes on", back + 1_000, app.player().ms(), 200);
    }

    /** WORD-05. */
    @Test public void aPausedBookStaysPaused() {
        play();
        app.press("Pause");
        app.tap("woman");
        assertCard(WOMAN);
        app.press("Continue");
        assertNoCard();
        assertFalse(app.player().playing());
        long left = app.player().ms();
        app.pass(3_000);
        assertEquals(left, app.player().ms());
    }

    /** WORD-04. */
    @Test public void theSameWordOnceMoreClosesTheCard() {
        play();
        app.tap("woman");
        assertCard(WOMAN);
        app.pass(1_000);   // not a double tap
        app.tap("woman");
        assertNoCard();
        assertTrue(app.player().playing());
        assertBackInTheSentence();
    }

    /** WORD-04. */
    @Test public void anotherWordIsShownInTheSameCard() {
        play();
        app.tap("woman");
        assertCard(WOMAN);
        app.pass(1_000);
        app.tap("Holmes");
        assertCard(HOLMES);
        assertFalse(app.reads(WOMAN));
        app.press("Continue");
        assertTrue("it played before the first of the two words", app.player().playing());
    }

    /** WORD-04, WORD-08. */
    @Test public void backClosesTheCardAndIsThenLeftToTheSystem() {
        play();
        assertFalse(app.takesBack());
        app.tap("woman");
        assertCard(WOMAN);
        assertTrue(app.takesBack());
        app.back();
        assertNoCard();
        assertTrue(app.player().playing());
        assertFalse("the next Back closes the app", app.takesBack());
    }
}
