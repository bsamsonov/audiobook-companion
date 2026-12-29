package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadkit.text.Block;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi", shadows = TestApp.RunsTheModel.class)
public class FeedGrowTest {
    private static final String GAP = "Not recognized yet", BACK = "↩ Back to where I was";
    private static final String ANCHOR = "Keeping the line on the shore.";
    private static final String NEW = "Newly heard words";
    private static final String BODY = " The reader watches the waves without a word.";
    private FeedScreen screen;
    private TestApp app;

    @Before public void create() throws IOException {
        screen = new FeedScreen();
        app = screen.app;
    }

    private void words(HeardText heard, long from, long to, String text) {
        List<HeardText.Word> words = new ArrayList<>();
        long ms = from + 100;
        for (String word : text.strip().split(" +")) {
            boolean last = word.endsWith(".");
            words.add(new HeardText.Word(" ", last ? word.substring(0, word.length() - 1) : word, last ? "." : "", ms, ms, ms + 80));
            ms += 120;
        }
        HeardInsides.add(heard, HeardInsides.begin(heard, 0, from), words, to, to == FeedScreen.DURATION);
    }

    private HeardText heard(File dir) {
        String name = dir.getName() + ".wav";
        HeardText heard = new HeardText(dir.getName(), List.of(name), new long[]{new File(dir, name).length()});
        heard.setDuration(0, FeedScreen.DURATION);
        return heard;
    }

    private void save(File dir, HeardText heard) throws IOException {
        try (var out = Files.newOutputStream(dir.toPath().resolve("readalong.heard.tsv"))) {
            heard.write(out);
        }
    }

    private void heardBook(String folder, String first) throws IOException {
        File dir = screen.sound(folder, folder + ".wav");
        HeardText heard = heard(dir);
        words(heard, 0, 20_000, first);
        words(heard, 40_000, 100_000, ANCHOR + BODY.repeat(12));
        words(heard, 140_000, FeedScreen.DURATION, "The story continues." + BODY.repeat(30));
        save(dir, heard);
    }

    /** Supply the words and deliver the same notification as a recognition turn. */
    private void add(long from, long to, String text) {
        words(screen.insides.loaded().heard, from, to, text);
        screen.insides.heardChanged();
    }

    private void start() throws IOException {
        heardBook("Shore", "Morning on the island.");
        screen.start("Shore");
        app.pass(40_000);
    }

    private void clipAnchor() {
        var list = screen.list();
        int block = 0;
        while (!((Block) list.getAdapter().getItem(block)).text.startsWith(ANCHOR)) block++;
        list.setSelectionFromTop(block, -(int) screen.dp(14));
        app.settle();
        assertTrue("the anchor is partly above the edge", screen.line("Keeping").top() < list.getListPaddingTop());
    }

    private void sameEdge(FeedScreen.Edge at) {
        var now = screen.edge();
        assertEquals("first line after growth", at.line(), now.line());
        assertEquals("height of the first line after growth", at.top(), now.top(), 1);
    }

    @Test public void newWordsWaitForTheListToStopScrolling() throws IOException {
        start();
        clipAnchor();
        var list = screen.list();
        boolean paused = ShadowChoreographer.isPaused();
        ShadowChoreographer.setPaused(true);
        try {
            list.smoothScrollBy((int) screen.dp(60), 1_200);
            add(100_000, 120_000, NEW + " arrive below the line.");
            app.pass(400);
            assertTrue("the list is still scrolling", screen.insides.scrolling());
            assertFalse("the words wait while scrolling: " + app.shown(), app.reads(NEW));
            var edge = screen.edge();
            list.smoothScrollBy(0, 0);
            app.pass(200);
            assertTrue("the words appear once the list stops: " + app.shown(), app.reads(NEW));
            sameEdge(edge);
        } finally {
            ShadowChoreographer.setPaused(paused);
        }
    }

    @Test public void fillingAGapAboveKeepsTheLineInPlace() throws IOException {
        start();
        clipAnchor();
        var edge = screen.edge();
        add(20_000, 40_000, NEW + " fill the gap above.");
        app.pass(400);
        sameEdge(edge);
        var list = screen.list();
        list.setSelectionFromTop(0, 0);
        app.settle();
        assertTrue("the gap above was filled: " + app.shown(), app.reads(NEW));
    }

    private static void await(CountDownLatch done) {
        try {
            assertTrue("worker reached the barrier", done.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    @Test public void anAssemblyFromTheOldBookIsNotShown() throws IOException {
        heardBook("Harbor", "A different book begins.");
        start();
        ExecutorService assembler = FeedInsides.assembler();
        CountDownLatch release = new CountDownLatch(1);
        assembler.execute(() -> await(release));
        try {
            add(20_000, 40_000, "These old words belong to the island.");
            // Queue the old assembly, then let the new folder finish opening while it waits.
            screen.insides.tick();
            app.answerFolder(10, "Harbor");
            CountDownLatch opened = new CountDownLatch(1);
            FeedInsides.afterFolder("Harbor", opened::countDown);
            await(opened);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
            assertEquals("new book is open before the assembly returns", "A different book begins.",
                    ((Block) screen.list().getAdapter().getItem(0)).text);
            assertTrue(app.shown().toString(), app.reads("A different book begins."));
        } finally {
            release.countDown();
        }
        app.settle();
        app.pass(400);
        assertTrue(app.shown().toString(), app.reads("A different book begins."));
        assertFalse(app.reads("These old words"));
    }

    private void gapBook() throws IOException {
        File dir = screen.sound("Gaps", "Gaps.wav");
        HeardText heard = heard(dir);
        words(heard, 0, 80_000, "They walked together along the coast.");
        words(heard, 100_000, FeedScreen.DURATION, "The path ran past the lighthouse." + BODY.repeat(25));
        save(dir, heard);
        screen.start("Gaps");
    }

    private void standAt(long ms) {
        app.player().seek(0, ms);
        app.pass(100);
        assertEquals(ms, app.player().ms());
    }

    private void tapGap() {
        var gap = screen.line(GAP);
        long now = SystemClock.uptimeMillis();
        screen.motion(now, MotionEvent.ACTION_DOWN, gap.x(), gap.y());
        screen.motion(now, MotionEvent.ACTION_UP, gap.x(), gap.y());
        assertEquals("starts at the gap, in ms", 80_000, app.player().ms());
        app.settle();
    }

    @Test public void aGapStartsAtItsFirstMillisecondAndCanBeUndone() throws IOException {
        gapBook();
        standAt(12_345);
        tapGap();
        assertTrue(app.shown().toString(), app.shows(BACK));
        app.pass(450);
        View back = app.find(v -> v instanceof TextView text && v.isClickable() && BACK.contentEquals(text.getText()));
        assertNotNull(BACK, back);
        back.performClick();
        assertEquals("goes back to the place left, in ms", 12_345, app.player().ms());
        app.settle();
        assertFalse(app.shows(BACK));
    }

    @Test public void aLongJumpCanBeUndoneForTenSeconds() throws IOException {
        gapBook();
        standAt(12_345);
        tapGap();
        app.pass(9_900);
        assertTrue(app.shown().toString(), app.shows(BACK));
        app.pass(200);
        assertFalse(app.shows(BACK));
    }

    @Test public void aJumpWithinAMinuteOffersNoWayBack() throws IOException {
        gapBook();
        standAt(35_002);
        tapGap();
        assertFalse(app.shows(BACK));
    }
}
