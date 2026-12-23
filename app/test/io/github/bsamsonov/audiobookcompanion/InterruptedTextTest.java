package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.nio.file.Files;
import java.util.Comparator;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The app was closed while a text was being added: the next start knows of it, once. */
final class InterruptedTextTest {
    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("interrupted-text").toFile();
        File noBackup = new File(root, "no-backup"), texts = new File(root, "texts");
        File one = new File(texts, "one"), two = new File(texts, "two");
        try {
            eq(false, AddedText.interrupted(noBackup, null));   // nothing was ever added
            AddedText.begin(noBackup, one);
            eq(true, AddedText.interrupted(noBackup, null));
            eq(false, AddedText.interrupted(noBackup, null));   // said once, and nothing is left behind
            // The screen came back with the text still chosen: it is added again, so there is nothing to say
            AddedText.begin(noBackup, one);
            eq(false, AddedText.interrupted(noBackup, one));
            // ... but the text of another book is lost
            AddedText.begin(noBackup, one);
            AddedText.begin(noBackup, two);
            eq(true, AddedText.interrupted(noBackup, one));
            eq(0, new File(noBackup, "texts").list().length);
            // Files of other kinds are not touched
            File moved = new File(noBackup, "texts/one.moved.tmp");
            Files.writeString(moved.toPath(), "a text being moved");
            eq(false, AddedText.interrupted(noBackup, null));
            eq(true, moved.exists());
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("InterruptedTextTest: OK");
    }
}
