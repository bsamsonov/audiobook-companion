package io.github.bsamsonov.audiobookcompanion;

import android.content.SharedPreferences;

import io.github.bsamsonov.listenreadfolder.FolderPlace;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/**
 * What is written into the settings about the place of a book, and what is kept there.
 * Needs android.jar for the interface of the preferences.
 */
final class BookPlacesAndroidTest {
    private static final String KEY = "book", A = "00000000000000a1", B = "00000000000000b2";
    private static final List<String> NAMES = List.of("a.mp3", "b.mp3", "c.mp3");
    /** The file of the place is not in the folder now. */
    private static final List<String> PART = List.of("a.mp3", "c.mp3");

    public static void main(String[] args) {
        missingFile();
        beginning();
        shared();
        forgotten();
        discovery();
        textByHand();
        System.out.println("BookPlacesAndroidTest: OK");
    }

    /** PLACE-04: while the file of the place is missing, a book that only stands where it was opened does not replace the place. */
    private static void missingFile() {
        Store s = new Store();
        BookPlaces.save(s.prefs, KEY, 1, 50_000, NAMES);
        BookPlaces.Place open = BookPlaces.read(s.prefs, KEY, PART);
        eq(null, BookPlaces.local(s.prefs, KEY, PART).place());
        BookPlaces.save(s.prefs, KEY, open.file(), open.ms(), PART);
        BookPlaces.save(s.prefs, KEY, open.file(), open.ms() + 500, PART);   // the player comes back a little off
        eq(new BookPlaces.Place(1, 50_000), BookPlaces.read(s.prefs, KEY, NAMES));   // the file is back
        eq(3, s.values.get(KEY + BookPlaces.COUNT));

        // Listened to or moved: the new place is written
        BookPlaces.save(s.prefs, KEY, open.file(), open.ms() + 5_000, PART);
        eq(new BookPlaces.Place(open.file(), open.ms() + 5_000), BookPlaces.local(s.prefs, KEY, PART).place());
        eq("c.mp3", s.values.get(KEY + BookPlaces.NAME));
        eq(2, s.values.get(KEY + BookPlaces.COUNT));

        // Nothing is missing: the same place is written again, with the files as they are now
        BookPlaces.save(s.prefs, KEY, 1, 7_000, PART);
        BookPlaces.save(s.prefs, KEY, 1, 7_000, List.of("a.mp3", "c.mp3", "d.mp3"));
        eq(3, s.values.get(KEY + BookPlaces.COUNT));
    }

    /** A book not listened to starts at its beginning whatever the files are called, and nothing of it is missing. */
    private static void beginning() {
        eq(true, startsAnew(0, 0));
        eq(true, startsAnew(0, FolderPlace.SAME_MS - 1));
        eq(false, startsAnew(0, FolderPlace.SAME_MS));
        eq(false, startsAnew(1, 0));
        Store s = new Store();
        eq(true, BookPlaces.startsAnew(s.prefs, KEY));
        BookPlaces.save(s.prefs, KEY, 1, 0, NAMES);   // the second file from its start
        BookPlaces.share(s.prefs, KEY, copy(0, 0, NAMES), NAMES, A);
        BookPlaces.save(s.prefs, KEY, 0, 0, NAMES);
        eq(false, BookPlaces.startsAnew(s.prefs, KEY));   // the folder has a place of this book

        Store only = new Store();
        BookPlaces.save(only.prefs, KEY, 0, 300, List.of("b.mp3"));
        List<String> others = List.of("x.mp3", "y.mp3");
        eq(new BookPlaces.Place(0, 300), BookPlaces.read(only.prefs, KEY, others));
        eq(new BookPlaces.Place(0, 300), BookPlaces.local(only.prefs, KEY, others).place());
        BookPlaces.save(only.prefs, KEY, 0, 300, others);
        eq("x.mp3", only.values.get(KEY + BookPlaces.NAME));
    }

    private static boolean startsAnew(int file, long ms) {
        Store s = new Store();
        BookPlaces.save(s.prefs, KEY, file, ms, NAMES);
        return BookPlaces.startsAnew(s.prefs, KEY);
    }

    private static FolderPlace.Copy copy(int file, long ms, List<String> names) {
        return FolderPlace.Copy.of(B, 7, new BookPlaces.Place(file, ms), names);
    }

