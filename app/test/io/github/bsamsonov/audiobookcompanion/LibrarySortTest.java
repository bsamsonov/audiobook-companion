package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.BookList;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class LibrarySortTest {
    private static final Map<String, Object> PREFS = new HashMap<>();

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        var a = book("a", "shelf 10", "Dune 10", "Herbert", 30, 1);
        var b = book("b", "shelf 2", "Dune 2", "Herbert", 10, 5);
        var c = book("c", "shelf 1", "emma", "Austen", 30, 2);
        var d = book("d", "shelf 3", "Ulysses", "", 20, 9);
        var e = book("e", "shelf 4", "Beloved", "Morrison", 5, 3);
        var f = book("f", "shelf 5", "Carrie", "King", 40, 4);
        var all = List.of(a, b, c, d, e, f);
        PREFS.put("a.opened", 100L);
        PREFS.put("e.opened", 200L);
        // A place without the date of a visit.
        PREFS.put("f.file", 1);
        PREFS.put("f.ms", 500L);

        check(all, BookList.Sort.NEW, c, d, b, e, a, f);
        check(all, BookList.Sort.OPENED, e, a, f, b, c, d);   // the rest by title
        check(all, BookList.Sort.TITLE, e, f, b, a, c, d);
        check(all, BookList.Sort.AUTHOR, c, b, a, f, e, d);
        check(all, BookList.Sort.FOLDER, c, b, d, e, f, a);
        check(all, BookList.Sort.ADDED, f, c, a, d, b, e);
        for (BookList.Sort sort : BookList.Sort.values()) {
            eq(d, LibraryCatalog.visible(all, d.identity(), "", PREFS, sort).get(0));
        }
        eq(List.of(a, b), LibraryCatalog.visible(all, a.identity(), "dune", PREFS, BookList.Sort.TITLE));
        eq(List.of(b, a), LibraryCatalog.visible(all, null, "herbert shelf", PREFS, BookList.Sort.TITLE));
        eq(LibraryCatalog.visible(all, a.identity(), "", PREFS),
                LibraryCatalog.visible(all, a.identity(), "", PREFS, BookList.Sort.NEW));
        System.out.println("LibrarySortTest: ok");
    }

    private static void check(List<LibraryCatalog.Entry> books, BookList.Sort sort, LibraryCatalog.Entry... expected) {
        eq(List.of(expected), LibraryCatalog.visible(books, null, "", PREFS, sort));
    }

    private static LibraryCatalog.Entry book(String key, String folder, String title, String author,
                                             long discovered, long modified) {
        return new LibraryCatalog.Entry(new LibraryCatalog.Identity("provider", key), key, key, folder, title, author,
                discovered, modified);
    }
}
