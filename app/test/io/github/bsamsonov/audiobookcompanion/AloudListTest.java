package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.BookList;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Books without audio in one list with the others: order, search and what each row says. */
final class AloudListTest {
    public static void main(String[] args) {
        var heard = audio("heard", "Dune", "Herbert", 10);
        var fresh = audio("fresh", "Kim", "Kipling", 20);
        var read = text("read", "Emma", "Austen", 5);
        var unread = text("unread", "Walden", "Thoreau", 30);
        var all = List.of(heard, fresh, read, unread);
        Map<String, Object> saved = new HashMap<>();
        saved.put("heard.opened", 100L);
        saved.put("heard.file", 2);
        saved.put("heard.ms", 61_000L);
        saved.put("read.opened", 200L);
        saved.put("read.place", new AloudPlace("0123456789abcdef:1", 3, 0, 25, 200, "some words").line());

        eq(List.of(unread, fresh, read, heard), LibraryCatalog.visible(all, null, "", saved, BookList.Sort.NEW));
        eq(List.of(read, heard, fresh, unread), LibraryCatalog.visible(all, null, "", saved, BookList.Sort.OPENED));
        eq(List.of(heard, read, fresh, unread), LibraryCatalog.visible(all, null, "", saved, BookList.Sort.TITLE));
        eq(List.of(read), LibraryCatalog.visible(all, null, "austen", saved, BookList.Sort.TITLE));
        eq(List.of(unread, heard), LibraryCatalog.visible(all, unread.identity(), "e", saved, BookList.Sort.TITLE).stream()
                .filter(b -> b == unread || b == heard).toList());

        eq(new BookState(BookState.Status.OPENED, true, 12, null), BookState.of(read, null, saved));
        eq(new BookState(BookState.Status.CURRENT, true, 12, null), BookState.of(read, read.identity(), saved));
        eq(new BookState(BookState.Status.NEW, true, -1, null), BookState.of(unread, null, saved));
        saved.put("unread.place", "damaged");
        eq(-1, BookState.of(unread, null, saved).percent());
        eq(new BookState(BookState.Status.OPENED, false, -1, new LibraryCatalog.Progress(2, 61_000, true, 100)),
                BookState.of(heard, null, saved));
        eq(new BookState(BookState.Status.NEW, false, -1, null), BookState.of(fresh, null, saved));
        System.out.println("AloudListTest: OK");
    }

    private static LibraryCatalog.Entry audio(String key, String title, String author, long discovered) {
        return new LibraryCatalog.Entry(new LibraryCatalog.Identity("provider", key), key, key, key, title, author, discovered, 1);
    }

    private static LibraryCatalog.Entry text(String key, String title, String author, long discovered) {
        return new LibraryCatalog.Entry(new LibraryCatalog.Identity("provider", key), key, key, key, title, author, discovered, 1,
                LibraryCatalog.Kind.TEXT, "parent");
    }
}
