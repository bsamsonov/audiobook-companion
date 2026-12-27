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
public class VoiceDownloadTest {
    private static final String FIRST = "Garden Notes", SECOND = "River Notes";
    private static final String GARDEN = "The woman of the house waited by the door. ";
    private static final String RIVER = "They went down to the river to see the boat. ";

    private TestApp app;
    private Aloud.FakeDownload download;

    @Before public void open() throws IOException {
        app = new TestApp();
        Aloud.onPhone = true;
        download = new Aloud.FakeDownload(false);
        Aloud.voiceDownload = download;
        AloudShelf.turn(AloudShelf.prefs(app.context), true);
        File library = new File(app.storage, "Library");
        assertTrue(library.mkdir());
        TestBooks.epub(new File(library, "Garden.epub"), FIRST, GARDEN.repeat(20));
        TestBooks.epub(new File(library, "River.epub"), SECOND, RIVER.repeat(20));
        app.context.getContentResolver().takePersistableUriPermission(TestFolders.tree("Library"),
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        app.settings().edit().putString(LibraryScanner.PREF_ROOT, TestFolders.tree("Library").toString()).commit();
        app.start();
        openBook(FIRST);
    }

    private void openBook(String title) {
        app.press("Books");
        app.choose(title);
        assertTrue(app.shown().toString(), app.shows(title) && app.shows("Play"));
    }

    private void askForVoice() {
        app.press("Play");
        assertTrue(app.dialog().toString(), app.dialog().contains("Voice for reading aloud"));
        assertEquals("", Aloud.sounding());
        assertFalse(download.running());
    }

    private void startDownload() {
        askForVoice();
        app.press("Download");
        assertTrue(download.running());
        assertEquals("", Aloud.sounding());
    }

    @Test public void playAsksBeforeDownloadingAndReadsWhenReady() {
        startDownload();
        download.finish(true);
        app.settle();
        assertTrue(app.dialog().isEmpty());
        assertTrue(Aloud.sounding().startsWith(GARDEN));
    }

    @Test public void playCanOpenThePromptAgainAfterCancellation() {
        startDownload();
        app.press("Cancel");
        assertFalse(download.running());
        assertTrue(app.dialog().isEmpty());
        assertEquals("", Aloud.sounding());

        startDownload();
        download.finish(true);
        app.settle();
        assertTrue(Aloud.sounding().startsWith(GARDEN));
    }

    @Test public void playCanReopenTheFailureAndRetry() {
        startDownload();
        download.finish(false);
        app.settle();
        assertEquals("", Aloud.sounding());
        assertTrue(app.dialog().contains("Retry"));

        ShadowDialog.getLatestDialog().dismiss();
        app.settle();
        askForVoice();
        app.press("Retry");
        download.finish(true);
        app.settle();
        assertTrue(Aloud.sounding().startsWith(GARDEN));
    }

    @Test public void playAfterSwitchingUsesTheBookOnScreen() {
        startDownload();
        ShadowDialog.getLatestDialog().dismiss();
        app.settle();
        assertTrue(download.running());
        openBook(SECOND);
        download.finish(true);
        app.settle();

        String reading = Aloud.sounding();
        assertTrue(reading.isEmpty() || reading.startsWith(RIVER));
        if (reading.isEmpty()) app.press("Play");
        assertTrue(Aloud.sounding().startsWith(RIVER));
    }
}
