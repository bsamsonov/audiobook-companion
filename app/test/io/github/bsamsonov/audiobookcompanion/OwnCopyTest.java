package io.github.bsamsonov.audiobookcompanion;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** What the checks of the folder see while our copy of the added text is made, and after that. */
final class OwnCopyTest {
    private static final List<String> AUDIO = List.of("1.mp3");
    private static final FolderCopy.Document SOUND = new FolderCopy.Document("a", "1.mp3", "audio/mpeg", 1, 10),
            COPY = new FolderCopy.Document("c", "book.fb2", null, 5000, 100),
            STRANGER = new FolderCopy.Document("s", "mine.epub", null, 7, 7);
    private static final List<FolderCopy.Document> BEFORE = List.of(SOUND), AFTER = List.of(SOUND, COPY);

    /** As the screen asks: whether the book is to be read again. */
    private static boolean listed(OwnCopy own, BookDocuments.Document opened, List<FolderCopy.Document> files) {
        return listed(own, opened, files, System.nanoTime());
    }

    private static boolean listed(OwnCopy own, BookDocuments.Document opened, List<FolderCopy.Document> files, long asked) {
        OwnCopy.View view = own.listed(opened, files, asked);
        return TextChange.changed(view.opened(), view.files(), AUDIO);
    }

    /** As the maps and the place ask. */
    private static boolean changed(OwnCopy own, BookDocuments.Document opened, List<FolderCopy.Document> files) {
        OwnCopy.View view = own.check(opened, files);
        return TextChange.changed(view.opened(), view.files(), AUDIO);
    }

    /** The text file and what is known of our copy are told and asked together: background threads never see half of a change. */
    private static void oneValue() {
        long early = System.nanoTime() - 1;
        OwnCopy own = new OwnCopy(null);
        eq(null, own.text());
        own.copying();
        own.own(COPY);
        eq(COPY.file(), own.text());
        eq(COPY.file(), own.check(AFTER).opened());
        eq(List.of(SOUND, COPY), own.check(List.of(SOUND, COPY, STRANGER)).files());
        // A list from before the copy is no deletion
        OwnCopy.View view = own.listed(BEFORE, early);
        eq(false, TextChange.changed(view.opened(), view.files(), AUDIO));
        // The book read again may only tell the file in another way, see TextChange.settled
        BookDocuments.Document dateless = new BookDocuments.Document("c", "book.fb2", null, 0, 100);
        own.text(dateless);
        eq(dateless, own.check(AFTER).opened());
        eq(AFTER, own.check(List.of(SOUND, COPY)).files());
        own.own(null);
        eq(null, own.text());
        eq(AFTER, own.check(AFTER).files());
        eq(null, own.check(AFTER).opened());
    }

    /** The copy is deleted before any list has shown it: a list asked for after it was made tells so. */
    private static void deletedUnseen() {
        OwnCopy own = new OwnCopy(null);
        own.copying();
        long early = System.nanoTime() - 1;
        own.own(COPY);
        OwnCopy.View view = own.listed(BEFORE, early);
        eq(false, TextChange.changed(view.opened(), view.files(), AUDIO));
        view = own.listed(BEFORE, System.nanoTime());
        eq(true, TextChange.changed(view.opened(), view.files(), AUDIO));
        // The reader has put another text there instead
        own.own(COPY);
        view = own.listed(List.of(SOUND, STRANGER), System.nanoTime());
        eq(true, TextChange.changed(view.opened(), view.files(), AUDIO));
    }

    public static void main(String[] args) {
        deletedUnseen();
        // Before the copy the list is as it is
        OwnCopy own = new OwnCopy();
        eq(false, listed(own, null, BEFORE));
        eq(true, listed(own, null, AFTER));

        // While it is made no text counts, ours or another
        own.copying();
        for (var files : List.of(BEFORE, AFTER, List.of(SOUND, STRANGER), List.of(SOUND, COPY, STRANGER))) {
            eq(false, listed(own, null, files));
            eq(false, changed(own, null, files));
        }

        // Made. A list taken before the rename comes late: no deletion, and the maps are not told the same
        long early = System.nanoTime() - 1;
        own.have(true);
        eq(false, listed(own, COPY.file(), BEFORE, early));
        eq(false, listed(own, COPY.file(), List.of(SOUND, STRANGER), early));
        eq(true, changed(own, COPY.file(), BEFORE));
        // The end of another attempt takes nothing away
        own.ended();
        // Seen; another text beside it is nothing
        eq(false, listed(own, COPY.file(), AFTER));
        eq(false, listed(own, COPY.file(), List.of(SOUND, COPY, STRANGER)));
        eq(false, changed(own, COPY.file(), List.of(SOUND, COPY, STRANGER)));
        // Also after that an earlier list may come late; in a later one its absence is a deletion
        eq(false, listed(own, COPY.file(), BEFORE, early));
        eq(true, listed(own, COPY.file(), BEFORE));
        eq(true, listed(own, COPY.file(), List.of(SOUND, STRANGER)));

        // The copy has failed: the text of the reader that is there is seen
        own = new OwnCopy();
        own.copying();
        own.ended();
        eq(true, listed(own, null, List.of(SOUND, STRANGER)));

        // Taken away
        own.have(true);
        own.have(false);
        eq(true, listed(own, null, AFTER));
        oneValue();
        System.out.println("OwnCopyTest: OK");
    }
}
