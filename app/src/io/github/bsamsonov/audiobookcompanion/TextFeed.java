package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadkit.core.Words;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.ui.Ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.UnderlineSpan;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.function.UnaryOperator;

/** The rows of the book and their place on the screen. */
final class TextFeed extends ListView {
    /** In dp: how far from a word a tap still means it. */
    private static final int REACH_X = 40, REACH_Y = 8;
    private static final int KEEP = FeedPlaces.KEEP;
    private static final Text EMPTY = new Text(List.of(), null, i -> false);

    /** What is read; the same until the next show or replacement. */
    record Text(List<Block> blocks, Sentences sentences, IntPredicate gap) {}

    interface Outside {
        boolean ready();
        boolean cardOpen();
        Runnable forThisBook(Runnable scroll);
        boolean canTranslate(Words words, int block);
        void tapped(Words words, int block);
        boolean gapTapped(int block);
        void selecting();
        void selectionStarted();
        void selected(Words words, int block);
        void selectionCancelled();
        void selectionEnded();
        void followingChanged();
        void scrolled(int first);
        void follow(boolean force);
    }

    private Outside outside;
    private Text content = EMPTY;
    private final Tape tape = new Tape();
    private final GestureDetector taps;
    private float fontSp;
    /** The sentence heard now (index in {@link Sentences}), -1 before the first word, in a gap of the map or without one. */
    private int current = -1;
    /** The sentence the text was last brought to: the current one, in a gap of the map the last before it. */
    private int place = -1;
    /** The text follows the voice until the owner scrolls it away. */
    private boolean autoScroll = true;
    private Words marked;
    private int markedBlock = -1;
    /** The word of the open card, for a second tap on it. */
    private Words shown;
    private int shownBlock = -1;
    private int markedTop = KEEP;
    /** The screen is turned or the window resized: this layout may leave the marked word under the card. */
    private boolean resized;
    /** The word heard now: underlined in place, the line is not rebuilt for it. */
    private final UnderlineSpan underline = new UnderlineSpan();
    private int heardBlock = -1, heardStart, heardEnd;
    /** The row the underline sits on. */
    private TextView underlined;
    private boolean touching;
    /** The anchor remains until release, even if Back has cancelled the selection. */
    private Hit selectionAnchor, selection;
    private boolean restoringPosition, scrolling;
    /** The block of a heading the text is sent to, until the list is laid out there; -1: none. */
    private int headingAsked = -1;

