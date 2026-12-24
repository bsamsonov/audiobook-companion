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
            copy.heardTaken();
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
            cameBack();
            cameBackInterrupted();
            cameBackToACopy();
            refusedOnce();
            removed();
            addedAgain();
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

    /** The text was away for a while: its map and the words heard meanwhile are both there when it is back. */
    private static void cameBack() throws Exception {
        for (int before : new int[]{100, 200}) {   // more was heard without the text, or with it
            Phone p = phone();
            listened(p, before);
            p.save(TEXT);
            p.check(0, "", 0);
            int heard = 160, end = Math.max(heard, 150 + before);
            both(p.open(TEXT, heard), end);
            // It is written, and nothing is added twice
            p.check(end, TEXT, heard);
            p.check(0, "", 0);
            p.check(end, TEXT, heard);
        }
    }

    /** The app is closed after the map is back and before the words are added to it: they are added the next time. */
    private static void cameBackInterrupted() throws Exception {
        for (boolean another : new boolean[]{false, true}) {   // the book had no text meanwhile, or another one with a map of its own
            Phone p = phone();
            listened(p, 100);
            p.save(TEXT);
            p.check(0, "", 0);
            if (another) {
                p.check(350, MIXED, 350);
                p.save(MIXED);
            }
            p.copy(TEXT).restore(TextChangeTest.map(TEXT));
            both(p.open(TEXT, 160), 250);
        }
    }

    /** The same, and another phone has put a map of the text into the folder already. */
    private static void cameBackToACopy() throws Exception {
        Phone p = phone();
        listened(p, 100);
        p.save(TEXT);
        byte[] copy = p.folder().files.get(MAP);
        p.check(0, "", 0);
        p.folder().files.put(MAP, copy);
        p.copy(TEXT).restore(TextChangeTest.map(TEXT));
        both(p.open(TEXT, 160), 250);
        p.save(TEXT);
        p.folder().files.remove(MAP);
        p.check(0, TEXT, 160);   // deleted by the reader
    }

    /** Nothing can be written to the folder: the words are looked at once all the same, and not each time the book is opened. */
    private static void refusedOnce() throws Exception {
        Phone p = phone();
        listened(p, 100);
        p.check(0, "", 0);
        p.folder().writable = false;
        both(p.open(TEXT, 160), 250);
        eq(FolderCopy.Result.NOTHING, p.copy(TEXT).save());
        LiveMap map = TextChangeTest.map(TEXT);
        FolderCopy again = p.copy(TEXT);
        again.restore(map);
        eq(false, again.takesHeard(map));
        // Without a map of this text the one that waits for it is still found
        p.check(0, "", 0);
        FolderCopy gone = p.copy("");
        gone.leaveOtherText();
        gone.heardTaken();
        p.check(250, TEXT, 0);
    }

    /** The text is read from its middle on, with other times than the words have: what the map knows is not taken from the words. */
    private static void listened(Phone p, int words) throws IOException {
        LiveMap map = TextChangeTest.map(TEXT);
        MapRun run = map.run(0, 150 * WORD_MS);
        HeardWords piece = new HeardWords();
        for (int i = 150; i < 150 + words; i++) piece.add(map.book().id(TEXT.split(" ")[i]), i * WORD_MS + 7);
        run.add(piece);
        map.update(map.begin(0, 150 * WORD_MS), run, (150 + words) * WORD_MS, false);
        eq(words, map.snapshot().size());
        MapMaker.write(map, p.file(), p.noBackup());
    }

    /** The words to 150 are those heard without the text, the next ones to the end those of {@link #listened}. */
    private static void both(LiveMap map, int end) {
        eq(end * WORD_MS, map.covered());
        eq(end, map.snapshot().size());
        eq(149 * WORD_MS, map.snapshot().timeOf(new Position(0, map.book().offset(149)))[1]);
        eq(155 * WORD_MS + 7, map.snapshot().timeOf(new Position(0, map.book().offset(155)))[1]);
    }

    /** The reader takes the added text away: its map waits for it in .old. */
    private static void removed() throws Exception {
        Phone p = phone();
        listened(p, 100);
        p.save(TEXT);
        p.check(0, "", 0);
        FolderCopy.drop(p.file(), p.noBackup());
        both(p.open(TEXT, 160), 250);   // the same book comes to the folder
        // It could not be put by: then it goes, and that is no deletion in the folder
        p.save(TEXT);
        FolderCopy.drop(p.file(), p.noBackup());
        p.folder().files.remove(MAP);
        p.check(160, TEXT, 160);
    }

    private static void addedAgain() throws Exception {
        Phone p = phone();
        listened(p, 100);
        p.check(0, "", 0);
        FolderCopy.drop(p.file(), p.noBackup());
        both(AddedText.map(TextChangeTest.heard(TEXT, 160), new BookWords(java.util.List.of(TEXT)), p.file()), 250);
        // Another text has nothing to do with that map
        eq(160, AddedText.map(TextChangeTest.heard(TEXT, 160), new BookWords(java.util.List.of(MIXED)), p.file()).snapshot().size());

        // The map knows a long foreword that is not in the text: that was no reason to refuse it before, and is none now
        LiveMap foreword = TextChangeTest.map(TEXT);
        foreword.update(foreword.begin(0, 0), foreword.run(0, 0), 1500 * WORD_MS, false);
        BookWords book = new BookWords(java.util.List.of(TEXT));
        String said = TextChangeTest.text("other", 1500) + TEXT;
        MapMaker.write(foreword, new File(p.file().getPath() + ".old"), p.noBackup());
        eq(250, AddedText.map(TextChangeTest.heard(said, 1750), book, p.file()).snapshot().size());
        eq(0, AddedText.map(TextChangeTest.heard(said, 1500), book, p.file()).snapshot().size());
        // Words of another book after it are one, and so they are if the text has no earlier map
        eq(null, AddedText.map(TextChangeTest.heard(TextChangeTest.text("other", 2000), 2000), book, p.file()));
        eq(null, AddedText.map(TextChangeTest.heard(OTHER, 350), book, new File(p.file().getPath() + ".none")));
    }

    private static byte[] bytes(String text) throws IOException {
        var out = new java.io.ByteArrayOutputStream();
        TextChangeTest.map(text).write(out);
        return out.toByteArray();
    }
}
