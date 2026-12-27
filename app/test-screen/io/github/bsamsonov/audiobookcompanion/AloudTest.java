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

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * A book without audio read aloud by the voice of the tests (test-screen/voice), and the way from an audiobook to it and back. Both
 * books lie in one folder of books and are opened from "Books".
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
public class AloudTest {
    private static final String LIBRARY = "Library", AUDIO = TestApp.BOOK, TEXT = "Garden Notes";
    /** Three sentences of six words each, then more. */
    private static final String FIRST = "The woman of the house waited. ", SECOND = "A man came to the door. ",
            THIRD = "Holmes looked at the old garden. ", MORE = "They went in and sat down by the fire without a word. ";

    private TestApp app;
    private File place;

    @Before public void open() throws IOException {
        app = new TestApp();
        Aloud.onPhone = true;
        AloudShelf.turn(AloudShelf.prefs(app.context), true);
        app.folder(LIBRARY + "/Scandal", TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        File library = new File(app.storage, LIBRARY);
        TestBooks.epub(new File(library, "Garden.epub"), TEXT, FIRST + SECOND + THIRD + MORE.repeat(12));
        place = new File(library, "Garden.place.tsv");
        app.context.getContentResolver().takePersistableUriPermission(TestFolders.tree(LIBRARY),
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        app.settings().edit().putString(LibraryScanner.PREF_ROOT, TestFolders.tree(LIBRARY).toString()).commit();
        app.start();
    }

    /** From the list of books, as the reader does it. */
    private void openBook(String title) {
        app.press("Books");
        app.choose(title);
        app.pass(1_000);
        assertTrue("the book " + title + ": " + app.shown(), app.shows(title) && app.shows("Play"));
    }

    /** The sentence the file beside the book has: its offset in the one paragraph. */
    private int placeInFolder() throws IOException {
        return Integer.parseInt(Files.readAllLines(place.toPath()).get(1).split("\t")[2]);
    }

    /** The offset of the sentence the voice is in. */
    private int placeNow() { return AloudKeeper.get(app.context).place().offset; }

    private void read(long ms) {
        app.press("Play");
        app.pass(ms);
    }

    private void assertReads(String title) {
        assertEquals(title.equals(TEXT), Aloud.sounding().startsWith(FIRST));
        assertEquals(title.equals(AUDIO), app.player().playing());
    }

    /** ALOUD-05, ALOUD-08. */
    @Test public void aBookWithoutAudioIsReadAndItsPlaceKept() throws IOException {
        openBook(TEXT);
        read(100);
        assertReads(TEXT);
        assertEquals(0, placeNow());
        app.pass(2_000);   // the seventh word: the second sentence
        assertEquals(FIRST.length(), placeNow());
        app.pass(1_800);
        assertEquals(FIRST.length() + SECOND.length(), placeNow());
        app.press("Pause");
        assertEquals("", Aloud.sounding());
        app.pass(10_000);
        assertEquals("stands", FIRST.length() + SECOND.length(), placeNow());
        assertEquals("beside the book", FIRST.length() + SECOND.length(), placeInFolder());

        app.leave();
        app.die();
        app.start();
        assertTrue(app.shown().toString(), app.shows(TEXT));
        assertEquals("", Aloud.sounding());
        assertEquals("after the start", FIRST.length() + SECOND.length(), placeNow());
        read(100);
        assertEquals("goes on", FIRST.length() + SECOND.length(), placeNow());
    }

    /** ALOUD-10, ALOUD-13: each book keeps its own place, and the one that leaves the screen is silent. */
    @Test public void theWayToABookWithoutAudioAndBack() throws IOException {
        openBook(AUDIO);
        read(60_000);
        assertReads(AUDIO);
        openBook(TEXT);
        assertFalse("the audiobook is silent", app.player().playing());
        assertEquals("the player has no book", 0, app.player().ms());
        read(4_000);
        assertReads(TEXT);
        int read = placeNow();
        assertEquals(FIRST.length() + SECOND.length(), read);

        openBook(AUDIO);
        assertEquals("the voice that reads is stopped", "", Aloud.sounding());
        assertEquals("the place of the audiobook", 60_000, app.player().ms(), 1_500);
        app.pass(10_000);
        assertEquals("the place of the other book", read, placeInFolder());
        long listened = app.player().ms();

        openBook(TEXT);
        assertEquals(read, placeNow());
        openBook(AUDIO);
        assertEquals(listened, app.player().ms(), 100);
    }

    /** WORD-01, WORD-05, ALOUD-05. */
    @Test public void aWordStopsTheReadingAndContinueGoesOn() {
        openBook(TEXT);
        read(2_500);
        assertReads(TEXT);
        app.tap("woman");
        assertTrue(app.shown().toString(), app.reads("woman (noun, test)") && app.shows("Continue"));
        assertEquals("the voice waits", "", Aloud.sounding());
        app.pass(5_000);
        assertEquals(FIRST.length(), placeNow());
        app.press("Continue");
        assertFalse(app.shows("Continue"));
        assertReads(TEXT);
        app.pass(2_000);
        assertEquals("further on", FIRST.length() + SECOND.length(), placeNow());
    }
}
