package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import io.github.bsamsonov.listenreadfolder.FolderInsides;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
public class SlowFolderTest {
    private static final String OAK = "Oak", ELM = "Elm", OAK_SOUND = "Oak.mp3";
    private static final long OAK_MS = 60_000, ELM_MS = 12_000;

    private TestApp app;
    private File oak, elm;

    @Before public void open() throws IOException {
        app = new TestApp();
        oak = app.folder(OAK);
        Files.copy(Path.of("demo", TestApp.SOUND), oak.toPath().resolve(OAK_SOUND));
        TestBooks.epub(new File(oak, "Oak.epub"), OAK, "The oak stood by the mill. ".repeat(30));
        elm = app.folder(ELM, TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        seed(oak, OAK_SOUND, OAK_MS);
        seed(elm, TestApp.SOUND, ELM_MS);
        app.start();
    }

    private static Path place(File folder) { return folder.toPath().resolve(FolderInsides.PLACE_NAME); }

    private static void seed(File folder, String sound, long ms) throws IOException {
        Files.writeString(place(folder), "#place\t1\nfedcba9876543210:1\t1\t0\t1\t" + ms + "\t" + sound + "\n#end\n");
    }

    private static long saved(File folder) throws IOException {
        return Long.parseLong(Files.readAllLines(place(folder)).get(1).split("\t")[4]);
    }

    private int picker() {
        app.press("Books");
        app.press("Choose folder");
        return app.asked();
    }

    private void clickPlay() {
        View button = app.find(v -> v.isClickable() && v instanceof TextView t && t.getText().toString().endsWith("Play"));
        assertNotNull(ELM + " at " + ELM_MS + " ms: " + app.shown(), button);
        assertTrue(ELM + ": Play enabled", button.isEnabled());
        button.performClick();
    }

    private void elmOnScreen() {
        assertTrue(ELM + ": " + app.shown(), app.shows(TestApp.BOOK));
        assertTrue(ELM + ": text " + app.shown(), app.reads("To Sherlock Holmes"));
        assertEquals(ELM + ": sound file", TestApp.SOUND, app.player().fileName());
    }

    private void lateOak(String... missing) throws IOException {
        int oakPicker = picker();
        app.press("Choose folder");
        int elmPicker = app.asked();
        String oldPlace = Files.readString(place(oak));
        long oldRecord = app.savedMs(OAK);
        long at;
        try (TestFolders.Listing answer = TestFolders.holdFiles(oak, missing)) {
            app.answerFolder(oakPicker, OAK);
            answer.waiting();
            app.answerFolder(elmPicker, ELM);
            app.until(ELM + " at " + ELM_MS + " ms, ready before " + OAK, () -> app.shows(TestApp.BOOK) && app.player().settled());
            elmOnScreen();
            assertEquals(ELM + " before " + OAK + " answers", ELM_MS, app.player().ms(), 60);
            clickPlay();
            app.until(ELM + " playing", () -> app.shows("Pause") && app.player().ms() >= ELM_MS + 1_000);
            at = app.player().ms();
        }
        app.settle();
        elmOnScreen();
        assertTrue(ELM + " still playing: " + app.shown(), app.shows("Pause") && app.player().playing());
        assertTrue(app.dialog().toString(), app.dialog().isEmpty());
        assertEquals(ELM + " after " + OAK + " answers", at, app.player().ms(), 60);

        app.press("Pause");
        app.pass(6_000);
        assertEquals(ELM + " on the phone", at, app.savedMs(ELM), 60);
        assertEquals(ELM + " beside the book", at, saved(elm), 60);
        assertEquals(OAK + " on the phone", oldRecord, app.savedMs(OAK));
        assertEquals(OAK + " beside the book", oldPlace, Files.readString(place(oak)));

        app.leave();
        app.die();
        app.start();
        elmOnScreen();
        assertFalse(ELM + " after restart", app.player().playing());
        assertEquals(ELM + " after restart", at, app.player().ms(), 60);

        app.answerFolder(picker(), OAK);
        app.settle();
        assertTrue(OAK + ": " + app.shown(), app.shows(OAK) && app.reads("The oak stood by the mill."));
        assertEquals(OAK + ": sound file", OAK_SOUND, app.player().fileName());
        app.pass(100);
        assertEquals(OAK + " opened again", OAK_MS, app.player().ms(), 60);
    }

    @Test public void fullListingCannotTakeTheScreen() throws IOException { lateOak(); }

    @Test public void shortListingCannotOpenAnError() throws IOException { lateOak(OAK_SOUND, "Oak.epub"); }
}
