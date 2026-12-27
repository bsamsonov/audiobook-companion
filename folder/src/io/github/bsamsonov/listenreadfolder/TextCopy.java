package io.github.bsamsonov.listenreadfolder;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * The copy in the folder of the book of the text the reader has added: it goes with the folder to another phone. The text inside
 * the app stays the one that is read. Which file in the folder is ours says the mark, never the name alone: no other file is
 * written over or deleted. Folder operations run on background threads.
 */
public final class TextCopy {
    static final String TEMP = "readalong.text.tmp.tsv";
    private static final String MIME = "application/octet-stream";

    public enum Look {
        /** The text of the folder, if it has one; nothing inside the app takes its place. */
        FOLDER,
        /** The text inside the app, to be copied to the folder. */
        INSIDE,
        /** The text inside the app; its copy in the folder is ours. */
        OWN,
        /** The reader has deleted the copy from the folder: the text is forgotten. */
        DELETED
    }

    /** copy: our file as it is in the list now; null if it is not there, and always unless the look is {@link Look#OWN}. */
    public record Found(Look look, FolderCopy.Document copy) {}

    /**
     * What is known of the file we have put into the folder. modified: 0 if not known. confirmed: the copy has been seen under its
     * name. The mark is written before the rename; until then the name may belong to a file of the reader. audio: how many audio
     * files were beside the copy when it was seen last.
     */
    private record Mark(String name, long size, long modified, String sha, boolean confirmed, int audio) {}

    private final FolderCopy.Folder folder;
    /** Where the text is kept inside the app. */
    private final File dir;
    private final File mark;

    public TextCopy(FolderCopy.Folder folder, File dir, File noBackup) {
        this.folder = folder;
        this.dir = dir;
        mark = mark(dir, noBackup);
    }

    static File mark(File dir, File noBackup) { return FolderCopy.privateFile(noBackup, dir, ".copy"); }

    /**
     * The book has moved with its folder: the mark of the earlier place comes along, unconfirmed, so the file that arrives there is
     * taken for ours only by its content. False if there is no mark to take.
     */
    static boolean carryMark(File from, File dir, File noBackup) throws IOException {
        Mark known = read(mark(from, noBackup));
        if (known == null) return false;
        // Without the lock of the mark: AddedFile.class is held here, and AddedFile.replace takes the two the other way round.
        // So the temporary file has a name of its own
        keep(mark(dir, noBackup), ".carry.tmp", new Mark(known.name, known.size, known.modified, known.sha, false, known.audio));
        return true;
    }

    /** The text inside the app is another one now: a copy made of the earlier one is not looked after any more. */
    static void forgetOther(File dir, File noBackup, File text) {
        File file = mark(dir, noBackup);
        Mark known = read(file);
        try {
            if (known != null && known.sha.equals(sha(text))) return;
        } catch (IOException e) {}   // not known to be the same text: the mark goes
        file.delete();
    }

    /** What the list of the folder means for the text. Nothing is written to the folder. */
    public Found look(List<FolderCopy.Document> files) {
        synchronized (FolderCopy.lock(mark)) {
            File inside = AddedFile.of(dir);
            Mark known = read(mark);
            if (known != null && inside == null) {
                mark.delete();
                known = null;
            }
            // Never renamed: whatever has the name of the copy is not ours, and nothing missing has been deleted by the reader
            if (known != null && !known.confirmed && named(files, TEMP) != null) {
                mark.delete();
                known = null;
            }
            if (known == null) {
                FolderCopy.Document text = best(files);
                if (text == null) return new Found(inside == null ? Look.FOLDER : Look.INSIDE, null);
                // The folder has come here with the copy, without its mark: that file is the text now
                if (inside != null && same(text, inside)) inside.delete();
                return new Found(Look.FOLDER, null);
            }
            FolderCopy.Document copy = named(files, known.name);
            if (copy != null) {
                boolean sure = sure(known, files);
                return compare(sure ? counted(known, audio(files)) : known, copy, inside, sure);
            }
            if (text(files)) return new Found(Look.FOLDER, null);
            // With less audio than there was the folder is not all there, even if the book was opened with no more
            if (!folder.whole(files) || audio(files) < known.audio) return new Found(Look.OWN, null);
            // The mark stays while the text does: after an interruption this is noticed once more
            if (inside.delete() || !inside.exists()) mark.delete();
            return new Found(Look.DELETED, null);
        }
    }

    /** Whether the name of the copy says anything: in a part of the list our temporary file may be just not seen, and the file the reader's. */
    private boolean sure(Mark known, List<FolderCopy.Document> files) {
        return known.confirmed || folder.allAudio(files) && audio(files) >= known.audio;
    }

