package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderInsides;

import android.content.SharedPreferences;

import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.FolderPlace;
import io.github.bsamsonov.listenreadfolder.LibraryCatalog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/**
 * Two phones with one book in a synchronised folder: each has its own preferences, the file of the place is one.
 * Needs android.jar for the interface of the preferences.
 */
final class TwoPhonesAndroidTest {
    private static final String KEY = "book", A = "00000000000000a1", B = "00000000000000b2";
    private static final List<String> NAMES = List.of("01.mp3", "02.mp3", "03.mp3");
    private static final List<String> RENAMED = List.of("one.mp3", "two.mp3", "three.mp3");

    /** In memory; an editor changes everything at once. */
    private static final class Prefs implements SharedPreferences {
        final Map<String, Object> values = new HashMap<>();

        @Override public Map<String, ?> getAll() { return new HashMap<>(values); }
        @Override public String getString(String key, String def) { return (String) values.getOrDefault(key, def); }
        @Override public int getInt(String key, int def) { return (Integer) values.getOrDefault(key, def); }
        @Override public long getLong(String key, long def) { return (Long) values.getOrDefault(key, def); }
        @Override public boolean contains(String key) { return values.containsKey(key); }
        @Override public Set<String> getStringSet(String key, Set<String> def) { throw new AssertionError(); }
        @Override public float getFloat(String key, float def) { throw new AssertionError(); }
        @Override public boolean getBoolean(String key, boolean def) { throw new AssertionError(); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}

        @Override public Editor edit() {
            Map<String, Object> changes = new LinkedHashMap<>();   // null: removed
            return new Editor() {
                private Editor change(String key, Object value) {
                    changes.put(key, value);
                    return this;
                }
                @Override public Editor putString(String key, String value) { return change(key, value); }
                @Override public Editor putInt(String key, int value) { return change(key, value); }
                @Override public Editor putLong(String key, long value) { return change(key, value); }
                @Override public Editor remove(String key) { return change(key, null); }
                @Override public Editor putStringSet(String key, Set<String> value) { throw new AssertionError(); }
                @Override public Editor putFloat(String key, float value) { throw new AssertionError(); }
                @Override public Editor putBoolean(String key, boolean value) { throw new AssertionError(); }
                @Override public Editor clear() { throw new AssertionError(); }
                @Override public boolean commit() {
                    apply();
                    return true;
                }
                @Override public void apply() {
                    changes.forEach((key, value) -> {
                        if (value == null) values.remove(key);
                        else values.put(key, value);
                    });
                }
            };
        }
    }

    private static final class Folder implements FolderCopy.Folder {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        boolean writable = true;

        Folder() { for (String name : NAMES) files.put(name, new byte[1]); }


        @Override public List<FolderCopy.Document> list() {
            List<FolderCopy.Document> all = new ArrayList<>();
            for (String name : files.keySet()) all.add(FolderInsides.document(name, name));
            return all;
        }
        @Override public byte[] read(String id) { return files.get(id); }
        @Override public String create(String name, String mime) {
            files.put(name, new byte[0]);
            return name;
        }
        @Override public void write(String id, byte[] bytes) { files.put(id, bytes); }
        @Override public String rename(String id, String name) { throw new AssertionError(); }
        @Override public void delete(String id) { files.remove(id); }
        @Override public boolean writable() { return writable; }

        FolderPlace.Copy place() throws IOException { return FolderInsides.read(this).copy(); }
    }

    /** Where the end of the app cuts a writing of the place. */
    private enum Cut { NONE, BEFORE_FILE, HALF_FILE, AFTER_FILE }

    /**
     * The order of calls is that of the app: publish, check, take and open as in PlaceKeeper (the worker and the screen run
     * at once here), open as ReadAlongActivity calls it: read the folder, PlaceKeeper.open, ReadAlongPlayer.load, check.
     */
    private static final class Phone {
        final Prefs prefs = new Prefs();
        final String id;
        final Folder folder;
        List<String> names = NAMES;
        int file;
        long ms, clock;
        /** Played since the last writing. */
        boolean heard;

        Phone(String id, Folder folder, long clock) {
            this.id = id;
            this.folder = folder;
            this.clock = clock;
        }

        void open() throws IOException {
            heard = false;
            FolderPlace.Look found = FolderPlace.look(folder, BookPlaces.shared(prefs, KEY));
            switch (choose(found, false)) {
                case TAKE -> take(found.found().copy());
                case FORGET -> forget();
                default -> {}
            }
            BookPlaces.Place place = place();
            file = place.file();
            ms = place.ms();
            check();
        }

