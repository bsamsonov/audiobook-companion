package io.github.bsamsonov.audiobookcompanion;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** LIB-02: which of the files of a folder is the text of the book. */
final class BookFilesTest {
    public static void main(String[] args) {
        String[] best = {"b.epub", "b.fb2", "b.fb2.zip", "b.zip"};
        for (int i = 0; i + 1 < best.length; i++) {
            eq(best[i], text(best[i], best[i + 1]));
            eq(best[i], text(best[i + 1], best[i]));
        }
        eq("B.FB2.ZIP", text("a.zip", "B.FB2.ZIP"));
        System.out.println("BookFilesTest: OK");
    }

    private static String text(String... names) {
        return BookFiles.folder(java.util.Arrays.stream(names).map(n -> new BookFiles.Document(n, n, null, 0, 0)).toList()).text().name();
    }
}
