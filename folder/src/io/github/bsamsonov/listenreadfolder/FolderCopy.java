package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** A portable copy of one book's listening progress. Folder operations run on background threads. */
public final class FolderCopy {
    public interface Folder {
        List<Document> list() throws IOException;
        byte[] read(String id) throws IOException;
        String create(String name, String mime) throws IOException;
        void write(String id, byte[] bytes) throws IOException;
        String rename(String id, String name) throws IOException;
        void delete(String id) throws IOException;
        boolean writable() throws IOException;
        /** Whether a file missing in this list is a deleted one: all the audio of the book is there, and the text it was read with. */
        default boolean whole(List<Document> files) { return true; }
        /** Whether the text in this list is the one the book was read with. */
        default boolean sameText(List<Document> files) { return true; }
        /** Whether all the audio of the book is in this list, whatever the text is now. */
        default boolean allAudio(List<Document> files) { return whole(files); }
        /** A document piece by piece: the text of a book may be tens of megabytes. */
        default InputStream open(String id) throws IOException { return new ByteArrayInputStream(read(id)); }
        /** Writes a document from a stream, in place of what it had. */
        default void fill(String id, InputStream from) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] piece = new byte[1 << 16];
            for (int n; (n = from.read(piece)) != -1;) bytes.write(piece, 0, n);
            write(id, bytes.toByteArray());
        }
    }

    /** mime: null, modified: 0 and size: -1 if not known. */
    public record Document(String id, String name, String mime, long modified, long size) {
        Document(String id, String name) { this(id, name, null, 0, -1); }

        public BookFiles.Document file() { return new BookFiles.Document(id, name, mime, modified, size); }
    }
    enum Kind { ABSENT, VALID, FOREIGN, OTHER_TEXT, DAMAGED, UNREADABLE }
    enum Result { SAVED, NOTHING, GONE }
    private record Copy(Kind kind, byte[] bytes, long amount) {}
    /** id: null if the copy was read but neither exact name could be kept; blocked: it cannot be replaced now. */
    private record Main(String id, Copy copy, boolean blocked) {}
    private static final String MIME = "application/octet-stream";
    private final Folder folder;
    final File file;
    private final File mark, legacyMark, internalTemp, swap;
    /** The head of the map the reader has deleted, while no other text has come. Beside the mark, which goes on to the next copy. */
    private final File deleted;
    /** The head of the map that "saved" in the mark is about; empty: of another text. None if an earlier version has set the mark. */
    private final File savedHead;
    /** The value of the mark after {@link #leaveOtherText}: the map in .old is looked at although there is no other one. */
    private static final String LEFT = "left";
    private final String name, temp;
    /** The first line of the map of this text, or of the words heard without a text (ofText is false). */
    private final String head;
    private final boolean ofText;
    private final Supplier<Listened<?>> empty;
    /** The map restored is an earlier one. */
    private boolean returned;

    public FolderCopy(Folder folder, File file, File noBackup, Supplier<Listened<?>> empty) {
        this.folder = folder;
        this.file = file;
        this.empty = empty;
        mark = privateFile(noBackup, file, ".mark");
        legacyMark = new File(file.getPath() + ".mark");
        internalTemp = privateFile(noBackup, file, ".tmp");
        swap = privateFile(noBackup, file, ".swap");
        deleted = privateFile(noBackup, file, ".deleted");
        savedHead = privateFile(noBackup, file, ".saved");
        Listened<?> nothing = empty.get();
        head = nothing.head();
        ofText = nothing instanceof LiveMap;
        String base = ofText ? "readalong.map" : "readalong.heard";
        name = base + ".tsv";
        temp = base + ".tmp.tsv";
    }

    static File privateFile(File noBackup, File file, String suffix) {
        return new File(new File(noBackup, file.getParentFile().getName()), file.getName() + suffix);
    }

    private static final Map<String, Object> LOCKS = new ConcurrentHashMap<>();

    /**
     * Held while the copy of this file is read or written, inside the app and in the folder. Each file has its own: a folder that
     * does not answer stops its own book only. {@link #adopt} looks at the files of other books and also takes the class; nobody
     * may ask a folder while holding that.
     */
    public static Object lock(File file) { return LOCKS.computeIfAbsent(file.getAbsolutePath(), path -> new Object()); }

    public static void clearMark(File file, File noBackup) {
        privateFile(noBackup, file, ".mark").delete();
        new File(file.getPath() + ".mark").delete();
        privateFile(noBackup, file, ".deleted").delete();
        privateFile(noBackup, file, ".saved").delete();
    }

    /** The text added to the book is taken away: its map goes too, if {@link #leaveOtherText} has not put it by already. */
    public static void drop(File file, File noBackup) {
        synchronized (lock(file)) {
            file.delete();
            if (!LEFT.equals(value(privateFile(noBackup, file, ".mark")))) clearMark(file, noBackup);
        }
    }

    // Backup paths are literal. Move the old marks even for books that are not opened again.
    public static void migrateLocalFiles(File files, File noBackup) {
        for (String name : List.of("livemap", "heard")) {
            File directory = new File(files, name);
            discardTemps(directory);
            File[] marks = directory.listFiles((dir, file) -> file.endsWith(".tsv.mark"));
            if (marks == null) continue;
            File destination = new File(noBackup, name);
            if (!destination.isDirectory() && !destination.mkdirs()) continue;
            for (File old : marks) {
                File mark = new File(destination, old.getName());
                if (mark.exists()) old.delete();
                else old.renameTo(mark);
            }
        }
        File[] texts = new File(files, "texts").listFiles(File::isDirectory);
        if (texts != null) for (File directory : texts) discardTemps(directory);
    }

    private static void discardTemps(File directory) {
        File[] temps = directory.listFiles((dir, file) -> file.endsWith(".tmp"));
        if (temps != null) for (File tmp : temps) tmp.delete();
    }

    public static boolean ownName(String name) {
        return name.matches("(?i)readalong\\.(heard|map|place|text)(\\.tmp)?( \\(\\d+\\))?\\.tsv( \\(\\d+\\))?");
    }

    private static Copy of(Kind kind) { return new Copy(kind, null, 0); }

    private Copy inspect(byte[] bytes) throws IOException {
        Listened<?> sound = empty.get();
        if (bytes.length == 0) return of(Kind.DAMAGED);
        boolean heard = sound instanceof HeardText;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))) {
            String head = reader.readLine();
            if (heard ? !sound.head().equals(head) : !LiveMap.Head.is(head)) return of(Kind.FOREIGN);
            boolean otherText = !sound.head().equals(head);
            int words = otherText ? LiveMap.Head.parse(head).words() : 0;
            for (int f = 0; f < sound.files(); f++) {
                String line = reader.readLine();
                if (line == null) return of(Kind.DAMAGED);
                if (!Listened.AudioLine.is(line)) return of(line.startsWith("#part\t") || line.equals("#end") ? Kind.FOREIGN : Kind.DAMAGED);
                Listened.AudioLine audio = Listened.AudioLine.parse(line);
                if (!sound.sameAudio(audio, f)) return of(Kind.FOREIGN);
                audio.ms();   // a wrong one: damaged
            }
            String next = reader.readLine();
            if (next == null) return of(Kind.DAMAGED);
            if (Listened.AudioLine.is(next)) return of(Kind.FOREIGN);
            if (otherText) return of(((LiveMap) sound).validOtherText(new ByteArrayInputStream(bytes), head, words)
                    ? Kind.OTHER_TEXT : Kind.DAMAGED);
        } catch (IllegalArgumentException e) {
            return of(Kind.DAMAGED);
        }
        return sound.read(new ByteArrayInputStream(bytes)) ? new Copy(Kind.VALID, bytes, sound.covered()) : of(Kind.DAMAGED);
    }

    /** known: a copy looked at already. The same bytes are not read through again: that takes long. */
    private Copy inspect(byte[] bytes, Copy known) throws IOException {
        return known != null && known.kind == Kind.VALID && Arrays.equals(bytes, known.bytes) ? known : inspect(bytes);
    }

    private Copy local(File path) { return local(path, null); }

    private Copy local(File path, Copy known) {
        if (!path.isFile()) return of(Kind.ABSENT);
        try { return inspect(Files.readAllBytes(path.toPath()), known); }
        catch (IOException e) { return of(Kind.UNREADABLE); }
    }

    private Copy remote(String id, Copy known) {
        if (id == null) return of(Kind.ABSENT);
        try { return inspect(folder.read(id), known); }
        catch (IOException e) { return of(Kind.UNREADABLE); }
    }

    private static String id(List<Document> documents, String name) {
        for (Document d : documents) if (name.equals(d.name)) return d.id;
        return null;
    }

    private void deleteQuietly(String id) {
        try { folder.delete(id); } catch (IOException ignored) {}
    }

    /** A fully written temporary copy survives an interruption between delete and rename. */
    private Main main(List<Document> documents, Copy known) {
        String id = id(documents, name), tmp = id(documents, temp);
        Copy copy = remote(id, known);
        if (tmp == null) return new Main(id, copy, false);
        Copy spare = remote(tmp, copy.kind == Kind.VALID ? copy : known);
        // A read error cannot tell us that a copy is incomplete; one of other audio is not ours.
        if (spare.kind == Kind.UNREADABLE || spare.kind == Kind.FOREIGN) return id == null ? new Main(tmp, spare, true) : new Main(id, copy, true);
        if (copy.kind == Kind.UNREADABLE || copy.kind == Kind.FOREIGN) return new Main(id, copy, true);
        boolean whole = spare.kind == Kind.VALID || spare.kind == Kind.OTHER_TEXT;
        if (whole && copy.kind == Kind.DAMAGED) {
            try { folder.delete(id); } catch (IOException e) { return new Main(tmp, spare, true); }
            id = null;
        }
        if (id == null && whole) return promote(tmp, spare);
        deleteQuietly(tmp);
        return new Main(id, copy, false);
    }

    /** Gives the only complete copy its name. */
    private Main promote(String tmp, Copy copy) {
        try {
            String renamed = folder.rename(tmp, name);
            if (renamed.equals(id(folder.list(), name))) return new Main(renamed, copy, false);
            // Some providers change the requested name. Keep the data available for restore.
            try {
                String back = folder.rename(renamed, temp);
                if (back.equals(id(folder.list(), temp))) return new Main(back, copy, true);
            } catch (IOException ignored) {}
            return new Main(null, copy, true);
        } catch (IOException ignored) {
            // Rename can throw after changing the ID. Find whether either known name remains.
            try {
                List<Document> remaining = folder.list();
                String mainId = id(remaining, name);
                if (mainId != null) return new Main(mainId, copy, false);
                return new Main(id(remaining, temp), copy, true);
            } catch (IOException e) { return new Main(tmp, copy, true); }
        }
    }

    /** Whether the map of this text was in the folder: if it is not there now, the reader has deleted it. */
    private boolean saved() {
        return "saved".equals(markValue()) && (!savedHead.isFile() || value(savedHead).equals(head));
    }

    /** of: the head of the map that is in the folder now; empty if it is of another text. With "saved" already there it is as true. */
    private void markSaved(String of) throws IOException {
        if (!savedHead.isFile() || !value(savedHead).equals(of)) {
            writeFile(savedHead, new File(savedHead.getPath() + ".tmp"), of.getBytes(StandardCharsets.UTF_8));
        }
        mark("saved");
    }

    private String markValue() { return value(mark.exists() ? mark : legacyMark); }

    private static String value(File mark) {
        try { return new String(Files.readAllBytes(mark.toPath()), StandardCharsets.UTF_8); }
        catch (IOException e) { return ""; }
    }

    private void mark(String value) throws IOException {
        writeFile(mark, new File(mark.getPath() + ".tmp"), value.getBytes(StandardCharsets.UTF_8));
        legacyMark.delete();
    }

    static void writeFile(File file, File tmp, byte[] bytes) throws IOException {
        File dir = file.getParentFile(), tempDir = tmp.getParentFile();
        try {
            if (!dir.isDirectory() && !dir.mkdirs() || !tempDir.isDirectory() && !tempDir.mkdirs()) throw new IOException("no folder");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(bytes);
                out.getFD().sync();
            }
            if (!tmp.renameTo(file)) throw new IOException("rename");
        } finally { tmp.delete(); }
    }

    /** The map and the earlier one change places; what an interruption left is finished before the next look at them. */
    private static void swap(File file, File swap) {
        File old = new File(file.getPath() + ".old");
        if (!swap.exists() && !file.renameTo(swap)) return;
        if (!file.exists()) old.renameTo(file);
        swap.renameTo(file.exists() ? old : file);
    }

    /** A book that moved after an interruption looks for its map under the earlier key. */
    private void finishSwaps() {
        File[] swaps = swap.getParentFile().listFiles((dir, name) -> name.endsWith(".tsv.swap"));
        if (swaps != null) for (File left : swaps) {
            String name = left.getName();
            swap(new File(file.getParentFile(), name.substring(0, name.length() - ".swap".length())), left);
        }
    }

    private Copy adopt() throws IOException {
        File old = new File(file.getPath() + ".old");
        if (swap.exists()) swap(file, swap);
        Copy best = local(file);
        if (!file.exists() && !mark.exists() && !legacyMark.exists()) {
            finishSwaps();
            File[] others = file.getParentFile().listFiles((dir, name) -> name.endsWith(".tsv"));
            if (others != null) for (File other : others) {
                Copy copy = local(other);
                if (copy.kind == Kind.VALID && (best.kind != Kind.VALID || copy.amount > best.amount)) best = copy;
            }
            if (best.kind == Kind.VALID) writeFile(file, internalTemp, best.bytes);
        } else if (best.kind == Kind.ABSENT && LEFT.equals(markValue())) {
            // Its text has come back
            if (local(old).kind == Kind.VALID && old.renameTo(file)) best = local(file);
        } else if (best.kind == Kind.FOREIGN || best.kind == Kind.OTHER_TEXT) {
            // A file was missing for a while: the map of the whole book is the earlier one
            if (local(old).kind == Kind.VALID) {
                swap.getParentFile().mkdirs();
                if (best.kind == Kind.OTHER_TEXT) mark(LEFT);   // the mark was about that map, not about the one that comes back
                swap(file, swap);
                returned = true;
                best = local(file);
            }
        }
        // Also if the app was closed after that, before the words heard meanwhile were added
        if (best.kind == Kind.VALID && LEFT.equals(markValue())) returned = true;
        return best;
    }

    public void restore(Listened<?> sound) throws IOException {
        synchronized (lock(file)) {
            Copy internal;
            synchronized (FolderCopy.class) { internal = adopt(); }
            Main main;
            boolean whole;
            try {
                List<Document> documents = folder.list();
                whole = folder.whole(documents);
                main = main(documents, internal);
            } catch (IOException e) { read(sound, internal); return; }
            Copy copy = main.copy;
            if (copy.kind == Kind.ABSENT && (internal.kind == Kind.FOREIGN || internal.kind == Kind.OTHER_TEXT) && saved()) {
                // Some audio of the internal copy is missing: its files may be on their way, and it waits for them.
                // Or another phone has noticed the new text first: leaveOtherText does the rest
                mark("fresh");
            } else if (copy.kind == Kind.ABSENT && saved() && whole) {
                // Even if deletion fails, the old words must not be read again.
                forget();
                return;
            }
            if (copy.kind == Kind.VALID) {
                if (internal.kind != Kind.VALID || copy.amount > internal.amount) {
                    read(sound, copy);
                    preserveInvalid(file, internal.kind == Kind.VALID);
                    writeFile(file, internalTemp, copy.bytes);
                } else read(sound, internal);
                // If neither exact name could be kept, the internal copy must remain available.
                if (returned && LEFT.equals(markValue())) return;   // until heardTaken()
                if (main.id == null) mark("fresh");
                else markSaved(head);
            } else {
                read(sound, internal);
                if (copy.kind == Kind.OTHER_TEXT && !LEFT.equals(markValue())) {
                    if (main.id == null) mark("fresh");
                    else markSaved("");
                }
            }
        }
    }

    /**
     * Whether the words heard without a text are to be found in this one: its map is empty, or is an earlier one that came back.
     * Not if the reader has deleted its map: the book is to be listened to again (DATA-02).
     */
    public boolean takesHeard(Listened<?> map) {
        if (map.covered() > 0) return returned;
        synchronized (lock(file)) {
            try { return !Arrays.equals(Files.readAllBytes(deleted.toPath()), head.getBytes(StandardCharsets.UTF_8)); }
            catch (IOException e) { return true; }
        }
    }

    /** The words heard without a text have been looked for in the map of this one, and it is written: that is not done again. */
    public void heardTaken() throws IOException {
        synchronized (lock(file)) { if (file.isFile() && LEFT.equals(markValue())) mark("fresh"); }
    }

    /**
     * After the text of the book has changed or gone. A map of an earlier text goes to .old, where it waits for that text, and its
     * copy goes out of the folder. A copy without a map of the same text in this phone stays: it is of another phone, and the text
     * for it may be still on its way. It may go at any time, and that is no deletion of the map of the text that is here now.
     * Everything that is of other audio stays. After {@link #restore}, if the book has a text.
     */
    public void leaveOtherText() throws IOException {
        synchronized (lock(file)) {
            if (local(file).kind != Kind.OTHER_TEXT) return;
            byte[] map = Files.readAllBytes(file.toPath());
            String document = null;
            try {
                List<Document> documents = folder.list();
                Main main = main(documents, null);
                if (main.copy.kind == Kind.OTHER_TEXT && !main.blocked && folder.whole(documents) && folder.writable()) {
                    byte[] copy = folder.read(main.id);
                    if (firstLine(copy).equals(firstLine(map))) {
                        document = main.id;
                        if (copy.length > map.length) map = copy;   // another phone has heard more
                    }
                }
            } catch (IOException ignored) {}   // the copy stays until a map of the new text takes its place
            // Without a single stretch it is not worth the one that may be there
            if (new String(map, StandardCharsets.UTF_8).contains("\n#part\t")) writeFile(new File(file.getPath() + ".old"), internalTemp, map);
            mark(LEFT);   // before the copy goes: that is not a deletion by the reader
            deleted.delete();
            if (document != null) deleteQuietly(document);
            if (!file.delete() && file.isFile()) throw new IOException("Cannot leave the map of the earlier text");
        }
    }

    private static String firstLine(byte[] bytes) {
        int end = 0;
        while (end < bytes.length && bytes[end] != '\n') end++;
        return new String(bytes, 0, end, StandardCharsets.UTF_8);
    }

    static void preserveInvalid(File file, boolean valid) throws IOException {
        if (!valid && file.isFile() && !file.renameTo(new File(file.getPath() + ".old"))) {
            throw new IOException("Cannot preserve the old map");
        }
    }

    static void preserveInvalid(File file, Listened<?> sound) throws IOException {
        if (!file.isFile()) return;
        Listened<?> empty = sound instanceof LiveMap live
                ? new LiveMap(live.book(), "", sound.names, sound.sizes)
                : new HeardText("", sound.names, sound.sizes);
        boolean valid;
        try (var in = Files.newInputStream(file.toPath())) {
            valid = empty.read(in);
        } catch (IOException e) {
            valid = false;
        }
        preserveInvalid(file, valid);
    }

    void forget() throws IOException {
        preserveInvalid(file, local(file).kind == Kind.VALID);
        if (!file.delete() && file.isFile()) writeFile(file, internalTemp, new byte[0]);
        try {
            // Before the mark: after an interruption the deletion is noticed once more
            if (ofText) writeFile(deleted, new File(deleted.getPath() + ".tmp"), head.getBytes(StandardCharsets.UTF_8));
            mark("fresh");
        }
        catch (IOException e) {
            if (mark.exists() && !mark.delete() || legacyMark.exists() && !legacyMark.delete()) throw e;
        }   // a full disk: "saved" would mean deleted again and again
    }

    private static void read(Listened<?> sound, Copy copy) throws IOException {
        if (copy.kind == Kind.VALID) sound.read(new ByteArrayInputStream(copy.bytes));
    }

    /**
     * Not if the folder has another text now: its map may be there or on its way, and this one is of the text that is still on the
     * screen. With a part of the list missing that is not known, and a map of another text stays.
     */
    private boolean mayWrite(List<Document> documents, Copy there) {
        return !ofText || folder.sameText(documents) && (there.kind != Kind.OTHER_TEXT || folder.whole(documents));
    }

    Result save() throws IOException { return save(() -> false); }

    Result save(BooleanSupplier discarded) throws IOException {
        synchronized (lock(file)) {
            if (discarded.getAsBoolean()) return Result.NOTHING;
            List<Document> documents = folder.list();
            Main main = main(documents, null);
            // Not deleted if some audio is missing too: the folder is still being filled, and the copy may be on its way
            if (main.copy.kind == Kind.ABSENT && saved()) return folder.whole(documents) ? Result.GONE : Result.NOTHING;
            if (main.blocked && main.id == null) mark("fresh");   // no exact name is left: not a deletion
            if (main.copy.kind == Kind.FOREIGN || main.copy.kind == Kind.UNREADABLE) return Result.NOTHING;
            if (!mayWrite(documents, main.copy)) return Result.NOTHING;
            Copy internal = local(file, main.copy);
            if (main.copy.kind == Kind.VALID && main.copy.amount >= internal.amount) {
                if (main.id == null) mark("fresh");
                else markSaved(head);
                return Result.NOTHING;
            }
            if (main.blocked || internal.kind != Kind.VALID || internal.amount == 0 || !folder.writable() || discarded.getAsBoolean()) return Result.NOTHING;
            String tmp = null, renamed = null;
            boolean replacing = false;
            try {
                tmp = folder.create(temp, MIME);
                if (!tmp.equals(id(folder.list(), temp))) throw new IOException("Unexpected temporary name");
                folder.write(tmp, internal.bytes);
                if (!Arrays.equals(internal.bytes, folder.read(tmp))) throw new IOException("Incomplete copy");
                // The reader or another phone may have changed the folder while the temporary was written.
                List<Document> listed = folder.list();
                String current = id(listed, name);
                if (!java.util.Objects.equals(current, main.id)) {
                    return current == null && saved() && folder.whole(listed) ? Result.GONE : Result.NOTHING;
                }
                if (discarded.getAsBoolean() || !mayWrite(listed, main.copy)) return Result.NOTHING;
                replacing = true;
                if (main.id != null) folder.delete(main.id);
                renamed = folder.rename(tmp, name);
                tmp = null;
                if (!renamed.equals(id(folder.list(), name))) {
                    // No exact name remains. Do not mistake this failed publication for a deletion.
                    mark("fresh");
                    folder.delete(renamed);
                    renamed = null;
                    throw new IOException("Unexpected copy name");
                }
                markSaved(head);
                return Result.SAVED;
            } catch (IOException e) {
                // Delete can throw after removing the old document. Only clean up if it is still there,
                // or if we never tried to remove it.
                try {
                    List<Document> left = folder.list();
                    String current = id(left, name);
                    if (!replacing || main.id != null && main.id.equals(current)) {
                        String abandoned = tmp == null ? id(left, temp) : tmp;
                        if (abandoned != null) deleteQuietly(abandoned);
                        tmp = null;
                    } else if (current == null && id(left, temp) == null) {
                        mark("fresh");
                        if (renamed != null) deleteQuietly(renamed);
                    }
                } catch (IOException ignored) {
                    if (renamed != null) mark("fresh");
                }
                throw e;
            } finally {
                if (tmp != null && !replacing) deleteQuietly(tmp);
            }
        }
    }
}