        void check() throws IOException {
            FolderPlace.Look look = FolderPlace.look(folder, BookPlaces.shared(prefs, KEY));
            if (look.found().foreign()) return;
            save();
            switch (choose(look, heard)) {
                case FORGET -> forget();
                case WRITE -> publish(Cut.NONE);
                case TAKE -> take(look.found().copy());
                default -> {}
            }
        }

        void take(FolderPlace.Copy copy) {
            BookPlaces.Place place = copy.in(names);
            boolean same = FolderPlace.same(place, place());
            if (!same || BookPlaces.startsAnew(prefs, KEY)) BookPlaces.save(prefs, KEY, place.file(), place.ms(), names);
            BookPlaces.share(prefs, KEY, copy, names, id);
            if (same) return;
            file = place.file();
            ms = place.ms();
        }

        private void forget() {
            BookPlaces.forget(prefs, KEY, names);
            file = 0;
            ms = 0;
        }

        /** Listens up to this place and pauses. */
        void listen(int file, long ms) throws IOException {
            play(file, ms);
            publish(Cut.NONE);
        }

        void play(int file, long ms) {
            this.file = file;
            this.ms = ms;
            heard = true;
        }

        void publish(Cut cut) throws IOException {
            save();
            boolean played = heard;
            heard = false;
            FolderPlace.Look look = FolderPlace.look(folder, BookPlaces.shared(prefs, KEY));
            FolderPlace.Found found = look.found();
            if (found.foreign() || choose(look, played) != FolderPlace.Choice.WRITE || !folder.writable()) return;
            FolderPlace.Copy copy = FolderPlace.Copy.of(id, ++clock, BookPlaces.local(prefs, KEY, names).place(), names);
            if (cut == Cut.BEFORE_FILE) return;
            FolderPlace.write(folder, found, copy);
            if (cut == Cut.HALF_FILE) folder.files.put(FolderInsides.PLACE_NAME, Arrays.copyOf(FolderInsides.bytes(copy), FolderInsides.bytes(copy).length - 3));
            if (cut != Cut.NONE) return;
            BookPlaces.share(prefs, KEY, copy, names, id);
        }

        BookPlaces.Place place() { return BookPlaces.read(prefs, KEY, names); }

        private void save() { BookPlaces.save(prefs, KEY, file, ms, names); }

        private FolderPlace.Choice choose(FolderPlace.Look look, boolean heard) {
            return FolderPlace.choose(BookPlaces.local(prefs, KEY, names), look, id, heard, names);
        }
    }

    private static void at(Phone phone, int file, long ms) {
        eq(new BookPlaces.Place(file, ms), phone.place());
        eq(file + ":" + ms, phone.file + ":" + phone.ms);
    }

    private static void folderAt(Folder folder, int file, long ms) throws IOException {
        FolderPlace.Copy copy = folder.place();
        eq(file + ":" + ms, copy == null ? "none" : copy.file() + ":" + copy.ms());
    }

    /** The two have the same place, written by the first. The clock of the first is far ahead: it must not matter. */
    private static final class Pair {
        final Folder folder = new Folder();
        final Phone a = new Phone(A, folder, 1_900_000_000_000L), b = new Phone(B, folder, 1_000_000_000_000L);

        Pair() throws IOException {
            a.open();
            a.listen(1, 100_000);
            b.open();
            at(b, 1, 100_000);
        }
    }

    private static void oneAfterAnother() throws IOException {
        Folder folder = new Folder();
        Phone a = new Phone(A, folder, 2000), b = new Phone(B, folder, 1000);
        // Both have only opened the book: that is not a place to share
        a.open();
        b.open();
        eq(null, folder.place());
        a.listen(1, 100_000);
        folderAt(folder, 1, 100_000);
        b.check();
        at(b, 1, 100_000);
        b.listen(2, 5000);
        a.check();
        at(a, 2, 5000);
        a.listen(2, 60_000);
        b.open();
        at(b, 2, 60_000);
        folderAt(folder, 2, 60_000);
        // The same time in another file is another place
        b.listen(0, 60_000);
        folderAt(folder, 0, 60_000);
    }

