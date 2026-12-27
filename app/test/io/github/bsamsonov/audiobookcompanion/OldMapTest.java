package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.FolderInsides;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class OldMapTest {
    private static LiveMap map(String text, String name) {
        return new LiveMap(new BookWords(List.of(text)), "Book", List.of(name), new long[]{10});
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("old-map").toFile();
        File noBackup = new File(dir, "no-backup");
        File file = new File(dir, "book.tsv"), old = new File(dir, "book.tsv.old");
        try {
            LiveMap original = map("old text", "a.mp3");
            LiveMap otherAudio = map("old text", "b.mp3");
            LiveMap otherText = map("new text", "b.mp3");
            MapMaker.write(original, file, noBackup);
            eq(false, old.exists());
            String originalBytes = Files.readString(file.toPath());
            MapMaker.write(otherAudio, file, noBackup);
            eq(originalBytes, Files.readString(old.toPath()));
            String audioBytes = Files.readString(file.toPath());
            MapMaker.write(otherAudio, file, noBackup);
            eq(originalBytes, Files.readString(old.toPath()));
            MapMaker.write(otherText, file, noBackup);
            eq(audioBytes, Files.readString(old.toPath()));
            String textBytes = Files.readString(file.toPath());
            // A deletion of the folder copy must also preserve an incompatible internal map.
            FolderCopy copy = new FolderCopy(null, file, noBackup, () -> map("another text", "b.mp3"));
            FolderInsides.forget(copy);
            eq(textBytes, Files.readString(old.toPath()));
            eq(false, file.exists());
            eq("fresh", Files.readString(FolderInsides.privateFile(noBackup, file, ".mark").toPath()));
            MapMaker.write(otherText, file, noBackup);
            FolderInsides.forget(new FolderCopy(null, file, noBackup, () -> map("new text", "b.mp3")));
            eq(false, file.exists());
            eq(textBytes, Files.readString(old.toPath()));
        } finally {
            try (var paths = Files.walk(dir.toPath())) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("OldMapTest: OK");
    }
}
