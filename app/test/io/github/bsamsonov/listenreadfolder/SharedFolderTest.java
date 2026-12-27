package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.audiobookcompanion.AppInsides;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Phones that share the folder of a book notice its new text at different times: none of them takes that for a deleted map. */
final class SharedFolderTest {
    private static final String MAP = "readalong.map.tsv", BOOK = "book.epub";
    private static final String FIRST = "one two three", SECOND = "four five six", THIRD = "seven eight nine ten";
    private static File root;
    private static int sequence;

    /** The folder as one phone sees it, with the text it has read the book from. */
    private static class View implements FolderCopy.Folder {
        final Map<String, byte[]> files;
        final FolderCopy.Folder known;

        View(Map<String, byte[]> files) {
            this.files = files;
            known = AppInsides.documentFolder(null, null, OtherTextTest.NAMES, list().stream()
                    .filter(d -> d.name().equals(BOOK)).map(FolderCopy.Document::file).findAny().orElse(null));
        }

        @Override public boolean whole(List<FolderCopy.Document> listed) { return known.whole(listed); }
        @Override public boolean sameText(List<FolderCopy.Document> listed) { return known.sameText(listed); }
        @Override public List<FolderCopy.Document> list() {
            return files.entrySet().stream().map(f -> new FolderCopy.Document(f.getKey(), f.getKey(), null, 0, f.getValue().length)).toList();
        }
        @Override public byte[] read(String id) { return files.get(id).clone(); }
        @Override public String create(String name, String mime) { files.put(name, new byte[0]); return name; }
        @Override public void write(String id, byte[] bytes) { files.put(id, bytes.clone()); }
        @Override public String rename(String id, String name) { files.put(name, files.remove(id)); return name; }
        @Override public void delete(String id) { files.remove(id); }
        @Override public boolean writable() { return true; }
    }

    private static final class Phone {
        final Map<String, byte[]> files;
        final File dir = new File(root, "phone" + sequence++), file = new File(new File(dir, "livemap"), "book.tsv");
        private String text;
        private FolderCopy copy;

        Phone(Map<String, byte[]> files) { this.files = files; }

        /** Opens the book as the screen does; what is known of its text. */
        long open() throws IOException {
            text = files.containsKey(BOOK) ? new String(files.get(BOOK), StandardCharsets.UTF_8) : null;
            String now = text;
            LiveMap map = OtherTextTest.map(text, 0);
            copy = new FolderCopy(new View(files), file, new File(dir, "no-backup"), () -> OtherTextTest.map(now, 0));
            if (text != null) copy.restore(map);
            copy.leaveOtherText();
            return map.covered();
        }
        /** The same, but the app is closed right after the map is read. */
        void openInterrupted() throws IOException {
            text = new String(files.get(BOOK), StandardCharsets.UTF_8);
            new FolderCopy(new View(files), file, new File(dir, "no-backup"), () -> OtherTextTest.map(text, 0)).restore(OtherTextTest.map(text, 0));
        }
        void hear(long to) throws IOException { AppInsides.write(OtherTextTest.map(text, to), file, new File(dir, "no-backup")); }
        /** The book is still open with the text it was read from. */
        FolderCopy.Result save() throws IOException {
            FolderCopy.Result result = copy.save();
            if (result == FolderCopy.Result.GONE) copy.forget();   // as HeardKeeper does
            return result;
        }
    }

