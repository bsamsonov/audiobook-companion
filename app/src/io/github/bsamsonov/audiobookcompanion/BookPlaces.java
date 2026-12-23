package io.github.bsamsonov.audiobookcompanion;

import android.content.SharedPreferences;
import android.content.Context;

import java.util.List;
import java.util.Map;

/** The saved places and visit dates, in the original preference namespace. */
final class BookPlaces {
    static final String FILE = ".file", MS = ".ms", OPENED = ".opened", MOVED = ".moved", NAME = ".name", COUNT = ".count";
    /** The writings of the place this phone knows of, and the last place shared with the folder of the book with what its writer knew. */
    private static final String SEEN = ".seen", SHARED_SEEN = ".sharedSeen", SHARED_FILE = ".sharedFile",
            SHARED_COUNT = ".sharedCount", SHARED_NAME = ".sharedName", SHARED_MS = ".sharedMs";
    /** See {@link FolderPlace.Local#met}. */
    private static final String MET = ".met";
    /** The last way back of a word card, while the place is where it ended (see {@link FolderPlace.Return}). */
    private static final String RETURN_FILE = ".returnFile", RETURN_FROM = ".returnFrom", RETURN_TO = ".returnTo";
    private static final String DISCOVERED = ".discovered", TEXT_FROM = ".textFrom";

    record Place(int file, long ms) {}

    private BookPlaces() {}

    static Place read(SharedPreferences prefs, String key, List<String> names) {
        synchronized (prefs) {
            int file = prefs.getInt(key + FILE, 0);
            long ms = prefs.getLong(key + MS, 0);
            if (startsAnew(prefs, key)) return new Place(0, Math.max(0, ms));
            return resolve(file, ms, prefs.getString(key + NAME, null),
                    prefs.getInt(key + COUNT, 0), names);
        }
    }

    /** Forgotten and not listened to since: the beginning, whichever file is the first. The map that gave the order may have been deleted too. */
    private static boolean startsAnew(SharedPreferences prefs, String key) {
        return FolderPlace.FORGOTTEN.equals(prefs.getString(key + MET, null))
                && prefs.getInt(key + FILE, 0) == 0 && prefs.getLong(key + MS, 0) < FolderPlace.SAME_MS;
    }

    static Place resolve(int savedFile, long ms, int count) {
        int file = savedFile >= 0 && savedFile < count ? savedFile : 0;
        return new Place(file, savedFile == file ? Math.max(0, ms) : 0);
    }

    /** As many files as before and none of this name: the file was renamed. */
    static Place resolve(int savedFile, long ms, String name, int count, List<String> names) {
        if (name != null) {
            int index = names.indexOf(name);
            if (index >= 0) return new Place(index, Math.max(0, ms));
            if (count != names.size()) ms = 0;
        }
        return resolve(savedFile, ms, names.size());
    }

    /** The folder has other files now, and not the one of the place: it may still be on its way. */
    static boolean missing(String name, int count, List<String> names) {
        return name != null && !names.contains(name) && count != names.size();
    }

    private static boolean missing(SharedPreferences prefs, String key, List<String> names) {
        return missing(prefs.getString(key + NAME, null), prefs.getInt(key + COUNT, 0), names);
    }

    static void save(SharedPreferences prefs, String key, int file, long ms, List<String> names) {
        synchronized (prefs) {
            // The book only stands where it was opened while the file of the place is missing
            if (missing(prefs, key, names) && FolderPlace.same(new Place(file, ms), read(prefs, key, names))) return;
            SharedPreferences.Editor edit = prefs.edit().putInt(key + FILE, file).putLong(key + MS, ms)
                    .putString(key + NAME, names.get(file)).putInt(key + COUNT, names.size());
            FolderPlace.Return card = returned(prefs, key);
            if (card != null && !card.holds(file, ms)) forgetReturn(edit, key);   // the voice has gone on or elsewhere
            edit.apply();
        }
    }

    static FolderPlace.Local local(SharedPreferences prefs, String key, List<String> names) {
        synchronized (prefs) {
            return new FolderPlace.Local(hasPosition(prefs.getAll(), key), missing(prefs, key, names) ? null : read(prefs, key, names),
                    seen(prefs, key + SEEN), seen(prefs, key + SHARED_SEEN),
                    prefs.getInt(key + SHARED_FILE, 0), prefs.getInt(key + SHARED_COUNT, 0),
                    prefs.getString(key + SHARED_NAME, null), prefs.getLong(key + SHARED_MS, 0), returned(prefs, key),
                    prefs.getString(key + MET, null));
        }
    }

    /** The last writing shared with the folder, see {@link FolderPlace.Look}. */
    static Map<String, Long> shared(SharedPreferences prefs, String key) {
        synchronized (prefs) { return seen(prefs, key + SHARED_SEEN); }
    }

