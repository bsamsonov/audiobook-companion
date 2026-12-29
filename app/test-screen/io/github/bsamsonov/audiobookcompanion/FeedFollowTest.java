package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.callInstanceMethod;
import static org.robolectric.util.ReflectionHelpers.getField;

import android.os.Looper;
import android.os.Message;
import android.text.style.BackgroundColorSpan;
import android.text.style.UnderlineSpan;
import android.view.View;
import android.widget.ListView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
public class FeedFollowTest {
    private static final String LONG = "Voyage " + "through the wind and over the waves ".repeat(24) + "remains unfinished.";
    private static final Map<String, Long> TIMES = Map.of(
            "Morning", 1_000L, "begins", 1_500L, "Voyage", 15_000L, "remains", 16_200L, "Harbor", 20_000L, "Evening", 21_500L);
    private FeedScreen screen;
    private TestApp app;

    @Before public void create() throws IOException {
        screen = new FeedScreen();
        app = screen.app;
    }

    private List<String> paragraphs(String first) {
        List<String> text = new ArrayList<>(List.of(first + " The gulls circle above the blue water.".repeat(14), LONG));
        for (int i = 0; i < 35; i++) text.add("The gulls circle above the blue water.");
        text.addAll(List.of("Harbor lights appear.", "Evening falls."));
        for (int i = 0; i < 35; i++) text.add("The gulls circle above the blue water.");
        return text;
    }

    private void open(Map<String, Long> times) throws IOException {
        screen.book("Voyage", times, paragraphs("Morning begins."));
        screen.start("Voyage");
    }

    private void hear(long ms) {
        app.player().seek(0, ms);
        app.pass(100);
        assertEquals("voice position", ms, app.player().ms());
    }

    private int percent(int percent) { return screen.list().getHeight() * percent / 100; }

    private void placed(String word) {
        assertEquals("first line of " + word, percent(20), screen.line(word).top(), screen.dp(4));
    }

    private void align(String word, int percent) {
        screen.lineAt(word, percent(percent));
        assertEquals("test position of " + word, percent(percent), screen.line(word).top(), 1);
    }

    @Test public void aSentenceAtThirtyNinePercentStaysThere() throws IOException {
        open(TIMES);
        hear(1_000);
        align("Voyage", 39);
        var edge = screen.edge();
        hear(15_000);
        app.pass(400);
        assertEquals(edge, screen.edge());
        assertEquals(percent(39), screen.line("Voyage").top(), 1);
    }

    @Test public void aSentenceAtFortyOnePercentComesToOneFifth() throws IOException {
        open(TIMES);
        hear(1_000);
        align("Voyage", 41);
        hear(15_000);
        app.pass(400);
        placed("Voyage");
    }

    @Test public void wordsInsideALongSentenceDoNotMoveIt() throws IOException {
        open(TIMES);
        hear(15_000);
        app.pass(400);
        align("Voyage", 55);
        var line = screen.line("Voyage");
        assertTrue("a sentence longer than the upper part of the list",
                line.row().getLayout().getHeight() > percent(40));
        var edge = screen.edge();
        hear(16_200);
        app.pass(400);
        assertEquals(edge, screen.edge());
        assertEquals(line.top(), screen.line("Voyage").top());
    }

    @Test public void aFarSentenceArrivesWithoutAnAnimation() throws IOException {
        String middle = "The boat rocks in the wind and the gulls watch from above. ";
        screen.book("Voyage", Map.of("Morning", 1_000L, "Harbor", 20_000L),
                List.of("Morning begins. " + middle.repeat(40) + "Harbor lights appear. " + middle.repeat(40)));
        screen.start("Voyage");
        hear(1_000);
        assertTrue("the next sentence is more than a screen away", screen.line("Harbor").top() - percent(20) > percent(100));

        boolean paused = ShadowChoreographer.isPaused();
        ShadowChoreographer.setPaused(true);
        try {
            app.player().seek(0, 20_000);
            assertEquals(20_000, app.player().ms());
            // Deliver the voice update and the resulting layout without advancing a frame.
            screen.insides.tick();
            screen.layout();
            placed("Harbor");
        } finally {
            ShadowChoreographer.setPaused(paused);
        }
    }

    @Test public void aFingerStopsFollowingUntilBackToCurrent() throws IOException {
        open(TIMES);
        hear(15_000);
        app.pass(400);
        app.scroll(0.5f);
        assertTrue(app.shows("Back to current"));
        assertTrue(app.shows("Play from here"));
        var edge = screen.edge();
        hear(20_000);
        app.pass(400);
        assertEquals(edge, screen.edge());
        app.press("Back to current");
        app.pass(400);
        placed("Harbor");
        assertFalse(app.shows("Back to current"));
        assertFalse(app.shows("Play from here"));
        align("Evening", 41);
        hear(21_500);
        app.pass(400);
        placed("Evening");
    }

