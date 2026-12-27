package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.LibraryCatalog;
import io.github.bsamsonov.listenreadkit.core.BookList;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The line under the title of a book: it must tell books of one title apart even when its end is cut. */
final class LibraryDetailsTest {
    public static void main(String[] args) {
        var emma = book("1", "shelf", "Emma", "Austen");
        var plain = book("2", "Ulysses", "Ulysses", "Joyce");
        var unknown = book("3", "tapes", "Carrie", "");
        check(List.of(emma, plain, unknown), emma, "Austen · shelf", "shelf · Austen");
        check(List.of(emma, plain, unknown), plain, "Joyce", "Joyce");   // the folder is the title
        check(List.of(emma, plain, unknown), unknown, "tapes", "tapes");

        // Two recordings of one book: the folder first
        var other = book("4", "read by Smith", "Emma", "Austen");
        check(List.of(emma, other), emma, "shelf · Austen", "shelf · Austen");
        check(List.of(emma, other), other, "read by Smith · Austen", "read by Smith · Austen");
        // ... and of one folder name: with the path
        var third = book("5", "shelf", "Emma", "Austen");
        check(List.of(emma, third), third, "shelf · provider/5 · Austen", "shelf · provider/5 · Austen");
        // One folder found twice is one book
        check(List.of(emma, book("1", "shelf", "Emma", "Austen")), emma, "Austen · shelf", "shelf · Austen");
        System.out.println("LibraryDetailsTest: ok");
    }

    private static void check(List<LibraryCatalog.Entry> books, LibraryCatalog.Entry book, String usual, String byFolder) {
        var repeated = LibraryCatalog.Repeated.of(books);
        eq(usual, LibraryCatalog.details(book, repeated, BookList.Sort.TITLE));
        eq(byFolder, LibraryCatalog.details(book, repeated, BookList.Sort.FOLDER));
    }

    private static LibraryCatalog.Entry book(String id, String folder, String title, String author) {
        return new LibraryCatalog.Entry(new LibraryCatalog.Identity("provider", id), id, id, folder, title, author, 0, 0);
    }
}