    /** A word card has taken the voice from {@code from} back to {@code to} in this file without playing it. */
    static void returned(SharedPreferences prefs, String key, int file, long from, long to) {
        synchronized (prefs) {
            FolderPlace.Return earlier = returned(prefs, key);
            // One more card without listening in between: the way back began where the first one did
            if (earlier != null && earlier.holds(file, from)) from = earlier.from();
            prefs.edit().putInt(key + RETURN_FILE, file).putLong(key + RETURN_FROM, from).putLong(key + RETURN_TO, to).apply();
        }
    }

    private static FolderPlace.Return returned(SharedPreferences prefs, String key) {
        long to = prefs.getLong(key + RETURN_TO, -1);
        return to < 0 ? null : new FolderPlace.Return(prefs.getInt(key + RETURN_FILE, 0), prefs.getLong(key + RETURN_FROM, 0), to);
    }

    private static void forgetReturn(SharedPreferences.Editor edit, String key) {
        edit.remove(key + RETURN_FILE).remove(key + RETURN_FROM).remove(key + RETURN_TO);
    }

    private static Map<String, Long> seen(SharedPreferences prefs, String name) {
        return FolderPlace.seen(prefs.getString(name, ""));
    }

    /** On disk before the folder has it, or the end of the app in between would make the place look like one of another phone. */
    static void writing(SharedPreferences prefs, String key, FolderPlace.Copy copy) {
        synchronized (prefs) {
            prefs.edit().putString(key + SEEN, FolderPlace.text(copy.seen())).commit();
        }
    }

    /** The reader has preferred the place of this phone to the one of the folder: it is still to be written there. */
    static void keep(SharedPreferences prefs, String key, FolderPlace.Copy copy) {
        synchronized (prefs) {
            SharedPreferences.Editor edit = prefs.edit();
            forgetReturn(edit, key);
            edit.putString(key + SEEN, FolderPlace.text(FolderPlace.together(seen(prefs, key + SEEN), copy.seen())))
                    .remove(key + SHARED_SEEN).remove(key + SHARED_FILE).remove(key + SHARED_COUNT)
                    .remove(key + SHARED_NAME).remove(key + SHARED_MS).apply();
        }
    }

    /** This phone and the folder have the same place now. Its file is named and numbered as here: the writer may have had other files. */
    static void share(SharedPreferences prefs, String key, FolderPlace.Copy copy, List<String> names) {
        int file = copy.in(names).file();
        synchronized (prefs) {
            SharedPreferences.Editor edit = prefs.edit();
            // From here on the way is measured from the shared place. A card closed while it was being written keeps its way back
            FolderPlace.Return card = returned(prefs, key);
            if (card != null && !(card.file() == file && Math.abs(card.from() - copy.ms()) < FolderPlace.SAME_MS)) forgetReturn(edit, key);
            // The same place as in the folder is not saved again, but from here on it is found by the name of its file
            if (startsAnew(prefs, key)) edit.putString(key + NAME, names.get(0)).putInt(key + COUNT, names.size());
            edit.putString(key + SEEN, FolderPlace.text(FolderPlace.together(seen(prefs, key + SEEN), copy.seen())))
                    .putString(key + SHARED_SEEN, FolderPlace.text(copy.seen())).putInt(key + SHARED_FILE, file)
                    .putInt(key + SHARED_COUNT, names.size()).putString(key + SHARED_NAME, names.get(file))
                    .putLong(key + SHARED_MS, copy.ms()).apply();
        }
    }

    /** This installation has found the file of the place in the folder of the book, or has written it. */
    static void met(SharedPreferences prefs, String key, String phone) {
        synchronized (prefs) {
            if (phone != null && !phone.equals(prefs.getString(key + MET, null))) prefs.edit().putString(key + MET, phone).apply();
        }
    }

    /**
     * The reader has deleted the file of the place: the book is at its beginning again. It still counts as opened, or the folder would take the place
     * of an earlier one. The writings known of stay, or the next one would look old to another phone.
     */
    static void forget(SharedPreferences prefs, String key, List<String> names) {
        synchronized (prefs) {
            SharedPreferences.Editor edit = prefs.edit();
            forgetReturn(edit, key);
            edit.putInt(key + FILE, 0).putLong(key + MS, 0).putString(key + NAME, names.get(0)).putInt(key + COUNT, names.size())
                    .remove(key + SHARED_SEEN).remove(key + SHARED_FILE).remove(key + SHARED_COUNT)
                    .remove(key + SHARED_NAME).remove(key + SHARED_MS).putString(key + MET, FolderPlace.FORGOTTEN).apply();
        }
    }

    static void opened(SharedPreferences prefs, String treePref, String access, String key, long now) {
        synchronized (prefs) {
            prefs.edit().putString(treePref, access).putLong(key + OPENED, now).apply();
        }
    }

