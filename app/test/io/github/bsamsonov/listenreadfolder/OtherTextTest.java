package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.audiobookcompanion.AppInsides;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The map of the text a book had before: it goes out of use and out of the folder, and is there again when that text is (DATA-06). */
final class OtherTextTest {
    static final List<String> NAMES = List.of("a.mp3", "b.mp3");
    private static final long[] SIZES = {10, 20};
    private static final String MAP = "readalong.map.tsv", FIRST = "one two three", SECOND = "four five six";
    private static File root;
    private static int sequence;

    static final class Memory implements FolderCopy.Folder {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        boolean whole = true, writable = true, noList, noDelete;

        @Override public boolean whole(List<FolderCopy.Document> listed) { return whole; }
        @Override public List<FolderCopy.Document> list() throws IOException {
            if (noList) throw new IOException("list");
            return files.keySet().stream().map(name -> new FolderCopy.Document(name, name)).toList();
        }
        @Override public byte[] read(String id) { return files.get(id).clone(); }
        @Override public String create(String name, String mime) { files.put(name, new byte[0]); return name; }
        @Override public void write(String id, byte[] bytes) { files.put(id, bytes.clone()); }
        @Override public String rename(String id, String name) { files.put(name, files.remove(id)); return name; }
        @Override public void delete(String id) throws IOException {
            if (noDelete) throw new IOException("delete");
            files.remove(id);
        }
        @Override public boolean writable() { return writable; }
    }

    private record Phone(Memory folder, File dir) {
        File file() { return new File(new File(dir, "livemap"), "book.tsv"); }
        File old() { return new File(file().getPath() + ".old"); }
        File noBackup() { return new File(dir, "no-backup"); }
        /** text: null if the book has none. */
        FolderCopy copy(String text) { return new FolderCopy(folder, file(), noBackup(), () -> map(text, 0)); }
        /** Opens the book as the screen does; what is known of this text. */
        long open(String text) throws IOException {
            LiveMap map = map(text, 0);
            FolderCopy copy = copy(text);
            if (text != null) copy.restore(map);
            copy.leaveOtherText();
            return map.covered();
        }
        void listen(String text, long to) throws IOException {
            AppInsides.write(map(text, to), file(), noBackup());
            copy(text).save();
        }
    }

    private static Phone phone(Memory folder) { return new Phone(folder, new File(root, "phone" + sequence++)); }

    static LiveMap map(String text, long to) {
        LiveMap map = new LiveMap(new BookWords(text == null ? List.of() : List.of(text)), "Book", NAMES, SIZES);
        if (to > 0) HeardInsides.hear(map, 0, 0, to, false);
        return map;
    }

    static byte[] bytes(String text, long to) throws IOException {
        var out = new java.io.ByteArrayOutputStream();
        map(text, to).write(out);
        return out.toByteArray();
    }

    private static void same(byte[] expected, File file) throws IOException { eq(true, Arrays.equals(expected, Files.readAllBytes(file.toPath()))); }

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("other-text").toFile();
        try {
            goneAndBack();
            replaced();
            kept();
            keeper();
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("OtherTextTest: OK");
    }

    private static void goneAndBack() throws Exception {
        Phone p = phone(new Memory());
        eq(0L, p.open(FIRST));
        p.listen(FIRST, 100);
        eq(true, p.folder.files.containsKey(MAP));
        for (int i = 0; i < 2; i++) {   // opened twice without a text
            p.open(null);
            eq(false, p.file().exists());
            eq(false, p.folder.files.containsKey(MAP));
            same(bytes(FIRST, 100), p.old());
        }
        eq(100L, p.open(FIRST));
        eq(false, p.old().exists());
        eq(FolderCopy.Result.SAVED, p.copy(FIRST).save());
        // From here on a deletion is one again
        p.folder.files.remove(MAP);
        eq(FolderCopy.Result.GONE, p.copy(FIRST).save());
        eq(0L, p.open(FIRST));
        eq(0L, p.open(FIRST));
    }

