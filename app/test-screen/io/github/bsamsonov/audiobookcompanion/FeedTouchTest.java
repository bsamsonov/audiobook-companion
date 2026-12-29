package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.ui.WordCard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.text.style.BackgroundColorSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
public class FeedTouchTest {
    private static final String FIRST = "Amber violet";
    private static final String SENTENCE = "The curious reader carried a silver lantern through the quiet forest until sunset";
    private static final String TAIL = "silver lantern through the quiet forest until sunset";
    private FeedScreen screen;
    private TestApp app;
    private long down;

    @Before public void create() throws IOException {
        screen = new FeedScreen();
        app = screen.app;
    }

    private void open() throws IOException {
        List<String> text = new ArrayList<>(List.of(FIRST, SENTENCE + ". Another traveler followed.",
                "Beyond the narrow footbridge.", "Lighthouse keepers watched the shore."));
        for (int i = 0; i < 35; i++) text.add("The gulls circle above the blue water.");
        screen.book("Shore", Map.of(), text);
        screen.start("Shore");
    }

    private WordCard card() { return (WordCard) app.find(v -> v instanceof WordCard); }

    private void hasCard(String expected) {
        WordCard card = card();
        assertNotNull("card: " + app.shown(), card);
        View title = app.find(v -> {
            if (!(v instanceof TextView text) || !text.getText().toString().split("   ", 2)[0].equals(expected)) return false;
            for (var parent = v.getParent(); parent != null; parent = parent.getParent()) if (parent == card) return true;
            return false;
        });
        assertNotNull("card of " + expected + " among " + app.shown(), title);
        assertTrue(app.shows("Continue"));
        assertFalse(app.player().playing());
    }

    private void noCard() { assertFalse(app.shown().toString(), app.shows("Continue")); }

    private void closeCard(boolean resumes) {
        app.press("Continue");
        noCard();
        assertEquals("voice after Continue", resumes, app.player().playing());
        app.pass(400);
    }

    @Test public void aTapThirtyNineDpBesideTheLineReachesTheWord() throws IOException {
        open();
        app.press("Play");
        var violet = screen.line("violet");
        screen.tap(violet.right() + screen.dp(39), violet.y());
        hasCard("violet");
        closeCard(true);
    }

    @Test public void aTapFortyOneDpBesideTheLineMisses() throws IOException {
        open();
        var violet = screen.line("violet");
        screen.tap(violet.right() + screen.dp(41), violet.y());
        noCard();
    }

    @Test public void sevenDpAboveTheFirstLineReachesIt() throws IOException {
        open();
        var amber = screen.line("Amber");
        screen.tap(amber.x(), amber.top() - screen.dp(7));
        hasCard("Amber");
    }

    @Test public void nineDpAboveTheFirstLineMisses() throws IOException {
        open();
        var amber = screen.line("Amber");
        screen.tap(amber.x(), amber.top() - screen.dp(9));
        noCard();
    }

    @Test public void aTapBetweenWordsChoosesTheNearerOne() throws IOException {
        open();
        var amber = screen.line("Amber");
        var violet = screen.line("violet");
        float space = violet.left() - amber.right();
        assertTrue("space between the words", space > 0);
        screen.tap(amber.right() + space / 4, amber.y());
        hasCard("Amber");
        closeCard(false);
        amber = screen.line("Amber");
        violet = screen.line("violet");
        screen.tap(violet.left() - space / 4, violet.y());
        hasCard("violet");
    }

    private void hold(String word) {
        down = SystemClock.uptimeMillis();
        finger(MotionEvent.ACTION_DOWN, word);
        app.pass(ViewConfiguration.getLongPressTimeout() + 25);
        assertTrue("long press began a selection", app.takesBack());
        assertFalse("voice waits during selection", app.player().playing());
    }

    private void finger(int action, String word) {
        var at = screen.line(word);
        screen.motion(down, action, at.x(), at.y());
        app.settle();
    }

    private void drag(String word) { finger(MotionEvent.ACTION_MOVE, word); }

    private void lift(String word) { finger(MotionEvent.ACTION_UP, word); }

    private void phrase(String from, String to, String expected, boolean resumes) {
        hold(from);
        noCard();
        drag(to);
        assertFalse(app.player().playing());
        lift(to);
        hasCard(expected);
        closeCard(resumes);
    }

