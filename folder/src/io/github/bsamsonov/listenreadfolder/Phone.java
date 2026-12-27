package io.github.bsamsonov.listenreadfolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;

/** The number of this phone in the files beside the books. Outside the backup: a phone restored from it is another one. A few bytes, read once. */
public final class Phone {
    private static Phone instance;

    private final File noBackup;
    private String number;

    Phone(File noBackup) { this.noBackup = noBackup; }

    /** The one of the process. */
    public static synchronized Phone of(File noBackup) {
        if (instance == null) instance = new Phone(noBackup);
        return instance;
    }

    public synchronized String number() throws IOException {
        if (number == null) {
            File file = new File(noBackup, "phone");
            String saved = file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
            if (!saved.matches("[0-9a-f]{16}")) {
                saved = String.format("%016x", new SecureRandom().nextLong());
                Files.write(file.toPath(), saved.getBytes(StandardCharsets.UTF_8));
            }
            number = saved;
        }
        return number;
    }
}
