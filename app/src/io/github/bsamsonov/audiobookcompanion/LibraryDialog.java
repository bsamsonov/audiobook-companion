package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.bsamsonov.listenreadfolder.BookState;
import io.github.bsamsonov.listenreadfolder.KeptList;
import io.github.bsamsonov.listenreadfolder.LibraryCatalog;
import io.github.bsamsonov.listenreadfolder.LibraryFilter;
import io.github.bsamsonov.listenreadfolder.LibraryList;
import io.github.bsamsonov.listenreadkit.core.BookList;
import io.github.bsamsonov.listenreadkit.ui.BookListView;
import io.github.bsamsonov.listenreadkit.ui.Ui;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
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
    private static final String SORT = "library_sort", FILTER = "filter";   // the filter is among the settings of reading aloud
    /** Outlives the dialog: the next visit begins with the books of this one. Of the main thread. */
    private static final LibraryList LIST = new LibraryList();

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Supplier<String> selected;
    private final Dialog dialog;
    private final BookListView view;
    /** The big button and the icon that choose the folder: one of them at a time. */
    private final View choose, folderIcon;
    /** Null without reading aloud: all the books have audio. */
    private final View filterIcon;
    private LibraryFilterButton filterButton;
    private LibraryFilter filter;
    private String folderText = "", folderNote = "";
    private BookList.Sort sort;
    private LibraryCatalog.Repeated repeated = LibraryCatalog.Repeated.of(List.of());
    private List<LibraryCatalog.Entry> visible = List.of();
    private Map<String, ?> saved = Map.of();
    private LibraryCatalog.Identity current;
    private Future<?> scan;
    private int generation;

    LibraryDialog(Activity activity, SharedPreferences prefs, Supplier<String> selected, Runnable chooseFolder,
                  Consumer<LibraryCatalog.Entry> open, Runnable closed) {
        this.activity = activity;
        this.prefs = prefs;
        this.selected = selected;
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(R.string.library);
        view = new BookListView(activity, R.string.library, dialog::dismiss);
        view.setFitsSystemWindows(true);
        sort = BookList.Sort.of(prefs.getString(SORT, null), BookList.Sort.NEW);
        view.setSort(List.of(BookList.Sort.values()), sort, chosen -> {
            sort = chosen;
            prefs.edit().putString(SORT, chosen.name()).apply();
            render();
        });
        SharedPreferences extras = AloudShelf.prefs(activity);
        filter = LibraryFilter.of(Aloud.available(activity), extras.getString(FILTER, null));
        filterIcon = !Aloud.available(activity) ? null : view.addAction(R.drawable.filter, R.string.filter_title, () -> {});
        if (filterIcon != null) filterButton = new LibraryFilterButton(activity, (ImageButton) filterIcon, filter, chosen -> {
            filter = chosen;
            extras.edit().putString(FILTER, chosen.saved()).apply();
            showFolder();
            render();
        });
        view.addAction(R.drawable.kit_ic_refresh, R.string.library_refresh, this::refresh);
        folderIcon = view.addAction(R.drawable.kit_ic_folder, R.string.choose_folder, chooseFolder);
        choose = chooseButton(activity, chooseFolder);
        LinearLayout.LayoutParams chooseWidth = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        chooseWidth.setMargins(dp(12), dp(8), dp(12), dp(8));
        view.addAboveList(choose, chooseWidth);
        view.onQuery(this::render);
        view.onOpen(position -> {
            LibraryCatalog.Entry book = visible.get(position);
            dialog.dismiss();
            open.accept(book);
        });

        dialog.setOnDismissListener(d -> {
            if (filterButton != null) filterButton.dismiss();
            generation++;
            if (scan != null) scan.cancel(true);
            closed.run();
        });
        dialog.setContentView(view);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(activity.getColor(R.color.kit_background)));
        // The window stops at the system bars, where the screen under it is seen: dimmed and shaded, it made a grey band there.
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setElevation(0);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.show();
        window.setLayout(MATCH_PARENT, MATCH_PARENT);
        Ui.systemBars(window);
        refresh(false);
    }

    void dismiss() {
        if (filterButton != null) filterButton.dismiss();   // the listener of the dialog is called later, when its window has no parent
        dialog.dismiss();
    }

    /** Without a folder of books the list is the open book. */
    void opened() {
        if (prefs.getString(LibraryScanner.PREF_ROOT, "").isEmpty()) refresh(false);
        else showSelection();
    }

    private void showSelection() {
        current = BookDocuments.identity(selected.get());
        Map<String, Object> all = new HashMap<>(prefs.getAll());
        // The dates of the books without audio are under the same names, so the order of the list takes them as they are.
        if (Aloud.available(activity)) all.putAll(AloudShelf.prefs(activity).getAll());
        saved = all;
        render();
    }

    void refresh() { refresh(true); }

    private void refresh(boolean refreshMetadata) {
        if (scan != null) scan.cancel(true);
        int request = ++generation;
        String tree = prefs.getString(LibraryScanner.PREF_ROOT, "");
        String access = selected.get();
        // With reading aloud on the same folder has more books
        String folder = tree.isEmpty() ? "" : tree + "\n" + Aloud.available(activity);
        LIST.start(folder, refreshMetadata);
        offerFolder(tree.isEmpty());
        showReading(folder);
        boolean wantsKept = LIST.wantsKept();
        File file = new File(activity.getCacheDir(), "books.tsv");
        scan = SCANNER.submit(() -> {
            KeptList kept = wantsKept ? KeptList.read(file, folder) : null;
            if (kept != null) activity.runOnUiThread(() -> {
                if (dialog.isShowing() && request == generation && LIST.kept(kept)) showReading(folder);
            });
            LibraryScanner.Result result = new LibraryScanner(activity, prefs).scan(tree, access, refreshMetadata, (name, known) ->
                    activity.runOnUiThread(() -> {
                        if (!dialog.isShowing() || request != generation || !LIST.part(name, known)) return;
                        showList();
                        // Written after the scan, also after one that a chosen book has ended
                        if (!folder.isEmpty()) SCANNER.submit(() -> keep(file, folder, new KeptList(name, false, known)));
                    }));
            boolean write = tree.isEmpty() || DocumentFolder.writeGrant(activity.getContentResolver(), android.net.Uri.parse(tree));
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing() || request != generation) return;
                boolean failed = result.rootFailed();
                LIST.done(result.rootName(), result.books(), failed);
                if (!folder.isEmpty()) SCANNER.submit(() -> keep(file, folder, failed ? null : new KeptList(result.rootName(), true, result.books())));
                offerFolder(tree.isEmpty() || failed);
                folderNote = failed ? activity.getString(R.string.library_root_failed)
                        : write ? "" : activity.getString(R.string.folder_write_hint);
                warning = !result.rootEmpty() ? ""
                        : activity.getString(Aloud.available(activity) ? R.string.library_empty_root_aloud : R.string.library_empty_root);
                if (result.partial()) {
                    if (!warning.isEmpty()) warning += "\n";
                    warning += activity.getString(R.string.library_partial);
                }
                showList();
            });
        });
    }

    /** @param list null if the folder has not answered: the next visit starts anew */
    private static void keep(File file, String folder, KeptList list) {
        try {
            if (list != null) list.write(file, folder);
            else file.delete();
        } catch (IOException e) {
            Log.w("AudiobookCompanion", "cannot keep the list of books: " + Trace.of(e));
        }
    }

    private String warning = "";

    private void showReading(String folder) {
        folderNote = !folder.isEmpty() && LIST.saysReading() ? activity.getString(R.string.library_loading) : "";
        showList();
    }

    private void showList() {
        repeated = LibraryCatalog.Repeated.of(LIST.books());
        folderText = LIST.name().isEmpty() ? "" : activity.getString(R.string.library_root_path, LIST.name());
        showFolder();
        showSelection();
    }

    private void showFolder() {
        String shown = filter.all() ? "" : activity.getString(LibraryFilterButton.label(filter));
        view.setFolder(folderText.isEmpty() || shown.isEmpty() ? folderText + shown : folderText + " · " + shown, folderNote);
    }

    private void offerFolder(boolean big) {
        choose.setVisibility(big ? View.VISIBLE : View.GONE);
        folderIcon.setVisibility(big ? View.GONE : View.VISIBLE);
    }

    /** "Choose folder" with its hint, for the first screen too. */
    static View chooseButton(Activity activity, Runnable chooseFolder) {
        Button button = Ui.bigButton(activity, true);
        button.setText(R.string.choose_folder);
        button.setMaxLines(2);
        button.setMinimumHeight(Ui.dp(activity, Ui.BIG));
        button.setOnClickListener(v -> chooseFolder.run());
        TextView hint = new TextView(activity);
        hint.setText(R.string.choose_folder_hint);
        hint.setTextSize(16);
        hint.setTextColor(activity.getColor(R.color.kit_muted));
        hint.setPadding(0, Ui.dp(activity, 8), 0, Ui.dp(activity, 8));
        LinearLayout both = new LinearLayout(activity);
        both.setOrientation(LinearLayout.VERTICAL);
        both.addView(button, MATCH_PARENT, WRAP_CONTENT);
        both.addView(hint, MATCH_PARENT, WRAP_CONTENT);
        return both;
    }

    private void render() {
        List<LibraryCatalog.Entry> books = LIST.books();
        visible = LibraryCatalog.visible(filter.of(books), current, view.query(), saved, sort);
        List<BookListView.Row> rows = new ArrayList<>();
        for (LibraryCatalog.Entry book : visible) {
            rows.add(new BookListView.Row(book.title(), LibraryCatalog.details(book, repeated, sort), state(book), book.identity().equals(current)));
        }
        view.setRows(rows);
        // While the folder is read the search stays, so that the screen does not jump.
        view.setSearchable(LIST.reading() || !books.isEmpty());
        if (filterIcon != null) filterIcon.setVisibility(LIST.reading() || !books.isEmpty() ? View.VISIBLE : View.GONE);
        boolean reading = LIST.saysReading();
        // Over the rows it is said once, under the name of the folder.
        String info = !reading ? warning : visible.isEmpty() ? activity.getString(R.string.library_loading) : "";
        if (!reading && visible.isEmpty() && (info.isEmpty() || !books.isEmpty())) {
            String empty = activity.getString(books.isEmpty() ? R.string.library_empty
                    : filter.of(books).isEmpty() ? R.string.filter_nothing : R.string.library_no_matches);
            info = info.isEmpty() ? empty : info + "\n" + empty;
        }
        view.setMessage(info);
    }

    private int dp(int n) { return Ui.dp(activity, n); }

    static String position(Activity activity, int file, long ms) {
        long seconds = ms / 1000;
        String time = String.format(Locale.getDefault(), "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
        return activity.getString(R.string.library_position, file + 1, time);
    }

    private String state(LibraryCatalog.Entry book) {
        BookState state = BookState.of(book, current, saved);
        String text = activity.getString(switch (state.status()) {
            case CURRENT -> R.string.library_current;
            case OPENED -> R.string.library_recent;
            case NEW -> R.string.library_new;
        });
        if (state.aloud()) text += " · " + activity.getString(R.string.library_aloud);
        if (state.percent() >= 0) text += " · " + activity.getString(R.string.library_percent, state.percent());
        if (state.progress() != null) text += " · " + position(activity, state.progress().file(), state.progress().ms());
        return text;
    }
}
