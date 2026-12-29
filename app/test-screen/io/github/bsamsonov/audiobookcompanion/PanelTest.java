package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.callInstanceMethod;
import static org.robolectric.util.ReflectionHelpers.getField;
import static org.robolectric.util.ReflectionHelpers.setField;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Looper;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import io.github.bsamsonov.listenreadfolder.OpenedBook;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.Position;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi", shadows = TestApp.RunsTheModel.class)
public class PanelTest {
    private static final String FOLDER = "Scandal", CONTENTS = "☰ Contents", CHAPTER = "Little of Holmes";
    private static final String BACK = "Previous sentence", FORWARD = "Next sentence";
    private TestApp app;

    @Before public void create() throws IOException { app = new TestApp(); }

    private File book(String folder, boolean map) throws IOException {
        return map ? app.folder(folder, TestApp.SOUND, TestApp.TEXT, TestApp.MAP)
                : app.folder(folder, TestApp.SOUND, TestApp.TEXT);
    }

    private void open(boolean map) throws IOException {
        book(FOLDER, map);
        app.lastBook(FOLDER);
        app.start();
    }

    private ViewGroup panel() { return app.activity().getWindow().getDecorView().findViewWithTag("controls"); }

    private Button button(String text) {
        View found = app.find(v -> v instanceof Button b && text.contentEquals(b.getText()));
        assertNotNull(text + ": " + app.shown(), found);
        return (Button) found;
    }

    private void enabled(boolean on) {
        for (int i = 0; i < 3; i++) assertEquals("button " + i, on, panel().getChildAt(i).isEnabled());
        assertEquals(CONTENTS, on, button(CONTENTS).isEnabled());
        assertEquals(on ? 1f : 0.4f, panel().getChildAt(0).getAlpha(), 0f);
        assertEquals(on ? 1f : 0.4f, panel().getChildAt(2).getAlpha(), 0f);
    }

    @Test public void theButtonsWaitForTheFirstBook() throws IOException {
        File dir = book(FOLDER, true);
        app.start();
        enabled(false);
        app.press("Books");
        app.press("Choose folder");
        try (TestFolders.Listing answer = TestFolders.holdFiles(dir)) {
            app.answerFolder(app.asked(), FOLDER);
            answer.waiting();
            enabled(false);
        }
        app.settle();
        enabled(true);
    }

