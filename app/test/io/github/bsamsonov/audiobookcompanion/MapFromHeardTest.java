package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static io.github.bsamsonov.audiobookcompanion.TextChangeTest.OTHER;
import static io.github.bsamsonov.audiobookcompanion.TextChangeTest.TEXT;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** When the words heard without a text make the map of the text that is there now, and when the book is to be listened to again. */
final class MapFromHeardTest {
    private static final String MAP = "readalong.map.tsv", MIXED = OTHER + TEXT;
    private static final long WORD_MS = 300;
    private static File root;
    private static int sequence;

    private record Phone(OtherTextTest.Memory folder, File dir) {
        File file() { return new File(new File(dir, "livemap"), "book.tsv"); }
        File noBackup() { return new File(dir, "no-backup"); }
        FolderCopy copy(String text) { return new FolderCopy(folder, file(), noBackup(), () -> TextChangeTest.map(text)); }

        /** Opens the book as the screen does; heard: so many words of {@link TextChangeTest#TEXT} were heard without a text. */
        LiveMap open(String text, int heard) throws IOException {
            LiveMap map = TextChangeTest.map(text);
            FolderCopy copy = copy(text);
            if (!text.isEmpty()) copy.restore(map);
            copy.leaveOtherText();
            if (text.isEmpty() || !copy.takesHeard(map)) return map;
            LiveMap made = TextChange.withHeard(map, TextChangeTest.heard(TEXT, heard), TextChangeTest.map(text));
            if (made != map) MapMaker.write(made, file(), noBackup());
            return made;
        }

        void check(long words, String text, int heard) throws IOException { eq(words * WORD_MS, open(text, heard).covered()); }
        void save(String text) throws IOException { eq(FolderCopy.Result.SAVED, copy(text).save()); }
    }

    private static Phone phone() { return new Phone(new OtherTextTest.Memory(), new File(root, "phone" + sequence++)); }

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("map-from-heard").toFile();
        try {
            deleted();
            deletedWhileOpen();
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("MapFromHeardTest: OK");
    }

    /** The reader deletes the map to have the book listened to again (DATA-02): the words heard before must not make it anew. */
    private static void deleted() throws Exception {
        Phone p = phone();
        p.check(350, TEXT, 350);
        p.save(TEXT);
        p.folder().files.remove(MAP);
        for (int i = 0; i < 3; i++) p.check(0, TEXT, 350);
        // A map of another phone, with another text, is no reason to use them either
        p.folder().files.put(MAP, bytes(OTHER));
        p.check(0, TEXT, 350);
        p.folder().files.remove(MAP);
        p.check(0, TEXT, 350);
        // Another text has come: the words are good for it, and for the first one when it is back with a map of its own time
        p.check(350, MIXED, 350);
        p.save(MIXED);
        p.check(350, TEXT, 350);
    }

    private static void deletedWhileOpen() throws Exception {
        Phone p = phone();
        p.check(350, TEXT, 350);
        p.save(TEXT);
        p.folder().files.remove(MAP);
        FolderCopy open = p.copy(TEXT);
        eq(FolderCopy.Result.GONE, open.save());
        open.forget();   // as HeardKeeper does
        p.check(0, TEXT, 350);
        p.check(0, TEXT, 350);
        // What is heard from then on is a map as any other
        MapMaker.write(TextChange.withHeard(TextChangeTest.map(TEXT), TextChangeTest.heard(TEXT, 50), TextChangeTest.map(TEXT)), p.file(), p.noBackup());
        p.save(TEXT);
        p.check(50, TEXT, 350);
        p.check(0, "", 350);
        p.check(350, MIXED, 350);
    }

    private static byte[] bytes(String text) throws IOException {
        var out = new java.io.ByteArrayOutputStream();
        TextChangeTest.map(text).write(out);
        return out.toByteArray();
    }
}
