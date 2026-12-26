package io.github.bsamsonov.audiobookcompanion;

import java.util.List;

import static io.github.bsamsonov.audiobookcompanion.LibraryCatalog.Kind.AUDIO;
import static io.github.bsamsonov.audiobookcompanion.LibraryCatalog.Kind.TEXT;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Which kinds of books the list shows. */
final class LibraryFilterTest {
    public static void main(String[] args) {
        LibraryFilter all = LibraryFilter.ALL, audio = new LibraryFilter(true, false), text = new LibraryFilter(false, true);
        eq(text, all.toggled(AUDIO));
        eq(audio, all.toggled(TEXT));
        eq(all, text.toggled(AUDIO));
        eq(all, audio.toggled(TEXT));
        eq(true, text.toggled(TEXT) == text);   // the last one stays
        eq(true, audio.toggled(AUDIO) == audio);

        for (LibraryFilter f : List.of(all, audio, text)) eq(f, LibraryFilter.of(true, f.saved()));
        eq(all, LibraryFilter.of(true, null));
        eq(all, LibraryFilter.of(true, "damaged"));
        eq(all, LibraryFilter.of(false, "TEXT"));   // reading aloud is off: the audiobooks must not be hidden

        var dune = book("dune", AUDIO);
        var emma = book("emma", TEXT);
        eq(List.of(dune, emma), all.of(List.of(dune, emma)));
        eq(List.of(dune), audio.of(List.of(dune, emma)));
        eq(List.of(emma), text.of(List.of(dune, emma)));
        eq(List.of(), text.of(List.of(dune)));
        System.out.println("LibraryFilterTest: OK");
    }

    private static LibraryCatalog.Entry book(String key, LibraryCatalog.Kind kind) {
        return new LibraryCatalog.Entry(new LibraryCatalog.Identity("provider", key), key, key, key, key, "", 1, 1, kind, kind == TEXT ? "parent" : null);
    }
}
