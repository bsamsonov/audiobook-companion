package io.github.bsamsonov.audiobookcompanion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** A text file of the folder that does not open must not keep the audio from playing. */
final class FolderTextTest {
    private static byte[] zip(String name, String content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private static FolderText.State state(FolderText.Source source, String name) {
        FolderText.Result result = FolderText.read(source, name);
        boolean read = result.state() == FolderText.State.READ;
        eq(read, result.book() != null);
        eq(read, result.sentences() != null);
        eq(read, result.error() == null);
        return result.state();
    }

    private static FolderText.State state(byte[] bytes, String name) throws IOException {
        return state(() -> new ByteArrayInputStream(bytes), name);
    }

    /** The first bytes arrive, then the provider fails. */
    private static InputStream cut(byte[] bytes, int arrived) {
        return new InputStream() {
            private final InputStream in = new ByteArrayInputStream(Arrays.copyOf(bytes, arrived));
            @Override public int read() throws IOException {
                int b = in.read();
                if (b < 0) throw new IOException("the connection is lost");
                return b;
            }
            @Override public int read(byte[] to, int at, int length) throws IOException {
                int n = in.read(to, at, length);
                if (n < 0) throw new IOException("the connection is lost");
                return n;
            }
        };
    }

    public static void main(String[] args) throws IOException {
        byte[] text = "Chapter 1\n\nIt was a dark night. The dog barked.\n".getBytes(StandardCharsets.UTF_8);
        eq(FolderText.State.READ, state(text, "book.txt"));

        // Damaged, or not a book at all
        byte[] foreign = zip("photo.jpg", "not a book");
        eq(FolderText.State.BROKEN, state(foreign, "photos.zip"));
        eq(FolderText.State.BROKEN, state(zip("mimetype", "application/epub+zip"), "book.epub"));
        eq(FolderText.State.BROKEN, state(Arrays.copyOf(foreign, 20), "book.epub"));
        eq(FolderText.State.BROKEN, state("%PDF-1.7".getBytes(StandardCharsets.UTF_8), "book.txt"));

        // TEXT-12: a file without a word, one that is still being copied for example, is no text of the book
        eq(FolderText.State.BROKEN, state(new byte[0], "book.fb2"));
        eq(FolderText.State.BROKEN, state(new byte[0], "book.txt"));
        eq(FolderText.State.BROKEN, state("<FictionBook><body></body></FictionBook>".getBytes(StandardCharsets.UTF_8), "book.fb2"));

        // The file could not be read: nothing is known about the text
        eq(FolderText.State.UNREAD, state(() -> { throw new FileNotFoundException("not downloaded"); }, "book.epub"));
        eq(FolderText.State.UNREAD, state(() -> { throw new InterruptedIOException(); }, "book.epub"));
        eq(FolderText.State.UNREAD, state(() -> { throw new SecurityException(); }, "book.epub"));
        eq(FolderText.State.UNREAD, state(() -> null, "book.epub"));
        eq(FolderText.State.UNREAD, state(() -> cut(foreign, 30), "book.epub"));
        eq(FolderText.State.UNREAD, state(() -> cut(text, 10), "book.txt"));

        // Text is written down from the voice only for a book whose file is there and holds none
        eq(true, FolderText.State.BROKEN.writesDown());
        eq(false, FolderText.State.UNREAD.writesDown());

        // The library shows such a book as well
        FolderText.Shown shown = FolderText.metadata(() -> new ByteArrayInputStream(text), "book.txt");
        eq(FolderText.State.READ, shown.state());
        eq("book", shown.metadata().title());
        eq(null, shown.error());
        shown = FolderText.metadata(() -> new ByteArrayInputStream(foreign), "photos.zip");
        eq(FolderText.State.BROKEN, shown.state());
        eq(null, shown.metadata());
        eq(true, shown.error() != null);
        eq(FolderText.State.UNREAD, FolderText.metadata(() -> cut(foreign, 30), "book.epub").state());
        eq(FolderText.State.UNREAD, FolderText.metadata(() -> { throw new SecurityException(); }, "book.epub").state());
        System.out.println("FolderTextTest: OK");
    }
}
