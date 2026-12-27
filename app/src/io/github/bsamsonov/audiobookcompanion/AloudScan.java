package io.github.bsamsonov.audiobookcompanion;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import io.github.bsamsonov.listenreadfolder.AloudAbout;
import io.github.bsamsonov.listenreadfolder.AloudPlace;
import io.github.bsamsonov.listenreadfolder.FolderText;
import io.github.bsamsonov.listenreadfolder.LibraryCatalog;

import java.io.IOException;
import java.util.Map;

/** The books without audio of one scan of the library. Nothing of them goes to the settings of the books with audio. */
final class AloudScan {
    private final LibraryScanner scanner;
    private final ContentResolver cr;
    private final SharedPreferences prefs;
    private final Map<String, ?> saved;
    private final SharedPreferences.Editor discovered;
    private final boolean refresh;
    private final long now;

    AloudScan(LibraryScanner scanner, Context context, boolean refresh, long now) {
        this.scanner = scanner;
        cr = context.getContentResolver();
        prefs = AloudShelf.prefs(context);
        saved = prefs.getAll();
        discovered = prefs.edit();
        this.refresh = refresh;
        this.now = now;
    }

    /** Whether the list can tell about it without reading the file. */
    boolean known(Uri tree, BookDocuments.Document file) {
        return remembered(AloudShelf.key(BookDocuments.identity(BookDocuments.document(tree, file.id()).toString())), file) != null;
    }

    private AloudAbout remembered(String key, BookDocuments.Document file) {
        return AloudAbout.remembered(saved.get(key + AloudShelf.ABOUT), file.modified(), file.size(), refresh);
    }

    /** Null for a book the voice does not read. @param parent the folder the file lies in */
    LibraryCatalog.Entry book(Uri tree, Uri parent, BookDocuments.Document file) throws IOException {
        Uri access = BookDocuments.document(tree, file.id());
        LibraryCatalog.Identity id = BookDocuments.identity(access.toString());
        String key = AloudShelf.key(id);
        AloudAbout about = remembered(key, file);
        if (about == null) about = scanner.ask("text", access, () -> read(access, key, file));
        if (!about.english()) return null;
        String name = AloudPlace.baseName(file.name());
        return new LibraryCatalog.Entry(id, access.toString(), key, name, about.title().isEmpty() ? name : about.title(), about.author(),
                BookPlaces.discovered(saved, discovered, key, now), file.modified(), LibraryCatalog.Kind.TEXT, parent.toString());
    }

    /** Whether it is a book without audio chosen from a folder. */
    boolean has(String access) { return AloudShelf.parent(prefs, access) != null; }

    /** The open book, when there is no other. Null if its file is gone. */
    LibraryCatalog.Entry open(String access) throws IOException {
        Uri parent = Uri.parse(AloudShelf.parent(prefs, access));
        String id = BookDocuments.documentId(Uri.parse(access));
        for (BookDocuments.Document file : scanner.ask("folder of a text", parent, () -> BookDocuments.children(cr, parent))) {
            if (file.id().equals(id)) return book(parent, parent, file);
        }
        return null;
    }

    /** Remembers here: a book that takes longer than the scan waits is not read in vain. The text of the book is let go. */
    private AloudAbout read(Uri access, String key, BookDocuments.Document file) throws IOException {
        AloudAbout about = AloudAbout.quick(() -> cr.openInputStream(access), file.name(), file.modified(), file.size());
        if (about == null) about = AloudAbout.of(FolderText.read(() -> cr.openInputStream(access), file.name()), file.modified(), file.size());
        prefs.edit().putString(key + AloudShelf.ABOUT, about.line()).apply();
        return about;
    }

    void saveDiscoveries() { BookPlaces.applyDiscoveries(prefs, discovered); }
}