    /** The place of the folder is noted with the number, the name and the count of the files here. */
    private static void shared() {
        Store s = new Store();
        BookPlaces.share(s.prefs, KEY, copy(0, 90_000, List.of("b.mp3", "c.mp3")), NAMES, A);   // written where a file was missing
        FolderPlace.Local local = BookPlaces.local(s.prefs, KEY, NAMES);
        eq(new FolderPlace.Shared(Map.of(B, 7L), 1, 3, "b.mp3", 90_000), local.shared());
        eq(A, local.met());
        // The number of this phone cannot be read: what it has noted before stays
        BookPlaces.share(s.prefs, KEY, copy(2, 80_000, List.of("one.mp3", "two.mp3", "three.mp3")), NAMES, null);
        local = BookPlaces.local(s.prefs, KEY, NAMES);
        eq(new FolderPlace.Shared(Map.of(B, 7L), 2, 3, "c.mp3", 80_000), local.shared());
        eq(A, local.met());
    }

    /** The file of the place is deleted by the reader: the beginning, and the book still counts as opened. */
    private static void forgotten() {
        Store s = new Store();
        BookPlaces.save(s.prefs, KEY, 2, 50_000, NAMES);
        BookPlaces.share(s.prefs, KEY, copy(2, 50_000, NAMES), NAMES, A);
        BookPlaces.forget(s.prefs, KEY, PART);
        eq(Map.of(KEY + BookPlaces.FILE, 0, KEY + BookPlaces.MS, 0L, KEY + BookPlaces.NAME, "a.mp3", KEY + BookPlaces.COUNT, 2,
                KEY + ".met", A), s.values);
        eq(true, BookPlaces.hasPosition(s.prefs.getAll(), KEY));
        eq(true, BookPlaces.startsAnew(s.prefs, KEY));
    }

    /** The date a book was found first is noted once. */
    private static void discovery() {
        Store s = new Store();
        SharedPreferences.Editor edit = s.prefs.edit();
        eq(100L, BookPlaces.discovered(s.prefs.getAll(), edit, KEY, 100));
        eq(100L, BookPlaces.discovered(s.prefs.getAll(), edit, KEY, 200));
        eq(Map.of(KEY + ".discovered", 100L), s.values);
        eq(300L, BookPlaces.discovered(Map.of(KEY + ".discovered", 300L), edit, KEY, 400));
        eq(Map.of(KEY + ".discovered", 100L), s.values);   // nothing is written over a date
    }

    /** The text the reader has chosen here is not replaced by the one that waits for its copy, also if the app ends at once. */
    private static void textByHand() {
        Store s = new Store();
        s.values.put(KEY + ".textFrom", "old");
        s.values.put("other.textFrom", "old");
        BookPlaces.textChosen(s.prefs, KEY);
        eq(Map.of("other.textFrom", "old"), s.values);
        eq(1, s.commits);   // on disk at once
    }

    /** Changes are made at once; a null string removes, as in Android. */
    private static final class Store {
        final Map<String, Object> values = new HashMap<>();
        int commits;
        final SharedPreferences prefs;

        Store() {
            ClassLoader loader = BookPlacesAndroidTest.class.getClassLoader();
            Object[] editor = {null};
            editor[0] = Proxy.newProxyInstance(loader, new Class<?>[]{SharedPreferences.Editor.class}, (p, m, x) -> {
                switch (m.getName()) {
                    case "putString", "putInt", "putLong" -> {
                        if (x[1] == null) values.remove((String) x[0]);
                        else values.put((String) x[0], x[1]);
                    }
                    case "remove" -> values.remove((String) x[0]);
                    case "apply" -> { return null; }
                    case "commit" -> {
                        commits++;
                        return true;
                    }
                    default -> throw new AssertionError(m.getName());
                }
                return editor[0];
            });
            prefs = (SharedPreferences) Proxy.newProxyInstance(loader, new Class<?>[]{SharedPreferences.class},
                    (p, m, x) -> switch (m.getName()) {
                        case "edit" -> editor[0];
                        case "getAll" -> new HashMap<>(values);
                        case "getString", "getInt", "getLong" -> values.getOrDefault((String) x[0], x[1]);
                        default -> throw new AssertionError(m.getName());
                    });
        }
    }
}
