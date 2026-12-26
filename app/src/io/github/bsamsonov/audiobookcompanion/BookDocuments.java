package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadsound.SoundFile;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.media.MediaMetadataRetriever;
import android.util.Log;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.Bundle;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static android.provider.DocumentsContract.Document.*;

/** A tree grant and documents accessed through it. The document ID identifies the book. */
final class BookDocuments {
    record Document(String id, String name, String mime, long modified, long size) {
        boolean directory() { return MIME_TYPE_DIR.equals(mime); }
    }

    static final class FolderLoadingException extends IOException {
        FolderLoadingException() { super("The folder is still loading"); }
    }

    static final class MissingFolderException extends IOException {
        MissingFolderException(Throwable cause) { super("Cannot read the folder name", cause); }
    }

    static final class NoAudioException extends IOException {
        /** Its name, if the reader has just chosen it. */
        final String folder;

        NoAudioException() { this(null); }
        NoAudioException(String folder) {
            super("No audio in the folder");
            this.folder = folder;
        }
    }

    private BookDocuments() {}

    static LibraryCatalog.Identity identity(String access) {
        if (access == null || access.isEmpty()) return null;
        try {
            Uri uri = Uri.parse(access);
            if (!"content".equals(uri.getScheme()) || uri.getAuthority() == null || !DocumentsContract.isTreeUri(uri)) return null;
            return new LibraryCatalog.Identity(uri.getAuthority(), documentId(uri));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Whether both are grants to one folder. */
    static boolean sameFolder(String access, String other) {
        LibraryCatalog.Identity id = identity(access);
        return id != null && id.equals(identity(other));
    }

    static String documentId(Uri access) {
        // A child URI contains both the granted tree's ID and the actual document's ID.
        List<String> segments = access.getPathSegments();
        return segments.size() >= 4 && "document".equals(segments.get(2))
                ? DocumentsContract.getDocumentId(access) : DocumentsContract.getTreeDocumentId(access);
    }

    static String positionKey(Context context, Uri access, SharedPreferences prefs, List<String> audioNames) {
        ContentResolver cr = context.getContentResolver();
        LibraryCatalog.Identity id = identity(access.toString());
        String canonical = DocumentsContract.buildTreeDocumentUri(id.authority(), id.documentId()).toString();
        Set<LibraryCatalog.Identity> present = new HashSet<>(), gone = new HashSet<>();
        while (true) {
            Set<LibraryCatalog.Identity> unknown = new HashSet<>();
            // The player and the visit writer use the same preferences monitor.
            synchronized (prefs) {
                Map<String, ?> saved = prefs.getAll();
                String key = LibraryCatalog.positionKey(id, canonical, saved, BookDocuments::identity);
                // Another book with the same folder name keeps its place to itself.
                List<String> candidates = LibraryCatalog.movedCandidates(id, key, saved, BookDocuments::identity);
                candidates.removeIf(candidate -> present.contains(identity(candidate)));
                for (String candidate : candidates) unknown.add(identity(candidate));
                unknown.removeAll(gone);
                if (unknown.isEmpty()) {
                    String source = LibraryCatalog.movedPositionSource(candidates, saved, audioNames);
                    if (source == null) return key;
                    // The old place stays for a folder that comes back, for example with its card, but no other book takes it.
                    BookPlaces.move(context, prefs, saved, key, source, LibraryCatalog.movedCopies(candidates, saved, source));
                    return key;
                }
            }
            // The provider is asked outside the monitor.
            for (LibraryCatalog.Identity folder : unknown) (exists(cr, folder) ? present : gone).add(folder);
        }
    }

    private static boolean exists(ContentResolver cr, LibraryCatalog.Identity folder) {
        List<UriPermission> permissions = cr.getPersistedUriPermissions();
        List<LibraryCatalog.Identity> grants = new ArrayList<>();
        for (UriPermission p : permissions) grants.add(p.isReadPermission() ? identity(p.getUri().toString()) : null);
        return FolderAnswers.exists(folder, grants, i -> name(cr, document(permissions.get(i).getUri(), folder.documentId())));
    }

    static Uri document(Uri access, String id) {
        return DocumentsContract.buildDocumentUriUsingTree(access, id);
    }

    static String name(ContentResolver cr, Uri access) throws IOException {
        try (Cursor c = cr.query(document(access, documentId(access)), new String[]{COLUMN_DISPLAY_NAME},
                null, null, null)) {
            if (c == null) throw new MissingFolderException(null);
            checkQuery(c);
            if (!c.moveToFirst()) throw new MissingFolderException(null);
            if (c.getString(0) != null) return c.getString(0);
        } catch (Exception e) {
            // Providers can wrap the missing-file error of the folder document.
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof SecurityException) throw e;
                if (cause instanceof FileNotFoundException) throw new MissingFolderException(e);
            }
            throw e;
        }
        throw new IOException("Cannot read the folder name");
    }

    private static void checkQuery(Cursor c) throws IOException {
        Bundle extras = c.getExtras();
        if (extras.getBoolean(DocumentsContract.EXTRA_LOADING)) throw new FolderLoadingException();
        String error = extras.getString(DocumentsContract.EXTRA_ERROR);
        if (error != null) throw new IOException(error);
    }

    static List<Document> children(ContentResolver cr, Uri access) throws IOException {
        Uri uri = DocumentsContract.buildChildDocumentsUriUsingTree(access, documentId(access));
        List<Document> files = new ArrayList<>();
        try (Cursor c = cr.query(uri, new String[]{COLUMN_DOCUMENT_ID, COLUMN_DISPLAY_NAME, COLUMN_MIME_TYPE,
                COLUMN_LAST_MODIFIED, COLUMN_SIZE}, null, null, null)) {
            if (c == null) throw new IOException("Cannot list the folder");
            checkQuery(c);
            while (c.moveToNext()) {
                if (c.getString(0) == null || c.getString(0).isEmpty() || c.getString(1) == null || c.getString(1).isEmpty()) throw new IOException("Incomplete folder listing");
                files.add(new Document(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.isNull(4) ? -1 : c.getLong(4)));
            }
        }
        return files;
    }