    private static void bothListened() throws IOException {
        // The last one who listened writes, also without having looked into the folder first; the other one follows
        Pair p = new Pair();
        p.a.listen(1, 500_000);
        p.b.listen(2, 7000);
        folderAt(p.folder, 2, 7000);
        p.b.check();
        at(p.b, 2, 7000);
        p.a.check();
        at(p.a, 2, 7000);

        // The folder could not be written here, and the other phone has listened since: its place is taken
        p = new Pair();
        p.a.play(1, 500_000);
        p.a.publish(Cut.BEFORE_FILE);
        p.b.listen(2, 7000);
        p.a.open();
        at(p.a, 2, 7000);
        p.a.publish(Cut.NONE);
        folderAt(p.folder, 2, 7000);

        // The file comes while the book is played here
        p = new Pair();
        p.a.play(1, 500_000);
        p.b.listen(2, 7000);
        p.a.check();
        at(p.a, 1, 500_000);
        folderAt(p.folder, 1, 500_000);

        // The screen goes away before the place of the other phone was looked at: it is not written over, also after a jump
        p = new Pair();
        p.b.listen(2, 7000);
        p.a.ms = 300_000;
        p.a.publish(Cut.NONE);
        folderAt(p.folder, 2, 7000);
        p.a.check();
        at(p.a, 2, 7000);

        // Closed at once while it was played, some minutes after the last writing: the place of the phone holds
        p = new Pair();
        p.a.play(1, 250_000);
        p.a.save();
        p.a.open();
        at(p.a, 1, 250_000);
        folderAt(p.folder, 1, 250_000);
    }

    private static void files() throws IOException {
        // An earlier copy of the file comes back: its writer knows better
        Pair p = new Pair();
        byte[] old = p.folder.files.get(FolderInsides.PLACE_NAME);
        p.a.listen(1, 500_000);
        p.folder.files.put(FolderInsides.PLACE_NAME, old);
        p.a.check();
        at(p.a, 1, 500_000);
        folderAt(p.folder, 1, 500_000);
        p.b.check();
        at(p.b, 1, 500_000);

        // Deleted: the place of the phone is forgotten and not written
        p = new Pair();
        p.folder.files.remove(FolderInsides.PLACE_NAME);
        p.b.check();
        at(p.b, 0, 0);
        eq(null, p.folder.place());

        // Cut: the place of the phone stays and is written again
        p = new Pair();
        p.folder.files.put(FolderInsides.PLACE_NAME, Arrays.copyOf(p.folder.files.get(FolderInsides.PLACE_NAME), 20));
        p.a.check();
        at(p.a, 1, 100_000);
        folderAt(p.folder, 1, 100_000);

        // Of a newer version: neither read nor written over
        byte[] newer = "#place\t2\nsomething\n".getBytes(StandardCharsets.UTF_8);
        p.folder.files.put(FolderInsides.PLACE_NAME, newer);
        p.a.listen(2, 9000);
        p.b.check();
        at(p.b, 1, 100_000);
        eq(true, Arrays.equals(newer, p.folder.files.get(FolderInsides.PLACE_NAME)));

        // A folder for reading only
        p = new Pair();
        p.folder.writable = false;
        p.a.listen(2, 9000);
        folderAt(p.folder, 1, 100_000);
    }

