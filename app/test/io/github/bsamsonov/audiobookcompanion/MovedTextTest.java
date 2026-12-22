package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class MovedTextTest {
    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("moved-text").toFile();
        File source = new File(root, "source"), destination = new File(root, "destination");
        try {
            eq(true, source.mkdir());
            File text = new File(source, "book.fb2");
            Files.writeString(text.toPath(), "the source");
            Files.writeString(new File(source, "new.tmp").toPath(), "unfinished");
            AddedText.copy(source, destination, new File(root, "no-backup"));
            File copied = new File(destination, text.getName());
            eq("the source", Files.readString(copied.toPath()));
            eq("the source", Files.readString(text.toPath()));
            eq(1, destination.list().length);
            Files.writeString(copied.toPath(), "the destination");
            AddedText.copy(source, destination, new File(root, "no-backup"));
            eq("the source", Files.readString(copied.toPath()));
            // The folder came back: the reader chose another text meanwhile
            Files.writeString(new File(destination, "earlier.epub").toPath(), "rejected");
            AddedText.copy(source, destination, new File(root, "no-backup"));
            eq(List.of("book.fb2"), List.of(destination.list()));
            // No text at the source is no reason to lose the one that is here
            eq(true, text.delete());
            AddedText.copy(source, destination, new File(root, "no-backup"));
            eq("the source", Files.readString(copied.toPath()));
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("MovedTextTest: OK");
    }
}
