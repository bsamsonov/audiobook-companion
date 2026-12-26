package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Toast;

import io.github.bsamsonov.listenreadkit.ui.Ui;

import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The funnel over the list of books and its window. A tick acts at once; the funnel is filled while something is hidden. */
final class LibraryFilterButton {
    private final Activity activity;
    private final ImageButton button;
    private final Drawable plain;
    private final Consumer<LibraryFilter> changed;
    private LibraryFilter filter;
    private AlertDialog window;

    LibraryFilterButton(Activity a, ImageButton button, LibraryFilter filter, Consumer<LibraryFilter> changed) {
        activity = a;
        this.button = button;
        this.filter = filter;
        this.changed = changed;
        plain = button.getBackground();
        button.setOnClickListener(v -> open());
        show();
    }

    /** What the list is said to show; 0 when it shows everything. */
    static int label(LibraryFilter filter) { return filter.all() ? 0 : filter.audio() ? R.string.filter_audio : R.string.filter_text; }

    void dismiss() { if (window != null) window.dismiss(); }

    private void open() {
        if (window != null && window.isShowing()) return;
        LinearLayout kinds = new LinearLayout(activity);
        kinds.setOrientation(LinearLayout.VERTICAL);
        kinds.setPadding(Ui.dp(activity, 20), Ui.dp(activity, 8), Ui.dp(activity, 20), 0);
        kinds.addView(box(LibraryCatalog.Kind.AUDIO, R.string.filter_audio, R.string.filter_audio_about), MATCH_PARENT, WRAP_CONTENT);
        kinds.addView(box(LibraryCatalog.Kind.TEXT, R.string.filter_text, R.string.filter_text_about), MATCH_PARENT, WRAP_CONTENT);
        window = new AlertDialog.Builder(activity).setTitle(R.string.filter_title).setView(kinds).setPositiveButton(R.string.filter_done, null).show();
        window.getWindow().setGravity(Gravity.CENTER);   // Samsung puts it at the bottom, and the word about the last tick covers the tick
    }

    private View box(LibraryCatalog.Kind kind, int name, int about) {
        String first = activity.getString(name);
        SpannableString words = new SpannableString(first + "\n" + activity.getString(about));
        words.setSpan(new AbsoluteSizeSpan(15, true), first.length(), words.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        words.setSpan(new ForegroundColorSpan(activity.getColor(R.color.kit_muted)), first.length(), words.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        CheckBox box = new CheckBox(activity);
        box.setText(words);
        box.setTextSize(18);
        box.setTextColor(activity.getColor(R.color.kit_text));
        box.setButtonTintList(accent(activity));
        box.setPaddingRelative(Ui.dp(activity, 12), Ui.dp(activity, 6), 0, Ui.dp(activity, 6));
        box.setMinHeight(Ui.dp(activity, 64));
        box.setChecked(filter.shows(kind));
        box.setOnClickListener(v -> {
            LibraryFilter now = filter.toggled(kind);
            if (now == filter) Toast.makeText(activity, R.string.filter_last, Toast.LENGTH_SHORT).show();
            else {
                filter = now;
                show();
                changed.accept(filter);
            }
            box.setChecked(filter.shows(kind));
        });
        return box;
    }

    /** Of a tick and a switch: the accent of the app when it is on. */
    static ColorStateList accent(Activity a) {
        return new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{a.getColor(R.color.kit_accent), a.getColor(R.color.kit_muted)});
    }

    private void show() {
        String description = activity.getString(R.string.filter_title);
        if (!filter.all()) description += ": " + activity.getString(label(filter));
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setImageTintList(ColorStateList.valueOf(activity.getColor(filter.all() ? R.color.kit_text : R.color.kit_background)));
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(activity.getColor(R.color.kit_accent));
        button.setBackground(filter.all() ? plain : new InsetDrawable(circle, Ui.dp(activity, 7)));
    }
}
