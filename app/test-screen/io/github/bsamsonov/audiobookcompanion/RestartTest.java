package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.IOException;

/**
 * The window turned, resized or given another theme, and the process that dies while a window of the system is open. The sentences of
 * app/demo begin at 3720, 8500 and 13580 ms; "In his eyes" is the third.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi", shadows = TestApp.RunsTheModel.class)
public class RestartTest {
    private static final String FOLDER = "Scandal", THIRD = "In his eyes";

    private TestApp app;

    @Before public void open() throws IOException {
        app = new TestApp();
    }

    private void demo() throws IOException {
        app.folder(FOLDER, TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        app.lastBook(FOLDER);
        app.start();
        app.press("Play");
        app.pass(15_000);
    }

    /** The voice has gone on for two seconds more, and the text is where it was. */
    private void assertStillReading() {
        assertTrue("still playing", app.player().playing());
        long ms = app.player().ms();
        assertEquals(15_000, ms, 500);
        app.pass(2_000);
        assertEquals(ms + 2_000, app.player().ms(), 200);
        assertTrue("the same text: " + app.shown(), app.sees("eyes"));
        assertTrue(app.reads(THIRD));
    }

    private void openCard(String word) {
        app.tap(word);
        assertTrue(app.shows("Continue"));
        assertFalse(app.player().playing());
    }

    // ---------------------------------------------------------------- the window

    /** READ-05. */
    @Test public void theVoiceAndTheTextStayWhenTheWindowIsTurned() throws IOException {
        demo();
        ReadAlongActivity was = app.activity();
        app.turn("+land");
        assertSame("the screen is not built anew for this", was, app.activity());
        assertStillReading();
        app.turn("+port");
        assertTrue(app.player().playing());
    }

    @Test public void theVoiceAndTheTextStayWhenTheScreenIsBuiltAnew() throws IOException {
        demo();
        ReadAlongActivity was = app.activity();
        app.recreate();
        assertNotSame(was, app.activity());
        assertStillReading();
    }

    /** READ-05: the card stays, its word in sight, and the voice waits. */
    @Test public void theWordOfTheCardStaysInSightInASmallerWindow() throws IOException {
        demo();
        openCard("sneer");
        app.turn("+w891dp-h411dp-land");
        assertTrue("the card: " + app.shown(), app.shows("Continue"));
        assertTrue("its word: " + app.shown(), app.sees("sneer"));
        assertFalse(app.player().playing());
        app.press("Continue");
        assertTrue(app.player().playing());
    }

    /** READ-02: another theme closes the card, so the voice goes on. */
    @Test public void anotherThemeClosesTheCardAndTheBookGoesOn() throws IOException {
        demo();
        openCard("sneer");
        ReadAlongActivity was = app.activity();
        app.turn("+night");
        assertNotSame(was, app.activity());
        assertFalse("no card: " + app.shown(), app.shows("Continue"));
        assertTrue(app.player().playing());
        assertEquals("from the start of the sentence it stopped in", 13_580, app.player().ms(), 500);
        assertTrue(app.reads(THIRD));
    }

    /**
     * What the app does today, which the specification does not tell: built anew by the system with the process alive, the screen comes
     * without the card, and the book stays paused.
     */
    @Test public void theCardDoesNotOutliveTheScreen() throws IOException {
        demo();
        openCard("sneer");
        app.recreate();
        assertFalse("no card: " + app.shown(), app.shows("Continue"));
        assertFalse(app.player().playing());
        app.press("Play");
        assertTrue(app.player().playing());
    }

    // ---------------------------------------------------------------- a window of the system, and the process dies under it

    private static Intent chosen(Uri uri) {
        return new Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    }

    /** LIB-09, LIB-20. */
    @Test public void theFolderChosenByADeadProcessIsOpened() throws IOException {
        app.folder(FOLDER, TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        app.start();
        app.press("Choose folder");
        int request = app.asked();
        Bundle saved = app.dieUnderAWindow();
        app.startWithAnswer(saved, request, chosen(TestFolders.tree(FOLDER)));
        assertTrue("the book: " + app.shown(), app.reads("To Sherlock Holmes"));
        app.press("Play");
        app.pass(2_000);
        assertEquals(2_000, app.player().ms(), 200);
    }

    /** A folder with the sound and words heard in it, and the text of the book somewhere else. */
    private File heardBookAndItsText() throws IOException {
        File folder = app.folder(FOLDER, TestApp.SOUND);
        NoTextTest.heardBefore(folder);
        app.folder("elsewhere", TestApp.TEXT);
        app.lastBook(FOLDER);
        return folder;
    }

    private static Uri text() { return DocumentsContract.buildDocumentUri(TestFolders.AUTHORITY, "top/elsewhere/" + TestApp.TEXT); }

    private int askForTheText() {
        app.start();
        app.press("☰ Contents");
        app.pressInDialog("+ Add the book: EPUB or FB2");
        return app.asked();
    }

    /** TEXT-08, TEXT-09, TEXT-14. */
    @Test public void theTextChosenByADeadProcessIsAdded() throws IOException {
        File folder = heardBookAndItsText();
        int request = askForTheText();
        Bundle saved = app.dieUnderAWindow();
        app.startWithAnswer(saved, request, chosen(text()));
        assertTrue("the text of the book: " + app.shown(), app.reads("To Sherlock Holmes"));
        assertTrue("copied into the folder", new File(folder, TestApp.TEXT).isFile());
    }

    /** TEXT-09: the book it was chosen for does not open. */
    @Test public void theTextIsNotGivenToAnotherBook() throws IOException {
        heardBookAndItsText();
        File other = app.folder("Other", TestApp.SOUND);
        NoTextTest.heardBefore(other);
        int request = askForTheText();
        Bundle saved = app.dieUnderAWindow();
        app.lastBook("Other");
        app.startWithAnswer(saved, request, chosen(text()));
        assertTrue("said: " + app.dialog(), app.dialog().stream().anyMatch(t -> t.startsWith("The text was not added")));
        assertFalse(app.reads("To Sherlock Holmes"));
        assertFalse(new File(other, TestApp.TEXT).exists());
    }
}
