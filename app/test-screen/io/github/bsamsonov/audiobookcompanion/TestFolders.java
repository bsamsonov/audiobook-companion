package io.github.bsamsonov.audiobookcompanion;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsProvider;

import org.robolectric.Robolectric;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** The storage of the phone: the folders of a temporary folder of the computer, given out the way Android does. */
final class TestFolders extends DocumentsProvider {
    static final String AUTHORITY = "test.folders";
    private static final String TOP = "top";

    private File top;
    private static volatile Listing held;

    static Listing holdFiles(File folder, String... missing) {
        if (held != null) throw new AssertionError("Already holding " + held.folder);
        return held = new Listing(folder, List.of(missing));
    }

    /** The first listing of this folder waits; the missing names affect only that answer. */
    static final class Listing implements AutoCloseable {
        private final File folder;
        private final List<String> missing;
        private final AtomicBoolean taken = new AtomicBoolean();
        private final CountDownLatch asked = new CountDownLatch(1), answer = new CountDownLatch(1);

        private Listing(File folder, List<String> missing) {
            this.folder = folder;
            this.missing = missing;
        }

        void waiting() { await(asked, "listing was not asked for"); }

        private List<String> files(File from) {
            if (!folder.equals(from) || !taken.compareAndSet(false, true)) return List.of();
            asked.countDown();
            await(answer, "listing was not released");
            return missing;
        }

        private void await(CountDownLatch latch, String message) {
            try {
                if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError(folder + ": " + message);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(folder + ": " + message, e);
            }
        }

        @Override public void close() {
            held = null;
            answer.countDown();
        }
    }

    private static List<String> missing(File folder) {
        Listing listing = held;
        return listing == null ? List.of() : listing.files(folder);
    }
    /** The storage lets nothing be written and says so in the flags of the documents. */
    static boolean readOnly;
    /** The flags promise writing, and it fails all the same, with this kind of error: a FileNotFoundException or a SecurityException. */
    static Class<? extends Exception> writeError;
    /** How many times a document was asked to be written or made and was refused. */
    static int refused;

    private static void allowWriting() throws FileNotFoundException {
        if (!readOnly && writeError == null) return;
        refused++;
        if (writeError == SecurityException.class) throw new SecurityException("not allowed to write");
        throw new FileNotFoundException("cannot write");
    }

    /** Robolectric asks for a table without a Bundle, which Android and its DocumentsProvider do no more. */
    public static final class Door extends ContentProvider {
        private final TestFolders folders = new TestFolders();

        @Override public void attachInfo(Context c, ProviderInfo info) {
            super.attachInfo(c, info);
            folders.attachInfo(c, info);
        }

