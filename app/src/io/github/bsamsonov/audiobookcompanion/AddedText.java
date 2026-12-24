package io.github.bsamsonov.audiobookcompanion;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** The text of a book chosen later for a folder with audio only: a copy inside the app, one folder for each book. */
final class AddedText {
    /** With so many words heard it is seen whether the text is the right one, and so many of a hundred must be found in it. */
    private static final int ENOUGH_WORDS = 300, FOUND_PERCENT = 20;
    private static final String UNFINISHED = ".new.tmp";

    /** The message is for the reader. */
    static final class Refused extends IOException {
        Refused(String message) { super(message); }
    }

    private AddedText() {}

    private static File dir(Context c, String key) {
        return new File(new File(c.getFilesDir(), "texts"), ReadAlongPlayer.hash(key));
    }

    /** The text added to this book; null if there is none. */
    static File of(Context c, String key) {
        return of(dir(c, key));
    }

    static File of(File dir) {
        File[] files = dir.listFiles((d, name) -> !name.endsWith(".tmp"));
        return files == null || files.length == 0 ? null : files[0];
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

    static synchronized void copy(File source, File destination, File noBackup) throws IOException {
        File text = of(source);
        if (text == null) return;
        if (!destination.isDirectory() && !destination.mkdirs()) throw new IOException("no folder");
        File tmp = FolderCopy.privateFile(noBackup, destination, ".moved.tmp");
        if (!tmp.getParentFile().isDirectory() && !tmp.getParentFile().mkdirs()) throw new IOException("no folder");
        try {
            Files.copy(text.toPath(), tmp.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            // The copy in the folder moves with it, so the mark does too, before the text is there. Without one, a mark of the
            // new place stays only if it was made of this same text
            if (!TextCopy.carryMark(source, destination, noBackup)) TextCopy.forgetOther(destination, noBackup, tmp);
            if (!tmp.renameTo(new File(destination, text.getName()))) throw new IOException("rename");
            // A folder that came back may have the text it had before
            File[] others = destination.listFiles((d, name) -> !name.equals(text.getName()));
            if (others != null) for (File old : others) old.delete();
        } finally {
            tmp.delete();
        }
    }

    /** By the name: the files that are taken for the text in the folder of a book too. */
    static boolean isBook(String name) {
        return BookDocuments.textRank(new BookDocuments.Document("", name, "", 0, -1)) != 99;
    }

    /** Whether the text may be the one that is read aloud. While little has been heard, any text may be. */
    static boolean belongs(HeardText heard, LiveMap live) {
        return belong(heard.wordCount(), live.snapshot().size());
    }

    /** The same for so many words heard, of which so many are found in the text. */
    static boolean belong(int said, int found) { return said <= ENOUGH_WORDS || found * 100L >= said * (long) FOUND_PERCENT; }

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

    static BookWords words(Book book) {
        List<String> texts = new ArrayList<>();
        for (var block : book.blocks) texts.add(block.text);
        return new BookWords(texts);
    }

    /** Leaves a sign that a text is being added to this book; it goes away when {@link #add} ends, in whatever way. */
    static void begin(Context c, String key) { begin(c.getNoBackupFilesDir(), dir(c, key)); }

    static void begin(File noBackup, File dir) {
        File copy = unfinished(noBackup, dir);
        copy.getParentFile().mkdirs();
        try {
            copy.createNewFile();
        } catch (IOException e) {
            android.util.Log.w("AudiobookCompanion", "text to add: " + Trace.of(e));   // add() meets the same trouble and tells it
        }
    }

    private static File unfinished(File noBackup, File dir) { return FolderCopy.privateFile(noBackup, dir, UNFINISHED); }

    /**
     * True if the app was closed while a text was being added, and the text is lost. Tells it once. Only while nothing is being added.
     * @param again the book whose text is still known and will be added again; null if there is none
     */
    static boolean interrupted(Context c, String again) {
        return interrupted(c.getNoBackupFilesDir(), again == null ? null : dir(c, again));
    }

    static boolean interrupted(File noBackup, File again) {
        File[] left = new File(noBackup, "texts").listFiles((d, name) -> name.endsWith(UNFINISHED));
        boolean lost = false;
        if (left != null) for (File copy : left) {
            copy.delete();
            if (again == null || !copy.equals(unfinished(noBackup, again))) lost = true;
        }
        return lost;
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
            File map = MapMaker.file(c, key);
            LiveMap live = map(heard, words, map);
            if (live == null) throw new Refused(c.getString(R.string.add_mismatch));
            android.util.Log.d("AudiobookCompanion", "added text: " + live.snapshot().size() + " of " + heard.wordCount() + " words found");
            synchronized (FolderCopy.lock(map)) {
                FolderCopy.clearMark(map, c.getNoBackupFilesDir());   // of an earlier map: the new one would pass for deleted from the folder
                MapMaker.write(live, map, c.getNoBackupFilesDir());
            }
            replace(copy, dir, name, c.getNoBackupFilesDir(), chosen);
        } finally {
            copy.delete();
        }
    }

    /** The new text takes the place of the one the book had; the copy of that one in the folder is not looked after any more. */
    static void replace(File copy, File dir, String name, File noBackup, Runnable chosen) throws IOException {
        File mark = TextCopy.mark(dir, noBackup);
        synchronized (FolderCopy.lock(mark)) {   // before the class: who holds this one may be waiting for the folder
            synchronized (AddedText.class) {
                chosen.run();
                mark.delete();
                File old = of(dir);
                if (old != null) old.delete();
                if (!copy.renameTo(new File(dir, name))) throw new IOException("rename");
            }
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
        FolderCopy.drop(MapMaker.file(c, key), c.getNoBackupFilesDir());
    }

    private static String name(ContentResolver cr, Uri uri) {
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0).replace('/', '_');
        }
        return "";
    }
}
