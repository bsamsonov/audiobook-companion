package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Point;
import android.graphics.Rect;
import android.text.Layout;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.IOException;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi", shadows = {TestPlayers.Player.class, TestPlayers.Storage.class})
public class FirstLineTest {
    private static final String FIRST = "To Sherlock Holmes", SECOND = "I had seen little";
    private static final String IN_HIS_EYES = "In his eyes", BUT_FOR = "But for the trained";

    private record Start(String words, long ms) {}
    private record Line(int top, int bottom, int visibleTop, int visibleBottom) {
        /** A line cut by the edge is on the screen too. */
        boolean seen() { return bottom > visibleTop && top < visibleBottom; }
    }

    /** Sentence starts and the times of their first words in the demo map. */
    private static final List<Start> STARTS = List.of(
            new Start(FIRST, 3_720), new Start("I have seldom", 8_500), new Start(IN_HIS_EYES, 13_580),
            new Start("It was not that", 19_600), new Start("All emotions", 25_570), new Start("He was, I take it", 35_610),
            new Start("He never spoke", 48_850), new Start("They were admirable", 55_390), new Start(BUT_FOR, 64_058),
            new Start("Grit in a sensitive", 79_328), new Start("And yet there was", 91_898), new Start(SECOND, 103_918),
            new Start("My marriage had", 107_318), new Start("My own complete", 111_048), new Start("He was still, as ever", 147_538),
            new Start("From time to time", 167_238), new Start("Beyond these signs", 190_608));

    private TestPlayers phone;
    private TestApp app;

    @Before public void open() throws IOException {
        phone = new TestPlayers();
        app = phone.app;
        app.folder("Scandal", TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        app.lastBook("Scandal");
        app.start();
        phone.ready();
    }

    @After public void close() { if (phone != null) phone.close(); }

    private ListView list() { return (ListView) app.find(v -> v instanceof ListView); }

    private TextView row(String begins) {
        ListView list = list();
        for (int i = 0; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof TextView row && row.getText().toString().startsWith(begins)) return row;
        }
        return null;
    }

    /** Where the text begins: in the margin above it only the tail of the line before can be seen. */
    private int edge() { return windowY(list()) + list().getPaddingTop(); }

    private static int windowY(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1];
    }

    private Line line(TextView row, int number) {
        Rect rect = new Rect();
        Point origin = new Point();
        int rowTop = windowY(row), y = rowTop + row.getTotalPaddingTop();
        Layout layout = row.getLayout();
        assertTrue("visible row, line " + number, row.getGlobalVisibleRect(rect, origin));
        return new Line(y + layout.getLineTop(number), y + layout.getLineBottom(number),
                Math.max(edge(), rowTop + rect.top - origin.y), rowTop + rect.bottom - origin.y);
    }

    private Line firstWord(TextView row, Start start) {
        int offset = row.getText().toString().indexOf(start.words());
        return offset < 0 ? null : line(row, row.getLayout().getLineForOffset(offset));
    }

    private Start expected() {
        ListView list = list();
        for (int i = 0; i < list.getChildCount(); i++) {
            if (!(list.getChildAt(i) instanceof TextView row) || !row.getGlobalVisibleRect(new Rect())) continue;
            for (Start start : STARTS) {
                Line at = firstWord(row, start);
                if (at != null && at.seen()) return start;
            }
        }
        throw new AssertionError(TestApp.BOOK + ": no sentence start among " + app.shown());
    }

    private void align(String paragraph, int number, boolean halfway) {
        for (int tries = 0; tries < 5; tries++) {
            TextView row = row(paragraph);
            assertNotNull(TestApp.BOOK + ", paragraph " + paragraph, row);
            Line at = line(row, number);
            int edge = edge();
            int wanted = halfway ? (at.top() + at.bottom()) / 2 : at.top();
            if (edge == wanted) return;
            int limit = list().getHeight() / 3;
            app.dragText(Math.max(-limit, Math.min(wanted - edge, limit)));
        }
        TextView row = row(paragraph);
        assertNotNull(TestApp.BOOK + ", paragraph " + paragraph, row);
        Line at = line(row, number);
        int wanted = halfway ? (at.top() + at.bottom()) / 2 : at.top();
        assertEquals(TestApp.BOOK + ", " + paragraph + ", line " + number + ": " + at, wanted, at.visibleTop());
    }

    private void playFrom(Start atEdge) {
        Start start = expected();
        assertEquals(TestApp.BOOK + ", first sentence at the edge", atEdge, start);
        assertTrue(app.shown().toString(), app.shows("Play from here"));
        TestPlayers.Player previous = phone.latest();
        app.press("Play from here");
        TestPlayers.Player media = phone.latest();
        if (media != previous) phone.ready();
        else media.seeked();
        String where = TestApp.BOOK + ", expected " + start.words() + " at " + start.ms() + " ms, " + phone.state();
        assertTrue(where, media.playing() && phone.player.settled());
        assertEquals(where, start.ms(), phone.player.ms(), 60);
    }

    private void cutInside(String words, boolean halfway) {
        TextView row = row(FIRST);
        assertNotNull(TestApp.BOOK + ": " + app.shown(), row);
        Layout layout = row.getLayout();
        int start = row.getText().toString().indexOf(words);
        int continuation = layout.getLineForOffset(start) + 1;
        align(FIRST, continuation, halfway);
        row = row(FIRST);
        layout = row.getLayout();
        int offset = layout.getLineStart(continuation);
        assertTrue(TestApp.BOOK + ", edge after " + words + " at offset " + offset, start < offset);
        String next = words.equals(IN_HIS_EYES) ? "It was not that" : "Grit in a sensitive";
        assertTrue(TestApp.BOOK + ", edge before " + next + " at offset " + offset, offset < row.getText().toString().indexOf(next));
        playFrom(STARTS.stream().filter(s -> s.words().equals(next)).findFirst().orElseThrow());
    }

    @Test public void sentenceBeginningAboveTheEdgeIsSkipped() { cutInside(IN_HIS_EYES, false); }

    @Test public void firstSentenceOfTheParagraphIsRead() {
        for (int tries = 0; tries < 8 && row(SECOND) == null; tries++) app.scroll(0.25f);
        align(SECOND, 0, false);
        playFrom(new Start(SECOND, 103_918));
    }

    @Test public void halfLineOfAContinuationIsSkipped() { cutInside(BUT_FOR, true); }

    @Test public void halfLineWhereASentenceBeginsIsRead() {
        TextView row = row(FIRST);
        assertNotNull(TestApp.BOOK + ": " + app.shown(), row);
        align(FIRST, row.getLayout().getLineForOffset(row.getText().toString().indexOf(BUT_FOR)), true);
        playFrom(new Start(BUT_FOR, 64_058));
    }
}
