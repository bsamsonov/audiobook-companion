package io.github.bsamsonov.audiobookcompanion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class AloudAboutTest {
    public static void main(String[] args) throws IOException {
        AloudAbout about = new AloudAbout(12, 34, true, "A\ttitle\r\nof two", "An\nauthor");
        eq("A title of two", about.title());
        eq("An author", about.author());
        eq(about, AloudAbout.ofLine(about.line()));
        AloudAbout bare = new AloudAbout(0, -1, false, null, "");
        eq(bare, AloudAbout.ofLine(bare.line()));
        for (String damaged : new String[]{null, "", "12\t34\t1\tT", "x\t34\t1\tT\tA", "12\t\t1\tT\tA", "12\t34\ttrue\tT\tA",
                "12\t34\t1\tT\tA\tB", "12\t34\t1\tT\nU\tA"}) {
            eq(null, AloudAbout.ofLine(damaged));
        }

        // The file is opened only if it is new, changed, damaged in the settings or asked for again
        eq(about, AloudAbout.remembered(about.line(), 12, 34, false));
        eq(null, AloudAbout.remembered(about.line(), 13, 34, false));
        eq(null, AloudAbout.remembered(about.line(), 12, 35, false));
        eq(null, AloudAbout.remembered(about.line(), 12, 34, true));
        eq(null, AloudAbout.remembered("nonsense", 12, 34, false));
        eq(null, AloudAbout.remembered(null, 12, 34, false));

        String words = "The girl was in the house and she said that it is not the same for her. ".repeat(20);
        eq(new AloudAbout(1, 2, true, "Emma", "Jane Austen"), of(fb2("en", "Emma", words), "Emma.fb2"));
        eq(false, of(fb2("ru", "Emma", words), "Emma.fb2").english());
        eq(new AloudAbout(1, 2, false, "", ""), of(zip("photo.jpg", "not a book"), "Photos.zip"));
        fails("%PDF-1.7", "Emma.fb2");
        fails(Arrays.copyOf(zip("photo.jpg", "not a book"), 20), "Photos.zip");
        fails(zip("META-INF/container.xml", "<broken"), "Emma.epub");
        // The provider did not give the file
        for (String name : new String[]{"Emma.fb2", "Photos.zip"}) {
            try {
                AloudAbout.of(FolderText.read(() -> { throw new IOException("offline"); }, name), 1, 2);
                throw new AssertionError("An unread file must not be remembered");
            } catch (IOException expected) {
                eq("offline", expected.getCause().getMessage());
            }
        }
        System.out.println("AloudAboutTest: OK");
    }

    private static AloudAbout of(String text, String name) throws IOException { return of(text.getBytes(StandardCharsets.UTF_8), name); }

    private static AloudAbout of(byte[] bytes, String name) throws IOException {
        return AloudAbout.of(FolderText.read(() -> new ByteArrayInputStream(bytes), name), 1, 2);
    }

    private static void fails(String text, String name) { fails(text.getBytes(StandardCharsets.UTF_8), name); }

    private static void fails(byte[] bytes, String name) {
        try {
            AloudAbout.of(FolderText.read(() -> new ByteArrayInputStream(bytes), name), 1, 2);
            throw new AssertionError("A damaged book must not be remembered: " + name);
        } catch (IOException expected) {
            // read again on the next visit
        }
    }

    private static String fb2(String lang, String title, String words) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><FictionBook><description><title-info><author><first-name>Jane</first-name>"
                + "<last-name>Austen</last-name></author><book-title>" + title + "</book-title><lang>" + lang
                + "</lang></title-info></description><body><section><p>" + words + "</p></section></body></FictionBook>";
    }

    private static byte[] zip(String name, String content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }
}
