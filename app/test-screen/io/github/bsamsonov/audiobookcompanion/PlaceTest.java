package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderInsides;
import io.github.bsamsonov.listenreadfolder.FolderPlace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

/** The place of a book: in the player, in the settings and in the folder of the book. */
@RunWith(RobolectricTestRunner.class)
public class PlaceTest {
    private static final String FOLDER = "Scandal";

    private TestApp app;
    private File folder;

    @Before public void open() throws IOException {
        app = new TestApp();
        folder = app.folder(FOLDER, TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        app.lastBook(FOLDER);
        app.start();
    }

    /** The place in the folder; -1 without the file. */
    private long folderMs() throws IOException {
        File place = new File(folder, FolderInsides.PLACE_NAME);
        if (!place.exists()) return -1;
        List<String> lines = Files.readAllLines(place.toPath());
        String[] parts = lines.get(1).split("\t");
        return Long.parseLong(parts[4]);
    }

    /** PLACE-02, PLACE-06, PLACE-16. */
    @Test public void aBookGoesOnWhereItWasPaused() throws IOException {
        assertEquals(0, app.player().ms());
        app.press("Play");
        app.pass(60_000);
        app.press("Pause");
        long paused = app.player().ms();
        assertEquals(60_000, paused, 500);
        assertEquals("in the settings", paused, app.savedMs(FOLDER));
        app.pass(5_000);
        assertEquals("in the folder", paused, folderMs());

        app.leave();
        app.die();
        app.start();
        assertFalse("the voice does not start by itself", app.player().playing());
        assertEquals("after the start", paused, app.player().ms(), 60);
        app.press("Play");
        app.pass(1_000);
        assertEquals("the voice goes on", paused + 1_000, app.player().ms(), 200);
        assertTrue(app.player().playing());
    }

    /** PLACE-02: the process dies while the book is played, and at most five seconds are lost. */
    @Test public void thePlaceIsSavedWhileTheBookIsPlayed() {
        app.press("Play");
        app.pass(33_000);
        app.die();
        app.start();
        assertEquals(30_500, app.player().ms(), 2_600);
    }
}
