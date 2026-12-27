package io.github.bsamsonov.listenreadfolder;

import java.util.List;
import java.util.stream.Collectors;

/** Which kinds of books the list shows. One of them is always shown. */
public record LibraryFilter(boolean audio, boolean text) {
    static final LibraryFilter ALL = new LibraryFilter(true, true);

    public LibraryFilter {
        if (!audio && !text) throw new IllegalArgumentException("nothing is shown");
    }

    /** @param aloud without reading aloud there is nothing to choose, whatever was saved */
    public static LibraryFilter of(boolean aloud, String saved) {
        if (!aloud || saved == null) return ALL;
        return switch (saved) {
            case "AUDIO" -> new LibraryFilter(true, false);
            case "TEXT" -> new LibraryFilter(false, true);
            default -> ALL;
        };
    }

    public String saved() { return all() ? "ALL" : audio ? "AUDIO" : "TEXT"; }

    public boolean all() { return audio && text; }

    public boolean shows(LibraryCatalog.Kind kind) { return kind == LibraryCatalog.Kind.TEXT ? text : audio; }

    /** The same filter when it was the last kind shown. */
    public LibraryFilter toggled(LibraryCatalog.Kind kind) {
        boolean ofText = kind == LibraryCatalog.Kind.TEXT, a = ofText == audio, t = ofText != text;
        return a || t ? new LibraryFilter(a, t) : this;
    }

    public List<LibraryCatalog.Entry> of(List<LibraryCatalog.Entry> books) {
        return all() ? books : books.stream().filter(b -> shows(b.kind())).collect(Collectors.toList());
    }
}
