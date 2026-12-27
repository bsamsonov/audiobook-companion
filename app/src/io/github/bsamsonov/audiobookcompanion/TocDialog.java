package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Chapters;
import io.github.bsamsonov.listenreadkit.text.TocEntry;
import io.github.bsamsonov.listenreadkit.text.TocTree;
import io.github.bsamsonov.listenreadkit.ui.Ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * The table of contents over the whole screen: a tree, the chapter being heard marked, when each one starts on the right,
 * and one more button at the bottom if the footer is not null.
 */
final class TocDialog {
    final Dialog dialog;
    private final Rows list;
    private final Function<TocEntry, String> timeOf;
    private final Predicate<TocEntry> textOnly;
    private TocTree tree;
    private List<TocTree.Node> visible;
    private boolean scrolling, refreshLater;

    private TocDialog(Dialog dialog, Rows list, TocTree tree, Function<TocEntry, String> timeOf, Predicate<TocEntry> textOnly) {
        this.dialog = dialog;
        this.list = list;
        this.tree = tree;
        this.timeOf = timeOf;
        this.textOnly = textOnly;
        visible = tree.visible();
    }

    /** No finger is on the list and it does not move: the rows may change. */
    boolean calm() { return !list.touched && !scrolling; }

    /** More times are known now. The rows stay as they are, or a press and the place in the list would be lost. */
    void refresh() {
        refreshLater = !calm();
        if (refreshLater) return;
        for (int i = 0; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof ChapterRow row) row.show(timeOf.apply(row.entry), textOnly.test(row.entry));
        }
    }

    private void calmed() {
        if (refreshLater) refresh();
    }

    /** More chapters are known now; moved: the new number of an entry, by which the rows on the screen stay where they are. */
    void update(List<TocEntry> toc, int currentBlock, ToIntFunction<TocEntry> moved) {
        int first = list.getFirstVisiblePosition();
        View row = list.getChildAt(0);
        int top = row == null ? 0 : row.getTop() - list.getListPaddingTop();
        tree = new TocTree(toc, currentBlock);
        int now = Chapters.refold(visible, first, tree, moved);
        visible = tree.visible();
        ((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
        list.setSelectionFromTop(now, top);
    }

    static TocDialog show(Activity a, List<TocEntry> toc, int currentBlock, Function<TocEntry, String> timeOf,
                       Predicate<TocEntry> textOnly, Consumer<TocEntry> go, String footer, Runnable onFooter) {
        // Day and night come with the resources of the screen
        Dialog dialog = new Dialog(a, android.R.style.Theme_DeviceDefault_DayNight);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(R.string.contents);
        int background = a.getColor(R.color.kit_background), text = a.getColor(R.color.kit_text);
        int divider = 0x40000000 | (text & 0x00FFFFFF);

        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(background);
        content.setFitsSystemWindows(true);   // as the screen under it: the bars are padded here

        content.addView(Ui.header(a, R.string.contents, dialog::dismiss), MATCH_PARENT, WRAP_CONTENT);

        Rows list = new Rows(a);
        list.setDivider(new ColorDrawable(divider));
        list.setDividerHeight(Ui.dp(a, 1));
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setItemsCanFocus(true);
        Ui.scrollbar(list, text);
        TocDialog shown = new TocDialog(dialog, list, new TocTree(toc, currentBlock), timeOf, textOnly);
        list.released = shown::calmed;
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) {
                shown.scrolling = state != SCROLL_STATE_IDLE;
                shown.calmed();
            }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) {}
        });
        BaseAdapter rows = new BaseAdapter() {
            @Override public int getCount() { return shown.visible.size(); }
            @Override public TocTree.Node getItem(int index) { return shown.visible.get(index); }
            @Override public long getItemId(int index) { return index; }

            @Override public View getView(int index, View recycled, ViewGroup parent) {
                ChapterRow row = recycled == null ? new ChapterRow(a, divider) : (ChapterRow) recycled;
                TocTree.Node node = getItem(index);
                row.bind(node, timeOf.apply(node.entry), textOnly.test(node.entry), node == shown.tree.current, () -> {
                    shown.tree.toggle(node);
                    shown.visible = shown.tree.visible();
                    notifyDataSetChanged();
                }, () -> {
                    dialog.dismiss();
                    go.accept(node.entry);
                });
                return row;
            }
        };
        list.setAdapter(rows);
        content.addView(list, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        if (footer != null) {
            Button button = Ui.button(a, false);
            button.setText(footer);
            button.setOnClickListener(v -> {
                dialog.dismiss();
                onFooter.run();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, Ui.dp(a, 56));
            params.setMargins(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 8));
            content.addView(button, params);
        }

        int selected = shown.visible.indexOf(shown.tree.current);
        if (selected >= 0) {
            list.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                                     int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if (bottom <= top) return;
                    list.removeOnLayoutChangeListener(this);
                    int third = (bottom - top) / 3;
                    list.post(() -> list.setSelectionFromTop(selected, third));   // not inside the layout pass
                }
            });
        }

        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(background));
        dialog.setContentView(content);
        dialog.show();
        window.setLayout(MATCH_PARENT, MATCH_PARENT);
        Ui.systemBars(window);
        return shown;
    }

    /** The list with a finger on it known. The rows take the touches for themselves: a listener of the list hears only of scrolling. */
    private static final class Rows extends ListView {
        boolean touched;
        Runnable released;

        Rows(Context context) { super(context); }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            boolean up = e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL;
            if (!up) touched = true;
            boolean taken = super.dispatchTouchEvent(e);
            if (up) {   // the list may move on by itself now
                touched = false;
                released.run();
            }
            return taken;
        }
    }

    private static TextView label(Context context, int sizeSp, int color) {
        TextView view = new TextView(context);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private static RippleDrawable ripple(int color, ColorDrawable content) {
        return new RippleDrawable(ColorStateList.valueOf(color), content, new ColorDrawable(Color.WHITE));
    }

    private static final class ChapterRow extends LinearLayout {
        private final TextView marker, title, time, textOnly;
        private final int rippleColor;
        private TocEntry entry;

        ChapterRow(Context context, int rippleColor) {
            super(context);
            this.rippleColor = rippleColor;
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(Ui.dp(context, 56));
            marker = label(context, 20, context.getColor(R.color.kit_accent));
            marker.setGravity(Gravity.CENTER);
            marker.setBackground(ripple(rippleColor, null));
            addView(marker, Ui.dp(context, 48), MATCH_PARENT);
            title = label(context, 20, context.getColor(R.color.kit_text));
            title.setSingleLine(false);
            title.setMaxLines(3);
            LinearLayout titles = new LinearLayout(context);
            titles.setOrientation(VERTICAL);
            titles.addView(title, MATCH_PARENT, WRAP_CONTENT);
            textOnly = label(context, 14, context.getColor(R.color.kit_muted));
            textOnly.setText(R.string.toc_text_only);
            titles.addView(textOnly);
            addView(titles, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            time = label(context, 16, context.getColor(R.color.kit_muted));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            params.setMarginStart(Ui.dp(context, 12));
            addView(time, params);
        }

        void bind(TocTree.Node node, String start, boolean onlyText, boolean active, Runnable toggle, Runnable go) {
            Context context = getContext();
            entry = node.entry;
            setPaddingRelative(Ui.dp(context, 20 * Math.min(node.depth, 6)), Ui.dp(context, 4),
                    Ui.dp(context, 12), Ui.dp(context, 4));
            setOnClickListener(v -> go.run());
            setFocusable(true);
            marker.setText(node.hasChildren ? (node.expanded ? "▾" : "▸") : "•");
            marker.setOnClickListener(node.hasChildren ? v -> toggle.run() : null);
            marker.setClickable(node.hasChildren);
            marker.setFocusable(node.hasChildren);
            marker.setImportantForAccessibility(node.hasChildren ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO);
            marker.setContentDescription(node.hasChildren
                    ? context.getString(node.expanded ? R.string.toc_collapse : R.string.toc_expand, node.entry.title)
                    : null);
            // Bold alone is not enough: with the system "bold font" on, normal text is already bold.
            setBackground(ripple(rippleColor, active ? new ColorDrawable(context.getColor(R.color.kit_selected)) : null));
            Typeface weight = active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
            title.setTypeface(weight);
            title.setText(node.entry.title);
            time.setTypeface(weight);
            show(start, onlyText);
        }

        void show(String start, boolean onlyText) {
            if (!start.contentEquals(time.getText())) time.setText(start);
            time.setVisibility(start.isEmpty() ? GONE : VISIBLE);
            textOnly.setVisibility(onlyText ? VISIBLE : GONE);
        }
    }
}
