package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadfolder.FolderCopy.Result.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FolderCopyEdgesTest {
    private static final String COPY = "readalong.heard.tsv", TEMP = "readalong.heard.tmp.tsv";
    private static final String MAP = "readalong.map.tsv";
    private static final List<String> NAMES = List.of("first.mp3", "second.mp3");
    private static final long[] SIZES = {100, 200};

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("folder-copy-edges").toFile();
        try {
            adoptsTheMostProgressAfterAMove(new File(root, "moved"));
            equalCoverageKeepsTheFirstCopy(new File(root, "tied"));
            changedMapWithoutLineEndingStaysInTheFolder(new File(root, "changed"));
            deletionWhileWritingIsReported(new File(root, "deleted"));
            lostRenameCanBeRetried(new File(root, "renamed"));
            System.out.println("FolderCopyEdgesTest: OK");
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void adoptsTheMostProgressAfterAMove(File dir) throws Exception {
        File[] candidates = candidates(dir);
        Files.write(candidates[0].toPath(), progress(0, 100));
        Files.write(candidates[1].toPath(), progress(0, 300));
        HeardText restored = heard();
        copy(dir, new Folder()).restore(restored);
        eq(300L, restored.covered());
    }

    private static void equalCoverageKeepsTheFirstCopy(File dir) throws Exception {
        File[] candidates = candidates(dir);
        Files.write(candidates[0].toPath(), progress(0, 300));
        Files.write(candidates[1].toPath(), progress(1, 300));
        HeardText restored = heard();
        copy(dir, new Folder()).restore(restored);
        eq(300L, restored.heardTo(0, 0));
        eq(0L, restored.heardTo(1, 0));
    }

    private static File[] candidates(File dir) throws IOException {
        Files.createDirectory(dir.toPath());
        Files.createFile(new File(dir, "one.tsv").toPath());
        Files.createFile(new File(dir, "two.tsv").toPath());
        // The directory can list either name first.
        return dir.listFiles((parent, name) -> name.endsWith(".tsv"));
    }

    private static void changedMapWithoutLineEndingStaysInTheFolder(File dir) throws Exception {
        Files.createDirectory(dir.toPath());
        File internal = new File(dir, "current.tsv");
        LiveMap earlier = map("Earlier text");
        HeardInsides.hear(earlier, 0, 0, 5000, false);
        byte[] oldMap = bytes(earlier);
        Files.write(internal.toPath(), oldMap);

        Folder folder = new Folder();
        folder.files.put(MAP, oldMap);
        // The reader replaces the map after it was first looked at.
        folder.replaceAfterReading = MAP;
        String replacement = "A reader's file without a newline";
        folder.replacement = replacement.getBytes(StandardCharsets.UTF_8);
        new FolderCopy(folder, internal, new File(dir, "private"), () -> map("New text")).leaveOtherText();
        eq(replacement, new String(folder.read(MAP), StandardCharsets.UTF_8));
        eq(true, Files.exists(new File(dir, "current.tsv.old").toPath()));
        eq(false, internal.exists());
    }

    private static void deletionWhileWritingIsReported(File dir) throws Exception {
        Folder folder = new Folder();
        FolderCopy copy = saved(dir, folder);
        folder.afterWrite = () -> folder.files.remove(COPY);
        eq(GONE, copy.save());
        eq(List.of(), folder.list());
    }

    private static void lostRenameCanBeRetried(File dir) throws Exception {
        Folder folder = new Folder();
        FolderCopy copy = saved(dir, folder);
        folder.loseOnRename = true;
        try {
            copy.save();
            throw new AssertionError("A failed rename cannot publish the copy");
        } catch (IOException expected) {
            eq(List.of(), folder.list());
        }
        folder.loseOnRename = false;
        eq(SAVED, copy.save());
        eq(List.of(new FolderCopy.Document(COPY, COPY)), folder.list());
    }

    private static FolderCopy saved(File dir, Folder folder) throws Exception {
        Files.createDirectory(dir.toPath());
        FolderCopy copy = copy(dir, folder);
        Files.write(new File(dir, "current.tsv").toPath(), progress(0, 100));
        eq(SAVED, copy.save());
        Files.write(new File(dir, "current.tsv").toPath(), progress(0, 300));
        return copy;
    }

    private static FolderCopy copy(File dir, Folder folder) {
        return new FolderCopy(folder, new File(dir, "current.tsv"), new File(dir, "private"), FolderCopyEdgesTest::heard);
    }

    private static HeardText heard() { return new HeardText("Book", NAMES, SIZES); }

    private static LiveMap map(String text) { return new LiveMap(new BookWords(List.of(text)), "Book", NAMES, SIZES); }

    private static byte[] progress(int file, long to) throws IOException {
        HeardText sound = heard();
        HeardInsides.add(sound, HeardInsides.begin(sound, file, 0), List.of(), to, false);
        return bytes(sound);
    }

    private static byte[] bytes(Listened<?> sound) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        sound.write(out);
        return out.toByteArray();
    }

    private static final class Folder implements FolderCopy.Folder {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        Runnable afterWrite = () -> {};
        String replaceAfterReading;
        byte[] replacement;
        boolean loseOnRename;

        @Override public List<FolderCopy.Document> list() {
            return files.keySet().stream().map(name -> new FolderCopy.Document(name, name)).toList();
        }
        @Override public byte[] read(String id) {
            byte[] bytes = files.get(id);
            if (id.equals(replaceAfterReading)) {
                files.put(id, replacement);
                replaceAfterReading = null;
            }
            return bytes;
        }
        @Override public String create(String name, String mime) {
            eq(TEMP, name);
            files.put(name, new byte[0]);
            return name;
        }
        @Override public void write(String id, byte[] bytes) {
            files.put(id, bytes);
            afterWrite.run();
        }
        @Override public String rename(String id, String name) throws IOException {
            byte[] bytes = files.remove(id);
            if (loseOnRename) throw new IOException("Temporary document lost");
            files.put(name, bytes);
            return name;
        }
        @Override public void delete(String id) { files.remove(id); }
        @Override public boolean writable() { return true; }
    }
}