    /** The copy is in a list with so much audio. If that cannot be written down now, it is at the next look. */
    private Mark counted(Mark known, int audio) {
        if (known.audio == audio) return known;
        Mark value = new Mark(known.name, known.size, known.modified, known.sha, known.confirmed, audio);
        try { keep(value); } catch (IOException ignored) {}
        return value;
    }

    /** The text file the book takes, as {@link BookFiles#folder} chooses it; null if there is none. */
    private static FolderCopy.Document best(List<FolderCopy.Document> files) {
        FolderCopy.Document best = null;
        for (var d : files) if (book(d) && (best == null || BookFiles.textRank(d.file()) < BookFiles.textRank(best.file()))) best = d;
        return best;
    }

    /** Whether the document has the very bytes of the file. False if not read. */
    private boolean same(FolderCopy.Document document, File file) {
        if (document.size() >= 0 && document.size() != file.length()) return false;
        try {
            return sha(file).equals(sha(document.id()));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private Found compare(Mark known, FolderCopy.Document copy, File inside, boolean sure) {
        // One the provider tells for the first time has nothing to be compared with: the content is read once, and the mark learns it
        boolean sameSize = copy.size() < 0 || known.size == copy.size();
        boolean sameDate = copy.modified() <= 0 || known.modified == copy.modified();
        // Before the copy is confirmed size and date prove nothing: only the content makes the file ours
        if (known.confirmed && sameSize && sameDate) return new Found(Look.OWN, copy);
        try {
            if (known.sha.equals(sha(copy.id()))) {
                if (sure) keep(new Mark(known.name, copy.size(), copy.modified(), known.sha, true, known.audio));
                return new Found(Look.OWN, copy);
            }
        } catch (IOException | RuntimeException e) {   // not read: still taken for ours
            return new Found(Look.OWN, copy);
        }
        // Another file has taken the place of ours. It counts only if it can be read as a book, and is not ours cut short
        if (FolderText.read(() -> folder.open(copy.id()), copy.name()).state() != FolderText.State.READ || cutShort(copy.id(), inside)) {
            return new Found(Look.OWN, copy);
        }
        // The mark stays while the text does, as in look and remove: after an interruption this is noticed once more
        if (sure && (inside.delete() || !inside.exists())) mark.delete();
        return new Found(Look.FOLDER, null);
    }

    /** Whether the document is the beginning of the text and no more: a copy still on its way, or broken. True if not read. */
    private boolean cutShort(String id, File text) {
        try (InputStream part = folder.open(id); InputStream all = new FileInputStream(text)) {
            byte[] piece = new byte[1 << 16], own = new byte[1 << 16];
            long length = 0;
            for (int n; (n = part.read(piece)) != -1;) {
                for (int at = 0, read; at < n; at += read) {
                    read = all.read(own, at, n - at);
                    if (read < 0) return false;
                }
                for (int i = 0; i < n; i++) if (piece[i] != own[i]) return false;
                length += n;
            }
            return length < text.length();
        } catch (IOException | RuntimeException e) {
            return true;
        }
    }

    /**
     * Puts the text into a folder that has none. Written under a temporary name and read back first: an unfinished file never has
     * the name of a book. Null if there is no new copy.
     */
    public FolderCopy.Document copy() throws IOException {
        synchronized (FolderCopy.lock(mark)) {
            File inside = AddedFile.of(dir);
            if (inside == null || !folder.writable()) return null;
            String name = inside.getName();
            List<FolderCopy.Document> files = folder.list();
            if (!free(files)) return null;
            mark.delete();   // of an unfinished copy: without its temporary file it would pass for a deleted one
            for (var d : files) if (TEMP.equals(d.name())) folder.delete(d.id());
            String sha = sha(inside);
            String tmp = folder.create(TEMP, MIME);
            boolean renaming = false;
            try {
                var made = byId(folder.list(), tmp);
                if (made == null || !TEMP.equals(made.name())) return null;
                try (InputStream in = new FileInputStream(inside)) { folder.fill(tmp, in); }
                if (!sha.equals(sha(tmp))) throw new IOException("Incomplete copy of the text");
                // The reader may have put a text there while ours was written
                files = folder.list();
                if (!free(files)) return null;
                // Before the rename: after an interruption right behind it our own file would pass for the reader's
                keep(new Mark(name, inside.length(), 0, sha, false, audio(files)));
                renaming = true;
            } finally {
                if (!renaming) deleteQuietly(tmp);
            }
            String renamed;
            try {
                renamed = folder.rename(tmp, name);
            } catch (IOException | RuntimeException e) {
                undo(tmp, name, sha);
                throw e;
            }
            // Without an answer from here on the mark stays: the next opening finds out
            files = folder.list();
            var copy = byId(files, renamed);
            if (copy == null || !name.equals(copy.name())) {   // the provider has chosen another name
                mark.delete();   // first: a file that is gone would pass for deleted by the reader
                deleteQuietly(renamed);
                return null;
            }
            keep(new Mark(name, copy.size(), copy.modified(), sha, true, audio(files)));
            return copy;
        }
    }

    /**
     * After a rename that failed. Only the file we have made is deleted, by its ID: what else the rename may have left is not known,
     * and a file with the bytes of the text may be the reader's.
     */
    private void undo(String tmp, String name, String sha) {
        try {
            List<FolderCopy.Document> files = folder.list();
            var left = byId(files, tmp);
            if (left == null || name.equals(left.name())) {
                var copy = named(files, name);
                if (copy != null && sha.equals(sha(copy.id()))) return;   // renamed after all
            }
            mark.delete();
            if (left != null && !name.equals(left.name())) deleteQuietly(tmp);
        } catch (IOException | RuntimeException ignored) {}   // not known what has happened: the mark stays
    }

    /**
     * Takes the added text away: its file in the folder if it is ours, then the text inside the app. False if the folder does not
     * answer or the file cannot be deleted; nothing is changed then.
     */
    public boolean remove() {
        synchronized (FolderCopy.lock(mark)) {
            Mark known = read(mark);
            if (known != null) {
                try {
                    List<FolderCopy.Document> files = folder.list();
                    var unfinished = known.confirmed ? null : named(files, TEMP);
                    if (unfinished != null) folder.delete(unfinished.id());   // never renamed: a file of this name is the reader's
                    else {
                        var copy = named(files, known.name);
                        // In a part of the list our file, or the temporary one, may be just not seen
                        if ((copy == null || !known.confirmed) && !folder.allAudio(files)) return false;
                        // In doubt it stays there: only the text inside goes
                        if (copy != null && sure(known, files) && known.sha.equals(sha(copy.id()))) folder.delete(copy.id());
                    }
                } catch (IOException | RuntimeException e) {
                    return false;
                }
            }
            File inside = AddedFile.of(dir);
            if (inside != null && !inside.delete() && inside.exists()) return false;
            mark.delete();
            return true;
        }
    }

    /** No text of any kind, and the list can be trusted. */
    private boolean free(List<FolderCopy.Document> files) { return !text(files) && folder.whole(files); }

    private static int audio(List<FolderCopy.Document> files) {
        return (int) files.stream().filter(d -> BookFiles.audio(d.file())).count();
    }

    private static boolean book(FolderCopy.Document d) { return BookFiles.textRank(d.file()) != 99; }

    private static boolean text(List<FolderCopy.Document> files) { return files.stream().anyMatch(TextCopy::book); }

    private static FolderCopy.Document named(List<FolderCopy.Document> files, String name) {
        for (var d : files) if (name.equals(d.name()) && !d.file().directory()) return d;
        return null;
    }

    private static FolderCopy.Document byId(List<FolderCopy.Document> files, String id) {
        for (var d : files) if (id.equals(d.id())) return d;
        return null;
    }

    private void deleteQuietly(String id) {
        try { folder.delete(id); } catch (IOException ignored) {}
    }

    private String sha(String id) throws IOException {
        try (InputStream in = folder.open(id)) { return sha(in); }
    }

    private static String sha(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) { return sha(in); }
    }

    /** Piece by piece: a book may be tens of megabytes. */
    private static String sha(InputStream in) throws IOException {
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        byte[] piece = new byte[1 << 16];
        for (int n; (n = in.read(piece)) != -1;) digest.update(piece, 0, n);
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b & 255));
        return hex.toString();
    }

    /** The name is last: it is the only part that could have a line break in it. */
    private void keep(Mark value) throws IOException { keep(mark, ".tmp", value); }

    private static void keep(File mark, String temporary, Mark value) throws IOException {
        String text = value.size + "\n" + value.modified + "\n" + value.sha + "\n" + (value.confirmed ? 1 : 0) + "\n" + value.audio + "\n"
                + value.name;
        FolderCopy.writeFile(mark, new File(mark.getPath() + temporary), text.getBytes(StandardCharsets.UTF_8));
    }

    /** Null if there is no mark or it cannot be read. */
    private static Mark read(File file) {
        try {
            String[] parts = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\n", 6);
            if (parts.length != 6 || !parts[2].matches("[0-9a-f]{64}") || parts[5].isEmpty()) return null;
            return new Mark(parts[5], Long.parseLong(parts[0]), Long.parseLong(parts[1]), parts[2], "1".equals(parts[3]),
                    Integer.parseInt(parts[4]));
        } catch (IOException | NumberFormatException e) {
            return null;
        }
    }
}
