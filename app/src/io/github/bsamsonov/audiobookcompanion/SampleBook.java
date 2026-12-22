package io.github.bsamsonov.audiobookcompanion;

import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsProvider;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import static android.provider.DocumentsContract.Document.*;

/** One read-only book, accessed by the app like any other document tree. */
public final class SampleBook extends DocumentsProvider {
    private static final String AUTHORITY = "io.github.bsamsonov.audiobookcompanion.sample";
    private static final String FOLDER = "sample";
    private static final String NAME = "A Scandal in Bohemia";
    private static final Map<String, String> TYPES = Map.of(
            NAME + ".mp3", "audio/mpeg", NAME + ".epub", "application/epub+zip",
            NAME + ".sync.tsv", "text/tab-separated-values");
    private static final String[] COLUMNS = {COLUMN_DOCUMENT_ID, COLUMN_DISPLAY_NAME, COLUMN_MIME_TYPE,
            COLUMN_FLAGS, COLUMN_LAST_MODIFIED, COLUMN_SIZE};
    private File directory;

    static Uri tree() { return DocumentsContract.buildTreeDocumentUri(AUTHORITY, FOLDER); }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor queryRoots(String[] projection) {
        return new MatrixCursor(projection == null ? new String[]{DocumentsContract.Root.COLUMN_ROOT_ID} : projection);
    }

    @Override public boolean isChildDocument(String parent, String document) {
        return FOLDER.equals(parent) && TYPES.containsKey(document);
    }

    @Override public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection == null ? COLUMNS : projection);
        add(cursor, id);
        return cursor;
    }

    @Override public Cursor queryChildDocuments(String parent, String[] projection, String sortOrder) throws FileNotFoundException {
        if (!FOLDER.equals(parent)) throw new FileNotFoundException(parent);
        MatrixCursor cursor = new MatrixCursor(projection == null ? COLUMNS : projection);
        for (String id : TYPES.keySet()) add(cursor, id);
        return cursor;
    }

    private void add(MatrixCursor cursor, String id) throws FileNotFoundException {
        boolean folder = FOLDER.equals(id);
        File file = folder ? null : file(id);
        MatrixCursor.RowBuilder row = cursor.newRow();
        row.add(COLUMN_DOCUMENT_ID, id);
        row.add(COLUMN_DISPLAY_NAME, folder ? NAME : id);
        row.add(COLUMN_MIME_TYPE, folder ? MIME_TYPE_DIR : TYPES.get(id));
        row.add(COLUMN_FLAGS, 0);
        row.add(COLUMN_LAST_MODIFIED, folder ? null : file.lastModified());
        row.add(COLUMN_SIZE, folder ? null : file.length());
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("The sample is read-only");
        return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private synchronized File file(String id) throws FileNotFoundException {
        if (!TYPES.containsKey(id)) throw new FileNotFoundException(id);
        if (directory == null) {
            File dir = new File(getContext().getNoBackupFilesDir(), "sample");
            try {
                // The version code need not change between builds.
                long installed = getContext().getPackageManager().getPackageInfo(getContext().getPackageName(), 0).lastUpdateTime;
                SampleFiles.prepare(dir, Long.toString(installed), List.copyOf(TYPES.keySet()),
                        name -> getContext().getAssets().open("demo/" + name));
                directory = dir;
            } catch (IOException | PackageManager.NameNotFoundException e) {
                FileNotFoundException failed = new FileNotFoundException("Cannot prepare sample book");
                failed.initCause(e);
                throw failed;
            }
        }
        return new File(directory, id);
    }
}