    @Test public void withoutAMapThereIsNoPlayFromHere() throws IOException {
        open(Map.of());
        var edge = screen.edge();
        app.scroll(0.5f);
        assertFalse(edge.equals(screen.edge()));
        assertFalse(app.shows("Play from here"));
    }

    @Test public void aLongGapClearsBothVoiceMarks() throws IOException {
        open(TIMES);
        hear(1_500);
        app.pass(400);
        assertEquals(List.of("Morning begins."), screen.marks(BackgroundColorSpan.class));
        assertEquals(List.of("begins"), screen.marks(UnderlineSpan.class));
        var edge = screen.edge();
        hear(12_500);
        app.pass(400);
        assertEquals(List.of(), screen.marks(BackgroundColorSpan.class));
        assertEquals(List.of(), screen.marks(UnderlineSpan.class));
        assertEquals(edge, screen.edge());
        hear(15_000);
        app.pass(400);
        assertEquals(List.of(LONG), screen.marks(BackgroundColorSpan.class));
        assertEquals(List.of("Voyage"), screen.marks(UnderlineSpan.class));
    }

    @Test public void changingFilesClearsMarksFromThePreviousFile() throws IOException {
        screen.book("Voyage", Map.of("Morning", 299_000L, "begins", 299_500L), paragraphs("Morning begins."), "z.wav");
        screen.start("Voyage");
        hear(299_750);
        assertEquals(List.of("Morning begins."), screen.marks(BackgroundColorSpan.class));
        assertEquals(List.of("begins"), screen.marks(UnderlineSpan.class));
        var edge = screen.edge();
        app.press("Play");
        app.pass(500);
        assertEquals(1, app.player().file());
        assertEquals(List.of(), screen.marks(BackgroundColorSpan.class));
        assertEquals(List.of(), screen.marks(UnderlineSpan.class));
        assertEquals(edge, screen.edge());
    }

    private void requestAnotherBook() throws IOException {
        screen.book("Shore", Map.of(), paragraphs("Another book begins."));
        app.answerFolder(10, "Shore");
        // The new request already exists, but the main looper has not applied its answer.
        assertTrue(app.reads("Morning begins."));
    }

    private void awaitAnotherBook() {
        app.settle();
        assertTrue(app.reads("Another book begins."));
    }

    @Test public void aLayoutScrollBelongsToTheBookThatAsked() throws IOException {
        open(TIMES);
        requestAnotherBook();
        ListView list = screen.list();
        Set<View.OnLayoutChangeListener> before = new HashSet<>(shadowOf(list).getOnLayoutChangeListeners());
        screen.insides.afterLayoutForBook(() -> list.setSelectionFromTop(15, 0));
        var added = shadowOf(list).getOnLayoutChangeListeners().stream().filter(listener -> !before.contains(listener)).toList();
        assertEquals(1, added.size());
        // Hold this listener while the other book opens and lays out.
        list.removeOnLayoutChangeListener(added.get(0));
        awaitAnotherBook();
        var edge = screen.edge();
        list.addOnLayoutChangeListener(added.get(0));
        screen.layout();
        app.settle();
        assertFalse(shadowOf(list).getOnLayoutChangeListeners().contains(added.get(0)));
        assertEquals(edge, screen.edge());
    }

    private Set<Runnable> posts(ListView list) {
        Set<Runnable> result = new HashSet<>();
        Message head = callInstanceMethod(shadowOf(Looper.getMainLooper().getQueue()), "getMessages");
        for (Message m = head; m != null; m = getField(m, "next")) {
            if (m.getTarget() == list.getHandler() && m.getCallback() != null) result.add(m.getCallback());
        }
        return result;
    }

    @Test public void aPostedScrollBelongsToTheBookThatAsked() throws IOException {
        open(TIMES);
        requestAnotherBook();
        ListView list = screen.list();
        var before = posts(list);
        screen.insides.postForBook(() -> list.setSelectionFromTop(15, 0));
        var added = posts(list).stream().filter(post -> !before.contains(post)).toList();
        assertEquals(1, added.size());
        list.removeCallbacks(added.get(0));
        awaitAnotherBook();
        var edge = screen.edge();
        list.post(added.get(0));
        app.settle();
        assertEquals(edge, screen.edge());
    }
}
