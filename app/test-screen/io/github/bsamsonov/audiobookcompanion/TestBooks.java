package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BinaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Books made for a test out of the one the app comes with. */
final class TestBooks {
    private TestBooks() {}

    /** The EPUB the app comes with, every file of it passed through {@code change} (its name and its text). */
    static void epub(File to, BinaryOperator<String> change) throws IOException {
        try (ZipFile from = new ZipFile(Path.of("demo", TestApp.TEXT).toFile());
                ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(to.toPath()))) {
            for (var entry : from.stream().toList()) {
                String text;
                try (InputStream in = from.getInputStream(entry)) {
                    text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(change.apply(entry.getName(), text).getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }

    /** A book with another title and these paragraphs, without chapters. */
    static void epub(File to, String title, String... paragraphs) throws IOException {
        String body = "<body><p>" + String.join("</p><p>", paragraphs) + "</p></body>";
        epub(to, (name, text) -> name.endsWith("text.xhtml") ? text.replaceFirst("(?s)<body>.*</body>", body)
                : text.replace("A Scandal in Bohemia", title));
    }
}
