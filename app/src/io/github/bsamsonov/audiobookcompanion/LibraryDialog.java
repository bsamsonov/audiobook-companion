package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import io.github.bsamsonov.listenreadkit.ui.Ui;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** A refreshable book picker. The player continues while the library and system picker are open. */
final class LibraryDialog {
    private static final ExecutorService SCANNER = Executors.newSingleThreadExecutor();

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Supplier<String> selected;
    private final Dialog dialog;
    private final TextView root, message;
    private final EditText search;
    private final ListView list;
    private final Rows rows = new Rows();
    private List<LibraryCatalog.Entry> books = List.of();
    private List<LibraryCatalog.Entry> visible = List.of();
    private Map<String, ?> saved = Map.of();
    private LibraryCatalog.Identity current;
    private Future<?> scan;
    private int generation;
    private boolean loading;

    LibraryDialog(Activity activity, SharedPreferences prefs, Supplier<String> selected, Runnable chooseRoot,
                  Runnable chooseSingle, Consumer<LibraryCatalog.Entry> open, Runnable closed) {
        this.activity = activity;
        this.prefs = prefs;
        this.selected = selected;
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(R.string.library);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(activity.getColor(R.color.kit_background));
        content.setFitsSystemWindows(true);
        content.addView(Ui.header(activity, R.string.library, dialog::dismiss), MATCH_PARENT, WRAP_CONTENT);
        int pad = dp(16);
        root = label(14, R.color.kit_muted);
        root.setPadding(pad, dp(8), pad, 0);
        content.addView(root, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout actions = new LinearLayout(activity);
        actions.setPadding(dp(8), dp(4), dp(8), dp(4));
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setBaselineAligned(false);
        Button directory = Ui.button(activity, false);
        directory.setText(R.string.library_choose_root);
        directory.setMaxLines(Integer.MAX_VALUE);
        directory.setMinimumHeight(dp(56));
        directory.setOnClickListener(v -> chooseRoot.run());
        actions.addView(directory, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        Button refresh = Ui.button(activity, false);
        refresh.setText(R.string.library_refresh);
        refresh.setMinimumHeight(dp(56));
        refresh.setOnClickListener(v -> refresh());
        actions.addView(refresh, WRAP_CONTENT, WRAP_CONTENT);
        content.addView(actions, MATCH_PARENT, WRAP_CONTENT);

        search = new EditText(activity);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setHint(R.string.library_search);
        search.setContentDescription(activity.getString(R.string.library_search));
        search.setTextColor(activity.getColor(R.color.kit_text));
        search.setHintTextColor(activity.getColor(R.color.kit_muted));
        search.setMinimumHeight(dp(52));
        LinearLayout.LayoutParams searchWidth = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        searchWidth.setMargins(pad, 0, pad, 0);
        content.addView(search, searchWidth);

        message = label(14, R.color.kit_muted);
        message.setPadding(pad, dp(8), pad, dp(8));
        content.addView(message, MATCH_PARENT, WRAP_CONTENT);

        list = new ListView(activity);
        list.setDivider(new ColorDrawable(0x40000000 | (activity.getColor(R.color.kit_text) & 0xffffff)));
        list.setDividerHeight(dp(1));
        Ui.scrollbar(list, activity.getColor(R.color.kit_text));
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= visible.size()) return;
            LibraryCatalog.Entry book = visible.get(position);
            dialog.dismiss();
            open.accept(book);
        });
        content.addView(list, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));

        Button single = Ui.bigButton(activity, false);
        single.setText(R.string.library_single);
        single.setTextSize(16);
        single.setMaxLines(Integer.MAX_VALUE);
        single.setMinimumHeight(dp(56));
        single.setPadding(dp(8), dp(8), dp(8), dp(8));
        single.setOnClickListener(v -> chooseSingle.run());
        LinearLayout.LayoutParams singleWidth = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        singleWidth.setMargins(dp(12), dp(8), dp(12), dp(8));
        content.addView(single, singleWidth);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { render(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        dialog.setOnDismissListener(d -> {
            generation++;
            if (scan != null) scan.cancel(true);
            closed.run();
        });
        dialog.setContentView(content);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(activity.getColor(R.color.kit_background)));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        content.setFocusableInTouchMode(true);
        content.requestFocus();
        dialog.show();
        window.setLayout(MATCH_PARENT, MATCH_PARENT);
        Ui.systemBars(window);
        refresh(false);
    }

    void dismiss() { dialog.dismiss(); }

    void selectionChanged() {
        current = BookDocuments.identity(selected.get());
        saved = prefs.getAll();
        render();
    }

    void refresh() { refresh(true); }

    private void refresh(boolean refreshMetadata) {
        if (scan != null) scan.cancel(true);
        int request = ++generation;
        String tree = prefs.getString(LibraryScanner.PREF_ROOT, "");
        String access = selected.get();
        loading = true;
        books = List.of();
        render();
        root.setText(tree.isEmpty() ? R.string.library_no_root : R.string.library_loading);
        message.setText(R.string.library_loading);
        message.setVisibility(View.VISIBLE);
        scan = SCANNER.submit(() -> {
            LibraryScanner.Result result = new LibraryScanner(activity, prefs).scan(tree, access, refreshMetadata);
            boolean write = tree.isEmpty() || DocumentFolder.writeGrant(activity.getContentResolver(), android.net.Uri.parse(tree));
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing() || request != generation) return;
                loading = false;
                books = result.books();
                root.setText(tree.isEmpty() ? activity.getString(R.string.library_no_root)
                        : result.rootFailed() ? activity.getString(R.string.library_root_failed)
                        : activity.getString(R.string.library_root_path, result.rootName()));
                if (!write) root.append("\n" + activity.getString(R.string.folder_write_hint));
                warning = result.rootEmpty() ? activity.getString(R.string.library_empty_root) : "";
                if (result.partial()) {
                    if (!warning.isEmpty()) warning += "\n";
                    warning += activity.getString(R.string.library_partial);
                }
                selectionChanged();
            });
        });
    }

    private String warning = "";

    private void render() {
        visible = LibraryCatalog.visible(books, current, search.getText().toString(), saved);
        rows.notifyDataSetChanged();
        String info = loading ? activity.getString(R.string.library_loading) : warning;
        if (!loading && visible.isEmpty() && (info.isEmpty() || !books.isEmpty())) {
            String empty = activity.getString(books.isEmpty() ? R.string.library_empty : R.string.library_no_matches);
            info = info.isEmpty() ? empty : info + "\n" + empty;
        }
        message.setText(info);
        message.setVisibility(info.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private int dp(int n) { return Ui.dp(activity, n); }

    private TextView label(int sp, int color) {
        TextView text = new TextView(activity);
        text.setTextSize(sp);
        text.setTextColor(activity.getColor(color));
        return text;
    }

    private String location(LibraryCatalog.Entry book) {
        for (LibraryCatalog.Entry other : books) {
            if (!other.identity().equals(book.identity()) && other.folder().equals(book.folder())) {
                return book.folder() + " · " + book.identity().authority() + "/" + book.identity().documentId();
            }
        }
        return book.folder();
    }

    static String position(Activity activity, int file, long ms) {
        long seconds = ms / 1000;
        String time = String.format(Locale.getDefault(), "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
        return activity.getString(R.string.library_position, file + 1, time);
    }

    private String state(LibraryCatalog.Entry book) {
        LibraryCatalog.Progress progress = LibraryCatalog.progress(saved, book.key());
        String status = book.identity().equals(current) ? activity.getString(R.string.library_current)
                : progress.opened() != 0 || progress.saved() ? activity.getString(R.string.library_recent)
                : activity.getString(R.string.library_new);
        if (progress.saved()) {
            status += " · " + position(activity, progress.file(), progress.ms());
        }
        return status;
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return visible.size(); }
        @Override public LibraryCatalog.Entry getItem(int position) { return visible.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout row;
            if (recycled == null) {
                row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                row.setMinimumHeight(dp(88));
                row.addView(label(19, R.color.kit_text));
                row.addView(label(15, R.color.kit_muted));
                row.addView(label(14, R.color.kit_accent));
            } else row = (LinearLayout) recycled;
            LibraryCatalog.Entry book = getItem(position);
            boolean active = book.identity().equals(current);
            row.setBackgroundColor(activity.getColor(active ? R.color.kit_selected : R.color.kit_background));
            TextView title = (TextView) row.getChildAt(0);
            title.setText(book.title());
            title.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            TextView details = (TextView) row.getChildAt(1);
            String folder = location(book);
            String subtitle = folder.equals(book.title()) ? book.author()
                    : folder + (book.author().isEmpty() ? "" : " · " + book.author());
            details.setText(subtitle);
            details.setVisibility(subtitle.isEmpty() ? View.GONE : View.VISIBLE);
            ((TextView) row.getChildAt(2)).setText(state(book));
            return row;
        }
    }
}
