package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.HeardInsides;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import io.github.bsamsonov.listenreadheard.HeardText.Word;
import io.github.bsamsonov.listenreadheard.HeardText;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** A saved copy takes long to read through: the same bytes in the app and in the folder are looked at once. */
final class SameCopyTest {
    private static final List<String> NAMES = List.of("a.mp3");
    private static final long[] SIZES = {10};
    private static int made;

    private static final class OneFile implements FolderCopy.Folder {
        byte[] bytes;
        String name = "readalong.heard.tsv";
        @Override public List<FolderCopy.Document> list() { return List.of(new FolderCopy.Document("1", name)); }
        @Override public byte[] read(String id) { return bytes.clone(); }
        @Override public String create(String name, String mime) throws IOException { throw new IOException("create"); }
        @Override public void write(String id, byte[] bytes) throws IOException { throw new IOException("write"); }
        @Override public String rename(String id, String name) throws IOException { throw new IOException("rename"); }
        @Override public void delete(String id) throws IOException { throw new IOException("delete"); }
        @Override public boolean writable() { return true; }
    }

    private static HeardText heard() {
        made++;
        return new HeardText("Book", NAMES, SIZES);
    }

    private static byte[] saved(int words) throws IOException {
        HeardText heard = heard();
        var s = HeardInsides.begin(heard, 0, 0);
        for (int i = 0; i < words; i++) HeardInsides.add(heard, s, List.of(new Word("", "word" + i, ".", i * 1000L, i * 1000L, i * 1000L + 500)), i * 1000L + 1000, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        heard.write(out);
        return out.toByteArray();
    }

    /** How many copies restore() has read through to choose one. */
    private static int looks(File file, OneFile folder, int words) throws IOException {
        FolderCopy copy = new FolderCopy(folder, file, new File(file.getParentFile().getParentFile(), "no_backup"), SameCopyTest::heard);
        HeardText sound = heard();
        made = 0;
        copy.restore(sound);
        int looks = made;
        eq(words, sound.wordCount());
        eq("word0", sound.snapshot().get(0).words().get(0).text());
        made = 0;
        eq(FolderCopy.Result.NOTHING, copy.save());
        eq(looks, made);
        return looks;
    }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("same-copy").toFile(), file = new File(root, "heard/book.tsv");
        eq(true, file.getParentFile().mkdirs());
        OneFile folder = new OneFile();
        folder.bytes = saved(3);
        Files.write(file.toPath(), saved(3));
        eq(1, looks(file, folder, 3));
        folder.bytes = saved(5);   // another phone has heard more: both are read, and it is taken
        FolderCopy copy = new FolderCopy(folder, file, new File(root, "no_backup"), SameCopyTest::heard);
        HeardText sound = heard();
        made = 0;
        copy.restore(sound);
        eq(2, made);
        eq(5, sound.wordCount());
        eq(1, looks(file, folder, 5));   // now it is the same in the app
        folder.bytes = "#heard\t1\nspoiled".getBytes();   // damaged and not the same: the words of the app stay
        sound = heard();
        copy.restore(sound);
        eq(5, sound.wordCount());
        Files.write(file.toPath(), folder.bytes);   // both damaged in the same way: nothing comes back
        sound = heard();
        copy.restore(sound);
        eq(0, sound.wordCount());
        folder.name = "readalong.heard.tmp.tsv";   // a save was interrupted before the last rename
        folder.bytes = saved(5);
        Files.write(file.toPath(), folder.bytes);
        sound = heard();
        made = 0;
        copy.restore(sound);
        eq(1, made);
        eq(5, sound.wordCount());
        System.out.println("SameCopyTest ok");
    }
}
