package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderInsides;
import io.github.bsamsonov.listenreadfolder.LibraryCatalog;

import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class BookPlacesTest {
    public static void main(String[] args) {
        eq(new BookPlaces.Place(2, 120), FolderInsides.resolve(2, 120, 3));
        eq(new BookPlaces.Place(0, 0), FolderInsides.resolve(3, 120, 3));
        eq(new BookPlaces.Place(0, 0), FolderInsides.resolve(-1, 120, 3));
        eq(new BookPlaces.Place(1, 0), FolderInsides.resolve(1, -1, 3));
        eq(new LibraryCatalog.Progress(2, 120, true, 3),
                BookPlaces.progress(Map.of("book.file", 2, "book.ms", 120L, "book.opened", 3L), "book"));
        eq(true, BookDocuments.naturalOrder("Ch2.mp3", "ch10.mp3") < 0);
        eq(0, BookDocuments.naturalOrder("Ch02.mp3", "ch2.mp3"));
        System.out.println("BookPlacesTest: OK");
    }
}