    @Test public void choosingTwoWordsAndThenChoosingBackwards() throws IOException {
        open();
        assertEquals(screen.line("curious").number(), screen.line("reader").number());
        app.press("Play");
        phrase("curious", "reader", "curious reader", true);
        app.press("Pause");
        phrase("reader", "curious", "curious reader", false);
    }

    @Test public void aPhraseCanCrossLines() throws IOException {
        open();
        assertTrue(screen.line("curious").number() < screen.line("sunset").number());
        app.press("Play");
        phrase("curious", "sunset", SENTENCE.substring(4), true);
    }

    @Test public void aPhraseStopsAtTheSentenceEvenPastTheBlock() throws IOException {
        open();
        phrase("silver", "traveler", TAIL, false);
        assertTrue(screen.line("silver").row() != screen.line("Beyond").row());
        phrase("silver", "Beyond", TAIL, false);
    }

    @Test public void backCancelsTheSelectionAndLeavesTheVoicePaused() throws IOException {
        open();
        app.press("Play");
        hold("curious");
        drag("reader");
        app.back();
        lift("reader");
        noCard();
        assertFalse(app.player().playing());
        assertEquals(List.of(), screen.marks(BackgroundColorSpan.class));
    }

    @Test public void backDuringASelectionKeepsTheOpenCardsWord() throws IOException {
        open();
        app.press("Play");
        app.tap("curious");
        hasCard("curious");
        hold("reader");
        drag("sunset");
        app.back();
        lift("sunset");
        hasCard("curious");
        assertEquals(List.of("curious"), screen.marks(BackgroundColorSpan.class));
        closeCard(true);
    }

    private void secondFinger(int action, String word) {
        var first = screen.line(word);
        MotionEvent.PointerProperties[] fingers = {new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()};
        MotionEvent.PointerCoords[] at = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()};
        for (int i = 0; i < fingers.length; i++) {
            fingers[i].id = i;
            fingers[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            at[i].x = first.x() + screen.dp(50 * i);
            at[i].y = first.y();
            at[i].pressure = at[i].size = 1;
        }
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2, fingers, at, 0, 0, 1, 1, 0, 0, 0, 0);
        screen.list().dispatchTouchEvent(e);
        e.recycle();
        app.settle();
    }

    @Test public void aSecondFingerCancelsTheSelection() throws IOException {
        open();
        app.press("Play");
        hold("curious");
        drag("reader");
        secondFinger(MotionEvent.ACTION_POINTER_DOWN, "reader");
        secondFinger(MotionEvent.ACTION_POINTER_UP, "reader");
        lift("reader");
        noCard();
        assertFalse(app.player().playing());
        assertEquals(List.of(), screen.marks(BackgroundColorSpan.class));
    }

    @Test public void aWordNearTheBottomStaysAboveTheCard() throws IOException {
        List<String> text = new ArrayList<>();
        for (int i = 0; i < 14; i++) text.add("The gulls circle above the blue water.");
        text.add("Lighthouse keepers watched the shore.");
        for (int i = 0; i < 35; i++) text.add("The gulls circle above the blue water.");
        screen.book("Shore", Map.of(), text);
        screen.start("Shore");
        int height = screen.list().getHeight();
        screen.lineAt("Lighthouse", height * 4 / 5);
        assertTrue("word near the bottom: " + screen.line("Lighthouse").top() + " / " + height,
                screen.line("Lighthouse").top() > height * 2 / 3);
        app.tap("Lighthouse");
        hasCard("Lighthouse");
        assertTrue("card takes the lower part of the text area", screen.list().getHeight() < height * 2 / 3);
        assertTrue("the word stays in sight", app.sees("Lighthouse"));
        int[] textAt = new int[2], cardAt = new int[2];
        screen.list().getLocationInWindow(textAt);
        card().getLocationInWindow(cardAt);
        assertTrue("the card is below the word", textAt[1] + screen.line("Lighthouse").bottom() <= cardAt[1]);
        assertEquals(List.of("Lighthouse"), screen.marks(BackgroundColorSpan.class));
        closeCard(false);
        assertEquals(List.of(), screen.marks(BackgroundColorSpan.class));
    }

    @Test public void theHeadsetMovesBySentencesWithACardOpen() throws IOException {
        app.folder("Scandal", TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        screen.start("Scandal");
        app.press("Play");
        app.pass(15_000);
        app.tap("woman");
        hasCard("woman");
        app.headset(1);
        assertEquals(19_600, app.player().ms(), 60);
        app.headset(-1);
        assertEquals(13_580, app.player().ms(), 60);
    }
}
