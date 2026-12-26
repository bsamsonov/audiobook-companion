package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.DocumentsContract;

import java.util.Map;

/**
 * What the phone keeps about the books without audio. Apart from the books with audio: a build without the voice finds its own
 * settings as it left them, and no folder takes the place of a file. The dates of a book are under the names of {@link BookPlaces}.
 */
final class AloudShelf {
    static final String PREFS = "aloud";
    /** The access of the book on the screen; absent while it is a book with audio. */
    static final String OPEN = "open";
    /** After the key of the book: {@link AloudPlace#line}, the stamp of the file met last, the access of the folder the book lies in. */
    static final String PLACE = ".place", MET = ".met", PARENT = ".parent";
    /** After the key of the book: the number of the phone that has met the file. */
    static final String MET_BY = ".metby";
    /** After the key of the book: what its file told about it, so that the list does not read every book again. */
    static final String ABOUT = ".about";

    /** Reading aloud is an extra: the reader turns it on in the settings. */
    private static final String ON = "on";

    private AloudShelf() {}

    static boolean on(SharedPreferences prefs) { return prefs.getBoolean(ON, false); }
    /** The settings of the voices are there only while there is something to read with them. */
    static boolean showsVoices(SharedPreferences prefs) { return on(prefs); }
    static void turn(SharedPreferences prefs, boolean on) { prefs.edit().putBoolean(ON, on).apply(); }

    /** The book asked for has no audio, and reading aloud was turned off meanwhile: the screen goes to the last one with audio. */
    static boolean leaves(boolean aloud, SharedPreferences prefs, String access) { return !aloud && parent(prefs, access) != null; }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** Of the form the books with audio have; it never grants access to the document. */
    static String key(LibraryCatalog.Identity id) { return DocumentsContract.buildTreeDocumentUri(id.authority(), id.documentId()).toString(); }

    /** The access of the book that was open last: a file in a build that can read it aloud, else the folder of {@code lastFolder}. */
    static String last(boolean aloud, String file, String lastFolder) { return aloud && file != null && !file.isEmpty() ? file : lastFolder; }

    /** A book of the list is going to be opened: the folder it lies in is known only there. */
    static void chosen(SharedPreferences prefs, LibraryCatalog.Entry book) {
        if (book.kind() == LibraryCatalog.Kind.TEXT) prefs.edit().putString(book.key() + PARENT, book.parent()).apply();
    }

    /** Null if it is not a book without audio. */
    static String parent(SharedPreferences prefs, String access) {
        LibraryCatalog.Identity id = BookDocuments.identity(access);
        return id == null ? null : prefs.getString(key(id) + PARENT, null);
    }

    static void opened(SharedPreferences prefs, String access, String key, long now) {
        prefs.edit().putString(OPEN, access).putLong(key + BookPlaces.OPENED, now).apply();
    }

    /** A book with audio is on the screen now. */
    static void closed(SharedPreferences prefs) { if (prefs.contains(OPEN)) prefs.edit().remove(OPEN).apply(); }

    /** Null if the book was not read yet. */
    static AloudPlace place(Map<String, ?> saved, String key) { return saved.get(key + PLACE) instanceof String line ? AloudPlace.ofLine(line) : null; }
}
