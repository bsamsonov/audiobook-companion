package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.AloudBooks;
import io.github.bsamsonov.listenreadfolder.FolderCalls;
import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.FolderText;
import io.github.bsamsonov.listenreadfolder.LibraryCatalog;
import io.github.bsamsonov.listenreadkit.core.Words;
import io.github.bsamsonov.listenreadsound.SoundFile;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.SystemClock;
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
import java.util.function.BiConsumer;

/**
 * Scans the selected library: its immediate subfolders and, where the phone can read aloud, the books without audio in them and
 * beside them. Without a library there is the open book.
 */
final class LibraryScanner {
    static final String PREF_ROOT = "library_tree";
    private static final String TAG = "AudiobookCompanion";
    private record Metadata(BookDocuments.Document text, BookDocuments.Document audio, String title, String author) {}
    // Explicit refresh discards the cache, including provider metadata with no timestamp.
    private static final Map<LibraryCatalog.Identity, Metadata> METADATA = Collections.synchronizedMap(new HashMap<>());
    static final FolderCalls CALLS = new FolderCalls();
    /** A folder on the network may need seconds; after one that gave no answer the others of its provider get less. */
    static final long PATIENCE_MS = 10_000, SHORT_PATIENCE_MS = 3_000;

    private record Root(String name, List<BookDocuments.Document> children) {}
    /** What a folder says about its book. */
    private record Found(LibraryCatalog.Identity id, String key, String folder, Metadata metadata, long modified) {}
    /** A folder has a book with audio, or files that may be books without it, or neither. */
    private record Look(Found book, List<BookDocuments.Document> texts) {
        static final Look NOTHING = new Look(null, List.of());
    }

    /** A book without audio whose file is yet to be read. */
    private record Late(Uri parent, BookDocuments.Document file) {}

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

    /** @param known gets the name of the library and the books known at once, if there are others whose files are yet to be read */
    Result scan(String root, String current, boolean refreshMetadata, BiConsumer<String, List<LibraryCatalog.Entry>> known) {
        long started = SystemClock.elapsedRealtime(), first = 0;
        List<Late> late = new ArrayList<>();
        if (refreshMetadata) {
            METADATA.clear();
        }
        Map<String, ?> saved = prefs.getAll();
        Map<LibraryCatalog.Identity, LibraryCatalog.Entry> books = new LinkedHashMap<>();
        String rootName = "";
        boolean rootFailed = false, rootEmpty = false, partial = false;
        long now = System.currentTimeMillis();
        SharedPreferences.Editor discovered = prefs.edit();
        AloudScan aloud = Aloud.available(context) ? new AloudScan(this, context, refreshMetadata, now) : null;
        if (!root.isEmpty()) {
            Uri tree = Uri.parse(root);
            try {
                Root found = ask("library", tree, () -> new Root(BookDocuments.name(cr, tree), BookDocuments.children(cr, tree)));
                rootName = found.name;
                for (BookDocuments.Document child : found.children) {
                    if (Thread.currentThread().isInterrupted()) break;
                    if (!child.directory()) continue;
                    Uri access = BookDocuments.document(tree, child.id());
                    try {
                        List<BookDocuments.Document> texts = add(books, access, child.name(), saved, now, discovered);
                        if (aloud != null) partial |= !add(books, aloud, tree, access, texts, late);
                    } catch (IOException | RuntimeException e) {
                        Log.w(TAG, "cannot scan book folder: " + Trace.of(e));
                        partial = true;
                    }
                }
                if (aloud != null) partial |= !add(books, aloud, tree, tree, AloudBooks.of(found.children, true), late);
                first = SystemClock.elapsedRealtime() - started;
                if (!late.isEmpty() && !books.isEmpty() && !Thread.currentThread().isInterrupted()) {
                    // A book chosen there ends the scan, and the dates of these are to stay
                    saveDiscoveries(discovered, aloud);
                    known.accept(rootName, new ArrayList<>(books.values()));
                }
                for (Late text : late) partial |= !add(books, aloud, tree, text.parent, List.of(text.file), null);
                rootEmpty = !partial && books.isEmpty();
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "cannot scan library folder: " + Trace.of(e));
                rootFailed = true;
            }
        }

