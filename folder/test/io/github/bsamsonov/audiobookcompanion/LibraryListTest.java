package io.github.bsamsonov.audiobookcompanion;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The list of the books is not empty while the folder is read, and its rows change once. */
final class LibraryListTest {
    private static final LibraryCatalog.Entry EMMA = book("Emma"), HOLMES = book("Holmes"), DRACULA = book("Dracula");

    public static void main(String[] args) {
        LibraryList list = new LibraryList();
        eq(List.of(), list.books());
        eq(false, list.reading());

        // The first visit: the known books, then all of them
        list.start("Books", false);
        shown(list, "", List.of(), true, true);
        eq(true, list.part("My books", List.of(EMMA)));
        shown(list, "My books", List.of(EMMA), true, true);
        list.done("My books", List.of(EMMA, HOLMES), false);
        shown(list, "My books", List.of(EMMA, HOLMES), false, false);
        eq(false, list.part("My books", List.of(EMMA)));   // came too late
        shown(list, "My books", List.of(EMMA, HOLMES), false, false);

        // The next one begins with them, says nothing, and is not shortened to the known ones
        list.start("Books", false);
        shown(list, "My books", List.of(EMMA, HOLMES), true, false);
        eq(false, list.part("My books", List.of(EMMA)));
        shown(list, "My books", List.of(EMMA, HOLMES), true, false);
        list.done("Books again", List.of(EMMA, DRACULA), false);
        shown(list, "Books again", List.of(EMMA, DRACULA), false, false);

        // Asked for: the same books, but the reader sees that they are read
        list.start("Books", true);
        shown(list, "Books again", List.of(EMMA, DRACULA), true, true);
        list.done("Books again", List.of(EMMA), false);
        list.start("Books", false);
        eq(false, list.saysReading());

        // Another folder
        list.start("Other", false);
        shown(list, "", List.of(), true, true);
        eq(true, list.part("Other books", List.of(DRACULA)));

        // Closed before it was whole: the next visit has what there was, and takes a better part
        list.start("Other", false);
        shown(list, "Other books", List.of(DRACULA), true, true);
        eq(true, list.part("Other books", List.of(DRACULA, EMMA)));
        shown(list, "Other books", List.of(DRACULA, EMMA), true, true);
        list.done("Other books", List.of(DRACULA, EMMA), false);

        // The folder has not answered: the open book is shown, and is not taken for its books later
        list.start("Other", false);
        list.done("Other books", List.of(HOLMES), true);
        shown(list, "", List.of(HOLMES), false, false);
        list.start("Other", false);
        shown(list, "", List.of(), true, true);

        // No folder: the list is the open book, which may be another one the next time
        list.start("", false);
        list.done("", List.of(HOLMES), false);
        shown(list, "", List.of(HOLMES), false, false);
        list.start("", false);
        shown(list, "", List.of(), true, true);

        // After a restart the list on the disk is as good as one of this run
        list = new LibraryList();
        eq(false, list.wantsKept());
        KeptList kept = new KeptList("My books", true, List.of(EMMA, HOLMES));
        eq(false, list.kept(kept));
        list.start("Books", false);
        eq(true, list.wantsKept());
        eq(true, list.kept(kept));
        shown(list, "My books", List.of(EMMA, HOLMES), true, false);
        eq(false, list.wantsKept());
        eq(false, list.part("My books", List.of(EMMA)));
        list.done("My books", List.of(EMMA), false);
        shown(list, "My books", List.of(EMMA), false, false);
        list.start("Books", false);
        eq(false, list.kept(kept));   // the list of this run is newer
        shown(list, "My books", List.of(EMMA), true, false);
        // The reader asks, and is told of the reading
        list.start("Other", true);
        eq(true, list.kept(kept));
        shown(list, "My books", List.of(EMMA, HOLMES), true, true);
        // A book was chosen before the list was whole: it is shown, and a better one takes its place
        list.start("Part", false);
        eq(true, list.kept(new KeptList("My books", false, List.of(EMMA))));
        shown(list, "My books", List.of(EMMA), true, true);
        eq(true, list.part("My books", List.of(EMMA, DRACULA)));
        shown(list, "My books", List.of(EMMA, DRACULA), true, true);
        // Too late, or nothing to keep it for
        list.start("Third", false);
        list.part("Third", List.of(DRACULA));
        eq(false, list.kept(kept));
        list.start("", false);
        eq(false, list.kept(kept));
        shown(list, "", List.of(), true, true);
        System.out.println("LibraryListTest: OK");
    }

    private static void shown(LibraryList list, String name, List<LibraryCatalog.Entry> books, boolean reading, boolean says) {
        eq(name, list.name());
        eq(books, list.books());
        eq(reading, list.reading());
        eq(says, list.saysReading());
    }

    private static LibraryCatalog.Entry book(String title) {
        return new LibraryCatalog.Entry(new LibraryCatalog.Identity("a", title), title, title, title, title, "", 0, 0);
    }
}