    TextFeed(Context context, float fontSp) {
        super(context);
        this.fontSp = fontSp;
        taps = new GestureDetector(context,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onSingleTapUp(MotionEvent e) {
                        Hit hit = find(e.getX(), e.getY());
                        int row = outside.cardOpen() ? INVALID_POSITION : pointToPosition((int) e.getX(), (int) e.getY());
                        if (row < 0 || !outside.gapTapped(row)) {
                            // Null means the tap was past the words.
                            outside.tapped(hit == null ? null : hit.words, hit == null ? -1 : hit.block);
                        }
                        return false;
                    }

                    @Override public void onLongPress(MotionEvent e) { beginSelection(e); }
                });
        setDivider(null);
        setClipToPadding(false);
        setPadding(0, dp(8), 0, dp(24));
        setSelector(android.R.color.transparent);
        setAdapter(tape);
        Ui.scrollbar(this, context.getColor(R.color.kit_text));
    }

    void connect(Outside outside) {
        this.outside = outside;
        setOnScrollListener(new OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) {
                // Only the finger: the scrolling of the app itself is a fling
                if (state == SCROLL_STATE_TOUCH_SCROLL && !outside.cardOpen()) {
                    autoScroll = false;
                    outside.followingChanged();
                }
                scrolling = state != SCROLL_STATE_IDLE;
            }

            @Override public void onScroll(AbsListView v, int first, int visible, int total) { outside.scrolled(first); }
        });
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);   // forgets a position set before
        if (outside.cardOpen()) {
            if (markedTop != KEEP) {
                setSelectionFromTop(markedBlock, markedTop - getListPaddingTop());
                markedTop = KEEP;
            }
            if (resized) afterLayoutForBook(this::showMarked);
        } else if (headingAsked >= 0) {   // the status line has come or gone in the same moment
            setSelectionFromTop(headingAsked, 0);
        } else if (autoScroll && !restoringPosition) {
            postForBook(() -> outside.follow(true));
        }
        resized = false;
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        headingAsked = -1;
    }

    void beginShow() {
        stopScroll();
        markedTop = KEEP;
        restoringPosition = true;
        attach(null);
    }

    void useText(Text text) { content = text; }

    void clearText() {
        content = EMPTY;
        tape.notifyDataSetChanged();
    }

    void showFromStart(Runnable beforeRedraw) {
        marked = shown = null;
        markedBlock = shownBlock = -1;
        findSentenceAgain();
        heardBlock = -1;
        underlined = null;
        autoScroll = true;
        beforeRedraw.run();
        tape.notifyDataSetChanged();
        setSelectionFromTop(0, 0);
    }

    void restoreAfterShow(IntSupplier lastSentence) {
        afterLayoutForBook(() -> {
            restoringPosition = false;
            // A list hidden while loading keeps the rows of the previous book: without a heard sentence start from the top
            if (lastSentence.getAsInt() < 0) setSelectionFromTop(0, 0);
            else if (autoScroll) outside.follow(true);
        });
    }

    void leavingTextInPlace() { restoringPosition = false; }

    void resized() { resized = true; }

    void fontSize(float size) {
        if (size == fontSp) return;
        fontSp = size;
        tape.notifyDataSetChanged();
        if (autoScroll && !outside.cardOpen()) postForBook(() -> outside.follow(true));
    }

    void findSentenceAgain() {
        current = -2;   // forces the sentence to be found anew and the text to be put in place
    }

    boolean following() { return autoScroll; }

    void setFollowing(boolean on) { autoScroll = on; }

    boolean calm() {
        return !touching && !scrolling && !outside.cardOpen() && selectionAnchor == null
                && !restoringPosition && headingAsked < 0 && !isLayoutRequested();
    }

    void stopScroll() { smoothScrollBy(0, 0); }

    void postForBook(Runnable scroll) { post(outside.forThisBook(scroll)); }

    void afterLayoutForBook(Runnable scroll) {
        Runnable after = outside.forThisBook(() -> postForBook(scroll));
        addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                    int oldLeft, int oldTop, int oldRight, int oldBottom) {
                v.removeOnLayoutChangeListener(this);
                after.run();
            }
        });
        requestLayout();
    }

    boolean gapOnScreen() {
        for (int i = getFirstVisiblePosition(); i <= getLastVisiblePosition() + 1; i++) {
            if (content.gap().test(i)) return true;
        }
        return false;
    }

    /** The numbers of the blocks change, what is on the screen stays where it is: all places go over by their time. */
    int replaceText(Text text, UnaryOperator<Position> move, Runnable beforeRows) {
        int first = getFirstVisiblePosition();
        int anchor = FeedPlaces.anchor(first, getChildCount(), heardBlock, content.gap());
        View row = getChildAt(anchor - first);
        int top = row == null ? 0 : row.getTop() - getListPaddingTop();
        Position moved = move.apply(new Position(anchor, 0));
        if (current >= 0) current = text.sentences().indexOf(move.apply(content.sentences().start(current)));
        if (place >= 0) place = text.sentences().indexOf(move.apply(content.sentences().start(place)));
        if (heardBlock >= 0) {
            Position heard = move.apply(new Position(heardBlock, heardStart));
            heardBlock = heard.block;
            heardEnd += heard.offset - heardStart;
            heardStart = heard.offset;
        }
        attach(null);
        beforeRows.run();
        content = text;
        if (row != null) top -= above(moved);
        tape.notifyDataSetChanged();
        setSelectionFromTop(moved.block, top);
        return moved.block;
    }

    /** The height of the lines before this place in its block: what was a block of its own may go on from the one before it now. */
    private int above(Position p) {
        if (p.offset == 0) return 0;
        TextView view = (TextView) tape.getView(p.block, null, this);
        attach(null);   // this view is never shown
        view.measure(View.MeasureSpec.makeMeasureSpec(getWidth() - getPaddingLeft() - getPaddingRight(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        Layout lines = view.getLayout();
        return lines == null ? 0 : lines.getLineTop(lines.getLineForOffset(Math.min(p.offset, view.length())));
    }

    void highlight(int sentence, int now, boolean check, Runnable changed) {
        // A jump from one gap of the map into another changes only the place
        if (sentence == current && now == place) {
            if (check && autoScroll && !outside.cardOpen()) outside.follow(false);
            return;
        }
        boolean first = current == -2;
        current = sentence;
        place = now;
        changed.run();
        tape.notifyDataSetChanged();
        if (autoScroll && !outside.cardOpen()) outside.follow(first);
    }

    /**
     * The word heard now gets the underline. A word the map does not have is never "heard": the last one stays underlined
     * until the next one with a time, so nothing blinks. Only a long gap of the map (null) takes the underline away.
     */
    void hear(Position p) {
        if (p == null) {
            if (heardBlock >= 0) {
                heardBlock = -1;
                attach(null);
            }
            return;
        }
        if (p.block < 0 || p.block >= content.blocks().size()) return;
        Words w = Words.heard(content.blocks().get(p.block).text, p.offset);
        if (w == null || p.block == heardBlock && w.start == heardStart) return;
        heardBlock = p.block;
        heardStart = w.start;
        heardEnd = w.end;
        int i = heardBlock - getFirstVisiblePosition();
        attach(i >= 0 && i < getChildCount() && getChildAt(i) instanceof TextView t ? t : null);
    }

    /** Moves the underline onto the row (null: nowhere on the screen, it is put on when the row appears). */
    private void attach(TextView row) {
        if (underlined != null && underlined.getText() instanceof Spannable old) old.removeSpan(underline);
        underlined = null;
        if (row != null && heardBlock >= 0 && row.getText() instanceof Spannable now && heardEnd <= now.length()) {
            now.setSpan(underline, heardStart, heardEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            underlined = row;
        }
    }

    int heardOr(IntSupplier fallback) { return heardBlock >= 0 ? heardBlock : fallback.getAsInt(); }

    boolean hasCurrentSentence() { return current >= 0; }

    boolean canFollow() {
        return !restoringPosition && !touching && !outside.cardOpen() && outside.ready()
                && content.sentences() != null && getHeight() != 0;
    }

    Position sentenceToFollow(IntSupplier lastSentence) {
        int sentence = current >= 0 ? current : lastSentence.getAsInt();
        return sentence < 0 ? null : content.sentences().start(sentence);
    }

    void follow(Position start, boolean force) {
        int first = getFirstVisiblePosition(), last = getLastVisiblePosition();
        View row = start.block >= first && start.block <= last ? getChildAt(start.block - first) : null;
        if (row instanceof TextView text && text.getLayout() != null) {
            place(text, start.offset, force);
        } else {
            setSelectionFromTop(start.block, FeedPlaces.goal(getHeight()));
            afterLayoutForBook(() -> {
                int f = getFirstVisiblePosition();
                View r = getChildAt(start.block - f);
                if (r instanceof TextView t && t.getLayout() != null) place(t, start.offset, true);
            });
        }
    }

    private void place(TextView text, int offset, boolean force) {
        if (touching || outside.cardOpen()) return;
        Layout l = text.getLayout();
        int line = l.getLineForOffset(Math.min(offset, text.length()));
        int inRow = text.getTotalPaddingTop() + l.getLineTop(line);
        int top = text.getTop() + inRow;
        FeedPlaces.Scroll scroll = FeedPlaces.place(top, getHeight(), getPaddingTop(), getPaddingBottom(), dp(4), force);
        if (scroll == null) return;
        if (scroll.smooth()) {
            smoothScrollBy(scroll.by(), 300);
        } else {
            smoothScrollBy(0, 0);   // a scroll still going on would carry the text past the place
            setSelectionFromTop(getPositionForView(text), top - inRow - scroll.by() - getPaddingTop());
        }
    }

    void showHeading(int block) {
        headingAsked = block;
        setSelectionFromTop(block, 0);
    }

    /** The first sentence that begins on the screen. */
    Position firstSentenceOnScreen() {
        int block = getFirstVisiblePosition();
        View row = getChildAt(0);
        int offset = 0;
        boolean cut = false;
        if (row instanceof TextView text && text.getLayout() != null) {
            int y = getListPaddingTop() - row.getTop() - text.getTotalPaddingTop();
            if (y > 0) {
                cut = true;
                offset = text.getLayout().getLineStart(text.getLayout().getLineForVertical(y));
            }
        }
        Sentences sentences = content.sentences();
        Position at = new Position(block, offset);
        int s = Math.max(0, sentences.indexOf(at));
        if (cut && sentences.start(s).compareTo(at) < 0 && s + 1 < sentences.size()) s++;
        // Nothing begins in this block (an empty one): the sentence found is above the screen, the next one is the first on it
        if (!cut && sentences.start(s).block < block && s + 1 < sentences.size()) s++;
        return sentences.start(s);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        touching = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
        if (selectionAnchor != null) {
            if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) extendSelection(e);
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) cancelSelection();
            if (!touching) {
                Hit chosen = selection;
                selectionAnchor = selection = null;
                taps.onTouchEvent(e);
                if (chosen != null) outside.selected(chosen.words, chosen.block);
                outside.selectionEnded();
            }
            return true;
        }
        taps.onTouchEvent(e);
        return super.dispatchTouchEvent(e);
    }

    private void beginSelection(MotionEvent e) {
        Hit hit = find(e.getX(), e.getY());
        if (!touching || hit == null || !outside.canTranslate(hit.words, hit.block)) return;
        selectionAnchor = selection = hit;
        outside.selecting();
        // End the list's own gesture before the finger starts to drag across words.
        MotionEvent cancel = MotionEvent.obtain(e);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
        smoothScrollBy(0, 0);
        Ui.buzz(this);
        outside.selectionStarted();
        mark(hit.words, hit.block);
    }

    boolean holdsSelection() { return selectionAnchor != null; }

    void stopTouch() {
        cancelSelection();
        selectionAnchor = null;
        touching = false;
    }

    private static final class Hit {
        final Words words;
        final int block;
        Hit(Words words, int block) {
            this.words = words;
            this.block = block;
        }
    }

    /** The word nearest to this place of the list, null if none is in reach. */
    private Hit find(float x, float y) {
        return find(x, y, false);
    }

    private Hit find(float x, float y, boolean dragging) {
        if (!outside.ready() || restoringPosition) return null;
        Hit best = null;
        double nearest = dragging ? Double.POSITIVE_INFINITY : 1;   // a drag can go past the text
        double nearestY = Double.POSITIVE_INFINITY;
        int first = getFirstVisiblePosition();
        for (int i = 0; i < getChildCount(); i++) {
            if (!(getChildAt(i) instanceof TextView text)) continue;
            Layout l = text.getLayout();
            if (l == null) continue;
            String s = text.getText().toString();
            float left = x - text.getTotalPaddingLeft();
            float top = y - text.getTop() - text.getTotalPaddingTop();
            for (int line = 0; line < l.getLineCount(); line++) {
                // A drag first chooses the line. Its bottom belongs to the next line, just as in Layout.
                double dy = outside(dragging ? (float) Math.floor(top) : top, l.getLineTop(line),
                        l.getLineBottom(line) - (dragging ? 1 : 0)) / dp(REACH_Y);
                if (dy > (dragging ? nearestY : nearest)) continue;
                int from = l.getLineStart(line), to = l.getLineEnd(line);
                for (Words w = Words.next(s, from); w != null && w.start < to; w = Words.next(s, w.end)) {
                    float a = w.start <= from ? 0 : l.getPrimaryHorizontal(w.start);
                    float b = w.end >= to ? l.getLineRight(line) : l.getPrimaryHorizontal(w.end);
                    double dx = outside(left, a, b) / dp(REACH_X);
                    double d = dragging ? dx : Math.hypot(dx, dy);
                    if ((!dragging || dy == nearestY) && (d > nearest || best != null && d == nearest)) continue;
                    nearestY = dy;
                    nearest = d;
                    best = new Hit(w, first + i);
                }
            }
        }
        return best;
    }

    private static double outside(float v, float from, float to) { return Math.max(0, Math.max(from - v, v - to)); }

    private void extendSelection(MotionEvent e) {
        if (selection == null) return;   // cancelled by Back
        Hit hit = find(e.getX(), e.getY(), true);
        if (hit == null) return;
        Hit anchor = selectionAnchor;
        String text = content.blocks().get(anchor.block).text;
        Words range = content.sentences().selection(text, anchor.block, anchor.words, new Position(hit.block, hit.words.start));
        if (range.start == selection.words.start && range.end == selection.words.end) return;
        selection = new Hit(range, anchor.block);
        mark(range, anchor.block);
    }

    boolean cancelSelection() {
        if (selection != null) {
            selection = null;
            if (outside.cardOpen()) mark(shown, shownBlock);
            else {
                outside.selectionCancelled();
                mark(null, -1);
                outside.followingChanged();
            }
        }
        return selectionAnchor != null;
    }

    private void mark(Words words, int block) {
        marked = words;
        markedBlock = block;
        tape.notifyDataSetChanged();
    }

    boolean isShown(Words words, int block) {
        return shown != null && shownBlock == block && shown.start == words.start && shown.end == words.end;
    }

    void showMark(Words words, int block, int otherHeight) {
        mark(words, block);
        bringInSight(words, block, otherHeight);   // after mark(): a change of the adapter puts back the place the list had before
        shown = words;
        shownBlock = block;
    }

    void clearCardMark(Runnable beforeRedraw) {
        marked = null;
        markedBlock = -1;
        shown = null;
        shownBlock = -1;
        markedTop = KEEP;
        beforeRedraw.run();
        tape.notifyDataSetChanged();
    }

    /** The selected words must stay in sight when the card takes half of the screen. */
    private void bringInSight(Words words, int block, int otherHeight) {
        View row = getChildAt(block - getFirstVisiblePosition());
        if (!(row instanceof TextView text) || text.getLayout() == null) return;
        Layout l = text.getLayout();
        int firstLine = l.getLineForOffset(Math.min(words.start, text.length()));
        int lastLine = l.getLineForOffset(Math.min(words.end - 1, text.length()));
        int textTop = text.getTop() + text.getTotalPaddingTop();
        int top = textTop + l.getLineTop(firstLine), bottom = textTop + l.getLineBottom(lastLine);
        if (outside.cardOpen()) {
            int by = FeedPlaces.cardScroll(top, bottom, getHeight());
            // Not scrollListBy: it goes no further than one height of the list, which is small after a turn of the screen
            if (by != 0) setSelectionFromTop(block, text.getTop() - by - getListPaddingTop());
        } else {
            markedTop = FeedPlaces.markedTop(text.getTop(), top, bottom, text.getLineHeight(),
                    getHeight(), otherHeight);
        }
    }

    /** After the screen is turned: the word of the open card back into sight. */
    private void showMarked() {
        if (!outside.cardOpen() || shown == null) return;
        Words words = shown;
        int block = shownBlock;
        if (getChildAt(block - getFirstVisiblePosition()) != null) bringInSight(words, block, 0);
        else {
            setSelection(block);
            afterLayoutForBook(() -> { if (outside.cardOpen() && shown == words) bringInSight(words, block, 0); });
        }
    }

    private int dp(int n) { return Ui.dp(getContext(), n); }

    /** A block of the book per row; the sentence that is heard is highlighted. */
    private final class Tape extends BaseAdapter {
        @Override public int getCount() { return content.blocks().size(); }
        @Override public Object getItem(int i) { return content.blocks().get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean isEnabled(int i) { return false; }

        @Override public View getView(int i, View old, ViewGroup parent) {
            TextView view = (TextView) old;
            if (view == null) {
                view = new TextView(getContext());
                view.setLineSpacing(dp(4), 1f);
            }
            boolean gap = content.gap().test(i);
            view.setTextColor(getContext().getColor(gap ? R.color.kit_accent : R.color.kit_text));
            Block block = content.blocks().get(i);
            boolean heading = block.kind == Block.HEADING, subtitle = block.kind == Block.SUBTITLE;
            // Keep the old pixel ratios for headings, including on devices with nonlinear font scaling.
            float fontPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSp, getResources().getDisplayMetrics());
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, heading ? fontPx * 26f / 18 : subtitle ? fontPx * 21f / 18 : fontPx);
            int style = heading || subtitle ? Typeface.BOLD
                    : block.kind == Block.EPIGRAPH || block.kind == Block.CITE ? Typeface.ITALIC : Typeface.NORMAL;
            view.setTypeface(Typeface.DEFAULT, style);
            view.setPadding(dp(20), dp(gap ? 16 : heading ? 20 : 6), dp(20), dp(gap ? 16 : heading ? 10 : 6));
            if (view == underlined) underlined = null;   // its text is replaced, the span goes with it
            view.setText(spans(i, block.text), TextView.BufferType.SPANNABLE);
            if (i == heardBlock) attach(view);
            return view;
        }

        private CharSequence spans(int row, String text) {
            boolean sentence = current >= 0 && content.sentences() != null && content.sentences().start(current).block == row;
            boolean word = marked != null && markedBlock == row && marked.end <= text.length();
            if (!sentence && !word) return text;
            SpannableString s = new SpannableString(text);
            if (sentence) {
                int a = content.sentences().start(current).offset, b = Math.min(content.sentences().end(current).offset, text.length());
                if (a < b) s.setSpan(new BackgroundColorSpan(getContext().getColor(R.color.kit_selected)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (word) {
                // An active selection uses the selected color, with a stronger mark over the audio highlight.
                boolean overlaps = sentence && marked.start < content.sentences().end(current).offset
                        && marked.end > content.sentences().start(current).offset;
                int color = selection != null && !overlaps ? R.color.kit_selected : R.color.read_mark;
                s.setSpan(new BackgroundColorSpan(getContext().getColor(color)), marked.start, marked.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return s;
        }
    }
}