    private static void deleted() throws IOException {
        // Deleted while the book was closed: it opens at the beginning, and nothing is written before it is listened to
        Pair p = new Pair();
        byte[] old = p.folder.files.remove(FolderInsides.PLACE_NAME);
        p.a.open();
        at(p.a, 0, 0);
        p.a.check();
        p.a.publish(Cut.NONE);
        eq(null, p.folder.place());
        eq(true, BookPlaces.hasPosition(p.a.prefs.getAll(), KEY));   // or the key of the folder could change
        // Brought back: the place too, on both
        p.folder.files.put(FolderInsides.PLACE_NAME, old);
        p.a.check();
        at(p.a, 1, 100_000);
        p.b.check();
        folderAt(p.folder, 1, 100_000);

        // Deleted on one phone and listened to there from the beginning: the other one follows, whether it has seen the folder without the file or not
        for (boolean seen : new boolean[]{false, true}) {
            p = new Pair();
            p.folder.files.remove(FolderInsides.PLACE_NAME);
            p.a.check();
            if (seen) {
                p.b.check();
                at(p.b, 0, 0);
            }
            p.a.listen(0, 20_000);
            folderAt(p.folder, 0, 20_000);
            p.b.check();
            at(p.b, 0, 20_000);
            // Deleted once more
            p.folder.files.remove(FolderInsides.PLACE_NAME);
            p.b.open();
            at(p.b, 0, 0);
            p.a.check();
            at(p.a, 0, 0);
            eq(null, p.folder.place());
        }

        // Deleted together with the map that gave the order of the audio: the beginning is that of the new first file
        p = new Pair();
        p.a.names = List.of("02.mp3", "01.mp3", "03.mp3");
        p.a.listen(1, 60_000);
        p.folder.files.remove(FolderInsides.PLACE_NAME);
        p.a.check();
        p.a.save();   // the player does when it gets the audio in another order
        p.a.names = NAMES;
        p.a.open();
        at(p.a, 0, 0);
        eq(null, p.folder.place());

        // The same, but the file is brought back: its place is at the start of a file that is the first one now
        p = new Pair();
        p.a.names = List.of("02.mp3", "01.mp3", "03.mp3");
        p.a.listen(1, 0);
        old = p.folder.files.remove(FolderInsides.PLACE_NAME);
        p.a.check();
        at(p.a, 0, 0);
        p.folder.files.put(FolderInsides.PLACE_NAME, old);
        p.a.names = NAMES;
        p.a.open();
        at(p.a, 0, 0);
        eq("01.mp3", p.a.prefs.getString(KEY + ".name", null));

        // Forgotten, then the first file is removed and the place brought back
        p = new Pair();
        old = p.folder.files.remove(FolderInsides.PLACE_NAME);
        p.a.check();
        p.folder.files.remove("01.mp3");
        p.folder.files.put(FolderInsides.PLACE_NAME, old);
        p.a.names = NAMES.subList(1, 3);
        p.a.open();
        at(p.a, 0, 100_000);
        eq("02.mp3", p.a.prefs.getString(KEY + ".name", null));

        // Written while a look into the folder from before that waits for the screen
        Folder first = new Folder();
        Phone writer = new Phone(A, first, 1);
        FolderPlace.Look before = FolderPlace.look(first, BookPlaces.shared(writer.prefs, KEY));
        writer.listen(1, 100_000);
        eq(FolderPlace.Choice.WRITE, writer.choose(before, false));   // looks again and finds nothing to write
        writer.publish(Cut.NONE);
        at(writer, 1, 100_000);
        folderAt(first, 1, 100_000);

        // Listened to here after the last writing: that place stays
        p = new Pair();
        p.folder.files.remove(FolderInsides.PLACE_NAME);
        p.a.listen(1, 200_000);
        folderAt(p.folder, 1, 200_000);

        // A phone that has only met the file, with nothing of its own in it
        p = new Pair();
        p.b.check();
        p.folder.files.remove(FolderInsides.PLACE_NAME);
        p.b.open();
        at(p.b, 0, 0);

        // The settings of 0.4.0
        p = new Pair();
        p.a.prefs.edit().remove(KEY + ".met").apply();
        p.folder.files.remove(FolderInsides.PLACE_NAME);
        p.a.open();
        at(p.a, 0, 0);

        // The settings of another phone, from its backup, in a folder with the audio only
        p = new Pair();
        Folder copied = new Folder();
        Phone restored = new Phone("00000000000000c3", copied, 1);
        restored.prefs.values.putAll(p.a.prefs.values);
        restored.open();
        at(restored, 1, 100_000);
        folderAt(copied, 1, 100_000);
    }

    private static void renamed() throws IOException {
        // As many files: the place of the other phone is taken by the number of its file
        Pair p = new Pair();
        p.b.names = RENAMED;
        p.a.listen(2, 9000);
        p.b.open();
        at(p.b, 2, 9000);
        eq("three.mp3", p.b.prefs.getString(KEY + ".name", null));
        p.b.check();
        p.b.listen(2, 90_000);
        eq("three.mp3", p.folder.place().name());
        p.a.check();
        at(p.a, 2, 90_000);
        eq("03.mp3", p.a.prefs.getString(KEY + ".name", null));

        // One more file in front on one phone: the shared file has another number there
        p = new Pair();
        p.b.names = List.of("00.mp3", "01.mp3", "02.mp3", "03.mp3");
        p.a.listen(2, 9000);
        p.b.open();
        at(p.b, 3, 9000);
        p.a.listen(2, 90_000);
        p.b.check();
        at(p.b, 3, 90_000);

        // Listened to on both
        p = new Pair();
        p.b.names = RENAMED;
        p.a.listen(2, 9000);
        p.b.listen(0, 4000);
        eq("one.mp3", p.folder.place().name());
        p.a.check();
        at(p.a, 0, 4000);

        // A part of the files only, without that of the place: neither taken nor written over
        p = new Pair();
        p.a.listen(2, 9000);
        p.b.names = NAMES.subList(0, 2);
        p.b.open();
        at(p.b, 1, 100_000);
        p.b.listen(0, 3000);
        folderAt(p.folder, 2, 9000);
        p.b.names = NAMES;
        p.b.check();
        at(p.b, 2, 9000);
    }

