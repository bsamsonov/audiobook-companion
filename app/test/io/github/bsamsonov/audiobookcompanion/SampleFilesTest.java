package io.github.bsamsonov.audiobookcompanion;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class SampleFilesTest {
    private static final List<String> NAMES = List.of("book.mp3", "book.epub", "book.sync.tsv");

    private static ByteArrayInputStream input(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws IOException {
        Path root = Files.createTempDirectory("sample-files-test");
        Path dir = root.resolve("sample");
        try {
            SampleFiles.prepare(dir.toFile(), "1", NAMES, name -> input("old " + name));
            for (String name : NAMES) eq("old " + name, Files.readString(dir.resolve(name)));
            SampleFiles.prepare(dir.toFile(), "1", NAMES, name -> {
                throw new AssertionError("Already extracted");
            });

            // The files may have the same size in the next version.
            try {
                SampleFiles.prepare(dir.toFile(), "2", NAMES, name -> {
                    if (name.equals("book.epub")) throw new IOException("Interrupted");
                    return input("new " + name);
                });
                throw new AssertionError("Incomplete copy accepted");
            } catch (IOException expected) {
                eq("1", Files.readString(dir.resolve(".version")));
                eq("old book.epub", Files.readString(dir.resolve("book.epub")));
                eq(false, Files.exists(dir.resolve(".tmp")));
            }
            SampleFiles.prepare(dir.toFile(), "2", NAMES, name -> input("new " + name));
            for (String name : NAMES) eq("new " + name, Files.readString(dir.resolve(name)));
            eq("2", Files.readString(dir.resolve(".version")));
            SampleFiles.prepare(dir.toFile(), "2", NAMES, name -> {
                throw new AssertionError("Already extracted");
            });
            Files.delete(dir.resolve("book.mp3"));
            SampleFiles.prepare(dir.toFile(), "2", NAMES, name -> input("new " + name));
            eq("new book.mp3", Files.readString(dir.resolve("book.mp3")));
            eq(false, Files.exists(dir.resolve(".tmp")));
        } finally {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(path);
            }
        }
        System.out.println("SampleFilesTest: OK");
    }
}
