package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardBook;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardRun;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FilenameFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FolderPersistenceTest {
    private static final List<String> AUDIO = List.of("first.mp3", "second.mp3");
    private static final long[] SIZES = {100, 200};
    private static final String NAME = "book.fb2";

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("folder-persistence");
        try {
            localTextMoves(root.resolve("text"));
            marksMigrate(root.resolve("migration"));
            anUnusableDestinationRefusesTheWrite(root.resolve("write"));
            copyNeedsAnAddedTextAndItsOwnName(root.resolve("copy"));
            aLocalDeleteCanBeRetried(root.resolve("retry"));
            oldMapOnReadOnlyStorageStaysInTheFolder(root.resolve("map"));
            anOldMapThatCannotBeRemovedIsReported(root.resolve("blocked-map"));
            oldMapComesBackUntilItsWordsAreTaken(root.resolve("return"));
            aTemporaryCopyCanOutlastItsName(root.resolve("temporary"));
            madeCopyRemainsTheOneCompared();
            onlyTheOpenSoundCanBeRetired();
            heardTimesAndDurations();
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("FolderPersistenceTest: OK");
    }

    private static void localTextMoves(Path root) throws IOException {
        Path from = Files.createDirectories(root.resolve("from")), privateDir = root.resolve("private");
        Path to = root.resolve("to");
        AddedFile.copy(from.toFile(), to.toFile(), privateDir.toFile());
        eq(false, Files.exists(to));

        Path chosen = Files.writeString(root.resolve("chosen.tmp"), "Chosen text");
        AddedFile.replace(chosen.toFile(), from.toFile(), NAME, privateDir.toFile(), () -> eq(null, AddedFile.of(from.toFile())));
        AddedFile.copy(from.toFile(), to.toFile(), privateDir.toFile());
        eq("Chosen text", Files.readString(to.resolve(NAME)));
        eq("Chosen text", Files.readString(from.resolve(NAME)));

        Path gone = root.resolve("gone.tmp");
        try {
            AddedFile.replace(gone.toFile(), from.toFile(), "new.fb2", privateDir.toFile(), () -> { throw new AssertionError("Nothing was chosen"); });
            throw new AssertionError("There is no new text");
        } catch (IOException expected) {
            eq("Chosen text", Files.readString(from.resolve(NAME)));
        }

        Path blockedPrivate = Files.writeString(root.resolve("blocked-private"), "Keep this file");
        try {
            AddedFile.copy(from.toFile(), to.toFile(), blockedPrivate.toFile());
            throw new AssertionError("The text needs room for a temporary copy");
        } catch (IOException expected) {
            eq("Chosen text", Files.readString(to.resolve(NAME)));
        }

        Path blocked = Files.writeString(root.resolve("blocked"), "Keep this file");
        try {
            AddedFile.copy(from.toFile(), blocked.toFile(), privateDir.toFile());
            throw new AssertionError("A file cannot hold the copied text");
        } catch (IOException expected) {
            eq("Keep this file", Files.readString(blocked));
            eq("Chosen text", Files.readString(from.resolve(NAME)));
        }
    }

    private static void marksMigrate(Path root) throws IOException {
        Path files = root.resolve("files"), privateDir = root.resolve("private");
        Path oldMap = Files.createDirectories(files.resolve("livemap")).resolve("book.tsv.mark");
        Path oldHeard = Files.createDirectories(files.resolve("heard")).resolve("book.tsv.mark");
        Path newMap = Files.createDirectories(privateDir.resolve("livemap")).resolve("book.tsv.mark");
        Files.writeString(oldMap, "old map mark");
        Files.writeString(oldHeard, "old heard mark");
        Files.writeString(newMap, "new map mark");
        Files.writeString(privateDir.resolve("heard"), "blocks migration");
        Path text = Files.createDirectories(files.resolve("texts/book")).resolve(NAME);
        Files.writeString(text, "book text");
        Path temp = Files.writeString(text.resolveSibling("book.tmp"), "unfinished");

        FolderCopy.migrateLocalFiles(files.toFile(), privateDir.toFile());
        eq("new map mark", Files.readString(newMap));
        eq(false, Files.exists(oldMap));
        eq("old heard mark", Files.readString(oldHeard));
        eq("book text", Files.readString(text));
        eq(false, Files.exists(temp));
    }

    private static void anUnusableDestinationRefusesTheWrite(Path root) throws IOException {
        Files.createDirectories(root);
        Path blocked = Files.writeString(root.resolve("heard"), "A file blocks the directory");
        try {
            KeptFiles.write(heard(), blocked.resolve("book.tsv").toFile(), root.resolve("private").toFile());
            throw new AssertionError("The destination must be a directory");
        } catch (IOException expected) {
            eq("A file blocks the directory", Files.readString(blocked));
        }
    }

    private static void copyNeedsAnAddedTextAndItsOwnName(Path root) throws IOException {
        Path dir = Files.createDirectories(root.resolve("texts/book"));
        var folder = new Folder();
        var copy = new TextCopy(folder, dir.toFile(), root.resolve("private").toFile());
        eq(null, copy.copy());
        eq(Map.of(), folder.files);
        Path text = Files.writeString(dir.resolve(NAME), "The text chosen by the reader");
        folder.writable = false;
        eq(null, copy.copy());
        eq(Map.of(), folder.files);
        folder.writable = true;
        folder.losesRename = true;
        eq(null, copy.copy());
        eq(Map.of(), folder.files);
        eq(TextCopy.Look.INSIDE, copy.look(folder.list()).look());
        eq("The text chosen by the reader", Files.readString(text));

        folder.losesRename = false;
        eq(NAME, copy.copy().name());
        byte[] replacement = "A different text".getBytes(StandardCharsets.UTF_8);
        folder.files.put(NAME, replacement);
        eq(true, copy.remove());
        eq(false, Files.exists(text));
        eq(true, Arrays.equals(replacement, folder.files.get(NAME)));
        eq(TextCopy.Look.FOLDER, copy.look(folder.list()).look());
    }

    private static void aLocalDeleteCanBeRetried(Path root) throws IOException {
        Path dir = Files.createDirectories(root.resolve("texts/book"));
        Path text = Files.writeString(dir.resolve(NAME), "The text chosen by the reader");
        class LocalText extends File {
            boolean canDelete;

            LocalText() { super(text.toString()); }

            @Override public boolean delete() { return canDelete && super.delete(); }
        }
        var local = new LocalText();
        var folder = new Folder();
        File bookDir = new File(dir.toString()) {
            @Override public File[] listFiles(FilenameFilter filter) {
                return local.exists() && filter.accept(this, local.getName()) ? new File[]{local} : new File[0];
            }
        };
        var copy = new TextCopy(folder, bookDir, root.resolve("private").toFile());
        eq(false, copy.remove());
        eq(true, Files.exists(text));

        eq(NAME, copy.copy().name());
        folder.delete(NAME);
        copy.look(folder.list());
        eq(true, Files.exists(text));
        local.canDelete = true;
        eq(TextCopy.Look.DELETED, copy.look(folder.list()).look());
        eq(false, Files.exists(text));
    }

    private static void oldMapOnReadOnlyStorageStaysInTheFolder(Path root) throws IOException {
        Path local = Files.createDirectories(root.resolve("livemap")).resolve("book.tsv");
        var old = map("The old text.");
        new HeardRun(old, 0, 0, -1).broken(5000);
        try (var out = Files.newOutputStream(local)) { old.write(out); }
        byte[] original = Files.readAllBytes(local);
        var folder = new Folder();
        folder.writable = false;
        folder.files.put("readalong.map.tsv", original);
        var copy = new FolderCopy(folder, local.toFile(), root.resolve("private").toFile(), () -> map("The new text."));
        copy.leaveOtherText();
        eq(false, Files.exists(local));
        eq(true, Arrays.equals(original, Files.readAllBytes(local.resolveSibling("book.tsv.old"))));
        eq(true, Arrays.equals(original, folder.files.get("readalong.map.tsv")));
    }

    private static void anOldMapThatCannotBeRemovedIsReported(Path root) throws IOException {
        Path path = Files.createDirectories(root.resolve("livemap")).resolve("book.tsv");
        var old = map("The old text.");
        new HeardRun(old, 0, 0, -1).broken(5000);
        byte[] original = bytes(old);
        Files.write(path, original);
        File local = new File(path.toString()) {
            @Override public boolean delete() { return false; }
        };
        var copy = new FolderCopy(new Folder(), local, root.resolve("private").toFile(), () -> map("The new text."));
        try {
            copy.leaveOtherText();
            throw new AssertionError("A map left at its old path must be reported");
        } catch (IOException expected) {
            eq(true, Arrays.equals(original, Files.readAllBytes(path)));
            eq(true, Arrays.equals(original, Files.readAllBytes(path.resolveSibling("book.tsv.old"))));
        }
    }

    private static void oldMapComesBackUntilItsWordsAreTaken(Path root) throws IOException {
        LiveMap old = map("The old text.");
        new HeardRun(old, 0, 0, -1).broken(5000);
        File local = Files.createDirectories(root.resolve("livemap")).resolve("book.tsv").toFile();
        File privateDir = root.resolve("private").toFile();
        Files.write(local.toPath(), bytes(old));
        var folder = new Folder();
        new FolderCopy(folder, local, privateDir, () -> map("The new text.")).leaveOtherText();

        folder.files.put("readalong.map.tsv", bytes(old));
        for (int open = 0; open < 2; open++) {
            var copy = new FolderCopy(folder, local, privateDir, () -> map("The old text."));
            var restored = map("The old text.");
            copy.restore(restored);
            eq(5000L, restored.covered());
            eq(true, copy.takesHeard(restored));
            if (open == 1) copy.heardTaken();
        }
        var copy = new FolderCopy(folder, local, privateDir, () -> map("The old text."));
        var restored = map("The old text.");
        copy.restore(restored);
        eq(false, copy.takesHeard(restored));
    }

    private static void aTemporaryCopyCanOutlastItsName(Path root) throws IOException {
        HeardText saved = heard();
        new HeardRun(saved, 0, 0, -1).broken(5000);
        var folder = new Folder();
        folder.files.put("readalong.heard.tmp.tsv", bytes(saved));
        folder.losesRename = true;
        File local = Files.createDirectories(root.resolve("heard")).resolve("book.tsv").toFile();
        var copy = new FolderCopy(folder, local, root.resolve("private").toFile(), FolderPersistenceTest::heard);
        HeardText restored = heard();
        copy.restore(restored);
        eq(5000L, restored.covered());
        eq(List.of(), folder.list());
        restored = heard();
        copy.restore(restored);
        eq(5000L, restored.covered());
    }

    private static byte[] bytes(Listened<?> sound) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        sound.write(out);
        return out.toByteArray();
    }

    private static void madeCopyRemainsTheOneCompared() {
        var copy = new OwnCopy(null);
        var document = new FolderCopy.Document("copy", NAME);
        copy.own(document);
        copy.copying();
        eq(document.file(), copy.check(List.of(document)).opened());
    }

    private static void onlyTheOpenSoundCanBeRetired() {
        var tasks = new ArrayDeque<Runnable>();
        var keeper = new HeardKeeper<HeardKeeper.Job>(new Object(), new HeardKeeper.Outside() {
            @Override public long now() { return 0; }
            @Override public void write(Listened<?> sound, File file) { throw new AssertionError("Unexpected write"); }
            @Override public void queue(String key, Runnable task) { tasks.add(task); }
            @Override public void later(Runnable task, long ms) { throw new AssertionError("Unexpected retry"); }
            @Override public void changed() {}
            @Override public void failed(String what, Exception e) { throw new AssertionError(what, e); }
        });
        HeardText sound = heard();
        File file = new File("book.tsv");
        eq(false, keeper.retired(sound));
        keeper.open(new HeardKeeper.Job("book", sound, file, null), () -> {});
        eq(false, keeper.retired(sound));
        keeper.discard(file);
        eq(true, keeper.retired(sound));
        eq(false, keeper.retired(heard()));
        while (!tasks.isEmpty()) tasks.remove().run();
    }

    private static void heardTimesAndDurations() throws IOException {
        String text = "The woman opened the door and looked at the garden.";
        HeardText heard = heard();
        var words = new ArrayList<HeardText.Word>();
        long ms = 0;
        for (String word : text.replace(".", "").split(" ")) {
            words.add(new HeardText.Word(" ", word, "", ms, ms, ms));
            ms += 250;
        }
        HeardInsides.add(heard, HeardInsides.begin(heard, 0, 0), words, 4000, true);
        heard.setDuration(0, 5000);

        var kept = map(text);
        kept.setDuration(0, 6000);
        var filled = TextChange.withHeard(kept, heard, map(text));
        eq(6000L, filled.duration(0));
        var position = new Position(0, 0);
        OpenedBook paired = new OpenedBook();
        paired.map = filled.snapshot();
        eq(true, Arrays.equals(new long[]{0, 0}, paired.timeOf(position)));

        HeardBook.Labels labels = new HeardBook.Labels() {
            @Override public String file(int number) { return "Track " + number; }
            @Override public String gap(long ms) { return "Gap"; }
        };
        HeardBook book = HeardBook.of("Book", AUDIO, new long[]{5000, 0}, heard.snapshot(), labels);
        var opened = new OpenedBook();
        opened.put(new OpenedBook.Assembled(book, Sentences.of(book.book)));
        Position first = book.map.at(0, 0);
        eq(true, Arrays.equals(new long[]{0, 0}, opened.timeOf(first)));
    }

    private static HeardText heard() { return new HeardText("Book", AUDIO, SIZES); }

    private static LiveMap map(String text) { return new LiveMap(new BookWords(List.of(text)), "Book", AUDIO, SIZES); }

    private static final class Folder implements FolderCopy.Folder {
        final Map<String, byte[]> files = new HashMap<>();
        boolean writable = true, losesRename;

        @Override public List<FolderCopy.Document> list() {
            return files.keySet().stream().map(name -> new FolderCopy.Document(name, name)).toList();
        }
        @Override public byte[] read(String id) { return files.get(id); }
        @Override public String create(String name, String mime) { files.put(name, new byte[0]); return name; }
        @Override public void write(String id, byte[] bytes) { files.put(id, bytes); }
        @Override public String rename(String id, String name) {
            byte[] bytes = files.remove(id);
            if (losesRename) return name;
            files.put(name, bytes);
            return name;
        }
        @Override public void delete(String id) {
            if (!writable) throw new AssertionError("Read-only folder");
            files.remove(id);
        }
        @Override public boolean writable() { return writable; }
    }
}
