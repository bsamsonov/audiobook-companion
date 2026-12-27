package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadfolder.AloudPlace;
import io.github.bsamsonov.listenreadfolder.AloudText;
import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.Phone;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * Carries the place of the open book without audio between the phone and the file beside the book, as {@link PlaceKeeper} does
 * for a book with audio. Main thread only, the folder itself is read and written by a worker.
 */
final class AloudKeeper {
    private static final String TAG = "AudiobookCompanion";
    /** Several moves one after another are written once. */
    private static final long MOVED_MS = 5000, WHILE_READING_MS = 5 * 60_000;

    interface Screen {
        /** Whether the place may change now. */
        boolean ready();
        void taken(int percent);
        /** The file of the place was deleted: the book is at its beginning. */
        void forgotten();
        /** The file of the book is another one now. */
        void replaced();
    }

    private record Open(String key, String document, AloudBook book, AloudProgress progress) {}

    private static AloudKeeper instance;

    static AloudKeeper get(Context c) {
        if (instance == null) instance = new AloudKeeper(c.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final KeyedSerial worker = new KeyedSerial("aloud-place");
    private final Runnable moved = this::publish;
    private Open open;
    private Screen screen;
    /** The voice reads: the place changes with every sentence. */
    private boolean sounding;
    private int moves;
    /** What was found in the folder while a word card was open. */
    private Runnable skipped;

    private AloudKeeper(Context app) {
        this.app = app;
        prefs = AloudShelf.prefs(app);
    }

    /** {@link AloudProgress#met} of a book that is not open yet; to be asked before its folder is read. */
    String met(String key) {
        try { return AloudProgress.met(prefs, key, Phone.of(app.getNoBackupFilesDir()).number()); }
        catch (IOException e) { return null; }   // then the place is not kept either
    }

    /** @param met what {@link AloudProgress#met} was before the folder of the book was read */
    void open(String access, String key, AloudBook book, String met) throws IOException {
        if (open != null && open.key.equals(key) && open.book == book) return;   // the screen was built anew
        leave();
        open = new Open(key, BookDocuments.documentId(Uri.parse(access)), book,
                new AloudProgress(prefs, key, book.text(), Phone.of(app.getNoBackupFilesDir()).number()));
        if (book.look() == null) return;
        if (!Objects.equals(met, open.progress.met())) {   // the place was written meanwhile, and the book may have been read with the one before
            check();
            return;
        }
        if (open.progress.look(book.look().found(), book.file() != null) == AloudPlace.Choice.WRITE) publish();
    }

    /** Another book comes to the screen. */
    void leave() {
        publish();
        open = null;
        skipped = null;
    }

    /** Null if no book is open or it has no text. */
    Position place() { return open == null ? null : open.progress.place(); }

    void move(Position to) {
        if (open == null || !open.progress.move(to, System.currentTimeMillis())) return;
        moves++;
        if (!sounding) publishSoon();
    }

    private void publishSoon() {
        main.removeCallbacks(moved);
        // Behind a dark screen the app may be frozen soon after the pause
        main.postDelayed(moved, screen == null ? 0 : MOVED_MS);
    }

    /** The voice begins the sentence {start, end} of this text; it may be a book that has gone from the screen. */
    void heard(AloudText text, int start, int end) {
        Position now = place();
        if (now == null || open.book.text() != text) return;
        int to = AloudProgress.heard(start, end, text.place(now));
        if (to >= 0) move(text.position(to));
    }

    /** Whether the voice reads. */
    void sounding(boolean on) {
        if (on == sounding) return;
        sounding = on;
        main.removeCallbacks(moved);
        if (on) main.postDelayed(moved, WHILE_READING_MS);
        else publishSoon();
    }

    void show(Screen screen) {
        this.screen = screen;
        check();
    }

    void hide(Screen screen) {
        if (this.screen != screen) return;   // the next screen is there already
        this.screen = null;
        publish();
    }

    /** The book may have been read elsewhere while it was open here. */
    void check() {
        Open o = open;
        if (o == null || screen == null || o.book.folder() == null) return;
        skipped = null;
        int before = moves;
        worker.execute(o.key, () -> {
            List<FolderCopy.Document> files;
            AloudBook.Look look;
            try {
                files = o.book.folder().list();
                look = AloudBook.look(o.book.folder(), files, o.book.name());
            } catch (IOException e) {
                Log.w(TAG, "place beside the book: " + Trace.of(e));
                return;
            }
            main.post(() -> {
                Runnable found = () -> { if (moves == before) check(o, files, look); };
                if (screen != null && !screen.ready()) skipped = found;
                else found.run();
            });
        });
    }

    /** The word card is closed. */
    void ready() {
        Runnable now = skipped;
        skipped = null;
        if (now != null) now.run();
    }

    private void check(Open o, List<FolderCopy.Document> files, AloudBook.Look look) {
        if (o != open || screen == null || !screen.ready() || sounding) return;
        BookDocuments.Document file = AloudBook.file(files, o.document);
        Position before = o.progress.place();
        AloudPlace.Choice choice = o.progress.look(look.found(), file != null);
        if (choice == AloudPlace.Choice.WRITE) publish();
        boolean same = before == null || before.equals(o.progress.place());
        if (choice == AloudPlace.Choice.TAKE && !same) screen.taken(o.progress.local().percent());
        if (choice == AloudPlace.Choice.FORGET && !same) screen.forgotten();
        if (file != null && o.book.file() != null && (file.size() != o.book.file().size() || file.modified() != o.book.file().modified())) screen.replaced();
    }

    /** A place of another phone is taken, a deleted one forgotten only when the book is on the screen: here the choice may be to write or nothing. */
    private void publish() {
        main.removeCallbacks(moved);
        if (sounding) main.postDelayed(moved, WHILE_READING_MS);
        Open o = open;
        if (o == null || o.book.folder() == null) return;
        AloudPlace local = o.progress.local();
        String met = o.progress.met();
        boolean read = o.progress.read();
        if (local == null || local.stamp().equals(met)) return;
        worker.execute(o.key, () -> {
            FolderCopy.Folder folder = o.book.folder();
            try {
                List<FolderCopy.Document> files = folder.list();
                AloudBook.Look look = AloudBook.look(folder, files, o.book.name());
                boolean listed = AloudBook.file(files, o.document) != null;
                if (AloudPlace.choose(local, met, look.found(), listed, read) != AloudPlace.Choice.WRITE || !folder.writable()) return;
                AloudBook.write(folder, look, o.book.name(), local);
                main.post(() -> o.progress.written(local));
            } catch (IOException e) {
                Log.w(TAG, "cannot keep the place beside the book: " + Trace.of(e));
            }
        });
    }
}