    @Test public void theOldBookKeepsItsButtonsWhileAnotherFolderIsOpening() throws IOException {
        File next = book("Next", true);
        open(true);
        String old = app.player().key();
        app.press("Books");
        app.press("Choose folder");
        try (TestFolders.Listing answer = TestFolders.holdFiles(next)) {
            app.answerFolder(app.asked(), "Next");
            answer.waiting();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(75));
            assertEquals(old, app.player().key());
            enabled(true);
        }
        app.settle();
        assertFalse(old.equals(app.player().key()));
        enabled(true);
    }

    /** The tick comes every 75 ms: the same label set again would be measured and drawn again. */
    @Test public void theButtonsAreLeftAloneWhileNothingChanges() throws IOException {
        open(true);
        Button play = (Button) panel().getChildAt(1);
        CharSequence label = play.getText();
        app.pass(300);
        assertSame(label, play.getText());
        app.press("Play");
        assertNotSame(label, play.getText());
    }

    @Test public void theSideButtonsShowTheirSigns() throws IOException {
        open(true);
        int size = Math.round(32 * app.activity().getResources().getDisplayMetrics().density);
        for (int i = 0; i < 3; i += 2) {
            Spanned text = (Spanned) ((Button) panel().getChildAt(i)).getText();
            ImageSpan[] signs = text.getSpans(0, text.length(), ImageSpan.class);
            assertEquals(1, signs.length);
            assertEquals(new Rect(0, 0, size, size), signs[0].getDrawable().getBounds());
        }
    }

    private void names(String back, String forward) {
        assertEquals(back, panel().getChildAt(0).createAccessibilityNodeInfo().getContentDescription().toString());
        assertEquals(forward, panel().getChildAt(2).createAccessibilityNodeInfo().getContentDescription().toString());
    }

    @Test public void theSideButtonsNameTheSentencesWithAMap() throws IOException {
        open(true);
        names(BACK, FORWARD);
    }

    @Test public void theSideButtonsNameFifteenSecondsWithoutAMap() throws IOException {
        open(false);
        names("Back 15 seconds", "Forward 15 seconds");
    }

    private void playLabel(String label) {
        String text = panel().getChildAt(1).createAccessibilityNodeInfo().getText().toString();
        assertEquals(label, text.replaceFirst("^i\\s+", ""));
    }

    private void startVoice() {
        playLabel("Play");
        app.press("Play");
        app.pass(5_000);
        assertTrue(app.player().playing());
        playLabel("Pause");
    }

    private void pauseFromNotification() {
        ReadAlongService service = callInstanceMethod(app, "service");
        var notification = shadowOf(service).getLastForegroundNotification();
        assertEquals("Pause", notification.actions[1].title.toString());
        service.onStartCommand(new Intent(shadowOf(notification.actions[1].actionIntent).getSavedIntent()), 0, 2);
        app.settle();
        assertFalse(app.player().wanted());
    }

    @Test public void theShownButtonFollowsAPauseFromTheNotification() throws IOException {
        open(true);
        startVoice();
        pauseFromNotification();
        app.pass(75);
        playLabel("Play");
    }

    @Test public void theButtonIsCurrentWhenTheScreenComesBack() throws IOException {
        open(true);
        startVoice();
        app.leave();
        pauseFromNotification();
        playLabel("Pause");
        app.comeBack();
        playLabel("Play");
    }

    private void partialMap(boolean whole) throws IOException {
        File dir = app.folder(FOLDER, TestApp.SOUND);
        TestBooks.epub(new File(dir, TestApp.TEXT), (name, text) -> {
            if (name.endsWith("nav.xhtml")) return text.replaceFirst("<ol>.*</ol>",
                    "<ol><li><a href=\"text.xhtml#chapter\">" + CHAPTER + "</a></li></ol>");
            return text.replace("<p>I had seen", "<p id=\"chapter\">I had seen");
        });
        String map = Files.readString(Path.of("demo", TestApp.MAP)).split("#part\\t0\\t63738\\t", 2)[0];
        if (whole) map = map.replace("#part\t0\t0\t63750\t0", "#part\t0\t0\t282539\t1");
        Files.writeString(dir.toPath().resolve(TestApp.MAP), map + "#end\n");
        app.lastBook(FOLDER);
        app.start();
    }

    private void chapter() {
        app.press(CONTENTS);
        app.choose(CHAPTER);
    }

    /** Hold the worker while the screen waits for the chapter, then supply the map the worker would have made. */
    private void duringSearch(boolean skip) throws IOException {
        partialMap(false);
        startVoice();
        MapMaker maker = getField(app.activity(), "maker");
        SpeechModel model = SpeechModel.get(app.context);
        synchronized (getField(maker, "lock")) {
            setField(model, "installed", true);
            try {
                chapter();
                assertTrue(maker.finding());
                assertFalse(app.player().wanted());
                playLabel("Pause");
                if (skip) {
                    app.press(FORWARD);
                    assertFalse(maker.finding());
                    assertTrue(app.player().wanted());
                    assertEquals(8_500, app.player().ms(), 60);
                } else {
                    app.press("Pause");
                    playLabel("Play");
                    assertTrue(maker.finding());
                    OpenedBook book = getField(app.activity(), "loaded");
                    try (var in = Files.newInputStream(Path.of("demo", TestApp.MAP))) {
                        assertTrue(book.live.read(in));
                    }
                    Object search = getField(maker, "search");
                    callInstanceMethod(maker, "answer", ClassParameter.from(search.getClass(), search),
                            ClassParameter.from(Listened.Point.class, new Listened.Point(0, 103_918)));
                    app.pass(500);
                    assertEquals(101_978, app.player().ms(), 60);
                    assertFalse(app.player().wanted());
                    playLabel("Play");
                }
            } finally {
                setField(model, "installed", false);
                maker.cancelFind();
            }
        }
    }

    @Test public void pauseDuringTheSearchLeavesSilenceAtTheChapter() throws IOException { duringSearch(false); }

    @Test public void forwardGivesUpTheSearch() throws IOException { duringSearch(true); }

    private static int[] bounds(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return new int[]{at[0], at[1], view.getWidth(), view.getHeight()};
    }

    @Test public void thePanelGivesItsPlaceToTheCardAndComesBack() throws IOException {
        open(true);
        int[] at = bounds(panel());
        assertTrue(at[2] > 0 && at[3] > 0);
        Button contents = button(CONTENTS);
        int[] above = bounds(contents);
        assertTrue(above[1] + above[3] <= at[1]);
        app.tap("woman");
        assertTrue(app.shows("Continue"));
        assertFalse(panel().isShown());
        assertEquals(View.INVISIBLE, panel().getVisibility());
        app.press("Continue");
        assertTrue(panel().isShown());
        assertArrayEquals(at, bounds(panel()));
    }

    private void fits(Button b, int dp) {
        assertEquals(b.getText().toString(), Math.round(dp * b.getResources().getDisplayMetrics().density), b.getHeight());
        var layout = b.getLayout();
        assertEquals(1, layout.getLineCount());
        assertEquals(b.length(), layout.getLineEnd(0));
        assertEquals(0, layout.getEllipsisCount(0));
        assertTrue(b.getText().toString(), layout.getLineWidth(0) <= b.getWidth() - b.getTotalPaddingLeft() - b.getTotalPaddingRight());
        assertTrue(b.getText().toString(), layout.getHeight() <= b.getHeight() - b.getTotalPaddingTop() - b.getTotalPaddingBottom());
    }

    @Test public void largeTypeFitsBothRows() throws IOException {
        var resources = RuntimeEnvironment.getApplication().getResources();
        Configuration config = new Configuration(resources.getConfiguration());
        config.fontScale = 2f;
        resources.updateConfiguration(config, resources.getDisplayMetrics());
        open(true);
        assertEquals(2f, panel().getResources().getConfiguration().fontScale, 0f);
        fits(button(CONTENTS), 56);
        fits(button("Books"), 56);
        fits(button("⋮"), 56);
        for (int i = 0; i < 3; i++) fits((Button) panel().getChildAt(i), 64);
        app.press("Play");
        app.pass(100);
        fits((Button) panel().getChildAt(1), 64);
    }

    private void fromAnUnknownSentence(boolean whole) throws IOException {
        partialMap(whole);
        chapter();
        assertTrue(app.inSight(), app.inSight().startsWith("I had seen"));
        OpenedBook book = getField(app.activity(), "loaded");
        Position start = callInstanceMethod(getField(app.activity(), "list"), "firstSentenceOnScreen");
        assertFalse(book.map.knows(start));
        assertEquals(whole, book.live.missing(0, 0) == null);
        long at = app.player().ms();
        int moves = app.player().moves();
        app.press("Play from here");
        assertEquals(moves, app.player().moves());
        assertEquals(at, app.player().ms());
        assertFalse(app.player().wanted());
        if (whole) assertTrue(app.dialog().toString(), app.dialog().isEmpty());
        else assertTrue(app.dialog().toString(), app.dialog().contains("Speech model"));
    }

    @Test public void anUnknownSentenceOffersTheMissingModel() throws IOException { fromAnUnknownSentence(false); }

    @Test public void anUnknownSentenceInListenedSoundLeavesTheVoice() throws IOException { fromAnUnknownSentence(true); }
}