        @Override public boolean onCreate() { return true; }
        @Override public Cursor query(Uri u, String[] columns, String where, String[] values, String order) { return folders.query(u, columns, null, null); }
        @Override public String getType(Uri u) { return folders.getType(u); }
        @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException { return folders.openFile(u, mode); }
        @Override public Bundle call(String method, String arg, Bundle extras) { return folders.call(method, arg, extras); }
        @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri u, ContentValues v, String where, String[] values) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri u, String where, String[] values) { throw new UnsupportedOperationException(); }
    }

    static TestFolders install(File top) {
        ProviderInfo info = new ProviderInfo();
        info.name = Door.class.getName();
        info.authority = AUTHORITY;
        info.exported = true;
        info.grantUriPermissions = true;
        info.readPermission = info.writePermission = android.Manifest.permission.MANAGE_DOCUMENTS;
        TestFolders made = Robolectric.buildContentProvider(Door.class).create(info).get().folders;
        made.top = top;
        readOnly = false;
        writeError = null;
        refused = 0;
        return made;
    }

    /** As the reader chooses a folder in the window of the system. */
    static Uri tree(String path) { return DocumentsContract.buildTreeDocumentUri(AUTHORITY, TOP + "/" + path); }

    private File file(String id) { return id.equals(TOP) ? top : new File(top, id.substring(TOP.length() + 1)); }

    private String id(File f) { return f.equals(top) ? TOP : TOP + "/" + top.toPath().relativize(f.toPath()); }

    private static String type(File f) {
        if (f.isDirectory()) return Document.MIME_TYPE_DIR;
        String name = f.getName();
        return name.endsWith(".mp3") ? "audio/mpeg" : name.endsWith(".epub") ? "application/epub+zip" : "application/octet-stream";
    }

    private void add(MatrixCursor table, File f) {
        MatrixCursor.RowBuilder row = table.newRow();
        for (String column : table.getColumnNames()) {
            row.add(column, switch (column) {
                case Document.COLUMN_DOCUMENT_ID -> id(f);
                case Document.COLUMN_DISPLAY_NAME -> f.getName();
                case Document.COLUMN_MIME_TYPE -> type(f);
                case Document.COLUMN_SIZE -> f.length();
                case Document.COLUMN_LAST_MODIFIED -> f.lastModified();
                case Document.COLUMN_FLAGS -> readOnly ? 0 : f.isDirectory() ? Document.FLAG_DIR_SUPPORTS_CREATE
                        : Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME;
                default -> null;
            });
        }
    }

    private static MatrixCursor table(String[] columns) {
        return new MatrixCursor(columns != null ? columns : new String[]{Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS});
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor queryRoots(String[] columns) { return new MatrixCursor(columns == null ? new String[0] : columns); }

    @Override public boolean isChildDocument(String parent, String child) { return child.equals(parent) || child.startsWith(parent + "/"); }

    @Override public Cursor queryDocument(String id, String[] columns) throws FileNotFoundException {
        MatrixCursor table = table(columns);
        add(table, existing(id));
        return table;
    }

    @Override public Cursor queryChildDocuments(String parent, String[] columns, String order) throws FileNotFoundException {
        MatrixCursor table = table(columns);
        File[] inside = existing(parent).listFiles();
        if (inside != null) for (File f : inside) add(table, f);
        return table;
    }

    @Override public Cursor queryChildDocuments(String parent, String[] columns, Bundle args) throws FileNotFoundException {
        List<String> missing = missing(file(parent));
        if (missing.isEmpty()) return super.queryChildDocuments(parent, columns, args);
        MatrixCursor table = table(columns);
        File[] inside = existing(parent).listFiles();
        if (inside != null) for (File f : inside) if (!missing.contains(f.getName())) add(table, f);
        return table;
    }

    private File existing(String id) throws FileNotFoundException {
        File f = file(id);
        refuse(f);
        if (!f.exists()) throw new FileNotFoundException(id);
        return f;
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal cancel) throws FileNotFoundException {
        if (mode.contains("w")) allowWriting();
        return ParcelFileDescriptor.open(existing(id), ParcelFileDescriptor.parseMode(mode));
    }

    @Override public String createDocument(String parent, String mime, String name) throws FileNotFoundException {
        allowWriting();
        File f = new File(existing(parent), name);
        try {
            if (!(mime.equals(Document.MIME_TYPE_DIR) ? f.mkdir() : f.createNewFile())) throw new FileNotFoundException("already there: " + name);
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        return id(f);
    }

    @Override public void deleteDocument(String id) throws FileNotFoundException {
        if (!existing(id).delete()) throw new FileNotFoundException("not deleted: " + id);
    }

    @Override public String renameDocument(String id, String name) throws FileNotFoundException {
        File from = existing(id), to = new File(from.getParentFile(), name);
        if (to.exists() || !from.renameTo(to)) throw new FileNotFoundException("not renamed: " + id);
        return id(to);
    }

    // ---------------------------------------------------------------- access taken back

    /** Folders the app has no access to any more; every test has its own, under its own temporary folder. */
    private static final java.util.Set<File> REFUSED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    static void access(File folder, boolean given) {
        if (given) REFUSED.remove(folder);
        else REFUSED.add(folder);
    }

    private static void refuse(File asked) {
        for (File f = asked; f != null; f = f.getParentFile()) {
            if (REFUSED.contains(f)) throw new SecurityException("Permission Denial: " + asked.getName());
        }
    }
}
