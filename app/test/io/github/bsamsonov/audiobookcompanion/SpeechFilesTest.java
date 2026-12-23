package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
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

    private static SpeechFiles.Reply reply(int code, String range, InputStream body) {
        return new SpeechFiles.Reply(code, range, () -> body, () -> {});
    }

    /** A server that gives these replies in turn and notes what it was asked for. */
    private static SpeechFiles.Source server(List<Long> asked, SpeechFiles.Reply... replies) {
        return from -> {
            asked.add(from);
            return replies[asked.size() - 1];
        };
    }

    private static void get(File folder, String name, String value) throws IOException {
        MODEL.fetch(server(new ArrayList<>(), reply(200, null, input(value))), folder, name, () -> false, n -> {});
    }

    private static void fails(SpeechFiles.Source source, File folder, String name) {
        try {
            MODEL.fetch(source, folder, name, () -> false, n -> {});
            throw new AssertionError("Bad download accepted");
        } catch (IOException expected) {
            // refused
        }
    }

    private static void refused(File folder, String value) throws IOException {
        List<Long> asked = new ArrayList<>();
        fails(server(asked, reply(200, null, input(value))), folder, "encoder");
        eq(List.of(0L), asked);
        eq("abc", Files.readString(new File(folder, "encoder").toPath()));
        eq(false, new File(folder, "encoder.part").exists());
    }

    /** A connection that breaks after these bytes. */
    private static InputStream broken(String value) {
        return new SequenceInputStream(input(value), new InputStream() {
            @Override public int read() throws IOException { throw new IOException("Connection lost"); }
        });
    }

    /** The reply to a request that goes on from {@code part} of "hello", or none if nothing is to be asked. */
    private static void resumed(File folder, String part, List<Long> expected, SpeechFiles.Reply... replies)
            throws IOException {
        Files.writeString(new File(folder, "tokens.txt.part").toPath(), part);
        List<Long> asked = new ArrayList<>();
        MODEL.fetch(server(asked, replies), folder, "tokens.txt", () -> false, n -> {});
        eq(expected, asked);
        eq("hello", Files.readString(new File(folder, "tokens.txt").toPath()));
        eq(false, new File(folder, "tokens.txt.part").exists());
        Files.delete(new File(folder, "tokens.txt").toPath());
    }

    private static void resuming(File folder) throws IOException {
        File part = new File(folder, "tokens.txt.part");
        Files.deleteIfExists(new File(folder, "tokens.txt").toPath());

        // A broken connection keeps what came, the next download asks for the rest
        fails(server(new ArrayList<>(), reply(200, null, broken("he"))), folder, "tokens.txt");
        eq("he", Files.readString(part.toPath()));
        eq(2L, MODEL.kept(folder, "tokens.txt"));
        List<Long> asked = new ArrayList<>();
        List<Long> progress = new ArrayList<>();
        MODEL.fetch(server(asked, reply(206, "bytes 2-4/5", input("llo"))), folder, "tokens.txt", () -> false,
                progress::add);
        eq(List.of(2L), asked);
        eq(List.of(2L, 5L), progress);
        eq("hello", Files.readString(new File(folder, "tokens.txt").toPath()));
        eq(false, part.exists());
        Files.delete(new File(folder, "tokens.txt").toPath());

        // A reply which ends early, also one for a part of the range
        fails(server(new ArrayList<>(), reply(200, null, input("he"))), folder, "tokens.txt");
        eq("he", Files.readString(part.toPath()));
        fails(server(new ArrayList<>(), reply(206, "bytes 2-3/5", input("ll"))), folder, "tokens.txt");
        eq("hell", Files.readString(part.toPath()));
        resumed(folder, "hell", List.of(4L, 0L), reply(206, "bytes 4-4/5", input("")), reply(200, null, input("hello")));

        // A reply without the range, or an error of the server, leaves the part as it is
        Files.writeString(part.toPath(), "he");
        fails(server(new ArrayList<>(), reply(503, null, null)), folder, "tokens.txt");
        eq("he", Files.readString(part.toPath()));

        // The whole file, a range that is refused or starts elsewhere
        resumed(folder, "he", List.of(2L), reply(200, null, input("hello")));
        resumed(folder, "he", List.of(2L, 0L), reply(416, null, null), reply(200, null, input("hello")));
        resumed(folder, "he", List.of(2L, 0L), reply(206, "bytes 0-4/5", input("hello")), reply(200, null, input("hello")));
        resumed(folder, "he", List.of(2L, 0L), reply(206, null, input("llo")), reply(200, null, input("hello")));
        // A damaged part is found by the checksum of the whole file, once
        resumed(folder, "hX", List.of(2L, 0L), reply(206, "bytes 2-4/5", input("llo")), reply(200, null, input("hello")));
        Files.writeString(part.toPath(), "hX");
        asked.clear();
        fails(server(asked, reply(206, "bytes 2-4/5", input("llo")), reply(200, null, input("world"))), folder, "tokens.txt");
        eq(List.of(2L, 0L), asked);
        eq(false, part.exists());
        // All of it is there: nothing to ask for, unless it is damaged
        resumed(folder, "hello", List.of());
        resumed(folder, "hellX", List.of(0L), reply(200, null, input("hello")));
        // Longer than the file
        eq(0L, MODEL.kept(folder, "encoder"));
        resumed(folder, "hello!", List.of(0L), reply(200, null, input("hello")));

        // A cancel removes the part, also when it is noticed as a broken connection
        Files.writeString(part.toPath(), "he");
        AtomicBoolean cancelled = new AtomicBoolean();
        try {
            MODEL.fetch(server(new ArrayList<>(), reply(206, "bytes 2-4/5", input("llo"))), folder, "tokens.txt",
                    cancelled::get, n -> cancelled.set(true));
            throw new AssertionError("Cancelled download accepted");
        } catch (InterruptedIOException expected) {
            eq(false, part.exists());
        }
        cancelled.set(false);
        InputStream closed = new InputStream() {
            @Override public int read() throws IOException {
                cancelled.set(true);
                throw new IOException("Socket closed");
            }
        };
        Files.writeString(part.toPath(), "he");
        try {
            MODEL.fetch(server(new ArrayList<>(), reply(206, "bytes 2-4/5", closed)), folder, "tokens.txt",
                    cancelled::get, n -> {});
            throw new AssertionError("Cancelled download accepted");
        } catch (IOException expected) {
            eq(false, part.exists());
        }

        eq(0L, SpeechFiles.start(200, null, 0));
        eq(0L, SpeechFiles.start(200, null, 7));
        eq(7L, SpeechFiles.start(206, "bytes 7-9/10", 7));
        eq(7L, SpeechFiles.start(206, "bytes 7-9/*", 7));
        eq(-1L, SpeechFiles.start(206, "bytes 70-99/100", 7));
        eq(-1L, SpeechFiles.start(206, "bytes */10", 7));
        eq(-1L, SpeechFiles.start(206, null, 7));
        eq(-1L, SpeechFiles.start(416, null, 7));
        for (int[] refusal : new int[][]{{416, 0}, {206, 0}, {404, 7}, {503, 0}}) {
            try {
                SpeechFiles.start(refusal[0], null, refusal[1]);
                throw new AssertionError("HTTP " + refusal[0] + " accepted");
            } catch (IOException expected) {
                // refused
            }
        }
    }

    /** The replies in turn, null for a server that says nothing; the pauses made are noted. */
    private static void patiently(File folder, List<Long> asked, List<Long> pauses, AtomicBoolean cancelled,
            SpeechFiles.Reply... replies) throws IOException {
        MODEL.fetchPatiently(from -> {
            asked.add(from);
            SpeechFiles.Reply reply = replies[asked.size() - 1];
            if (reply == null) throw new SocketTimeoutException("timeout");
            return reply;
        }, folder, "tokens.txt", cancelled::get, n -> {}, pauses::add);
    }

    private static void patience(File folder) throws IOException {
        Path tokens = new File(folder, "tokens.txt").toPath();
        File part = new File(folder, "tokens.txt.part");
        Files.deleteIfExists(tokens);
        AtomicBoolean cancelled = new AtomicBoolean();
        List<Long> asked = new ArrayList<>(), pauses = new ArrayList<>();

        // A server that is silent, busy or breaks the connection is asked again, for the rest only
        patiently(folder, asked, pauses, cancelled, null, reply(503, null, null), reply(429, null, null),
                reply(200, null, broken("he")), null, reply(206, "bytes 2-4/5", input("llo")));
        eq(List.of(0L, 0L, 0L, 0L, 2L, 2L), asked);
        eq(List.of(2_000L, 5_000L, 10_000L, 2_000L, 5_000L), pauses);   // what came starts the count again
        eq("hello", Files.readString(tokens));
        Files.delete(tokens);

        // It gives up in the end, and keeps what there is
        Files.writeString(part.toPath(), "he");
        asked.clear();
        pauses.clear();
        try {
            patiently(folder, asked, pauses, cancelled, null, null, null, null);
            throw new AssertionError("No download, no error");
        } catch (SocketTimeoutException expected) {
            eq(List.of(2L, 2L, 2L, 2L), asked);
            eq(List.of(2_000L, 5_000L, 10_000L), pauses);
            eq("he", Files.readString(part.toPath()));
        }

        // A server without ranges breaks off now earlier, now later: no more of the file than before
        Files.deleteIfExists(part.toPath());
        asked.clear();
        pauses.clear();
        try {
            patiently(folder, asked, pauses, cancelled, reply(200, null, broken("hel")), reply(200, null, broken("h")),
                    reply(200, null, broken("hel")), reply(200, null, broken("h")), reply(200, null, broken("hel")));
            throw new AssertionError("No download, no error");
        } catch (IOException expected) {
            eq(4, asked.size());
        }

        // An empty reply is a broken connection too
        Files.deleteIfExists(part.toPath());
        asked.clear();
        patiently(folder, asked, pauses, cancelled, reply(200, null, input("")), reply(200, null, input("hello")));
        eq(List.of(0L, 0L), asked);
        eq("hello", Files.readString(tokens));
        Files.delete(tokens);

        // No use to ask again: there is no such file, or it is another one
        for (SpeechFiles.Reply reply : List.of(reply(404, null, null), reply(200, null, input("world")))) {
            Files.deleteIfExists(part.toPath());
            asked.clear();
            pauses.clear();
            try {
                patiently(folder, asked, pauses, cancelled, reply);
                throw new AssertionError("Bad download accepted");
            } catch (SpeechFiles.Refused expected) {
                eq(List.of(0L), asked);
                eq(List.of(), pauses);
            }
        }

        // A cancel during a pause: no new attempt
        asked.clear();
        try {
            MODEL.fetchPatiently(from -> {
                asked.add(from);
                throw new SocketTimeoutException("timeout");
            }, folder, "tokens.txt", cancelled::get, n -> {}, ms -> cancelled.set(true));
            throw new AssertionError("Cancelled download accepted");
        } catch (InterruptedIOException expected) {
            eq(List.of(0L), asked);
        }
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
            MODEL.fetch(server(new ArrayList<>(), reply(200, null, input("abc"))), folder, "encoder", () -> false,
                    progress::add);
            eq(List.of(3L), progress);
            eq("abc", Files.readString(encoder));
            eq(List.of("tokens.txt"), MODEL.missing(folder));
            eq(true, MODEL.valid(folder, "encoder", () -> false));
            eq(false, Files.exists(part));
            refused(folder, "xyz");
            refused(folder, "abcd");
            fails(server(new ArrayList<>(), reply(200, null, input("abc"))), folder, "tokens.txt");
            eq(false, Files.exists(tokens));

            AtomicBoolean cancelled = new AtomicBoolean();
            try {
                MODEL.fetch(server(new ArrayList<>(), reply(200, null, input("hello"))), folder, "tokens.txt",
                        cancelled::get, n -> cancelled.set(true));
                throw new AssertionError("Cancelled download accepted");
            } catch (InterruptedIOException expected) {
                eq(List.of("tokens.txt"), MODEL.missing(folder));
                eq(false, Files.exists(root.resolve("tokens.txt.part")));
            }
            get(folder, "tokens.txt", "hello");
            eq(true, MODEL.missing(folder).isEmpty());
            eq(true, MODEL.valid(folder, "tokens.txt", () -> false));
            Files.writeString(tokens, "world");
            eq(true, MODEL.missing(folder).isEmpty());
            eq(false, MODEL.valid(folder, "tokens.txt", () -> false));
            get(folder, "tokens.txt", "hello");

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
            resuming(folder);
            patience(folder);
        } finally {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(path);
            }
        }
        System.out.println("SpeechFilesTest: OK");
    }
}
