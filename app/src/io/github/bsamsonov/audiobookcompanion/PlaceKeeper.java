package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.FolderPlace;
import io.github.bsamsonov.listenreadfolder.Phone;
import io.github.bsamsonov.listenreadfolder.PlayedSince;
import io.github.bsamsonov.listenreadfolder.SavedPlaces;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Carries the place of the open book between the preferences and its folder (see {@link FolderPlace}). The preferences are the
 * place of this phone, saved every few seconds; the folder gets it at a pause, at the next file, when the screen goes away and
 * once in a while. Main thread only, the folder itself is read and written by a worker.
 */
final class PlaceKeeper {
    private static final String TAG = "AudiobookCompanion";
    private static final long WHILE_PLAYING_MS = 5 * 60_000;
    /** With the screen on a pause is often for a word only. */
    private static final long PAUSED_MS = 5000;

    /** The voice whose place is kept. */
    interface Voice extends BookVoice {
        /** Playing, or about to when it can. */
        boolean wanted();
        /** Counts the jumps: one that came meanwhile makes what was found in the folder old. */
        int jumps();
        /** To a place that is saved already. */
        void moveTo(int file, long ms);
        /** The place goes to the preferences now. */
        void save();
    }

    interface Screen {
        /** Whether the place may change now. */
        boolean ready();
        void taken(BookPlaces.Place place);
        /** The file of the place was deleted: the book is at its beginning. */
        void forgotten();
        /** The files in the folder of the book on the screen, whenever they were read. */
        void listed(List<FolderCopy.Document> files, long asked);
    }

    interface Outside {
        /** Runs the tasks of one book one after another, not on this thread. */
        void queue(String key, Runnable task);
        /** Runs the task on this thread after so much time; 0: as soon as it is free. From any thread. */
        void later(Runnable task, long ms);
        /** The task is not to be run if it still waits. */
        void cancel(Runnable task);
        void note(String what);
        void failed(String what, Exception e);
    }

    private static final class Android implements Outside {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final KeyedSerial worker = new KeyedSerial("book-place");

        @Override public void queue(String key, Runnable task) { worker.execute(key, task); }
        @Override public void later(Runnable task, long ms) { main.postDelayed(task, ms); }
        @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
        @Override public void note(String what) { Log.d(TAG, what); }
        @Override public void failed(String what, Exception e) { Log.w(TAG, what + ": " + Trace.of(e)); }
    }

    private record Book(String key, List<String> names, FolderCopy.Folder folder) {}

    private static PlaceKeeper instance;

    static PlaceKeeper get(Context c, Voice voice) {
        if (instance == null) {
            Context app = c.getApplicationContext();
            instance = new PlaceKeeper(voice, app.getSharedPreferences(SavedPlaces.PREFS, Context.MODE_PRIVATE),
                    Phone.of(app.getNoBackupFilesDir()), new Android());
        }
        return instance;
    }

    private final Voice player;
    private final SharedPreferences prefs;
    private final Outside outside;
    private final Runnable whilePlaying = this::whilePlaying, paused = this::paused;
    private final Phone phone;
    private Book book;
    private Screen screen;
    private boolean playing;
    /** Only a phone that has played the book since the last writing may write over the place of another one. */
    private final PlayedSince listened = new PlayedSince();
    private int file;
    /** What was found in the folder while the screen could not take it: a word card was open. */
    private Runnable skipped;

    PlaceKeeper(Voice player, SharedPreferences prefs, Phone phone, Outside outside) {
        this.player = player;
        this.prefs = prefs;
        this.phone = phone;
        this.outside = outside;
        player.addListener(this::changed);
    }

    /** Before the player gets the book: it starts at the place of the folder then. {@code look} is null if it was not read just now. */
    void open(String key, List<String> names, FolderCopy.Folder folder, FolderPlace.Look look) {
        Book opened = new Book(key, List.copyOf(names), folder);
        if (book != null && !book.key.equals(key)) {
            publish(book);
            // The player still tells of the book that goes away
            outside.cancel(whilePlaying);
            playing = false;
            listened.reset();
        }
        outside.cancel(paused);
        book = opened;
        if (look == null || key.equals(player.key())) return;
        switch (choose(opened, look)) {
            case TAKE -> take(opened, look.found().copy());
            case FORGET -> forget(opened);
            default -> {}
        }
    }

    /** A book without audio comes to the screen, and the player is going to be emptied. */
    void leave() {
        if (book == null) return;
        publish(book);
        outside.cancel(whilePlaying);
        outside.cancel(paused);
        playing = false;
        listened.reset();
        skipped = null;
        book = null;
    }

    void show(Screen screen) {
        this.screen = screen;
        check();
    }

    void hide(Screen screen) {
        if (this.screen != screen) return;   // the next screen is there already
        this.screen = null;
        outside.cancel(paused);
        publish(book);
    }