    private static Map<String, byte[]> folder(String text) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (String name : OtherTextTest.NAMES) files.put(name, new byte[0]);
        text(files, text);
        return files;
    }

    /** text: null if it is deleted. */
    private static void text(Map<String, byte[]> files, String text) {
        if (text == null) files.remove(BOOK);
        else files.put(BOOK, text.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("shared-folder").toFile();
        try {
            for (String next : Arrays.asList(THIRD, null)) stillOpen(next);
            openedLater();
            notItsOwn();
            waiting();
            backAgain();
            lateWriter();
            interrupted();
            partList();
            upgradeInterrupted();
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("SharedFolderTest: OK");
    }

    private static Phone[] two(Map<String, byte[]> files) throws IOException {
        Phone a = new Phone(files), b = new Phone(files);
        a.open();
        a.hear(100);
        eq(FolderCopy.Result.SAVED, a.save());
        eq(100L, b.open());
        return new Phone[]{a, b};
    }

    /** The other phone has taken the map of the earlier text out of the folder; this one still shows that text. */
    private static void stillOpen(String next) throws Exception {
        Phone[] phones = two(folder(FIRST));
        Phone a = phones[0], b = phones[1];
        text(a.files, next);
        eq(0L, a.open());
        eq(false, a.files.containsKey(MAP));
        eq(FolderCopy.Result.NOTHING, b.save());
        eq(true, Arrays.equals(OtherTextTest.bytes(FIRST, 100), Files.readAllBytes(b.file.toPath())));
        // With the text it had, that is a deletion by the reader
        text(a.files, FIRST);
        eq(FolderCopy.Result.GONE, b.save());
        eq(0L, b.open());
    }

    /** The map is out of the folder already when this phone opens the book with the new text: its own goes to .old and comes back. */
    private static void openedLater() throws Exception {
        Phone[] phones = two(folder(FIRST));
        Phone a = phones[0], b = phones[1];
        text(a.files, SECOND);
        a.open();
        eq(0L, b.open());
        eq(false, b.file.exists());
        text(a.files, FIRST);
        a.files.remove(MAP);
        eq(100L, b.open());
    }

    /** The copy in the folder is of a text this phone has not: when it goes, the map of the new text stays. */
    private static void notItsOwn() throws Exception {
        Phone[] phones = two(folder(FIRST));
        Phone a = phones[0], b = phones[1], c = new Phone(a.files);
        text(a.files, SECOND);
        eq(0L, c.open());
        eq(true, a.files.containsKey(MAP));
        c.hear(50);
        a.open();
        eq(false, a.files.containsKey(MAP));
        eq(50L, c.open());
        // The same if this phone has had the book open all the time, or has a map already
        text(a.files, FIRST);
        eq(100L, a.open());
        eq(FolderCopy.Result.SAVED, a.save());
        text(a.files, SECOND);
        eq(50L, c.open());
        a.open();
        eq(FolderCopy.Result.SAVED, c.save());
        c.files.remove(MAP);
        eq(FolderCopy.Result.GONE, c.save());
    }

    /** The map in .old waits for its text also while the folder has a copy of a third one. */
    private static void waiting() throws Exception {
        Phone[] phones = two(folder(FIRST));
        Phone a = phones[0];
        text(a.files, SECOND);
        a.open();
        a.files.put(MAP, OtherTextTest.bytes(THIRD, 70));
        for (int i = 0; i < 2; i++) eq(0L, a.open());
        text(a.files, FIRST);
        a.files.remove(MAP);
        eq(100L, a.open());
    }

    /** The first text is back, and the other phone has taken the map of the second one out of the folder: the first map is not deleted. */
    private static void backAgain() throws Exception {
        for (boolean oldMark : new boolean[]{false, true}) {
            Phone a = two(folder(FIRST))[0], c = new Phone(a.files);
            text(a.files, SECOND);
            eq(0L, a.open());
            a.hear(50);
            eq(FolderCopy.Result.SAVED, a.save());
            eq(50L, c.open());
            text(a.files, FIRST);
            eq(0L, c.open());
            eq(false, a.files.containsKey(MAP));
            // Of an earlier version of the app: it did not write down which map was saved
            if (oldMark) Files.delete(FolderCopy.privateFile(new File(a.dir, "no-backup"), a.file, ".saved").toPath());
            for (int i = 0; i < 2; i++) eq(100L, a.open());
            eq(FolderCopy.Result.SAVED, a.save());
            a.files.remove(MAP);
            eq(0L, a.open());
        }
    }

    /** This phone still shows the earlier text: it does not put its map in the place of the new one, nor into a folder without any. */
    private static void lateWriter() throws Exception {
        Phone[] phones = two(folder(FIRST));
        Phone a = phones[0], b = phones[1];
        text(a.files, THIRD);
        a.open();
        a.hear(40);
        eq(FolderCopy.Result.SAVED, a.save());
        b.hear(200);
        eq(FolderCopy.Result.NOTHING, b.save());
        eq(true, Arrays.equals(OtherTextTest.bytes(THIRD, 40), a.files.get(MAP)));
        eq(40L, a.open());

        Phone fresh = new Phone(folder(FIRST));
        fresh.open();
        fresh.hear(100);
        text(fresh.files, THIRD);
        eq(FolderCopy.Result.NOTHING, fresh.save());
        eq(OtherTextTest.NAMES.size() + 1, fresh.files.size());
        text(fresh.files, FIRST);
        eq(FolderCopy.Result.SAVED, fresh.save());

        // The text is replaced while the copy is being written
        Phone during = new Phone(folder(FIRST));
        during.open();
        during.hear(100);
        during.copy = new FolderCopy(new View(during.files) {
            @Override public void write(String id, byte[] bytes) {
                super.write(id, bytes);
                text(files, THIRD);
            }
        }, during.file, new File(during.dir, "no-backup"), () -> OtherTextTest.map(FIRST, 0));
        eq(FolderCopy.Result.NOTHING, during.save());
        eq(OtherTextTest.NAMES.size() + 1, during.files.size());
    }

    /** The app is closed before the copy of another text is seen for what it is: when it goes, the map of this text stays. */
    private static void interrupted() throws Exception {
        Phone a = two(folder(FIRST))[0], c = new Phone(a.files);
        text(a.files, SECOND);
        c.open();
        c.hear(50);
        c.openInterrupted();
        a.open();
        eq(false, a.files.containsKey(MAP));
        eq(50L, c.open());
    }

    /** Some audio is not in the list right now, and the text in it is another one: whose map is there cannot be told, and it is left alone. */
    private static void partList() throws Exception {
        Phone[] phones = two(folder(FIRST));
        Phone a = phones[0], b = phones[1];
        text(a.files, THIRD);
        a.open();
        a.hear(40);
        eq(FolderCopy.Result.SAVED, a.save());
        b.hear(200);
        byte[] audio = b.files.remove("b.mp3");
        eq(FolderCopy.Result.NOTHING, b.save());
        eq(true, Arrays.equals(OtherTextTest.bytes(THIRD, 40), a.files.get(MAP)));
        a.files.remove(MAP);
        eq(FolderCopy.Result.NOTHING, b.save());
        eq(false, a.files.containsKey(MAP));
        // All of it is there again, with the text this phone shows: the map of another one gives way
        Phone late = new Phone(folder(FIRST));
        late.files.put(MAP, OtherTextTest.bytes(THIRD, 40));
        late.open();
        late.hear(100);
        late.files.remove("b.mp3");
        eq(FolderCopy.Result.NOTHING, late.save());
        late.files.put("b.mp3", audio);
        eq(FolderCopy.Result.SAVED, late.save());
    }

    /** The mark is of an earlier version, and the app is closed while it is being completed: a deletion by the reader is still noticed. */
    private static void upgradeInterrupted() throws Exception {
        Phone a = two(folder(FIRST))[0];
        File noBackup = new File(a.dir, "no-backup");
        Files.delete(FolderCopy.privateFile(noBackup, a.file, ".saved").toPath());
        File inTheWay = new File(FolderCopy.privateFile(noBackup, a.file, ".saved.tmp"), "file");
        Files.createDirectories(inTheWay.toPath());
        boolean stopped = false;
        try { a.open(); } catch (IOException e) { stopped = true; }
        eq(true, stopped);
        Files.delete(inTheWay.toPath());
        Files.deleteIfExists(inTheWay.getParentFile().toPath());
        a.files.remove(MAP);
        eq(0L, a.open());
    }
}
