package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;

/**
 * "Back" and "forward", on the screen and on a headset. In app/demo/readalong.map.tsv the sentences begin at 3720 ("To Sherlock
 * Holmes"), 8500 ("I have seldom"), 13580 ("In his eyes"), 19600 ("It was not") and 25570 ms ("All emotions").
 */
@RunWith(RobolectricTestRunner.class)
public class SkipTest {
    private static final String FOLDER = "Scandal";
    private static final long SECOND = 8_500, THIRD = 13_580, FOURTH = 19_600, FIFTH = 25_570;
    /** A jump in an MP3 lands on the frame at or before the time. */
    private static final long FRAME_MS = 60;

    private TestApp app;

    @Before public void create() throws IOException {
        app = new TestApp();
    }

    private void open(String... files) throws IOException {
        app.folder(FOLDER, files);
        app.lastBook(FOLDER);
        app.start();
    }

    private void withMap() throws IOException { open(TestApp.SOUND, TestApp.TEXT, TestApp.MAP); }

    private void withoutMap() throws IOException { open(TestApp.SOUND, TestApp.TEXT); }

    /** Played from the start and paused about here. */
    private void standAt(long ms) {
        app.press("Play");
        app.pass(ms);
        app.press("Pause");
        assertEquals(ms, app.player().ms(), 200);
    }

    private void assertAt(long ms) { assertEquals(ms, app.player().ms(), FRAME_MS); }

    /** SEEK-01. */
    @Test public void forwardGoesToTheNextSentence() throws IOException {
        withMap();
        standAt(15_000);
        app.press("Next sentence");
        assertAt(FOURTH);
        app.press("Next sentence");
        assertAt(FIFTH);
    }

    /** SEEK-01: 2 s into the third sentence, and then at its start. */
    @Test public void backSoonAfterTheStartGoesToTheSentenceBefore() throws IOException {
        withMap();
        standAt(THIRD + 2_000);
        app.press("Previous sentence");
        assertAt(SECOND);
    }

    /** SEEK-01: 2.9 s into the third sentence. */
    @Test public void backLaterGoesToTheStartOfTheSentence() throws IOException {
        withMap();
        standAt(THIRD + 2_900);
        app.press("Previous sentence");
        assertAt(THIRD);
        app.press("Previous sentence");
        assertAt(SECOND);
    }

    /** PLAY-10. */
    @Test public void aHeadsetSkipsBySentencesWithTheScreenShown() throws IOException {
        withMap();
        standAt(15_000);
        app.headset(1);
        assertAt(FOURTH);
        app.headset(-1);
        assertAt(THIRD);
    }

    /** PLAY-10. */
    @Test public void theNotificationSkipsBySentences() throws IOException {
        withMap();
        standAt(15_000);
        app.notification(1);
        assertAt(FOURTH);
        app.notification(-1);
        assertAt(THIRD);
    }

    /** PLAY-10: the voice goes on while the screen is not to be seen. */
    @Test public void aHeadsetSkipsBySentencesBehindTheScreen() throws IOException {
        withMap();
        app.press("Play");
        app.pass(15_000);
        app.leave();
        app.headset(1);
        assertAt(FOURTH);
        app.pass(1_000);
        app.headset(-1);
        assertAt(THIRD);
        assertTrue(app.player().playing());
    }

    /** PLAY-10: without the screen nobody knows the sentences. */
    @Test public void aHeadsetJumpsFifteenSecondsWithoutTheScreen() throws IOException {
        withMap();
        standAt(30_000);
        long from = app.player().ms();
        app.destroy();
        app.headset(1);
        assertAt(from + 15_000);
        app.headset(-1);
        assertAt(from);
    }

    /** SEEK-02. */
    @Test public void withoutAMapTheButtonsJumpFifteenSeconds() throws IOException {
        withoutMap();
        standAt(30_000);
        long from = app.player().ms();
        app.press("Forward 15 seconds");
        assertAt(from + 15_000);
        app.press("Back 15 seconds");
        assertAt(from);
        app.press("Back 15 seconds");
        assertAt(from - 15_000);
    }

    /** SEEK-02. */
    @Test public void aJumpBackStopsAtTheStartOfTheBook() throws IOException {
        withoutMap();
        standAt(5_000);
        app.press("Back 15 seconds");
        assertAt(0);
    }
}