    static long discovered(Map<String, ?> saved, SharedPreferences.Editor edit, String key, long now) {
        String field = key + DISCOVERED;
        long firstSeen = saved.get(field) instanceof Long date ? date : now;
        if (!saved.containsKey(field)) edit.putLong(field, firstSeen);
        return firstSeen;
    }

    static void applyDiscoveries(SharedPreferences prefs, SharedPreferences.Editor edit) {
        synchronized (prefs) {
            edit.apply();
        }
    }

    static boolean hasPosition(Map<String, ?> prefs, String key) {
        return prefs.containsKey(key + FILE) || prefs.containsKey(key + MS) || prefs.containsKey(key + NAME);
    }

    static LibraryCatalog.Progress progress(Map<String, ?> prefs, String key) {
        Number file = number(prefs.get(key + FILE));
        Number ms = number(prefs.get(key + MS));
        Number opened = number(prefs.get(key + OPENED));
        return new LibraryCatalog.Progress(Math.max(0, file.intValue()), Math.max(0, ms.longValue()),
                hasPosition(prefs, key), opened.longValue());
    }

    private static Number number(Object value) {
        return value instanceof Number n ? n : 0;
    }

    static void move(Context context, SharedPreferences prefs, Map<String, ?> saved, String key, String source, List<String> copies) {
        synchronized (prefs) {
            SharedPreferences.Editor edit = prefs.edit();
            for (String old : copies) edit.putLong(old + MOVED, progress(saved, old).opened());
            edit.remove(key + MOVED).remove(key + FILE).remove(key + MS).remove(key + OPENED).remove(key + NAME)
                    .remove(key + COUNT).remove(key + TEXT_FROM).remove(key + SEEN).remove(key + SHARED_SEEN)
                    .remove(key + SHARED_FILE).remove(key + SHARED_COUNT).remove(key + SHARED_NAME).remove(key + SHARED_MS);
            forgetReturn(edit, key);
            if (saved.get(source + RETURN_TO) instanceof Long to && saved.get(source + RETURN_FROM) instanceof Long from
                    && saved.get(source + RETURN_FILE) instanceof Integer file)
                edit.putInt(key + RETURN_FILE, file).putLong(key + RETURN_FROM, from).putLong(key + RETURN_TO, to);
            if (saved.get(source + FILE) instanceof Integer file) edit.putInt(key + FILE, file);
            if (saved.get(source + MS) instanceof Long ms) edit.putLong(key + MS, ms);
            if (saved.get(source + OPENED) instanceof Long opened) edit.putLong(key + OPENED, opened);
            if (saved.get(source + NAME) instanceof String name) edit.putString(key + NAME, name);
            if (saved.get(source + COUNT) instanceof Integer count) edit.putInt(key + COUNT, count);
            if (saved.get(source + SEEN) instanceof String seen) edit.putString(key + SEEN, seen);
            if (saved.get(source + SHARED_SEEN) instanceof String seen) edit.putString(key + SHARED_SEEN, seen);
            if (saved.get(source + SHARED_FILE) instanceof Integer file) edit.putInt(key + SHARED_FILE, file);
            if (saved.get(source + SHARED_COUNT) instanceof Integer count) edit.putInt(key + SHARED_COUNT, count);
            if (saved.get(source + SHARED_NAME) instanceof String name) edit.putString(key + SHARED_NAME, name);
            if (saved.get(source + SHARED_MS) instanceof Long ms) edit.putLong(key + SHARED_MS, ms);
            // The file of the place may have stayed behind: here it is not deleted, only not met yet
            edit.putString(key + MET, FolderPlace.FORGOTTEN.equals(saved.get(source + MET)) ? FolderPlace.FORGOTTEN : FolderPlace.NOT_MET);
            // The text may still wait for its copy from an even earlier folder
            String text = saved.get(source + TEXT_FROM) instanceof String waiting ? waiting : source;
            for (String old : copies) if (AddedText.of(context, text) == null) text = old;   // moved by a version that left the text behind
            if (!text.equals(key) && !AddedText.copy(context, text, key)) edit.putString(key + TEXT_FROM, text);
            edit.apply();
        }
    }

    /** The text that could not be copied when the book moved, for example to a full phone. */
    static void retryText(Context context, SharedPreferences prefs, String key) {
        String source = prefs.getString(key + TEXT_FROM, null);
        if (source != null && AddedText.copy(context, source, key)) textChosen(prefs, key);
    }

    /**
     * The reader adds or removes the text here: the one that waits for its copy must not replace it.
     * On disk before the text changes, or the end of the app in between would bring the waiting text back.
     */
    static void textChosen(SharedPreferences prefs, String key) {
        prefs.edit().remove(key + TEXT_FROM).commit();
    }
}