    private static void interrupted() throws IOException {
        for (Cut cut : new Cut[]{Cut.BEFORE_FILE, Cut.HALF_FILE, Cut.AFTER_FILE}) {
            Pair p = new Pair();
            p.a.play(1, 500_000);
            p.a.publish(cut);
            // The next start: the phone does not take its own writing for that of another one
            p.a.open();
            at(p.a, 1, 500_000);
            folderAt(p.folder, 1, 500_000);
            p.b.check();
            at(p.b, 1, 500_000);
        }
        // Listened on after the writing that was cut after the file
        Pair p = new Pair();
        p.a.play(1, 500_000);
        p.a.publish(Cut.AFTER_FILE);
        p.a.listen(2, 1000);
        p.a.check();
        folderAt(p.folder, 2, 1000);
    }

    /** The preferences as 0.1.0 wrote them: the names of the keys and the types are those of its BookPlaces. */
    private static void write010(Phone phone) {
        phone.prefs.edit().putInt("book.file", 1).putLong("book.ms", 754_321L).putString("book.name", "02.mp3")
                .putInt("book.count", 3).putLong("book.opened", 1_700_000_000_000L).putLong("book.discovered", 1_690_000_000_000L)
                .apply();
    }

    private static void preferencesOf010() throws IOException {
        eq("readalong", ReadAlongPlayer.PREFS);
        Folder folder = new Folder();
        Phone phone = new Phone(A, folder, 1000);
        write010(phone);
        eq(new BookPlaces.Place(1, 754_321), phone.place());
        // The file is found by its name, also when the order has changed
        eq(new BookPlaces.Place(0, 754_321), BookPlaces.read(phone.prefs, KEY, List.of("02.mp3", "01.mp3", "03.mp3")));
        eq(new LibraryCatalog.Progress(1, 754_321, true, 1_700_000_000_000L), BookPlaces.progress(phone.prefs.getAll(), KEY));
        phone.open();
        at(phone, 1, 754_321);
        folderAt(folder, 1, 754_321);

        // Another phone has been there meanwhile: its place is taken
        Folder other = new Folder();
        new Phone(B, other, 1000).listen(2, 5000);
        Phone updated = new Phone(A, other, 1000);
        write010(updated);
        updated.open();
        at(updated, 2, 5000);
    }

    /** The settings and the file as 0.4.1 left them. */
    private static void preferencesOf041() throws IOException {
        Folder folder = new Folder();
        FolderPlace.Copy counted = new FolderPlace.Copy(Map.of(A, 3L, B, 7L), 5, 1, 3, 100_000, "02.mp3");
        folder.files.put(FolderInsides.PLACE_NAME, FolderInsides.bytes(counted));
        Phone phone = new Phone(A, folder, 1000);
        phone.prefs.edit().putInt("book.file", 1).putLong("book.ms", 250_000L).putString("book.name", "02.mp3").putInt("book.count", 3)
                .putString("book.seen", A + ":3," + B + ":7").putString("book.sharedSeen", A + ":3," + B + ":7").putInt("book.sharedFile", 1)
                .putInt("book.sharedCount", 3).putString("book.sharedName", "02.mp3").putLong("book.sharedMs", 100_000L)
                .putString("book.met", A).apply();
        // Closed at once some minutes after the last writing: the file is the one it knows
        phone.open();
        at(phone, 1, 250_000);
        folderAt(folder, 1, 250_000);
        // The other phone still counts: its writing is taken
        folder.files.put(FolderInsides.PLACE_NAME, FolderInsides.bytes(new FolderPlace.Copy(Map.of(A, 1001L, B, 8L), 5, 2, 3, 9000, "03.mp3")));
        phone.check();
        at(phone, 2, 9000);
        // Forgotten by 0.4.1, which left a word about it
        phone.prefs.edit().putInt("book.file", 0).putLong("book.ms", 0).putString("book.name", "01.mp3").remove("book.sharedSeen").remove("book.sharedFile")
                .remove("book.sharedCount").remove("book.sharedName").remove("book.sharedMs").putString("book.met", "forgotten").apply();
        folder.files.remove(FolderInsides.PLACE_NAME);
        phone.open();
        at(phone, 0, 0);
        eq(null, folder.place());
    }

    public static void main(String[] args) throws IOException {
        oneAfterAnother();
        bothListened();
        files();
        deleted();
        renamed();
        interrupted();
        preferencesOf010();
        preferencesOf041();
        System.out.println("TwoPhonesAndroidTest: OK");
    }
}
