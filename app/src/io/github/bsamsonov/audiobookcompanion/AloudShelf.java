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
    /** After the key of the book: what its file told about it, so that the list does not read every book again. */
    static final String ABOUT = ".about";

    private AloudShelf() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** Of the form the books with audio have; it never grants access to the document. */
    static String key(LibraryCatalog.Identity id) { return DocumentsContract.buildTreeDocumentUri(id.authority(), id.documentId()).toString(); }

    /** Null if the book was not read yet. */
    static AloudPlace place(Map<String, ?> saved, String key) { return saved.get(key + PLACE) instanceof String line ? AloudPlace.ofLine(line) : null; }
}