    /** The book may have been listened to elsewhere while it was open here. */
    void check() {
        Book b = book;
        if (b == null || screen == null) return;
        skipped = null;
        int jumps = player.jumps();
        outside.queue(b.key, () -> {
            List<FolderCopy.Document> files;
            FolderPlace.Look look;
            long asked = System.nanoTime();
            try {
                Map<String, Long> shared = BookPlaces.shared(prefs, b.key);
                files = b.folder.list();
                look = FolderPlace.look(b.folder, files, shared);
            } catch (IOException e) {
                outside.failed("place in the folder", e);
                return;
            }
            outside.later(() -> {
                Runnable found = () -> { if (player.jumps() == jumps) check(b, look); };
                if (screen != null && !screen.ready()) {
                    skipped = () -> {
                        found.run();
                        listed(b, files, asked);
                    };
                    return;
                }
                found.run();
                listed(b, files, asked);
            }, 0);
        });
    }

    /** The word card is closed: before the voice goes on, the place found while it was open is taken. */
    void ready() {
        Runnable now = skipped;
        skipped = null;
        if (now != null) now.run();
    }

    private void check(Book b, FolderPlace.Look look) {
        if (b != book || !b.key.equals(player.key()) || player.wanted()
                || screen == null || !screen.ready() || look.found().foreign()) return;
        player.save();
        switch (choose(b, look)) {
            case FORGET -> forget(b);
            case WRITE -> publish(b);
            case TAKE -> take(b, look.found().copy());
            default -> {}
        }
    }

    private void listed(Book b, List<FolderCopy.Document> files, long asked) {
        if (b == book && b.key.equals(player.key()) && screen != null && screen.ready()) screen.listed(files, asked);
    }

    private FolderPlace.Choice choose(Book b, FolderPlace.Look look) {
        return FolderPlace.choose(BookPlaces.local(prefs, b.key, b.names), look, phoneOrNull(), listened.since(player.file(), player.ms()), b.names);
    }

    private void forget(Book b) {
        BookPlaces.Place place = BookPlaces.read(prefs, b.key, b.names);
        outside.note("the place was deleted from the folder: file " + place.file() + ", " + place.ms() + " ms forgotten");
        BookPlaces.forget(prefs, b.key, b.names);
        if (FolderPlace.same(place, new BookPlaces.Place(0, 0))) return;
        listened.reset();
        if (b.key.equals(player.key())) player.moveTo(0, 0);
        if (screen != null) screen.forgotten();
    }

    private void take(Book b, FolderPlace.Copy copy) {
        BookPlaces.Place place = copy.in(b.names);
        boolean same = FolderPlace.same(place, BookPlaces.read(prefs, b.key, b.names));
        // The beginning too: from here on it is found by the name of its file
        if (!same || BookPlaces.startsAnew(prefs, b.key)) BookPlaces.save(prefs, b.key, place.file(), place.ms(), b.names);
        BookPlaces.share(prefs, b.key, copy, b.names, phoneOrNull());
        if (same) return;
        outside.note("place from the folder: file " + place.file() + ", " + place.ms() + " ms");
        listened.reset();
        if (b.key.equals(player.key())) player.moveTo(place.file(), place.ms());
        if (screen != null) screen.taken(place);
    }

    private void changed() {
        boolean here = book != null && book.key.equals(player.key());
        boolean now = here && player.playing();
        if (now && !playing) {
            outside.cancel(paused);
            outside.later(whilePlaying, WHILE_PLAYING_MS);
            listened.started(player.file(), player.ms());
        } else if (!now && playing) {
            outside.cancel(whilePlaying);
            listened.stopped(player.file(), player.ms());
            // Behind a dark screen the app may be frozen soon after the pause
            if (here) outside.later(paused, screen == null ? 0 : PAUSED_MS);
        } else if (now && file != player.file()) {
            publish(book);
        }
        playing = now;
        file = player.file();
    }

    private void paused() { publish(book); }

    private void whilePlaying() {
        publish(book);
        outside.later(whilePlaying, WHILE_PLAYING_MS);
    }

    private String phoneOrNull() {
        try { return phone.number(); }
        catch (IOException e) {
            outside.failed("number of the phone", e);
            return null;
        }
    }

    private void publish(Book b) {
        if (b == null) return;
        if (b.key.equals(player.key())) player.save();
        boolean heard = b.key.equals(player.key()) && listened.since(player.file(), player.ms());
        int mark = listened.mark();
        outside.queue(b.key, () -> {
            try {
                Map<String, Long> shared = BookPlaces.shared(prefs, b.key);
                long asked = System.nanoTime();
                List<FolderCopy.Document> files = b.folder.list();
                outside.later(() -> listed(b, files, asked), 0);
                FolderPlace.Look look = FolderPlace.look(b.folder, files, shared);
                FolderPlace.Found found = look.found();
                if (found.foreign()) return;
                FolderPlace.Local local = BookPlaces.local(prefs, b.key, b.names);
                // A place of another phone is taken, a deleted one forgotten when the book is on the screen
                if (FolderPlace.choose(local, look, phone.number(), heard, b.names) != FolderPlace.Choice.WRITE || !b.folder.writable()) return;
                FolderPlace.Copy copy = FolderPlace.Copy.of(phone.number(), System.currentTimeMillis(), local.place(), b.names);
                FolderPlace.write(b.folder, found, copy);
                BookPlaces.share(prefs, b.key, copy, b.names, phone.number());
            } catch (IOException e) {
                outside.failed("cannot keep the place in the folder", e);
            } finally {
                outside.later(() -> listened.written(mark), 0);
            }
        });
    }
}
