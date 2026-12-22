package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Extracts the sample once per installed version. The marker is written after all the files. */
final class SampleFiles {
    interface Source { InputStream open(String name) throws IOException; }

    private SampleFiles() {}

    static void prepare(File dir, String version, List<String> names, Source source) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create sample folder");
        File marker = new File(dir, ".version");
        boolean complete = marker.isFile() && version.equals(new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8));
        for (String name : names) {
            File file = new File(dir, name);
            complete &= file.isFile() && file.length() > 0;
        }
        if (complete) return;

        File tmp = new File(dir, ".tmp");
        try {
            for (String name : names) {
                try (InputStream in = source.open(name)) {
                    Files.copy(in, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                if (tmp.length() == 0) throw new IOException("Empty sample file: " + name);
                if (!tmp.renameTo(new File(dir, name))) throw new IOException("Cannot replace sample file: " + name);
            }
            Files.write(tmp.toPath(), version.getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(marker)) throw new IOException("Cannot mark sample version");
        } finally {
            tmp.delete();
        }
    }
}
