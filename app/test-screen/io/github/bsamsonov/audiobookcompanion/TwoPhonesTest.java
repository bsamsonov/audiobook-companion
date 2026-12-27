package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderInsides;
import io.github.bsamsonov.listenreadfolder.FolderPlace;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The place in the folder of a book, written here and by another phone, under the screen. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
public class TwoPhonesTest {
    private static final String FOLDER = "Scandal", OTHER = "fedcba9876543210";

    private TestApp app;
    private File place;

    /** What fell on a worker: on a phone that ends the app, here nobody would notice. */
    private final List<Throwable> fallen = new CopyOnWriteArrayList<>();
    private Thread.UncaughtExceptionHandler handler;

    @After public void nothingFell() {
        Thread.setDefaultUncaughtExceptionHandler(handler);
        assertEquals(List.of(), fallen);
    }

    @Before public void open() throws IOException {
        handler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> fallen.add(error));
        app = new TestApp();
        place = new File(app.folder(FOLDER, TestApp.SOUND, TestApp.TEXT, TestApp.MAP), FolderInsides.PLACE_NAME);
        app.lastBook(FOLDER);
    }

    /** A minute listened here, paused and written to the folder. */
    private long listen() {
        app.start();
        app.press("Play");
        app.pass(60_000);
        app.press("Pause");
        app.pass(10_000);
        return app.player().ms();
    }

    /** The file as another phone leaves it after it has listened up to {@code ms}. */
    private void otherPhone(long ms) throws IOException {
        Files.writeString(place.toPath(), "#place\t1\n" + OTHER + ":1\t1\t0\t1\t" + ms + "\t" + TestApp.SOUND + "\n#end\n");
    }

    /** -1 without the file. */
    private long folderMs() throws IOException {
        return place.exists() ? Long.parseLong(Files.readAllLines(place.toPath()).get(1).split("\t")[4]) : -1;
    }

    private void away() {
        app.leave();
        app.pass(1_000);
    }

    private void back() {
        app.comeBack();
        app.pass(1_000);
    }

    /** PLACE-07, PLACE-10. */
    @Test public void thePlaceOfTheOtherPhoneIsTakenWhenTheScreenReturns() throws IOException {
        long here = listen();
        assertEquals(here, folderMs());
        away();
        otherPhone(150_000);
        back();
        assertEquals(150_000, app.player().ms(), 60);
        assertEquals(150_000, app.savedMs(FOLDER));
        assertFalse(app.player().playing());
        assertTrue("no question: " + app.shown(), app.shows("Play"));
        assertTrue(ShadowToast.getTextOfLatestToast(), ShadowToast.getTextOfLatestToast().startsWith("Place from the book folder: "));
    }

    /** PLACE-10. */
    @Test public void thePlaceFoundUnderAWordCardIsTakenWhenItCloses() throws IOException {
        listen();
        app.press("Play");
        app.pass(1_000);
        app.tap("woman");
        assertTrue(app.shows("Continue"));
        long here = app.player().ms();
        away();
        otherPhone(150_000);
        back();
        assertEquals("not under the card", here, app.player().ms(), 60);
        app.press("Continue");
        app.pass(1_000);
        assertTrue(app.player().playing());
        assertEquals("the voice goes on from the place of the file", 151_000, app.player().ms(), 500);
    }

    /** PLACE-11. */
    @Test public void aDeletedPlaceFileMakesTheBookBeginAnew() throws IOException {
        listen();
        away();
        assertTrue(place.delete());
        back();
        assertEquals(0, app.player().ms());
        assertEquals(0, Math.max(0, app.savedMs(FOLDER)));
        assertEquals("Place file deleted: the book starts from the beginning", ShadowToast.getTextOfLatestToast());
        away();
        back();
        assertEquals("an empty place is not written", -1, folderMs());
    }

    /** The book plays, its place is kept on the phone and nothing falls. */
    private void listenWithoutWriting() throws IOException {
        long paused = listen();
        assertEquals(60_000, paused, 1_000);
        assertEquals("in the settings", paused, app.savedMs(FOLDER));
        away();
        back();
        assertEquals("not lost when the screen returns", paused, app.player().ms(), 60);
        away();
        app.die();
        app.start();
        assertEquals("after the start", paused, app.player().ms(), 60);
        app.press("Play");
        app.pass(1_000);
        assertEquals(paused + 1_000, app.player().ms(), 200);
    }

    /** PLACE-06. */
    @Test public void aFolderThatCannotBeWrittenToKeepsNoFile() throws IOException {
        TestFolders.readOnly = true;
        listenWithoutWriting();
        assertFalse(place.exists());
        assertEquals("not even asked to", 0, TestFolders.refused);
    }

    @Test public void aFailedMakingOfTheFileLeavesThePlaceOnThePhone() throws IOException {
        TestFolders.writeError = FileNotFoundException.class;
        listenWithoutWriting();
        assertTrue("writing was tried", TestFolders.refused > 0);
        assertFalse(place.exists());
    }

    @Test public void aRefusedWritingOfTheFileLeavesThePlaceOnThePhone() throws IOException {
        otherPhone(30_000);
        app.start();
        TestFolders.writeError = SecurityException.class;
        app.press("Play");
        app.pass(10_000);
        app.press("Pause");
        app.pass(10_000);
        long paused = app.player().ms();
        assertEquals(40_000, paused, 1_000);
        assertTrue("writing was tried", TestFolders.refused > 0);
        assertEquals(paused, app.savedMs(FOLDER));
        assertEquals("the old file", 30_000, folderMs());
        away();
        app.die();
        app.start();
        assertEquals("the place of the phone holds over the file met", paused, app.player().ms(), 60);
    }

    /** PLACE-14. */
    @Test public void aFileOfANewerVersionIsLeftAsItIs() throws IOException {
        byte[] newer = "#place\t2\nsomething new\n#end\n".getBytes(StandardCharsets.UTF_8);
        Files.write(place.toPath(), newer);
        long paused = listen();
        away();
        back();
        assertEquals(paused, app.player().ms(), 60);
        assertEquals(paused, app.savedMs(FOLDER));
        assertArrayEquals(newer, Files.readAllBytes(place.toPath()));
    }
}
