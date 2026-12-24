package io.github.bsamsonov.audiobookcompanion;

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
    private static final class View implements FolderCopy.Folder {
        final Map<String, byte[]> files;
        final DocumentFolder known;

        View(Map<String, byte[]> files) {
            this.files = files;
            known = new DocumentFolder(null, null, OtherTextTest.NAMES, list().stream()
                    .filter(d -> d.name().equals(BOOK)).map(FolderCopy.Document::file).findAny().orElse(null));
        }

        @Override public boolean whole(List<FolderCopy.Document> listed) { return known.whole(listed); }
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
        void hear(long to) throws IOException { MapMaker.write(OtherTextTest.map(text, to), file, new File(dir, "no-backup")); }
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
}
