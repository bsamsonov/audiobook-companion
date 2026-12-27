package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.FolderInsides;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** DATA-02: a map or the words count as deleted only if the folder was listed with all the audio of the book. */
final class IncompleteFolderTest {
    private static final List<String> NAMES = List.of("a.mp3", "b.mp3");
    private static final long[] SIZES = {10, 20};
    private static final BookWords WORDS = new BookWords(List.of("one two three"));

    /** A folder that knows the audio of its book; the ID of a file is its name. */
    private static final class Synced implements FolderCopy.Folder {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        /** Goes away with the first temporary copy, before the map is replaced. */
        String lost;

        Synced() { for (String name : NAMES) files.put(name, new byte[0]); files.put("cover.jpg", new byte[0]); }

        @Override public boolean whole(List<FolderCopy.Document> listed) {
            return listed.stream().map(FolderCopy.Document::name).toList().containsAll(NAMES);
        }
        @Override public List<FolderCopy.Document> list() {
            return files.keySet().stream().map(name -> FolderInsides.document(name, name)).toList();
        }
        @Override public byte[] read(String id) throws IOException {
            if (!files.containsKey(id)) throw new IOException("read");
            return files.get(id).clone();
        }
        @Override public String create(String name, String mime) { files.put(name, new byte[0]); return name; }
        @Override public void write(String id, byte[] bytes) {
            files.put(id, bytes.clone());
            if (lost != null) { files.remove(lost); files.remove("b.mp3"); }
        }
        @Override public String rename(String id, String name) { files.put(name, files.remove(id)); return name; }
        @Override public void delete(String id) { files.remove(id); }
        @Override public boolean writable() { return true; }
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("incomplete-folder").toFile();
        try {
            for (boolean heard : new boolean[]{false, true}) {
                run(new File(dir, heard ? "heard" : "map"), heard);
            }
        } finally {
            try (var paths = Files.walk(dir.toPath())) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("IncompleteFolderTest: OK");
    }

    private static Listened<?> sound(boolean heard, long to) {
        Listened<?> sound = heard ? new HeardText("Book", NAMES, SIZES) : new LiveMap(WORDS, "Book", NAMES, SIZES);
        if (to > 0 && sound instanceof HeardText h) HeardInsides.add(h, HeardInsides.begin(h, 0, 0), List.of(new HeardText.Word("", "one", ".", 0, 0, 0)), to, false);
        if (to > 0 && sound instanceof LiveMap map) HeardInsides.hear(map, 0, 0, to, false);
        return sound;
    }

    private static void run(File dir, boolean heard) throws Exception {
        File noBackup = new File(dir, "no-backup"), file = new File(new File(dir, "maps"), "book.tsv");
        String name = heard ? "readalong.heard.tsv" : "readalong.map.tsv";
        Synced folder = new Synced();
        FolderCopy copy = new FolderCopy(folder, file, noBackup, () -> sound(heard, 0));
        MapMaker.write(sound(heard, 100), file, noBackup);
        eq(FolderInsides.SAVED, FolderInsides.save(copy));

        // The sync application has not brought an audio file and the copy yet, or the card has been read in part
        byte[] saved = folder.files.remove(name), audio = folder.files.remove("b.mp3");
        eq(FolderInsides.NOTHING, FolderInsides.save(copy));
        eq(false, folder.files.containsKey(name));
        Listened<?> opened = sound(heard, 0);
        copy.restore(opened);
        eq(100L, opened.covered());
        eq(true, file.isFile());

        // All is there again
        folder.files.put("b.mp3", audio);
        folder.files.put(name, saved);
        opened = sound(heard, 0);
        copy.restore(opened);
        eq(100L, opened.covered());

        // The files go away while a longer copy is being written
        MapMaker.write(sound(heard, 200), file, noBackup);
        folder.lost = name;
        eq(FolderInsides.NOTHING, FolderInsides.save(copy));
        folder.lost = null;
        folder.files.put("b.mp3", audio);
        folder.files.put(name, saved);
        eq(FolderInsides.SAVED, FolderInsides.save(copy));

        // The book is opened while an audio file and the copy are missing: it looks like a book of one file
        folder.files.remove(name);
        folder.files.remove("b.mp3");
        for (boolean listened : new boolean[]{false, true}) {
            java.util.function.Supplier<Listened<?>> one = () -> heard ? new HeardText("Book", List.of("a.mp3"), new long[]{10})
                    : new LiveMap(WORDS, "Book", List.of("a.mp3"), new long[]{10});
            FolderCopy part = new FolderCopy(folder, file, noBackup, one);
            Listened<?> alone = one.get();
            part.restore(alone);
            eq(0L, alone.covered());
            if (listened) {
                if (alone instanceof HeardText h) HeardInsides.add(h, HeardInsides.begin(h, 0, 0), List.of(new HeardText.Word("", "one", ".", 0, 0, 0)), 50, false);
                if (alone instanceof LiveMap map) HeardInsides.hear(map, 0, 0, 50, false);
                MapMaker.write(alone, file, noBackup);
                eq(FolderInsides.SAVED, FolderInsides.save(part));
            }
            folder.files.put("b.mp3", audio);
            opened = sound(heard, 0);
            copy.restore(opened);
            eq(200L, opened.covered());
            folder.files.remove("b.mp3");
        }
        folder.files.put("b.mp3", audio);
        folder.files.put(name, saved);
        eq(FolderInsides.SAVED, FolderInsides.save(copy));

        // All the audio is there and the copy is not: the reader has deleted it
        folder.files.remove(name);
        eq(FolderInsides.GONE, FolderInsides.save(copy));
        opened = sound(heard, 0);
        copy.restore(opened);
        eq(0L, opened.covered());
        eq(false, file.exists());
    }
}