    enum FolderKind { BOOK, LIBRARY, EMPTY }

    static FolderKind folderKind(List<Document> files, Function<Document, List<Document>> children) {
        return folderKind(files, children, false);
    }

    /** @param texts whether books without audio count: they make a library of a folder that has no audio itself */
    static FolderKind folderKind(List<Document> files, Function<Document, List<Document>> children, boolean texts) {
        if (files.stream().anyMatch(BookDocuments::audio)) return FolderKind.BOOK;
        if (texts && !AloudBooks.of(files, true).isEmpty()) return FolderKind.LIBRARY;
        for (Document d : files) {
            if (!d.directory()) continue;
            List<Document> inside = children.apply(d);
            if (inside.stream().anyMatch(BookDocuments::audio) || texts && !AloudBooks.of(inside, false).isEmpty()) return FolderKind.LIBRARY;
        }
        return FolderKind.EMPTY;
    }

    static FolderKind folderKind(ContentResolver cr, Uri tree, List<Document> files, boolean texts) throws IOException {
        IOException[] unread = {null};
        FolderKind kind = folderKind(files, d -> {
            try {
                Uri folder = document(tree, d.id());
                return LibraryScanner.CALLS.ask(List.of("kind", folder.toString()), LibraryScanner.PATIENCE_MS, () -> children(cr, folder));
            } catch (IOException | RuntimeException e) {
                Log.w("AudiobookCompanion", "cannot scan book folder: " + Trace.of(e));
                unread[0] = e instanceof FolderCalls.NoAnswerException ? new FolderLoadingException() : e instanceof IOException io ? io : new IOException(e);
                return List.of();
            }
        }, texts);
        if (kind == FolderKind.EMPTY && unread[0] != null) throw unread[0];   // not known to be without audio
        return kind;
    }

    /** What of a book is in its folder: the audio in the order of the names and the best text, null if there is none. */
    record Folder(List<Document> audio, Document text) {
        List<String> names() {
            List<String> names = new ArrayList<>();
            for (Document d : audio) names.add(d.name);
            return names;
        }

        long[] sizes() { return audio.stream().mapToLong(Document::size).toArray(); }

        List<Uri> uris(Uri access) {
            List<Uri> uris = new ArrayList<>();
            for (Document d : audio) uris.add(document(access, d.id));
            return uris;
        }
    }

    static Folder folder(List<Document> files) {
        List<Document> audio = new ArrayList<>();
        Document text = null;
        for (Document d : files) {
            if (audio(d)) audio.add(d);
            else if (textRank(d) < (text == null ? 99 : textRank(text))) text = d;
        }
        audio.sort(Comparator.comparing(Document::name, BookDocuments::naturalOrder));
        return new Folder(audio, text);
    }

    /** "ch2" before "ch10". */
    static int naturalOrder(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char x = a.charAt(i), y = b.charAt(j);
            if (Character.isDigit(x) && Character.isDigit(y)) {
                int si = i, sj = j;
                while (si < a.length() && a.charAt(si) == '0') si++;
                while (sj < b.length() && b.charAt(sj) == '0') sj++;
                int ei = si, ej = sj;
                while (ei < a.length() && Character.isDigit(a.charAt(ei))) ei++;
                while (ej < b.length() && Character.isDigit(b.charAt(ej))) ej++;
                if (ei - si != ej - sj) return Integer.compare(ei - si, ej - sj);
                int d = a.substring(si, ei).compareTo(b.substring(sj, ej));
                if (d != 0) return d;
                i = ei;
                j = ej;
            } else {
                int d = Character.compare(Character.toLowerCase(x), Character.toLowerCase(y));
                if (d != 0) return d;
                i++;
                j++;
            }
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }

    static long audioDuration(Context context, Uri uri) {
        try (MediaMetadataRetriever media = new MediaMetadataRetriever()) {
            SoundFile.open(context, uri, media);
            return Long.parseLong(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch (Exception e) {
            Log.w("AudiobookCompanion", "audio duration: " + Trace.of(e));
            return 0;
        }
    }

    /** A map made on a computer for an earlier version. It is not read, and it is neither audio nor a text. */
    private static boolean computerMap(Document document) {
        return !document.directory() && !FolderCopy.ownName(document.name) && document.name.toLowerCase(Locale.ROOT).endsWith(".sync.tsv");
    }

    static boolean audio(Document document) {
        if (document.directory() || FolderCopy.ownName(document.name) || computerMap(document)) return false;
        String lower = document.name.toLowerCase(Locale.ROOT);
        String mime = document.mime;
        if (lower.matches(".*\\.(m3u|m3u8|pls|md)") || "audio/x-mpegurl".equals(mime)
                || "audio/x-scpls".equals(mime) || "audio/mpegurl".equals(mime)) return false;
        return mime != null && mime.startsWith("audio/") || lower.matches(".*\\.(mp3|m4a|m4b|ogg|opus|aac|flac|wav)");
    }

    static int textRank(Document document) {
        if (document.directory() || FolderCopy.ownName(document.name) || audio(document) || computerMap(document)) return 99;
        String lower = document.name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".epub") ? 0 : lower.endsWith(".fb2") ? 1 : lower.endsWith(".fb2.zip") ? 2
                : lower.endsWith(".zip") ? 3 : 99;
    }
}
