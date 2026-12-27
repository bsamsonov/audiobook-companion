package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.IOException;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
public class VoiceArrivesTest {
    private static final String GARDEN = "Garden Notes", RIVER = "River Notes";
    private static final String GARDEN_TEXT = "The woman waited beside the garden gate. ";
    private static final String RIVER_TEXT = "The boat waited beside the river bank. ";

    private TestApp app;
    private Aloud.FakeDownload download;

    @Before public void open() throws IOException {
        app = new TestApp();
        Aloud.onPhone = true;
        download = new Aloud.FakeDownload(false);
        Aloud.voiceDownload = download;
        AloudShelf.turn(AloudShelf.prefs(app.context), true);
        File library = app.folder("Library");
        TestBooks.epub(new File(library, "Garden.epub"), GARDEN, GARDEN_TEXT.repeat(40));
        TestBooks.epub(new File(library, "River.epub"), RIVER, RIVER_TEXT.repeat(40));
        app.context.getContentResolver().takePersistableUriPermission(TestFolders.tree("Library"),
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        app.settings().edit().putString(LibraryScanner.PREF_ROOT, TestFolders.tree("Library").toString()).commit();
        app.start();
        select(GARDEN);
    }

    private void select(String title) {
        app.press("Books");
        app.choose(title);
        assertTrue(title + ": " + app.shown(), app.shows(title) && app.shows("Play"));
    }

    private void download() {
        app.press("Play");
        assertTrue(app.dialog().toString(), app.dialog().contains("Voice for reading aloud"));
        silent(GARDEN, "before consent");
        app.pass(5_000);
        assertFalse(GARDEN + ": download without consent", download.running());
        assertFalse(GARDEN + ": voice before consent", download.ready());
        silent(GARDEN, "still before consent");
        app.press("Download");
        assertTrue(GARDEN + ": download after consent", download.running());
        silent(GARDEN, "while downloading");
    }

    private void silent(String title, String when) {
        assertEquals(title + " at the beginning, " + when, "", Aloud.sounding());
        assertFalse(title + ", audiobook playback " + when, app.player().playing());
        assertEquals(title + ", place " + when, 0, AloudKeeper.get(app.context).place().offset);
    }

    private void reading(String title, String text) {
        assertTrue(title + ": expected " + text.strip() + ", sounds " + Aloud.sounding(), Aloud.sounding().startsWith(text));
        assertTrue(title + ": " + app.shown(), app.shows(title) && app.shows("Pause"));
    }

    private void finishedInSilence(String title) {
        app.settle();
        assertTrue(title + ": the voice arrived", download.ready());
        silent(title, "on arrival");
        app.pass(5_000);
        silent(title, "five seconds after arrival");
    }

    @Test public void openWindowReadsAtOnce() {
        download();
        download.finish(true);
        assertTrue(GARDEN + ": sound on arrival, got " + Aloud.sounding(), Aloud.sounding().startsWith(GARDEN_TEXT));
        app.pass(100);
        assertTrue(app.dialog().toString(), app.dialog().isEmpty());
        reading(GARDEN, GARDEN_TEXT);
        app.pass(5_000);
        reading(GARDEN, GARDEN_TEXT);
    }

    @Test public void closedWindowDoesNotRead() {
        download();
        // The download can answer before Android dispatches the dismiss listener.
        ShadowDialog.getLatestDialog().dismiss();
        download.finish(true);
        finishedInSilence(GARDEN);
        assertTrue(app.shown().toString(), app.shows("Play"));
        app.press("Play");
        reading(GARDEN, GARDEN_TEXT);
    }

    @Test public void anotherBookDoesNotRead() {
        download();
        ShadowDialog.getLatestDialog().dismiss();
        app.settle();
        select(RIVER);
        download.finish(true);
        finishedInSilence(RIVER);
        assertTrue(app.shown().toString(), app.shows("Play"));
        app.press("Play");
        reading(RIVER, RIVER_TEXT);
    }

    @Test public void aFolderAnswerReplacesTheBookUnderTheWindow() throws IOException {
        app.folder("Scandal", TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        app.press("Books");
        app.press("Choose folder");
        int picker = app.asked();
        ShadowDialog.getLatestDialog().dismiss();
        app.settle();
        download();
        app.answerFolder(picker, "Scandal");
        app.pass(100);
        assertTrue(app.shown().toString(), app.shows(TestApp.BOOK));
        assertTrue(app.dialog().toString(), app.dialog().contains("Voice for reading aloud"));
        download.finish(true);
        app.settle();
        audiobookWaiting("on arrival");
        app.pass(5_000);
        audiobookWaiting("five seconds after arrival");
        app.press("Play");
        app.pass(100);
        assertTrue(TestApp.BOOK + ": " + app.shown(), app.player().playing() && app.shows("Pause"));
    }

    private void audiobookWaiting(String when) {
        assertEquals(TestApp.BOOK + ": voice " + when, "", Aloud.sounding());
        assertFalse(TestApp.BOOK + ": player " + when, app.player().playing());
        assertEquals(TestApp.BOOK + ": place " + when, 0, app.player().ms());
        assertTrue(TestApp.BOOK + ": " + app.shown(), app.shows("Play"));
    }

    @Test public void backgroundDoesNotRead() {
        download();
        app.leave();
        download.finish(true);
        finishedInSilence(GARDEN);
        app.comeBack();
        silent(GARDEN, "back on the screen");
        assertTrue(app.shown().toString(), app.shows("Play"));
        app.press("Play");
        reading(GARDEN, GARDEN_TEXT);
    }
}
