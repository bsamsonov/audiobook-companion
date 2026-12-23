package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The names, sizes and checksums of the pinned LibriHeavy model. */
final class SpeechFiles {
    static final String URL = "https://huggingface.co/csukuangfj/"
            + "sherpa-onnx-zipformer-en-libriheavy-20230830-large-punct-case/resolve/"
            + "bbee2bb4d877c2f7378343c39f5fcfe594d66ac4/";
    static final SpeechFiles LIBRI = new SpeechFiles(
            new String[]{"encoder-epoch-16-avg-2.int8.onnx", "decoder-epoch-16-avg-2.int8.onnx",
                    "joiner-epoch-16-avg-2.int8.onnx", "tokens.txt"},
            new long[]{68780141, 670318, 391431, 7368},
            new String[]{
                    "0d8f093dbff6eb912b097f82d632e591811c6fa91cd6a641b0186adef56cf3e2",
                    "8e3cb91d6f343bf9df29a0b4b8ba118a03943d862daf2846d8366e70e8803a7e",
                    "4f92d4e2300943c7380f157a982216dee4d5a698ee5744c48c95beae5b08fcef",
                    "8eb972ab97543df33e055e10934fc48fd827116760ea11c7ed29214e0dec4e3b"
            });

    /** Encoder, decoder, joiner, tokens. */
    final String[] names;
    private final long[] sizes;
    private final String[] checksums;

    SpeechFiles(String[] names, long[] sizes, String[] checksums) {
        this.names = names.clone();
        this.sizes = sizes.clone();
        this.checksums = checksums.clone();
    }

    long total() {
        long total = 0;
        for (long size : sizes) total += size;
        return total;
    }

    long size(String name) { return sizes[index(name)]; }

    private int index(String name) {
        for (int i = 0; i < names.length; i++) if (names[i].equals(name)) return i;
        throw new IllegalArgumentException(name);
    }

    List<String> missing(File folder) {
        List<String> missing = new ArrayList<>();
        for (String name : names) {
            File file = folder == null ? null : new File(folder, name);
            if (file == null || !file.isFile() || file.length() != size(name)) missing.add(name);
        }
        return missing;
    }

    boolean valid(File folder, String name, BooleanSupplier cancelled) throws IOException {
        File file = new File(folder, name);
        if (!file.isFile() || file.length() != size(name)) return false;
        MessageDigest digest = digest();
        update(digest, file, cancelled);
        checkCancelled(cancelled);
        return hex(digest).equals(checksums[index(name)]);
    }

    void clean(File folder) throws IOException {
        if (folder == null) return;
        for (String name : names) Files.deleteIfExists(new File(folder, name + ".part").toPath());
    }

    void delete(File folder) throws IOException {
        if (folder == null) return;
        clean(folder);
        for (String name : names) Files.deleteIfExists(new File(folder, name).toPath());
    }

    /** A server's reply to a request for a file from some byte on. */
    record Reply(int code, String contentRange, Body body, Runnable release) implements AutoCloseable {
        @Override public void close() { release.run(); }
    }

    interface Body { InputStream open() throws IOException; }

    /** {@code from} above 0 asks for a byte range. */
    interface Source { Reply open(long from) throws IOException; }

    /**
     * Where the body of a reply to a request from {@code from} belongs: {@code from} to append, 0 to write the file anew,
     * -1 if it is of no use and the whole file has to be asked for.
     */
    static long start(int code, String contentRange, long from) throws IOException {
        if (code == 200) return 0;
        if (from > 0 && code == 416) return -1;
        if (from > 0 && code == 206) {
            Matcher m = contentRange == null ? null : CONTENT_RANGE.matcher(contentRange);
            return m != null && m.matches() && m.group(1).equals(Long.toString(from)) ? from : -1;
        }
        String message = "Download failed: HTTP " + code;
        if (code >= 400 && code < 500 && code != 408 && code != 429) throw new Refused(message);
        throw new IOException(message);
    }

    /** Asking again would give the same. */
    static final class Refused extends IOException {
        Refused(String message) { super(message); }
    }

    private static final Pattern CONTENT_RANGE = Pattern.compile("bytes (\\d+)-\\d+/(?:\\d+|\\*)");

    /** The bytes of an unfinished download that a new one can go on from. */
    long kept(File folder, String name) {
        long length = new File(folder, name + ".part").length();   // 0 if there is none
        return length > size(name) ? 0 : length;
    }

