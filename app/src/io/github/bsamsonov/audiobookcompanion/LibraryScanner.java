package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.Whitespace;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.util.Log;

import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Scans only the selected library's immediate subfolders and previously granted individual books. */
final class LibraryScanner {
    static final String PREF_ROOT = "library_tree";
    private static final String TAG = "AudiobookCompanion";
    private record Metadata(BookDocuments.Document text, BookDocuments.Document audio, String title, String author) {}
    // All scans run on the same executor. Explicit refresh discards the cache, including provider metadata with no timestamp.
    private static final Map<LibraryCatalog.Identity, Metadata> METADATA = new LinkedHashMap<>();

    record Result(String rootName, boolean rootEmpty, boolean rootFailed, boolean partial,
                  List<LibraryCatalog.Entry> books) {}

    private final Context context;
    private final ContentResolver cr;
    private final SharedPreferences prefs;

    LibraryScanner(Context context, SharedPreferences prefs) {
        this.context = context.getApplicationContext();
        cr = context.getContentResolver();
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
                rootName = BookDocuments.name(cr, tree);
                for (BookDocuments.Document child : BookDocuments.children(cr, tree)) {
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
                String folder;
                try {
                    folder = BookDocuments.name(cr, access);
                } catch (BookDocuments.MissingFolderException e) {
                    if (id.equals(currentId) || libraryFolders.contains(id)) throw e;
                    if (missing.add(id)) Log.i(TAG, "a granted folder is missing");
                    continue;
                }
                add(books, access, folder, saved, now, discovered);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "cannot scan granted folder: " + Trace.of(e));
                partial = true;
            }
        }
        // The sample has no grant. Offer it when there are no other books; the current book is already a candidate.
        if (books.isEmpty() && !Thread.currentThread().isInterrupted()) {
            Uri sample = SampleBook.tree();
            try {
                add(books, sample, BookDocuments.name(cr, sample), saved, now, discovered);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "cannot scan sample book: " + Trace.of(e));
                partial = true;
            }
        }
        if (!Thread.currentThread().isInterrupted()) BookPlaces.applyDiscoveries(prefs, discovered);
        return new Result(rootName, rootEmpty, rootFailed, partial, new ArrayList<>(books.values()));
    }

    private void add(Map<LibraryCatalog.Identity, LibraryCatalog.Entry> books, Uri access, String folder,
                     Map<String, ?> saved, long now, SharedPreferences.Editor discovered) throws IOException {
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
                if (document.size() == 0) return;
                audioNames.add(document.name());
                if (audio == null || BookDocuments.naturalOrder(document.name(), audio.name()) < 0) audio = document;
            }
            int r = BookDocuments.textRank(document);
            if (r < rank) {
                text = document;
                rank = r;
            }
        }
        if (audio == null || text != null && text.size() == 0) return;
        String key = BookDocuments.positionKey(context, access, prefs, audioNames);

        LibraryCatalog.Identity id = BookDocuments.identity(access.toString());
        Metadata metadata = METADATA.get(id);
        if (metadata == null || !Objects.equals(metadata.text, text) || !metadata.audio.equals(audio)) {
            metadata = metadata(id, access, text, audio);
        }
        String title = metadata.title.isEmpty() ? folder : metadata.title;
        String author = metadata.author;

        long firstSeen = BookPlaces.discovered(saved, discovered, key, now);
        books.put(id, new LibraryCatalog.Entry(id, access.toString(), key, folder,
                title, author, firstSeen, modified));
    }

    private Metadata metadata(LibraryCatalog.Identity id, Uri access,
                              BookDocuments.Document text, BookDocuments.Document audio) throws IOException {
        String title = "", author = "";
        if (text == null) title = BookDocuments.name(cr, access);   // as the reading screen calls it
        else try (InputStream in = cr.openInputStream(BookDocuments.document(access, text.id()))) {
            if (in == null) throw new IOException("Cannot open book text");
            Books.Metadata metadata = Books.metadata(in, text.name());
            title = value(metadata.title());
            author = value(metadata.author());
        }
        boolean complete = true;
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
