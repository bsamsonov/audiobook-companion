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
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) != -1;) {
                checkCancelled(cancelled);
                digest.update(buf, 0, n);
            }
        }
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

    /** The caller owns the input. Only a verified file replaces the old one. */
    boolean accept(InputStream in, File folder, String name, BooleanSupplier cancelled, LongConsumer progress)
            throws IOException {
        long size = size(name);
        File part = new File(folder, name + ".part");
        try {
            MessageDigest digest = digest();
            long copied = 0;
            try (FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[1 << 16];
                while (true) {
                    checkCancelled(cancelled);
                    int n = in.read(buf, 0, (int) Math.min(buf.length, size - copied + 1));
                    checkCancelled(cancelled);
                    if (n == -1) break;
                    copied += n;
                    if (copied > size) return false;
                    out.write(buf, 0, n);
                    digest.update(buf, 0, n);
                    progress.accept(copied);
                }
                if (copied != size || !hex(digest).equals(checksums[index(name)])) return false;
                out.getFD().sync();
            }
            checkCancelled(cancelled);
            if (!part.renameTo(new File(folder, name))) throw new IOException("Rename failed");
            return true;
        } finally {
            Files.deleteIfExists(part.toPath());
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
