package io.github.bsamsonov.audiobookcompanion;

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
 * and up to two more buttons at the bottom if the footers are not null.
 */
final class TocDialog {
    final Dialog dialog;
    private final ListView list;
    private TocTree tree;
    private List<TocTree.Node> visible;
    private boolean touched, scrolling;
    private Button second;

    private TocDialog(Dialog dialog, ListView list, TocTree tree) {
        this.dialog = dialog;
        this.list = list;
        this.tree = tree;
        visible = tree.visible();
    }

    /** No finger is on the list and it does not move: the rows may change. */
    boolean calm() { return !touched && !scrolling; }

    void showSecond(boolean on) {
        if (second != null) second.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** More chapters are known now; moved: the new number of an entry, by which the rows on the screen stay where they are. */
    void update(List<TocEntry> toc, int currentBlock, ToIntFunction<TocEntry> moved) {
        int first = list.getFirstVisiblePosition();
        View row = list.getChildAt(0);
        int top = row == null ? 0 : row.getTop() - list.getListPaddingTop();
        int now = first < visible.size() ? moved.applyAsInt(visible.get(first).entry) : 0;
        tree = new TocTree(toc, currentBlock);
        visible = tree.visible();
        ((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
        list.setSelectionFromTop(now, top);
    }

    static TocDialog show(Activity a, List<TocEntry> toc, int currentBlock, Function<TocEntry, String> timeOf,
                       Predicate<TocEntry> textOnly, Consumer<TocEntry> go, String footer, Runnable onFooter,
                       String footer2, Runnable onFooter2) {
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

        ListView list = new ListView(a);
        list.setDivider(new ColorDrawable(divider));
        list.setDividerHeight(Ui.dp(a, 1));
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setItemsCanFocus(true);
        Ui.scrollbar(list, text);
        TocDialog shown = new TocDialog(dialog, list, new TocTree(toc, currentBlock));
        list.setOnTouchListener((v, e) -> {
            shown.touched = e.getActionMasked() != MotionEvent.ACTION_UP && e.getActionMasked() != MotionEvent.ACTION_CANCEL;
            return false;
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) { shown.scrolling = state != SCROLL_STATE_IDLE; }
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
        for (int i = 0; i < 2; i++) {   // the footers, one under the other
            String label = i == 0 ? footer : footer2;
            Runnable action = i == 0 ? onFooter : onFooter2;
            if (label == null) continue;
            Button button = Ui.button(a, false);
            if (i == 1) shown.second = button;
            button.setText(label);
            button.setOnClickListener(v -> {
                dialog.dismiss();
                action.run();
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
            time.setText(start);
            time.setVisibility(start.isEmpty() ? GONE : VISIBLE);
            textOnly.setVisibility(onlyText ? VISIBLE : GONE);
        }
    }
}
