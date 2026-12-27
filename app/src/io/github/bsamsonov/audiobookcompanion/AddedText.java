package io.github.bsamsonov.audiobookcompanion;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import io.github.bsamsonov.listenreadfolder.AddedFile;
import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.KeptFiles;
import io.github.bsamsonov.listenreadfolder.TextChange;
import io.github.bsamsonov.listenreadfolder.TextCopy;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** The text of a book chosen later for a folder with audio only: a copy inside the app, one folder for each book. */
final class AddedText extends AddedFile {

    /** The message is for the reader. */
    static final class Refused extends IOException {
        Refused(String message) { super(message); }
    }

    private AddedText() {}

    private static File dir(Context c, String key) {
        return KeptFiles.texts(c.getFilesDir(), key);
    }

    /** The text added to this book; null if there is none. */
    static File of(Context c, String key) {
        return of(dir(c, key));
    }

    /** The text of the book under its earlier key comes to the new one. False if it is there but could not be copied. */
    static boolean copy(Context c, String source, String key) {
        try {
            copy(dir(c, source), dir(c, key), c.getNoBackupFilesDir());
            return true;
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("AudiobookCompanion", "cannot move added text: " + Trace.of(e));
            return false;
        }
    }

    /**
     * The map of a text that is being added. file: where the map of the book is kept. If the book had this text before, what was
     * heard with it is only in the map put by then. Null if the text is not the one that is read aloud.
     */
    static LiveMap map(HeardText heard, BookWords words, File file) throws IOException {
        LiveMap live = new LiveMap(words, heard.title, heard.names, heard.sizes);
        File old = new File(file.getPath() + ".old");
        boolean earlier = false;
        if (old.isFile()) try (InputStream in = new FileInputStream(old)) { earlier = live.read(in); }
        catch (IOException e) { android.util.Log.w("AudiobookCompanion", "earlier map of the text: " + Trace.of(e)); }
        if (earlier) {
            LiveMap filled = new LiveMap(words, heard.title, heard.names, heard.sizes), map = TextChange.withHeard(live, heard, filled);
            // The text was good for what the map knows already, however little of that was found in it
            boolean news = filled.covered() > live.covered();
            return map != live || !news || belongs(heard, live) ? map : null;
        }
        heard.into(live);
        return belongs(heard, live) ? live : null;
    }

    /** Leaves a sign that a text is being added to this book; it goes away when {@link #add} ends, in whatever way. */
    static void begin(Context c, String key) {
        try {
            begin(c.getNoBackupFilesDir(), dir(c, key));
        } catch (IOException e) {
            android.util.Log.w("AudiobookCompanion", "text to add: " + Trace.of(e));   // add() meets the same trouble and tells it
        }
    }

    /**
     * True if the app was closed while a text was being added, and the text is lost. Tells it once. Only while nothing is being added.
     * @param again the book whose text is still known and will be added again; null if there is none
     */
    static boolean interrupted(Context c, String again) {
        return interrupted(c.getNoBackupFilesDir(), again == null ? null : dir(c, again));
    }

    /**
     * Copies the text and finds in it what has been heard so far. Not on the main thread.
     * @param chosen runs just before the text takes its place
     */
    static void add(Context c, String key, HeardText heard, Uri text, Runnable chosen) throws IOException {
        File dir = dir(c, key), copy = unfinished(c.getNoBackupFilesDir(), dir);
        try {
            String name = name(c.getContentResolver(), text);
            if (!isBook(name)) {
                throw new Refused(c.getString(R.string.add_not_a_book));
            }
            if (!copy.getParentFile().isDirectory() && !copy.getParentFile().mkdirs()) throw new IOException("no folder");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder");
            try (InputStream in = c.getContentResolver().openInputStream(text); OutputStream out = new FileOutputStream(copy)) {
                if (in == null) throw new IOException("Cannot open the file");
                byte[] piece = new byte[1 << 16];   // transferTo() came after Android 10
                for (int n; (n = in.read(piece)) > 0;) out.write(piece, 0, n);
            }
            BookWords words;
            try (InputStream in = new FileInputStream(copy)) {
                words = words(Books.open(in, name));
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("AudiobookCompanion", "text to add: " + Trace.of(e));
                throw new Refused(c.getString(R.string.add_broken));
            }
            if (!words.english()) throw new Refused(c.getString(R.string.add_not_english));
            File map = KeptFiles.map(c.getFilesDir(), key);
            LiveMap live = map(heard, words, map);
            if (live == null) throw new Refused(c.getString(R.string.add_mismatch));
            android.util.Log.d("AudiobookCompanion", "added text: " + live.snapshot().size() + " of " + heard.wordCount() + " words found");
            synchronized (FolderCopy.lock(map)) {
                FolderCopy.clearMark(map, c.getNoBackupFilesDir());   // of an earlier map: the new one would pass for deleted from the folder
                KeptFiles.write(live, map, c.getNoBackupFilesDir());
            }
            replace(copy, dir, name, c.getNoBackupFilesDir(), chosen);
        } finally {
            copy.delete();
        }
    }

    static TextCopy textCopy(Context c, String key, FolderCopy.Folder folder) {
        return new TextCopy(folder, dir(c, key), c.getNoBackupFilesDir());
    }

    /** Copies the added text to the folder of the book; null if there is no new copy. A folder that cannot take it is no error. */
    static FolderCopy.Document share(Context c, String key, FolderCopy.Folder folder) {
        try {
            return textCopy(c, key, folder).copy();
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("AudiobookCompanion", "copy of the added text: " + Trace.of(e));
            return null;
        }
    }

    /** The added text is gone already, see {@link TextCopy#remove}; its map goes too. */
    static void removeMap(Context c, String key) {
        FolderCopy.drop(KeptFiles.map(c.getFilesDir(), key), c.getNoBackupFilesDir());
    }

    private static String name(ContentResolver cr, Uri uri) {
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0).replace('/', '_');
        }
        return "";
    }
}
