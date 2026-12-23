package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;

import io.github.bsamsonov.listenreadkit.core.BookList;
import io.github.bsamsonov.listenreadkit.ui.BookListView;
import io.github.bsamsonov.listenreadkit.ui.Ui;

import java.util.ArrayList;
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
    private static final String SORT = "library_sort";

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Supplier<String> selected;
    private final Dialog dialog;
    private final BookListView view;
    /** The big button and the icon that choose the library folder: one of them at a time. */
    private final Button choose;
    private final View folderIcon;
    private BookList.Sort sort;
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
        view = new BookListView(activity, R.string.library, dialog::dismiss);
        view.setFitsSystemWindows(true);
        sort = BookList.Sort.of(prefs.getString(SORT, null), BookList.Sort.NEW);
        view.setSort(List.of(BookList.Sort.values()), sort, chosen -> {
            sort = chosen;
            prefs.edit().putString(SORT, chosen.name()).apply();
            render();
        });
        view.addAction(R.drawable.kit_ic_refresh, R.string.library_refresh, this::refresh);
        folderIcon = view.addAction(R.drawable.kit_ic_folder, R.string.library_choose_root, chooseRoot);
        choose = Ui.bigButton(activity, true);
        choose.setText(R.string.library_choose_root);
        choose.setMaxLines(2);
        choose.setMinimumHeight(dp(Ui.BIG));
        choose.setPadding(dp(8), dp(8), dp(8), dp(8));
        choose.setOnClickListener(v -> chooseRoot.run());
        LinearLayout.LayoutParams chooseWidth = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        chooseWidth.setMargins(dp(12), dp(8), dp(12), dp(8));
        view.addAboveList(choose, chooseWidth);
        view.onQuery(this::render);
        view.onOpen(position -> {
            LibraryCatalog.Entry book = visible.get(position);
            dialog.dismiss();
            open.accept(book);
        });

        Button single = Ui.bigButton(activity, false);
        single.setText(R.string.library_single);
        single.setTextSize(16);
        single.setMaxLines(Integer.MAX_VALUE);
        single.setMinimumHeight(dp(56));
        single.setPadding(dp(8), dp(8), dp(8), dp(8));
        single.setOnClickListener(v -> chooseSingle.run());
        LinearLayout.LayoutParams singleWidth = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        singleWidth.setMargins(dp(12), dp(8), dp(12), dp(8));
        view.addView(single, singleWidth);

        dialog.setOnDismissListener(d -> {
            generation++;
            if (scan != null) scan.cancel(true);
            closed.run();
        });
        dialog.setContentView(view);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(activity.getColor(R.color.kit_background)));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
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
        offerFolder(tree.isEmpty());
        view.setFolder("", activity.getString(tree.isEmpty() ? R.string.library_no_root : R.string.library_loading));
        render();
        scan = SCANNER.submit(() -> {
            LibraryScanner.Result result = new LibraryScanner(activity, prefs).scan(tree, access, refreshMetadata);
            boolean write = tree.isEmpty() || DocumentFolder.writeGrant(activity.getContentResolver(), android.net.Uri.parse(tree));
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing() || request != generation) return;
                loading = false;
                books = result.books();
                offerFolder(tree.isEmpty() || result.rootFailed());
                boolean found = !tree.isEmpty() && !result.rootFailed();
                view.setFolder(found ? activity.getString(R.string.library_root_path, result.rootName()) : "",
                        tree.isEmpty() ? activity.getString(R.string.library_no_root)
                        : result.rootFailed() ? activity.getString(R.string.library_root_failed)
                        : write ? "" : activity.getString(R.string.folder_write_hint));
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

    private void offerFolder(boolean big) {
        choose.setVisibility(big ? View.VISIBLE : View.GONE);
        folderIcon.setVisibility(big ? View.GONE : View.VISIBLE);
    }

    private void render() {
        visible = LibraryCatalog.visible(books, current, view.query(), saved, sort);
        List<BookListView.Row> rows = new ArrayList<>();
        for (LibraryCatalog.Entry book : visible) {
            rows.add(new BookListView.Row(book.title(), details(book), state(book), book.identity().equals(current)));
        }
        view.setRows(rows);
        // While the folder is read the search stays, so that the screen does not jump.
        view.setSearchable(loading || !books.isEmpty());
        String info = loading ? activity.getString(R.string.library_loading) : warning;
        if (!loading && visible.isEmpty() && (info.isEmpty() || !books.isEmpty())) {
            String empty = activity.getString(books.isEmpty() ? R.string.library_empty : R.string.library_no_matches);
            info = info.isEmpty() ? empty : info + "\n" + empty;
        }
        view.setMessage(info);
    }

    private int dp(int n) { return Ui.dp(activity, n); }

    private String location(LibraryCatalog.Entry book) {
        for (LibraryCatalog.Entry other : books) {
            if (!other.identity().equals(book.identity()) && other.folder().equals(book.folder())) {
                return book.folder() + " · " + book.identity().authority() + "/" + book.identity().documentId();
            }
        }
        return book.folder();
    }

    private String details(LibraryCatalog.Entry book) {
        String folder = location(book);
        if (folder.equals(book.title())) folder = "";
        String first = sort == BookList.Sort.FOLDER ? folder : book.author();
        String second = sort == BookList.Sort.FOLDER ? book.author() : folder;
        return first.isEmpty() ? second : second.isEmpty() ? first : first + " · " + second;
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
}