    private static void replaced() throws Exception {
        Phone p = phone(new Memory());
        p.listen(FIRST, 100);
        eq(0L, p.open(SECOND));
        eq(false, p.file().exists());
        eq(false, p.folder.files.containsKey(MAP));
        // Not a word heard with the second text, only the lengths of the files: the first map is worth more
        p.listen(SECOND, 0);
        p.open(null);
        same(bytes(FIRST, 100), p.old());
        eq(0L, p.open(SECOND));
        p.listen(SECOND, 50);
        eq(100L, p.open(FIRST));
        same(bytes(SECOND, 50), p.old());
        eq(FolderCopy.Result.SAVED, p.copy(FIRST).save());
        eq(true, Arrays.equals(bytes(FIRST, 100), p.folder.files.get(MAP)));
        eq(50L, p.open(SECOND));
        same(bytes(FIRST, 100), p.old());
    }

    private static void kept() throws Exception {
        // The phone has never had that text: the copy is of another phone, and the text may be still on its way
        Phone p = phone(new Memory());
        p.folder.files.put(MAP, bytes(FIRST, 100));
        p.open(null);
        eq(0L, p.open(SECOND));
        eq(true, p.folder.files.containsKey(MAP));
        eq(100L, p.open(FIRST));

        // Other audio, or not all of it is listed: that is not about the text
        p = phone(new Memory());
        p.listen(FIRST, 100);
        new FolderCopy(p.folder, p.file(), p.noBackup(),
                () -> new LiveMap(new BookWords(List.of()), "Book", List.of("a.mp3"), new long[]{10})).leaveOtherText();
        same(bytes(FIRST, 100), p.file());
        eq(true, p.folder.files.containsKey(MAP));
        p.folder.whole = false;
        p.open(null);
        same(bytes(FIRST, 100), p.old());
        eq(true, p.folder.files.containsKey(MAP));

        // Another phone has heard more with the same text: that is what is kept
        p = phone(new Memory());
        p.listen(FIRST, 100);
        LiveMap longer = map(FIRST, 100);
        HeardInsides.hear(longer, 1, 0, 300, false);
        var out = new java.io.ByteArrayOutputStream();
        longer.write(out);
        p.folder.files.put(MAP, out.toByteArray());
        p.open(null);
        same(out.toByteArray(), p.old());
        eq(400L, p.open(FIRST));

        // The copy of a text of another phone stays
        p = phone(new Memory());
        p.listen(FIRST, 100);
        p.folder.files.put(MAP, bytes("seven eight", 70));
        p.open(null);
        eq(true, Arrays.equals(bytes("seven eight", 70), p.folder.files.get(MAP)));
        eq(100L, p.open(FIRST));

        // A folder that does not answer or cannot be changed: the map goes out of use all the same and comes back
        for (int i = 0; i < 3; i++) {
            p = phone(new Memory());
            p.listen(FIRST, 100);
            p.folder.noList = i == 0;
            p.folder.writable = i != 1;
            p.folder.noDelete = i == 2;
            p.open(null);
            eq(false, p.file().exists());
            eq(0L, p.open(SECOND));
            eq(100L, p.open(FIRST));
        }
    }

    /** The book is open and its last words are not in the file yet. */
    private static void keeper() throws Exception {
        Phone p = phone(new Memory());
        p.listen(FIRST, 100);
        int[] changes = {0};
        HeardKeeper<HeardKeeper.Job> keeper = new HeardKeeper<>(new Object(), new HeardKeeper.Outside() {
            @Override public long now() { return 5_000_000; }
            @Override public void write(Listened<?> sound, File file) throws IOException { AppInsides.write(sound, file, p.noBackup()); }
            @Override public void queue(String key, Runnable task) { task.run(); }
            @Override public void later(Runnable task, long ms) { throw new AssertionError("no failures here"); }
            @Override public void changed() { changes[0]++; }
            @Override public void failed(String what, Exception e) { throw new AssertionError(what, e); }
        });
        HeardKeeper.Job job = new HeardKeeper.Job("book", map(FIRST, 200), p.file(), p.copy(FIRST));
        keeper.open(job, () -> {});
        job.unsaved = true;
        keeper.leave(p.copy(null));
        eq(true, keeper.retired(job.sound));
        eq(1, changes[0]);
        same(bytes(FIRST, 200), p.old());
        // The book without a text is open: nothing of the job is written any more
        job.unsaved = true;
        keeper.open(null, () -> {});
        eq(false, p.file().exists());
        eq(false, p.folder.files.containsKey(MAP));
    }
}
