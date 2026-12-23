package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.Whitespace;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.util.Log;


import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;

/** Scans only the selected library's immediate subfolders and previously granted individual books. */
final class LibraryScanner {
    static final String PREF_ROOT = "library_tree";
    private static final String TAG = "AudiobookCompanion";
    private record Metadata(BookDocuments.Document text, BookDocuments.Document audio, String title, String author) {}
    // Explicit refresh discards the cache, including provider metadata with no timestamp.
    private static final Map<LibraryCatalog.Identity, Metadata> METADATA = Collections.synchronizedMap(new HashMap<>());
    private static final FolderCalls CALLS = new FolderCalls();
    /** A folder on the network may need seconds; after one that gave no answer the others of its provider get less. */
    private static final long PATIENCE_MS = 10_000, SHORT_PATIENCE_MS = 3_000;

    private record Root(String name, List<BookDocuments.Document> children) {}
    /** What a folder says about its book. */
    private record Found(LibraryCatalog.Identity id, String key, String folder, Metadata metadata, long modified) {}

    record Result(String rootName, boolean rootEmpty, boolean rootFailed, boolean partial,
                  List<LibraryCatalog.Entry> books) {}

    private final Context context;
    private final ContentResolver cr;
    private final SharedPreferences prefs;
    /** The providers that gave no answer in this scan. */
    private final Set<String> silent = new HashSet<>();

    LibraryScanner(Context context, SharedPreferences prefs) {
        this.context = context.getApplicationContext();
        cr = this.context.getContentResolver();   // a call without an answer must not hold the screen
        this.prefs = prefs;
    }

    Result scan(String root, String current, boolean refreshMetadata) {
        if (refreshMetadata) {
            METADATA.clear();
        }
        Map<String, ?> saved = prefs.getAll();
        Map<LibraryCatalog.Identity, LibraryCatalog.Entry> books = new LinkedHashMap<>();
        Set<LibraryCatalog.Identity> libraryFolders = new HashSet<>();
        String rootName = "";
        boolean rootFailed = false, rootEmpty = false, partial = false;
        long now = System.currentTimeMillis();
        SharedPreferences.Editor discovered = prefs.edit();
        if (!root.isEmpty()) {
            Uri tree = Uri.parse(root);
            try {
                Root found = ask("library", tree, () -> new Root(BookDocuments.name(cr, tree), BookDocuments.children(cr, tree)));
                rootName = found.name;
                for (BookDocuments.Document child : found.children) {
                    if (Thread.currentThread().isInterrupted()) break;
                    if (!child.directory()) continue;
                    Uri access = BookDocuments.document(tree, child.id());
                    libraryFolders.add(BookDocuments.identity(access.toString()));
                    try {
                        add(books, access, child.name(), saved, now, discovered);
                    } catch (IOException | RuntimeException e) {
                        Log.w(TAG, "cannot scan book folder: " + Trace.of(e));
                        partial = true;
                    }
                }
                rootEmpty = !partial && books.isEmpty();
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "cannot scan library folder: " + Trace.of(e));
                rootFailed = true;
            }
        }

