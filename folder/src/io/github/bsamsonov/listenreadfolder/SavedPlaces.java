package io.github.bsamsonov.listenreadfolder;

import java.util.List;
import java.util.Map;

/** The names under which the place and the visits of a book are saved after its key, and how what was saved is read. */
public class SavedPlaces {
    /** The settings they are in; the ones of the whole app are there too. */
    public static final String PREFS = "readalong";
    public static final String FILE = ".file", MS = ".ms", OPENED = ".opened", MOVED = ".moved", NAME = ".name", COUNT = ".count";

    public record Place(int file, long ms) {}

    public SavedPlaces() {}

    static Place resolve(int savedFile, long ms, int count) {
        int file = savedFile >= 0 && savedFile < count ? savedFile : 0;
        return new Place(file, savedFile == file ? Math.max(0, ms) : 0);
    }

    /** As many files as before and none of this name: the file was renamed. */
    public static Place resolve(int savedFile, long ms, String name, int count, List<String> names) {
        if (name != null) {
            int index = names.indexOf(name);
            if (index >= 0) return new Place(index, Math.max(0, ms));
            if (count != names.size()) ms = 0;
        }
        return resolve(savedFile, ms, names.size());
    }

    /** The folder has other files now, and not the one of the place: it may still be on its way. */
    public static boolean missing(String name, int count, List<String> names) {
        return name != null && !names.contains(name) && count != names.size();
    }

    public static boolean hasPosition(Map<String, ?> prefs, String key) {
        return prefs.containsKey(key + FILE) || prefs.containsKey(key + MS) || prefs.containsKey(key + NAME);
    }

    public static LibraryCatalog.Progress progress(Map<String, ?> prefs, String key) {
        Number file = number(prefs.get(key + FILE));
        Number ms = number(prefs.get(key + MS));
        Number opened = number(prefs.get(key + OPENED));
        return new LibraryCatalog.Progress(Math.max(0, file.intValue()), Math.max(0, ms.longValue()),
                hasPosition(prefs, key), opened.longValue());
    }

    private static Number number(Object value) {
        return value instanceof Number n ? n : 0;
    }
}
