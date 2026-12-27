package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.widget.TextView;

import io.github.bsamsonov.listenreadfolder.AloudPlace;
import io.github.bsamsonov.listenreadheard.Position;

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
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
public class LateVoiceTest {
    private static final String GARDEN = "Garden Notes", RIVER = "River Notes";
    private static final String FIRST = "The woman of the house waited. ", SECOND = "A man came to the door. ",
            THIRD = "Holmes looked at the old garden. ", MORE = "They went in and sat down by the fire without a word. ";
    private static final String WATER = "They went down to the river to see the boat. ";

    private TestApp app;
    private File library;

    @Before public void open() throws IOException {
        app = new TestApp();
        Aloud.onPhone = true;
        AloudShelf.turn(AloudShelf.prefs(app.context), true);
        app.folder("Library/Scandal", TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        library = new File(app.storage, "Library");
        TestBooks.epub(new File(library, "Garden.epub"), GARDEN, FIRST + SECOND + THIRD + MORE.repeat(20));
        TestBooks.epub(new File(library, "River.epub"), RIVER, WATER.repeat(30));
        app.context.getContentResolver().takePersistableUriPermission(TestFolders.tree("Library"),
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        app.settings().edit().putString(LibraryScanner.PREF_ROOT, TestFolders.tree("Library").toString()).commit();
        app.start();
        select(GARDEN);
    }

    private void select(String title) {
        app.press("Books");
        app.choose(title);
        app.pass(100);
        assertTrue(title + ": " + app.shown(), app.shows(title) && app.shows("Play") && app.shows("Next sentence")
                && app.shows("Previous sentence"));
    }

    private List<String> highlights() {
        List<String> lit = new ArrayList<>();
        int color = app.context.getColor(R.color.kit_selected);
        app.find(v -> {
            if (v instanceof TextView row && row.getText() instanceof Spanned text) {
                for (BackgroundColorSpan span : text.getSpans(0, text.length(), BackgroundColorSpan.class)) {
                    if (span.getBackgroundColor() != color) continue;
                    lit.add(text.subSequence(text.getSpanStart(span), text.getSpanEnd(span)).toString().strip());
                }
            }
            return false;
        });
        return lit;
    }

    private AloudPlace saved(String file) {
        return AloudPlace.ofLine(AloudShelf.prefs(app.context).getString(TestFolders.tree("Library/" + file + ".epub") + AloudPlace.SAVED, null));
    }

    private Path place(String file) { return library.toPath().resolve(file + ".place.tsv"); }

    private void keptGarden() throws IOException {
        AloudPlace record = saved("Garden");
        assertNotNull(GARDEN + " app record at the second sentence", record);
        assertEquals(GARDEN + " app place at the second sentence", FIRST.length(), record.offset());
        assertTrue(GARDEN + " place file at the second sentence", Files.exists(place("Garden")));
        AloudPlace.Found found = AloudPlace.parse(Files.readAllBytes(place("Garden")));
        assertNotNull(GARDEN + " valid place file at the second sentence", found.copy());
        assertEquals(GARDEN + " folder place at the second sentence", FIRST.length(), found.copy().offset());
    }

    private void moveToSecond() {
        app.press("Next sentence");
        app.pass(6_000);
        assertEquals(GARDEN + " second sentence highlight", List.of(SECOND.strip()), highlights());
    }

    private Aloud.Answer pending() {
        Aloud.Answer start = Aloud.holdStart();
        app.press("Play");
        Aloud.FakeVoice waiting = Aloud.lastVoice();
        assertTrue(GARDEN + ": held start", start.waiting() && waiting.wanted());
        assertNull(GARDEN + ": no word before the start", waiting.word());
        assertEquals(GARDEN + ": no sound before the start", "", Aloud.sounding());
        assertTrue(GARDEN + ": " + app.shown(), app.shows("Pause"));
        return start;
    }

    @Test public void pauseBeforeTheVoiceAnswers() throws IOException {
        moveToSecond();
        Aloud.Answer start = pending();
        start.releaseAfter(2_000);
        app.pass(1_000);
        keptGarden();
        assertEquals(GARDEN + " while waiting", List.of(SECOND.strip()), highlights());
        app.press("Pause");
        app.pass(3_000);
        assertEquals(GARDEN + ": silent after delayed start", "", Aloud.sounding());
        assertTrue(GARDEN + ": " + app.shown(), app.shows("Play"));
        keptGarden();
        resumeGarden();
    }

    private void resumeGarden() {
        app.press("Play");
        app.pass(100);
        assertEquals(GARDEN + " resumes at the second sentence", new Position(0, FIRST.length()), Aloud.lastVoice().word());
        assertEquals(GARDEN + " resumes with its highlight", List.of(SECOND.strip()), highlights());
        assertTrue(GARDEN + ": " + app.shown(), app.shows("Pause"));
    }

    private void replacement(String title, boolean reading) throws IOException {
        moveToSecond();
        Aloud.Answer start = pending();
        Aloud.FakeVoice old = Aloud.lastVoice();
        Aloud.Answer late = start;
        if (reading) {
            late = old.holdSentence();
            start.release();
            app.pass(100);
            assertEquals(GARDEN + " sounding at the second sentence", new Position(0, FIRST.length()), old.word());
            assertEquals(GARDEN + " sounding with its highlight", List.of(SECOND.strip()), highlights());
            assertTrue(GARDEN + ": sentence report waiting", late.waiting());
        }
        select(title);
        List<String> text = app.shown(), lit = highlights();
        long ms = app.player().ms();
        assertFalse(GARDEN + " should stop when " + title + " opens", old.wanted());
        late.release();
        app.pass(1_000);
        assertNull(GARDEN + " should have no word after its answer in " + title, old.word());
        assertEquals(title + " text and controls after Garden answers", text, app.shown());
        assertEquals(title + " highlight after Garden answers", lit, highlights());
        assertEquals(title + " audio place after Garden answers", ms, app.player().ms());
        assertEquals(title + " should be silent", "", Aloud.sounding());
        assertFalse(title + " audiobook should be silent", app.player().playing());
        if (title.equals(RIVER)) {
            assertEquals(RIVER + " starts with its own sentence", List.of(WATER.strip()), lit);
            assertEquals(RIVER + " place", new Position(0, 0), AloudKeeper.get(app.context).place());
            assertNull(RIVER + " app record", saved("River"));
            assertFalse(RIVER + " place file", Files.exists(place("River")));
        }
        keptGarden();
        app.press("Play");
        app.pass(100);
        assertFalse(GARDEN + " remains silent while " + title + " plays", old.wanted());
        assertEquals(title + " audiobook playback", title.equals(TestApp.BOOK), app.player().playing());
        assertTrue(title + " playing: " + app.shown(), app.shows("Pause"));
        if (title.equals(RIVER)) assertTrue(RIVER + ": " + Aloud.sounding(), Aloud.sounding().startsWith(WATER));
        select(GARDEN);
        resumeGarden();
    }

    @Test public void startAnswersAfterAnotherTextBook() throws IOException { replacement(RIVER, false); }

    @Test public void startAnswersAfterAnAudiobook() throws IOException { replacement(TestApp.BOOK, false); }

    @Test public void sentenceAnswersAfterAnotherTextBook() throws IOException { replacement(RIVER, true); }

    @Test public void sentenceAnswersAfterAnAudiobook() throws IOException { replacement(TestApp.BOOK, true); }
}