        // Direct grants can be used independently of the library, including the old folder picker.
        List<Uri> candidates = new ArrayList<>();
        try {
            for (UriPermission permission : cr.getPersistedUriPermissions()) {
                if (permission.isReadPermission()) candidates.add(permission.getUri());
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "cannot read folder grants: " + Trace.of(e));
            partial = true;
        }
        if (!current.isEmpty()) candidates.add(Uri.parse(current));
        LibraryCatalog.Identity rootId = BookDocuments.identity(root);
        LibraryCatalog.Identity currentId = BookDocuments.identity(current);
        Set<LibraryCatalog.Identity> missing = new HashSet<>();
        for (Uri access : candidates) {
            if (Thread.currentThread().isInterrupted()) break;
            LibraryCatalog.Identity id = BookDocuments.identity(access.toString());
            if (id == null || id.equals(rootId) || books.containsKey(id)) continue;
            try {
                try {
                    add(books, access, null, saved, now, discovered);
                } catch (BookDocuments.MissingFolderException e) {
                    if (id.equals(currentId) || libraryFolders.contains(id)) throw e;
                    if (missing.add(id)) Log.i(TAG, "a granted folder is missing");
                }
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "cannot scan granted folder: " + Trace.of(e));
                partial = true;
            }
        }
        // The sample has no grant. Offer it when there are no other books; the current book is already a candidate.
        if (books.isEmpty() && !Thread.currentThread().isInterrupted()) {
            Uri sample = SampleBook.tree();
            try {
                add(books, sample, null, saved, now, discovered);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "cannot scan sample book: " + Trace.of(e));
                partial = true;
            }
        }
        if (!Thread.currentThread().isInterrupted()) BookPlaces.applyDiscoveries(prefs, discovered);
        return new Result(rootName, rootEmpty, rootFailed, partial, new ArrayList<>(books.values()));
    }

    private <T> T ask(String what, Uri access, Callable<T> call) throws IOException {
        String provider = String.valueOf(access.getAuthority());
        try {
            return CALLS.ask(List.of(what, access.toString()), silent.contains(provider) ? SHORT_PATIENCE_MS : PATIENCE_MS, call);
        } catch (FolderCalls.NoAnswerException e) {
            silent.add(provider);
            throw e;
        }
    }

    /** @param folder its name; null if it is yet to be asked for */
    private void add(Map<LibraryCatalog.Identity, LibraryCatalog.Entry> books, Uri access, String folder,
                     Map<String, ?> saved, long now, SharedPreferences.Editor discovered) throws IOException {
        Found found = ask("book", access, () -> look(access, folder == null ? BookDocuments.name(cr, access) : folder));
        if (found == null) return;
        Metadata metadata = found.metadata;
        long firstSeen = BookPlaces.discovered(saved, discovered, found.key, now);
        books.put(found.id, new LibraryCatalog.Entry(found.id, access.toString(), found.key, found.folder,
                metadata.title.isEmpty() ? found.folder : metadata.title, metadata.author, firstSeen, found.modified));
    }

    /** Null if there is no book in the folder. May go on after the scan has stopped waiting: changes nothing of the scan. */
    private Found look(Uri access, String folder) throws IOException {
        List<BookDocuments.Document> files = BookDocuments.children(cr, access);
        BookDocuments.Document audio = null, text = null;
        int rank = 99;
        List<String> audioNames = new ArrayList<>();
        long modified = 0;
        for (BookDocuments.Document document : files) {
            // A provider changes the folder date even when only our progress is written. Version 0.1.0 also saved the recognized text as .md.
            if (FolderCopy.ownName(document.name()) || document.name().toLowerCase(java.util.Locale.ROOT).endsWith(".md")) continue;
            modified = Math.max(modified, document.modified());
            if (BookDocuments.audio(document)) {
                if (document.size() == 0) return null;
                audioNames.add(document.name());
                if (audio == null || BookDocuments.naturalOrder(document.name(), audio.name()) < 0) audio = document;
            }
            int r = BookDocuments.textRank(document);
            if (r < rank) {
                text = document;
                rank = r;
            }
        }
        if (audio == null || text != null && text.size() == 0) return null;
        String key = BookDocuments.positionKey(context, access, prefs, audioNames);

        LibraryCatalog.Identity id = BookDocuments.identity(access.toString());
        Metadata metadata = METADATA.get(id);
        if (metadata == null || !Objects.equals(metadata.text, text) || !metadata.audio.equals(audio)) {
            metadata = metadata(id, access, text, audio);
        }
        return new Found(id, key, folder, metadata, modified);
    }

    private Metadata metadata(LibraryCatalog.Identity id, Uri access,
                              BookDocuments.Document text, BookDocuments.Document audio) throws IOException {
        String title = "", author = "";
        boolean complete = true, titled = false;
        if (text != null) {
            FolderText.Shown shown = FolderText.metadata(() -> cr.openInputStream(BookDocuments.document(access, text.id())), text.name());
            if (shown.metadata() != null) {
                title = value(shown.metadata().title());
                author = value(shown.metadata().author());
                titled = true;
            } else {
                Log.w(TAG, "text of a book folder: " + Trace.of(shown.error()));
                complete = shown.state() == FolderText.State.BROKEN;   // the next visit may read it
            }
        }
        if (!titled) title = BookDocuments.name(cr, access);   // as the reading screen calls it
        if (title.isEmpty() || author.isEmpty()) {
            try (MediaMetadataRetriever media = new MediaMetadataRetriever()) {
                media.setDataSource(context, BookDocuments.document(access, audio.id()));
                if (title.isEmpty()) title = value(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM));
                if (author.isEmpty()) author = value(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR));
                if (author.isEmpty()) author = value(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST));
                if (author.isEmpty()) author = value(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
            } catch (Exception e) {
                complete = false;
                Log.w(TAG, "cannot read audio metadata: " + Trace.of(e));
            }
        }
        Metadata result = new Metadata(text, audio, title, author);
        // Keep fallback labels for this scan, but retry interrupted or failed reads on the next visit.
        if (complete && !Thread.currentThread().isInterrupted()) METADATA.put(id, result);
        return result;
    }

    private static String value(String text) { return text == null ? "" : Whitespace.strip(text); }
}
