package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Intent;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Random;

/** Broken and foreign things in the folder of a book, and a folder that is not there any more. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = TestApp.RunsTheModel.class)   // a phone that may recognise, without the model
public class BrokenBookTest {
    private static final String FOLDER = "Scandal", DAMAGED = "The text file in the folder is damaged or is not a book";

    private TestApp app;
    private File folder;

    @Before public void open() throws IOException {
        app = new TestApp();
        folder = app.folder(FOLDER, TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        app.lastBook(FOLDER);
    }

    private File in(String name) { return new File(folder, name); }

    private byte[] bytes(String name) throws IOException { return Files.readAllBytes(in(name).toPath()); }

    private void playAndLeave() {
        app.press("Play");
        app.pass(20_000);
        assertTrue(app.player().playing());
        assertEquals(20_000, app.player().ms(), 300);
        app.press("Pause");
        app.pass(5_000);
        app.leave();
    }

    // ---------------------------------------------------------------- the text

    private void brokenText(byte[] text) throws IOException {
        Files.write(in(TestApp.TEXT).toPath(), text);
        byte[] map = bytes(TestApp.MAP);
        app.start();
        assertTrue("said: " + app.shown(), app.reads(DAMAGED) || DAMAGED.equals(ShadowToast.getTextOfLatestToast()));
        assertTrue("goes as a book without a text: " + app.shown(), app.reads("This folder has no book text"));
        playAndLeave();
        assertArrayEquals("the map of the folder", map, bytes(TestApp.MAP));
        assertArrayEquals("the file of the reader", text, bytes(TestApp.TEXT));
    }

    /** TEXT-12, TEXT-15. */
    @Test public void aCutOffTextDoesNotStopTheSound() throws IOException {
        byte[] whole = bytes(TestApp.TEXT);
        brokenText(Arrays.copyOf(whole, whole.length / 2));
    }

    /** TEXT-12, TEXT-15. */
    @Test public void rubbishInPlaceOfTheTextDoesNotStopTheSound() throws IOException {
        byte[] rubbish = new byte[4096];
        new Random(1).nextBytes(rubbish);
        brokenText(rubbish);
    }

    /**
     * What the app does today, which the specification does not tell: the format is told by the content (LIB-11), so plain words under
     * the name of an EPUB are read as the text of the book, though a .txt file is not (LIB-02).
     */
    @Test public void plainWordsUnderTheNameOfAnEpubAreReadAsTheText() throws IOException {
        Files.writeString(in(TestApp.TEXT).toPath(), "not a book at all");
        app.start();
        assertTrue("the words: " + app.shown(), app.reads("not a book at all"));
        assertFalse(app.reads(DAMAGED));
    }

    // ---------------------------------------------------------------- the map

    /** As it is, the map gives the buttons of sentences. */
    @Test public void theMapOfThisSoundIsRead() {
        app.start();
        assertTrue(app.shows("Next sentence"));
        assertFalse(app.reads("No sync map"));
    }

    private void foreignMap(String was, String now) throws IOException {
        String map = new String(bytes(TestApp.MAP), StandardCharsets.UTF_8);
        String other = map.replace(was, now);
        assertNotEquals(map, other);
        Files.writeString(in(TestApp.MAP).toPath(), other);
        app.start();
        assertTrue("not read as its own: " + app.shown(), app.reads("No sync map"));
        assertFalse(app.shows("Next sentence"));
        playAndLeave();
        app.comeBack();
        assertEquals("byte for byte", other, new String(bytes(TestApp.MAP), StandardCharsets.UTF_8));
    }

    /** DATA-04, SYNC-07: the sound had another size. */
    @Test public void aMapOfAnotherSoundIsNotReadAndNotTouched() throws IOException {
        foreignMap("\t2260739\t", "\t2260000\t");
    }

    /** DATA-04. */
    @Test public void aMapOfAnUnknownVersionIsNotReadAndNotTouched() throws IOException {
        foreignMap("#live\t2\t", "#live\t9\t");
    }

    // ---------------------------------------------------------------- the folder

    /** Listened to for half a minute, and the app is closed. */
    private long listened() {
        app.start();
        app.press("Play");
        app.pass(30_000);
        app.press("Pause");
        app.pass(5_000);
        long ms = app.player().ms();
        assertEquals(30_000, ms, 300);
        app.leave();
        app.die();
        return ms;
    }

    /** The app says why, keeps the place, and with the folder back goes on from it. */
    private void assertSaid(String why, long ms) {
        app.start();
        assertTrue("said: " + app.shown(), app.reads(why));
        assertFalse(app.player().playing());
        assertEquals("the place is kept", ms, app.savedMs(FOLDER));
        app.leave();
        app.die();
    }

    private void assertGoesOn(long ms) {
        app.start();
        assertEquals("the same place", ms, app.player().ms(), 60);
        app.press("Play");
        app.pass(1_000);
        assertEquals(ms + 1_000, app.player().ms(), 300);
    }

    /** LIB-18, PLACE-02. */
    @Test public void theFolderOfTheBookIsGone() throws IOException {
        long ms = listened();
        File away = new File(app.storage, "away");
        Files.move(folder.toPath(), away.toPath(), StandardCopyOption.ATOMIC_MOVE);
        assertSaid("its folder was moved, renamed or deleted", ms);
        Files.move(away.toPath(), folder.toPath(), StandardCopyOption.ATOMIC_MOVE);
        assertGoesOn(ms);
    }

    /** LIB-18, LIB-01. */
    @Test public void theFolderOfTheBookIsEmpty() throws IOException {
        long ms = listened();
        File away = new File(app.storage, "away");
        Files.move(folder.toPath(), away.toPath(), StandardCopyOption.ATOMIC_MOVE);
        Files.createDirectory(folder.toPath());
        assertSaid("no audio in this folder", ms);
        Files.delete(folder.toPath());
        Files.move(away.toPath(), folder.toPath(), StandardCopyOption.ATOMIC_MOVE);
        assertGoesOn(ms);
    }

    /** LIB-18. */
    @Test public void theAccessToTheFolderIsTakenBack() {
        long ms = listened();
        app.context.getContentResolver().releasePersistableUriPermission(TestFolders.tree(FOLDER),
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        TestFolders.access(folder, false);
        assertSaid("no access to the folder", ms);
        TestFolders.access(folder, true);
        app.lastBook(FOLDER);
        assertGoesOn(ms);
    }

    // ---------------------------------------------------------------- the sound

    /** PLAY-07. */
    @Test public void aSoundThatDoesNotOpenIsNamedAndThePlaceStays() throws IOException {
        long ms = listened();
        String message = "Cannot open the file " + TestApp.SOUND;
        app.playerRefuses(true);
        app.start();
        app.press("Play");
        app.pass(5_000);
        assertTrue("said: " + app.shown(), app.reads(message));
        assertFalse(app.player().playing());
        assertEquals(ms, app.savedMs(FOLDER));
        app.playerRefuses(false);
        app.press("Play");
        app.pass(1_000);
        assertFalse("the message is gone: " + app.shown(), app.reads(message));
        assertEquals(ms + 1_000, app.player().ms(), 300);
    }
}
