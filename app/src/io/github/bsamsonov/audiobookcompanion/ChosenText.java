package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.OpenedBook;
import io.github.bsamsonov.listenreadfolder.TextRemoval;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** The text the reader chooses for a book: it waits for the book, is compared with the voice, and can be taken away again. */
final class ChosenText {
    interface Screen {
        Loaded loaded();
        boolean loadingBook();
        String requestedAccess();
        void showStatus(String status);
        void open(Uri access);
        void stopSearchAndRecognition();
        void chooseText(Intent intent);
    }

    private static final String TAG = "AudiobookCompanion";
    private static final String STATE_TEXT_FOR = "text_for", STATE_TEXT = "text";
    /** The keys of the books a text is being added to: the work goes on when the screen is built anew. Main thread only. */
    private static final Set<String> ADDING = new HashSet<>();
    /** The screen that hears of an added text; null if there is none. */
    private static ChosenText screen;

    private final Activity activity;
    private final Screen outside;
    private final SharedPreferences prefs;
    private final OpenedBook.App opening;
    private final BiConsumer<String, Runnable> queue;
    private final Executor main;
    private final Supplier<Loaded> kept;
    /** The key of the book the system window is open for, and the text chosen in it; both also outlive the process. */
    private String textFor;
    private Uri chosenText;

    ChosenText(Activity activity, Screen outside, SharedPreferences prefs, OpenedBook.App opening,
            BiConsumer<String, Runnable> queue, Executor main, Supplier<Loaded> kept) {
        this.activity = activity;
        this.outside = outside;
        this.prefs = prefs;
        this.opening = opening;
        this.queue = queue;
        this.main = main;
        this.kept = kept;
    }

    void restore(Bundle saved) {
        if (saved == null) return;
        textFor = saved.getString(STATE_TEXT_FOR);
        String text = saved.getString(STATE_TEXT);
        chosenText = text == null ? null : Uri.parse(text);
    }

    void save(Bundle out) {
        out.putString(STATE_TEXT_FOR, textFor);
        if (chosenText != null) out.putString(STATE_TEXT, chosenText.toString());
    }

    void attach() {
        screen = this;
        if (ADDING.isEmpty() && AddedText.interrupted(activity, chosenText == null ? null : textFor)) {
            new AlertDialog.Builder(activity).setMessage(R.string.add_interrupted).setPositiveButton(android.R.string.ok, null).show();
        }
        addChosenText();
    }

    void detach() {
        if (screen == this) screen = null;
    }

    void result(int result, Intent data) {
        chosenText = result == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (chosenText == null) textFor = null;
        else addChosenText();
    }

    String contentsLabel(Loaded l) {
        return l.heard != null && l.folderText == null ? activity.getString(R.string.add_text)
                : l.added ? activity.getString(R.string.remove_text) : null;
    }

    /** Adds the text to a book that has none, or takes the added one away. */
    void changeText(Loaded l) {
        if (outside.loaded() != l) return;
        if (l.heard != null) {
            textFor = l.key;
            chosenText = null;
            outside.chooseText(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"));
            return;
        }
        new AlertDialog.Builder(activity).setMessage(R.string.remove_text_question)
                .setPositiveButton(R.string.yes, (d, w) -> {
                    if (outside.loaded() == l) removeText(l);
                })
                .setNegativeButton(R.string.no, null).show();
    }

    /** See {@link TextRemoval}; the screen may be another one, or none, by the time the folder has answered. */
    private void removeText(Loaded l) {
        Context app = activity.getApplicationContext();
        TextRemoval.start(new TextRemoval.Book() {
            @Override public boolean begin() { return l.documents.removing(); }
            @Override public void end() { l.documents.removed(); }
            @Override public boolean remove() { return AddedText.textCopy(app, l.key, l.documents).remove(); }

            @Override public void forget() {
                l.documents.own(null);   // the folder has not the text the book was read with any more
                BookPlaces.textChosen(prefs, l.key);
                l.leaveText(l.documents, app.getFilesDir(), app.getNoBackupFilesDir(), opening);
                AddedText.removeMap(app, l.key);
            }

            @Override public void outdate() {
                l.outdated = true;
                outdateKept(l.key);
                if (open()) screen.outside.loaded().outdated = true;
            }

            @Override public boolean open() {
                Loaded loaded = screen == null ? null : screen.outside.loaded();
                return loaded != null && loaded.key.equals(l.key);
            }

            @Override public void stop() { screen.outside.stopSearchAndRecognition(); }

            @Override public boolean shown() { return open() && screen.outside.requestedAccess().equals(screen.outside.loaded().access); }

            @Override public void reopen() { screen.outside.open(Uri.parse(screen.outside.loaded().access)); }

            @Override public void failed() { Toast.makeText(app, R.string.remove_text_failed, Toast.LENGTH_LONG).show(); }
        }, task -> queue.accept(l.access, task), main);
    }

    /** Called again whenever a book has opened or failed to: the text may have been chosen before its book was there. */
    void addChosenText() {
        if (chosenText == null) return;
        Loaded l = outside.loaded();
        if (ADDING.contains(textFor)) {   // its end calls this again
            if (l != null && l.key.equals(textFor) && !outside.loadingBook()) outside.showStatus(activity.getString(R.string.add_checking));
            return;
        }
        PendingText.Step step = PendingText.step(textFor, l == null ? null : l.key, outside.loadingBook(),
                l != null && l.outdated, l != null && l.heard != null && l.folderText == null, l != null && l.added);
        if (step == PendingText.Step.WAIT) return;
        if (step == PendingText.Step.ADD) {
            addText(l, chosenText);
            return;
        }
        forgetText();
        if (step == PendingText.Step.LOST) {
            new AlertDialog.Builder(activity).setMessage(R.string.add_lost).setPositiveButton(android.R.string.ok, null).show();
        }
    }

    private void forgetText() {
        textFor = null;
        chosenText = null;
    }

    private void addText(Loaded l, Uri text) {
        ADDING.add(l.key);
        AddedText.begin(activity, l.key);
        outside.showStatus(activity.getString(R.string.add_checking));
        queue.accept(l.access, () -> {
            String error = null;
            try {
                AddedText.add(activity.getApplicationContext(), l.key, l.heard, text, () -> BookPlaces.textChosen(prefs, l.key));
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "add text: " + Trace.of(e));
                error = e instanceof AddedText.Refused ? e.getMessage() : activity.getString(R.string.add_failed);
            }
            String failed = error;
            main.execute(() -> {
                ADDING.remove(l.key);
                if (failed == null) outdateKept(l.key);   // the next screen reads the book again
                if (screen != null) screen.textAdded(l, text, failed);
            });
        });
    }

    private void outdateKept(String key) {
        Loaded l = kept.get();
        if (l != null && l.key.equals(key)) l.outdated = true;
    }

    /** @param failed what to tell the reader; null if the book has the text now */
    private void textAdded(Loaded l, Uri text, String failed) {
        if (text.equals(chosenText) && l.key.equals(textFor)) forgetText();
        Loaded loaded = outside.loaded();
        boolean same = loaded != null && loaded.key.equals(l.key), shown = same && outside.requestedAccess().equals(l.access);
        if (same && failed == null) loaded.outdated = true;   // it may have been read again meanwhile, still without the text
        if (shown) outside.showStatus("");
        if (shown && failed == null) outside.open(Uri.parse(l.access));
        if (failed != null) {
            new AlertDialog.Builder(activity).setTitle(shown ? null : l.title).setMessage(failed)
                    .setPositiveButton(android.R.string.ok, null).show();
        }
        addChosenText();   // another text may have been chosen for this book meanwhile
    }
}
