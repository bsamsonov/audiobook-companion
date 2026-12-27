package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.LiveMap;

import io.github.bsamsonov.listenreadkit.text.Book;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The file of a text added to a book, in the folder the app keeps for it: one text there, the unfinished one apart. {@code AddedText}
 * reads what the reader has chosen.
 */
public class AddedFile {
    /** With so many words heard it is seen whether the text is the right one, and so many of a hundred must be found in it. */
    private static final int ENOUGH_WORDS = 300, FOUND_PERCENT = 20;
    private static final String UNFINISHED = ".new.tmp";

    public AddedFile() {}

    /** The text in this folder; null if there is none. */
    public static File of(File dir) {
        File[] files = dir.listFiles((d, name) -> !name.endsWith(".tmp"));
        return files == null || files.length == 0 ? null : files[0];
    }

    public static BookWords words(Book book) {
        List<String> texts = new ArrayList<>();
        for (var block : book.blocks) texts.add(block.text);
        return new BookWords(texts);
    }

    public static synchronized void copy(File source, File destination, File noBackup) throws IOException {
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
    public static boolean isBook(String name) {
        return BookFiles.textRank(new BookFiles.Document("", name, "", 0, -1)) != 99;
    }

    /** Whether the text may be the one that is read aloud. While little has been heard, any text may be. */
    public static boolean belongs(HeardText heard, LiveMap live) {
        return belong(heard.wordCount(), live.snapshot().size());
    }

    /** The same for so many words heard, of which so many are found in the text. */
    static boolean belong(int said, int found) { return said <= ENOUGH_WORDS || found * 100L >= said * (long) FOUND_PERCENT; }

    /** Leaves a sign that a text is being added. */
    public static void begin(File noBackup, File dir) throws IOException {
        File copy = unfinished(noBackup, dir);
        copy.getParentFile().mkdirs();
        copy.createNewFile();
    }

    public static File unfinished(File noBackup, File dir) { return FolderCopy.privateFile(noBackup, dir, UNFINISHED); }

    /** See {@code AddedText.interrupted}. */
    public static boolean interrupted(File noBackup, File again) {
        File[] left = new File(noBackup, "texts").listFiles((d, name) -> name.endsWith(UNFINISHED));
        boolean lost = false;
        if (left != null) for (File copy : left) {
            copy.delete();
            if (again == null || !copy.equals(unfinished(noBackup, again))) lost = true;
        }
        return lost;
    }

    /** The new text takes the place of the one the book had; the copy of that one in the folder is not looked after any more. */
    public static void replace(File copy, File dir, String name, File noBackup, Runnable chosen) throws IOException {
        File mark = TextCopy.mark(dir, noBackup);
        synchronized (FolderCopy.lock(mark)) {   // before the class: who holds this one may be waiting for the folder
            synchronized (AddedFile.class) {
                if (!copy.isFile()) throw new IOException("no new text");   // the old one stays
                chosen.run();
                mark.delete();
                File old = of(dir);
                if (old != null) old.delete();
                if (!copy.renameTo(new File(dir, name))) throw new IOException("rename");
            }
        }
    }
}