        // A folder of books is listed as it is. With no books in it, or no such folder yet, the open book is the list.
        if (books.isEmpty() && !current.isEmpty() && !Thread.currentThread().isInterrupted()) {
            try {
                if (aloud == null || !aloud.has(current)) add(books, Uri.parse(current), null, saved, now, discovered);
                else {
                    LibraryCatalog.Entry open = aloud.open(current);
                    if (open != null) books.put(open.identity(), open);
                }
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "cannot scan the open book: " + Trace.of(e));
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
        if (!Thread.currentThread().isInterrupted()) {
            saveDiscoveries(discovered, aloud);
        }
        Log.i(TAG, "library: " + books.size() + " books in " + (SystemClock.elapsedRealtime() - started) + " ms, the known ones in " + first
                + " ms, files read for the language: " + late.size());
        return new Result(rootName, rootEmpty, rootFailed, partial, new ArrayList<>(books.values()));
    }

    private void saveDiscoveries(SharedPreferences.Editor discovered, AloudScan aloud) {
        BookPlaces.applyDiscoveries(prefs, discovered);
        if (aloud != null) aloud.saveDiscoveries();
    }

    <T> T ask(String what, Uri access, Callable<T> call) throws IOException {
        String provider = String.valueOf(access.getAuthority());
        try {
            return CALLS.ask(List.of(what, access.toString()), silent.contains(provider) ? SHORT_PATIENCE_MS : PATIENCE_MS, call);
        } catch (FolderCalls.NoAnswerException e) {
            silent.add(provider);
            throw e;
        }
    }

    /**
     * @param late gets the files that are yet to be read; null to read them now
     * @return false if some of the files could not be read
     */
    private static boolean add(Map<LibraryCatalog.Identity, LibraryCatalog.Entry> books, AloudScan aloud, Uri tree, Uri parent,
                               List<BookDocuments.Document> texts, List<Late> late) {
        boolean all = true;
        for (BookDocuments.Document text : texts) {
            if (Thread.currentThread().isInterrupted()) break;
            if (late != null && !aloud.known(tree, text)) {
                late.add(new Late(parent, text));
                continue;
            }
            try {
                LibraryCatalog.Entry book = aloud.book(tree, parent, text);
                if (book != null) books.put(book.identity(), book);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "cannot scan a book without audio: " + Trace.of(e));
                all = false;
            }
        }
        return all;
    }

    /**
     * Adds the book with audio of the folder.
     *
     * @param folder its name; null if it is yet to be asked for
     * @return the files of a folder without audio that may be books
     */
    private List<BookDocuments.Document> add(Map<LibraryCatalog.Identity, LibraryCatalog.Entry> books, Uri access, String folder,
                                             Map<String, ?> saved, long now, SharedPreferences.Editor discovered) throws IOException {
        Look look = ask("book", access, () -> look(access, folder == null ? BookDocuments.name(cr, access) : folder));
        Found found = look.book;
        if (found == null) return look.texts;
        Metadata metadata = found.metadata;
        long firstSeen = BookPlaces.discovered(saved, discovered, found.key, now);
        books.put(found.id, new LibraryCatalog.Entry(found.id, access.toString(), found.key, found.folder,
                metadata.title.isEmpty() ? found.folder : metadata.title, metadata.author, firstSeen, found.modified));
        return look.texts;
    }

    /** May go on after the scan has stopped waiting: changes nothing of the scan. */
    private Look look(Uri access, String folder) throws IOException {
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
                if (document.size() == 0) return Look.NOTHING;
                audioNames.add(document.name());
                if (audio == null || BookDocuments.naturalOrder(document.name(), audio.name()) < 0) audio = document;
            }
            int r = BookDocuments.textRank(document);
            if (r < rank) {
                text = document;
                rank = r;
            }
        }
        if (audio == null) return new Look(null, AloudBooks.of(files, false));
        if (text != null && text.size() == 0) return Look.NOTHING;
        String key = BookDocuments.positionKey(context, access, prefs, audioNames);

        LibraryCatalog.Identity id = BookDocuments.identity(access.toString());
        Metadata metadata = METADATA.get(id);
        if (metadata == null || !Objects.equals(metadata.text, text) || !metadata.audio.equals(audio)) {
            metadata = metadata(id, access, text, audio);
        }
        return new Look(new Found(id, key, folder, metadata, modified), List.of());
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
                Uri uri = BookDocuments.document(access, audio.id());
                SoundFile.open(context, uri, audio.name(), audio.mime(), media);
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

    private static String value(String text) { return text == null ? "" : Words.strip(text); }
}
