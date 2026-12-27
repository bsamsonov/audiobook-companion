package io.github.bsamsonov.listenreadfolder;

import java.util.Map;

/**
 * What the list says about the place of a book.
 *
 * @param percent  read of a book without audio, -1 if it has no place
 * @param progress the place in the audio; null if there is none to show
 */
public record BookState(Status status, boolean aloud, int percent, LibraryCatalog.Progress progress) {
    public enum Status { CURRENT, OPENED, NEW }

    public static BookState of(LibraryCatalog.Entry book, LibraryCatalog.Identity current, Map<String, ?> saved) {
        LibraryCatalog.Progress progress = LibraryCatalog.progress(saved, book.key());
        Status status = book.identity().equals(current) ? Status.CURRENT
                : progress.opened() != 0 || progress.saved() ? Status.OPENED : Status.NEW;
        if (book.kind() != LibraryCatalog.Kind.TEXT) return new BookState(status, false, -1, progress.saved() ? progress : null);
        AloudPlace place = AloudPlace.saved(saved, book.key());
        return new BookState(status, true, place == null ? -1 : place.percent(), null);
    }
}
