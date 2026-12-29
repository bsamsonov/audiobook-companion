package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadkit.core.Words;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.UnderlineSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.Duration;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
public class TextFeedTest {
    private TextFeed feed;
    private int generation, selected;
    private Words tapped;

    @Before public void create() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        feed = new TextFeed(activity, 22);
        feed.connect(new TextFeed.Outside() {
            @Override public boolean ready() { return true; }
            @Override public boolean cardOpen() { return false; }
            @Override public Runnable forThisBook(Runnable scroll) {
                int asked = generation;
                return () -> { if (asked == generation) scroll.run(); };
            }
            @Override public boolean canTranslate(Words words, int block) { return true; }
            @Override public void tapped(Words words, int block) { tapped = words; }
            @Override public boolean gapTapped(int block) { return false; }
            @Override public void selecting() {}
            @Override public void selectionStarted() {}
            @Override public void selected(Words words, int block) { selected++; }
            @Override public void selectionCancelled() {}
            @Override public void selectionEnded() {}
            @Override public void followingChanged() {}
            @Override public void scrolled(int first) {}
            @Override public void follow(boolean force) {}
        });
        activity.setContentView(feed);
        show("Amber violet");
        feed.restoreAfterShow(() -> -1);
        settle();
    }

    private void show(String first) {
        generation++;
        feed.beginShow();
        feed.useText(text(first, 50, i -> false));
        feed.showFromStart(() -> {});
    }

    private static TextFeed.Text text(String first, int size, IntPredicate gap) {
        List<Block> blocks = IntStream.range(0, size)
                .mapToObj(i -> new Block(Block.PARAGRAPH, 0, i == 0 ? first : "The shore stretches away.", null)).toList();
        Book book = new Book("", "", "en", blocks, List.of());
        return new TextFeed.Text(book.blocks, Sentences.of(book), gap);
    }

    private void layout() {
        feed.measure(View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY));
        feed.layout(0, 0, 700, 500);
    }

    private void settle() {
        layout();
        shadowOf(Looper.getMainLooper()).idle();
        layout();
    }

    private TextView firstRow() { return (TextView) feed.getChildAt(0); }

    private String underlinedWord() {
        Spanned text = (Spanned) firstRow().getText();
        UnderlineSpan[] underlines = text.getSpans(0, text.length(), UnderlineSpan.class);
        assertEquals(1, underlines.length);
        return text.subSequence(text.getSpanStart(underlines[0]), text.getSpanEnd(underlines[0])).toString();
    }

    @Test public void theUnderlineStaysWhenTheRowIsDrawnAgain() {
        feed.hear(new Position(0, 6));
        assertEquals("violet", underlinedWord());
        float before = firstRow().getTextSize();
        feed.fontSize(26);
        settle();
        assertTrue(firstRow().getTextSize() > before);
        assertEquals("violet", underlinedWord());
    }

    @Test public void aScrollPostedByTheOldLayoutDoesNotMoveTheNewText() {
        feed.afterLayoutForBook(() -> feed.setSelectionFromTop(12, -feed.getListPaddingTop()));
        settle();
        assertEquals(12, feed.getFirstVisiblePosition());

        feed.afterLayoutForBook(() -> feed.setSelectionFromTop(24, -feed.getListPaddingTop()));
        layout();   // the layout has posted the scroll, but the main looper has not run it
        show("Another book begins.");
        settle();
        assertEquals(0, feed.getFirstVisiblePosition());
        assertEquals("Another book begins.", firstRow().getText().toString());
    }

    @Test public void aScrollThatWaitsForALayoutDoesNotMoveTheNewText() {
        feed.afterLayoutForBook(() -> feed.setSelectionFromTop(24, -feed.getListPaddingTop()));
        show("Another book begins.");   // before the layout
        settle();
        assertEquals(0, feed.getFirstVisiblePosition());
    }

    /** Else the text made of the sound would never grow again. */
    @Test public void aHeadingIsWaitedForOnlyUntilTheLayout() {
        feed.showHeading(10);
        assertFalse(feed.calm());
        settle();
        assertTrue(feed.calm());
        assertEquals(feed.getListPaddingTop(), feed.getChildAt(10 - feed.getFirstVisiblePosition()).getTop());
    }

    @Test public void aBookAtItsFirstSentenceIsFollowed() {
        feed.setSelectionFromTop(12, 0);
        settle();
        int first = feed.getFirstVisiblePosition();
        feed.restoreAfterShow(() -> 0);   // the screen is asked to follow; here it does nothing
        settle();
        assertEquals(first, feed.getFirstVisiblePosition());
        feed.restoreAfterShow(() -> -1);
        settle();
        assertEquals(0, feed.getFirstVisiblePosition());
        feed.highlight(0, 0, false, () -> {});
        assertEquals(new Position(0, 0), feed.sentenceToFollow(() -> -1));
    }

    @Test public void aGapCountsOnTheScreenAndRightBelowIt() {
        int below = feed.getLastVisiblePosition() + 1;
        feed.useText(text("Amber violet", 50, i -> i == below));
        assertTrue(feed.gapOnScreen());
        feed.useText(text("Amber violet", 50, i -> i == below + 1));
        assertFalse(feed.gapOnScreen());
    }

    @Test public void newBlocksAboveLeaveTheTextInPlace() {
        feed.setSelectionFromTop(12, -20);
        settle();
        int first = feed.getFirstVisiblePosition(), top = firstRow().getTop();
        assertEquals(first + 5, feed.replaceText(text("Amber violet", 55, i -> false), p -> new Position(p.block + 5, p.offset), () -> {}));
        settle();
        assertEquals(first + 5, feed.getFirstVisiblePosition());
        assertEquals(top, firstRow().getTop());
    }

    @Test public void aPlaceBehindTheTextIsNotHeard() {
        feed.hear(new Position(0, 6));
        feed.hear(new Position(50, 0));
        assertEquals("violet", underlinedWord());
    }

    @Test public void aTapBetweenWordsDoesNotReachTheNextLine() {
        show("Amber violet indigo scarlet ".repeat(8).trim());
        feed.restoreAfterShow(() -> -1);
        settle();
        TextView row = firstRow();
        assertTrue(row.getLayout().getLineCount() > 1);
        float x = row.getTotalPaddingLeft() + row.getLayout().getPrimaryHorizontal(6) - 1;   // in the space, next to "violet"
        float y = row.getTop() + row.getTotalPaddingTop() + row.getLayout().getLineBottom(0) / 2f;
        long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, x, y);
        touch(down, MotionEvent.ACTION_UP, x, y);
        assertEquals(6, tapped.start);
    }

    @Test public void cancellingSelectionClearsItsColorAndKeepsTheFingerUntilUp() {
        TextView row = firstRow();
        float x = row.getTotalPaddingLeft() + row.getLayout().getPrimaryHorizontal(2);
        float y = row.getTop() + row.getTotalPaddingTop() + row.getLayout().getLineBottom(0) / 2f;
        long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, x, y);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 25));
        settle();
        assertTrue(feed.holdsSelection());
        assertEquals(1, colors());

        assertTrue(feed.cancelSelection());
        settle();
        assertTrue(feed.holdsSelection());
        assertEquals(0, colors());
        touch(down, MotionEvent.ACTION_UP, x, y);
        assertFalse(feed.holdsSelection());
        assertEquals(0, selected);
    }

    private int colors() {
        Spanned text = (Spanned) firstRow().getText();
        return text.getSpans(0, text.length(), BackgroundColorSpan.class).length;
    }

    private void touch(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        feed.dispatchTouchEvent(event);
        event.recycle();
    }
}