    /** Before each new attempt after one that brought nothing. */
    static final long[] PAUSES_MS = {2_000, 5_000, 10_000};

    interface Pause { void sleep(long ms) throws IOException; }

    /**
     * {@link #fetch} that goes on by itself after a silent server or a broken connection. It gives up when the attempts after
     * all the {@link #PAUSES_MS} bring nothing; one that brings more of the file than ever starts the count again.
     */
    void fetchPatiently(Source source, File folder, String name, BooleanSupplier cancelled, LongConsumer progress,
            Pause pause) throws IOException {
        long most = kept(folder, name);   // not of the last attempt: a server without ranges starts anew each time
        for (int failed = 0; ; ) {
            try {
                fetch(source, folder, name, cancelled, progress);
                return;
            } catch (Refused e) {
                throw e;
            } catch (IOException e) {
                checkCancelled(cancelled);
                long kept = kept(folder, name);
                if (kept > most) {
                    most = kept;
                    failed = 0;
                }
                if (failed == PAUSES_MS.length) throw e;
                pause.sleep(PAUSES_MS[failed++]);
                checkCancelled(cancelled);
            }
        }
    }

    private enum Outcome { DONE, AGAIN, WRONG }

    /**
     * Downloads one file, going on from what an interrupted download has left. Only a verified file replaces the old one.
     * A broken connection keeps the part, a cancel removes it.
     */
    void fetch(Source source, File folder, String name, BooleanSupplier cancelled, LongConsumer progress)
            throws IOException {
        File part = new File(folder, name + ".part");
        try {
            long from = kept(folder, name);
            if (from == 0) Files.deleteIfExists(part.toPath());
            Outcome outcome = attempt(source, from, folder, name, cancelled, progress);
            if (outcome == Outcome.AGAIN) {
                Files.deleteIfExists(part.toPath());
                outcome = attempt(source, 0, folder, name, cancelled, progress);
            }
            if (outcome != Outcome.DONE) {
                Files.deleteIfExists(part.toPath());
                throw new Refused("Wrong size or checksum: " + name);
            }
        } finally {
            if (cancelled.getAsBoolean()) Files.deleteIfExists(part.toPath());
        }
    }

    private Outcome attempt(Source source, long from, File folder, String name, BooleanSupplier cancelled,
            LongConsumer progress) throws IOException {
        long size = size(name);
        File part = new File(folder, name + ".part");
        MessageDigest digest = digest();
        if (from > 0) {
            progress.accept(from);
            update(digest, part, cancelled);
        }
        long copied = from;
        if (from < size) {
            checkCancelled(cancelled);
            try (Reply reply = source.open(from)) {
                checkCancelled(cancelled);
                long start = start(reply.code(), reply.contentRange(), from);
                if (start < 0) return Outcome.AGAIN;
                if (start == 0) digest.reset();
                copied = start;
                from = start;
                try (InputStream in = reply.body().open(); FileOutputStream out = new FileOutputStream(part, start > 0)) {
                    byte[] buf = new byte[1 << 16];
                    while (true) {
                        checkCancelled(cancelled);
                        int n = in.read(buf, 0, (int) Math.min(buf.length, size - copied + 1));
                        checkCancelled(cancelled);
                        if (n == -1) break;
                        copied += n;
                        if (copied > size) break;
                        out.write(buf, 0, n);
                        digest.update(buf, 0, n);
                        progress.accept(copied);
                    }
                }
            }
        }
        // Fewer bytes than there are: as after a broken connection, the next download goes on from here
        if (copied < size && (copied > from || from == 0)) throw new IOException("The reply ended early: " + name);
        if (copied != size || !hex(digest).equals(checksums[index(name)])) return from > 0 ? Outcome.AGAIN : Outcome.WRONG;
        try (FileOutputStream out = new FileOutputStream(part, true)) {
            out.getFD().sync();
        }
        checkCancelled(cancelled);
        if (!part.renameTo(new File(folder, name))) throw new IOException("Rename failed");
        return Outcome.DONE;
    }

    private static void update(MessageDigest digest, File file, BooleanSupplier cancelled) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) != -1;) {
                checkCancelled(cancelled);
                digest.update(buf, 0, n);
            }
        }
    }

    static void checkCancelled(BooleanSupplier cancelled) throws InterruptedIOException {
        if (cancelled.getAsBoolean()) throw new InterruptedIOException("Download cancelled");
    }

    private static MessageDigest digest() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static String hex(MessageDigest digest) {
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }
}
