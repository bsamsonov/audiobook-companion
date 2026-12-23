package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.List;
import java.util.Set;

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

    interface Screen {
        /** Whether the place may change now. */
        boolean ready();
        void taken(BookPlaces.Place place);
        void ask(BookPlaces.Place folder, long written, BookPlaces.Place phone, Runnable take, Runnable keep);
        /** The file of the place was deleted: the book is at its beginning. */
        void forgotten();
        /** The names of the files in the folder of the book on the screen, whenever they were read. */
        void listed(Set<String> names);
    }

    private record Book(String key, List<String> names, FolderCopy.Folder folder) {}

    private static PlaceKeeper instance;

    static PlaceKeeper get(Context c) {
        if (instance == null) instance = new PlaceKeeper(c.getApplicationContext());
        return instance;
    }

    private final ReadAlongPlayer player;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final KeyedSerial worker = new KeyedSerial("book-place");
    private final Runnable whilePlaying = this::whilePlaying, paused = this::paused;
    private final File noBackup;
    private String phone;
    private Book book;
    private Screen screen;
    private boolean playing;
    private int file;

    private PlaceKeeper(Context app) {
        player = ReadAlongPlayer.get(app);
        noBackup = app.getNoBackupFilesDir();
        prefs = app.getSharedPreferences(ReadAlongPlayer.PREFS, Context.MODE_PRIVATE);
        player.addListener(this::changed);
    }

    /** Before the player gets the book: it starts at the place of the folder then. {@code look} is null if it was not read just now. */
    void open(String key, List<String> names, FolderCopy.Folder folder, FolderPlace.Look look) {
        Book opened = new Book(key, List.copyOf(names), folder);
        if (book != null && !book.key.equals(key)) publish(book);
        main.removeCallbacks(paused);
        book = opened;
        if (look == null || key.equals(player.key())) return;
        switch (choose(opened, look)) {
            case TAKE -> take(opened, look.found().copy());
            case FORGET -> forget(opened);
            default -> {}
        }
    }

    void show(Screen screen) {
        this.screen = screen;
        check();
    }

    void hide(Screen screen) {
        if (this.screen != screen) return;   // the next screen is there already
        this.screen = null;
        main.removeCallbacks(paused);
        publish(book);
    }

    /** The book may have been listened to elsewhere while it was open here. */
    void check() {
        Book b = book;
        if (b == null || screen == null) return;
        int jumps = player.jumps();
        worker.execute(b.key, () -> {
            FolderPlace.Look look;
            try {
                look = FolderPlace.look(b.folder, BookPlaces.shared(prefs, b.key));
            } catch (IOException e) {
                Log.w(TAG, "place in the folder: " + Trace.of(e));
                return;
            }
            main.post(() -> {
                if (player.jumps() == jumps) check(b, look);
                listed(b, look);
            });
        });
    }

    private void check(Book b, FolderPlace.Look look) {
        if (b != book || !b.key.equals(player.key()) || player.wanted()
                || screen == null || !screen.ready() || look.found().foreign()) return;
        player.save();
        FolderPlace.Copy copy = look.found().copy();
        switch (choose(b, look)) {
            case FORGET -> forget(b);
            case WRITE -> publish(b);
            case TAKE -> take(b, copy);
            case ASK -> screen.ask(copy.in(b.names), copy.time(), BookPlaces.read(prefs, b.key, b.names),
                    () -> { if (b == book) take(b, copy); },
                    () -> {
                        BookPlaces.keep(prefs, b.key, copy);
                        publish(b);
                    });
            default -> { if (copy != null) BookPlaces.met(prefs, b.key, phoneOrNull()); }
        }
    }

    private void listed(Book b, FolderPlace.Look look) {
        if (b == book && b.key.equals(player.key()) && screen != null && screen.ready()) screen.listed(look.listed());
    }

    private FolderPlace.Choice choose(Book b, FolderPlace.Look look) {
        return FolderPlace.choose(BookPlaces.local(prefs, b.key, b.names), look, phoneOrNull(), b.names);
    }

    private void forget(Book b) {
        BookPlaces.Place place = BookPlaces.read(prefs, b.key, b.names);
        Log.d(TAG, "the place was deleted from the folder: file " + place.file() + ", " + place.ms() + " ms forgotten");
        BookPlaces.forget(prefs, b.key, b.names);
        if (FolderPlace.same(place, new BookPlaces.Place(0, 0))) return;
        if (b.key.equals(player.key())) player.moveTo(0, 0);
        if (screen != null) screen.forgotten();
    }

    private void take(Book b, FolderPlace.Copy copy) {
        BookPlaces.Place place = copy.in(b.names);
        boolean same = FolderPlace.same(place, BookPlaces.read(prefs, b.key, b.names));
        // The beginning too: from here on it is found by the name of its file
        if (!same || BookPlaces.startsAnew(prefs, b.key)) BookPlaces.save(prefs, b.key, place.file(), place.ms(), b.names);
        BookPlaces.share(prefs, b.key, copy, b.names);
        BookPlaces.met(prefs, b.key, phoneOrNull());
        if (same) return;
        Log.d(TAG, "place from the folder: file " + place.file() + ", " + place.ms() + " ms");
        if (b.key.equals(player.key())) player.moveTo(place.file(), place.ms());
        if (screen != null) screen.taken(place);
    }

    private void changed() {
        boolean here = book != null && book.key.equals(player.key());
        boolean now = here && player.playing();
        if (now && !playing) {
            main.removeCallbacks(paused);
            main.postDelayed(whilePlaying, WHILE_PLAYING_MS);
        } else if (!now && playing) {
            main.removeCallbacks(whilePlaying);
            // Behind a dark screen the app may be frozen soon after the pause
            if (here) main.postDelayed(paused, screen == null ? 0 : PAUSED_MS);
        } else if (now && file != player.file()) {
            publish(book);
        }
        playing = now;
        file = player.file();
    }

    private void paused() { publish(book); }

    private void whilePlaying() {
        publish(book);
        main.postDelayed(whilePlaying, WHILE_PLAYING_MS);
    }

    private String phoneOrNull() {
        try { return phone(); }
        catch (IOException e) {
            Log.w(TAG, "number of the phone: " + Trace.of(e));
            return null;
        }
    }

    /** Outside the backup: a phone restored from it is another one. A few bytes, read once. */
    private synchronized String phone() throws IOException {
        if (phone == null) {
            File file = new File(noBackup, "phone");
            String saved = file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
            if (!saved.matches("[0-9a-f]{16}")) {
                saved = String.format("%016x", new SecureRandom().nextLong());
                Files.write(file.toPath(), saved.getBytes(StandardCharsets.UTF_8));
            }
            phone = saved;
        }
        return phone;
    }

    private void publish(Book b) {
        if (b == null) return;
        if (b.key.equals(player.key())) player.save();
        worker.execute(b.key, () -> {
            try {
                FolderPlace.Look look = FolderPlace.look(b.folder, BookPlaces.shared(prefs, b.key));
                main.post(() -> listed(b, look));
                FolderPlace.Found found = look.found();
                if (found.foreign()) return;
                FolderPlace.Local local = BookPlaces.local(prefs, b.key, b.names);
                // A place of another phone waits for the reader, a deleted one is forgotten when the book is on the screen
                if (FolderPlace.choose(local, look, phone(), b.names) != FolderPlace.Choice.WRITE || !b.folder.writable()) return;
                int file = local.place().file();
                FolderPlace.Copy copy = new FolderPlace.Copy(FolderPlace.next(local.seen(), phone()),
                        System.currentTimeMillis(), file, b.names.size(), local.place().ms(), b.names.get(file));
                BookPlaces.writing(prefs, b.key, copy);
                FolderPlace.write(b.folder, found, copy);
                BookPlaces.share(prefs, b.key, copy, b.names);
                BookPlaces.met(prefs, b.key, phone());
            } catch (IOException e) {
                Log.w(TAG, "cannot keep the place in the folder: " + Trace.of(e));
            }
        });
    }
}
