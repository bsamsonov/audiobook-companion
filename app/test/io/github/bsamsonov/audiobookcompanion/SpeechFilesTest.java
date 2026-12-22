package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

final class SpeechFilesTest {
    private static final SpeechFiles MODEL = new SpeechFiles(
            new String[]{"encoder", "tokens.txt"}, new long[]{3, 5},
            new String[]{
                    "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                    "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
            });

    private static InputStream input(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }

    private static void refused(File folder, String value) throws IOException {
        eq(false, MODEL.accept(input(value), folder, "encoder", () -> false, n -> {}));
        eq("abc", Files.readString(new File(folder, "encoder").toPath()));
        eq(false, new File(folder, "encoder.part").exists());
    }

    public static void main(String[] args) throws IOException {
        Path root = Files.createTempDirectory("speech-files-test");
        File folder = root.toFile();
        Path encoder = root.resolve("encoder");
        Path tokens = root.resolve("tokens.txt");
        Path part = root.resolve("encoder.part");
        try {
            eq(8L, MODEL.total());
            eq(List.of("encoder", "tokens.txt"), MODEL.missing(null));
            eq(List.of("encoder", "tokens.txt"), MODEL.missing(folder));
            Files.writeString(encoder, "ab");
            Files.writeString(root.resolve("tokens.txt.part"), "hello");
            eq(List.of("encoder", "tokens.txt"), MODEL.missing(folder));
            MODEL.clean(folder);
            eq(false, Files.exists(root.resolve("tokens.txt.part")));
            eq("ab", Files.readString(encoder));

            List<Long> progress = new ArrayList<>();
            eq(true, MODEL.accept(input("abc"), folder, "encoder", () -> false, progress::add));
            eq(List.of(3L), progress);
            eq("abc", Files.readString(encoder));
            eq(List.of("tokens.txt"), MODEL.missing(folder));
            eq(true, MODEL.valid(folder, "encoder", () -> false));
            eq(false, Files.exists(part));
            refused(folder, "xyz");
            refused(folder, "abcd");
            refused(folder, "ab");
            eq(false, MODEL.accept(input("abc"), folder, "tokens.txt", () -> false, n -> {}));
            eq(false, Files.exists(tokens));

            AtomicBoolean cancelled = new AtomicBoolean();
            try {
                MODEL.accept(input("hello"), folder, "tokens.txt", cancelled::get, n -> cancelled.set(true));
                throw new AssertionError("Cancelled download accepted");
            } catch (InterruptedIOException expected) {
                eq(List.of("tokens.txt"), MODEL.missing(folder));
                eq(false, Files.exists(root.resolve("tokens.txt.part")));
            }
            eq(true, MODEL.accept(input("hello"), folder, "tokens.txt", () -> false, n -> {}));
            eq(true, MODEL.missing(folder).isEmpty());
            eq(true, MODEL.valid(folder, "tokens.txt", () -> false));
            Files.writeString(tokens, "world");
            eq(true, MODEL.missing(folder).isEmpty());
            eq(false, MODEL.valid(folder, "tokens.txt", () -> false));
            eq(true, MODEL.accept(input("hello"), folder, "tokens.txt", () -> false, n -> {}));

            Files.writeString(part, "leftover");
            Path unrelated = Files.writeString(root.resolve("other"), "keep");
            MODEL.clean(folder);
            eq(false, Files.exists(part));
            eq("abc", Files.readString(encoder));
            eq("hello", Files.readString(tokens));
            Files.writeString(part, "leftover");
            MODEL.delete(folder);
            eq(List.of("encoder", "tokens.txt"), MODEL.missing(folder));
            eq(false, Files.exists(part));
            eq("keep", Files.readString(unrelated));
        } finally {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(path);
            }
        }
        System.out.println("SpeechFilesTest: OK");
    }
}
