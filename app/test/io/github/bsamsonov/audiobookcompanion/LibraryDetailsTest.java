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

        // In the memory of the phone the path is told as people see it, in the place of the name it ends with
        var sound = stored("primary:Books/Emma", "Emma", "Emma", "Austen");
        var text = stored("primary:Books/Emma.epub", "Emma", "Emma: A Novel", "Austen");
        check(List.of(sound, text), sound, "Austen · Books/Emma", "Books/Emma · Austen");
        check(List.of(sound, text), text, "Austen · Books/Emma.epub", "Books/Emma.epub · Austen");
        check(List.of(sound, plain), sound, "Austen", "Austen");   // the only one of the name: as before
        // The same path on a card is another book
        var card = stored("1A2B-3C4D:Books/Emma", "Emma", "Emma", "Austen");
        check(List.of(sound, card), sound, "Books/Emma · Austen", "Books/Emma · Austen");
        check(List.of(sound, card), card, "1A2B-3C4D/Books/Emma · Austen", "1A2B-3C4D/Books/Emma · Austen");
        // Right in the memory of the phone, and an id without a path
        var top = stored("primary:Emma", "Emma", "Emma: A Novel", "Austen");
        check(List.of(top, sound), top, "Austen · Emma", "Emma · Austen");
        // The title is the same as the path: still told, or nothing says which of the two it is
        var same = stored("primary:Emma", "Emma", "Emma", "Austen");
        check(List.of(same, sound), same, "Emma · Austen", "Emma · Austen");
        var nobody = stored("primary:Emma", "Emma", "Emma", "");
        check(List.of(nobody, text), nobody, "Emma", "Emma");
        check(List.of(nobody, plain), nobody, "", "");   // the only one of the name: as before
        var odd = stored("42", "Emma", "Emma: A Novel", "Austen");
        check(List.of(odd, sound), odd, "Austen · Emma · com.android.externalstorage.documents/42", "Emma · com.android.externalstorage.documents/42 · Austen");
        System.out.println("LibraryDetailsTest: ok");
    }

    private static void check(List<LibraryCatalog.Entry> books, LibraryCatalog.Entry book, String usual, String byFolder) {
        var repeated = LibraryCatalog.Repeated.of(books);
        eq(usual, LibraryCatalog.details(book, repeated, BookList.Sort.TITLE));
        eq(byFolder, LibraryCatalog.details(book, repeated, BookList.Sort.FOLDER));
    }

    private static LibraryCatalog.Entry stored(String id, String folder, String title, String author) {
        return new LibraryCatalog.Entry(new LibraryCatalog.Identity("com.android.externalstorage.documents", id), id, id, folder, title, author, 0, 0);
    }

    private static LibraryCatalog.Entry book(String id, String folder, String title, String author) {
        return new LibraryCatalog.Entry(new LibraryCatalog.Identity("provider", id), id, id, folder, title, author, 0, 0);
    }
}
