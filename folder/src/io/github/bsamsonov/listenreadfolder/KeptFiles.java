package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.Listened;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;

/** Where the app keeps the files of a book inside itself, by the key of the book. files: the app's own folder. */
public final class KeptFiles {
    private KeptFiles() {}

    /** The map of a book with a text. */
    public static File map(File files, String key) { return new File(new File(files, "livemap"), hash(key) + ".tsv"); }

    /** The words of a book without a text. */
    public static File heard(File files, String key) { return new File(new File(files, "heard"), hash(key) + ".tsv"); }

    /** The folder of the text added to a book. */
    public static File texts(File files, String key) { return new File(new File(files, "texts"), hash(key)); }

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** Whole or not at all: the file before stays until the new one is on the disk. */
    public static synchronized void write(Listened<?> sound, File file, File noBackup) throws IOException {
        File dir = file.getParentFile(), tmp = FolderCopy.privateFile(noBackup, file, ".tmp");
        File tempDir = tmp.getParentFile();
        try {
            if (!dir.isDirectory() && !dir.mkdirs() || !tempDir.isDirectory() && !tempDir.mkdirs()) throw new IOException("no folder");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                sound.write(out);
                out.getFD().sync();
            }
            FolderCopy.preserveInvalid(file, sound);
            if (!tmp.renameTo(file)) throw new IOException("rename");
        } finally {
            tmp.delete();
        }
    }
}
