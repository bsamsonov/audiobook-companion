package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The text file of an open book is added to its folder, deleted or replaced; what is heard before goes over to the new text. */
final class TextChangeTest {
    private static final List<String> AUDIO = List.of("1.mp3", "2.mp3");
    private static final BookDocuments.Document BOOK = file("book.epub", 100, 5000);

    private static BookDocuments.Document file(String name, long size, long modified) {
        return new BookDocuments.Document("id " + name, name, "application/octet-stream", modified, size);
    }

    private static List<FolderCopy.Document> folder(BookDocuments.Document... files) {
        List<FolderCopy.Document> all = new ArrayList<>();
        for (String name : AUDIO) all.add(new FolderCopy.Document(name, name, "audio/mpeg", 1, 10));
        for (var f : files) all.add(new FolderCopy.Document(f.id(), f.name(), f.mime(), f.modified(), f.size()));
        return all;
    }

    private static void changed(boolean expected, BookDocuments.Document opened, List<FolderCopy.Document> files) {
        eq(expected, TextChange.changed(opened, files, AUDIO));
    }

    public static void main(String[] args) throws Exception {
        changed(false, BOOK, folder(BOOK));
        changed(false, null, folder());
        changed(false, null, folder(file("cover.jpg", 1, 1), file("readalong.map.tsv", 1, 1), file("book.sync.tsv", 1, 1)));
        changed(true, null, folder(BOOK));
        changed(true, BOOK, folder());
        changed(true, BOOK, folder(file("book.epub", 101, 5000)));
        changed(true, BOOK, folder(file("book.epub", 100, 6000)));
        changed(true, BOOK, folder(file("other.epub", 100, 5000)));
        // A folder named as a book is not a text
        changed(false, null, folder(new BookDocuments.Document("d", "book.epub", android.provider.DocumentsContract.Document.MIME_TYPE_DIR, 1, 0)));

        // What the provider does not tell is not a change
        changed(false, BOOK, folder(file("book.epub", -1, 0)));
        changed(false, file("book.epub", -1, 0), folder(BOOK));
        changed(true, BOOK, folder(file("book.epub", -1, 6000)));
        changed(true, BOOK, folder(file("book.epub", 101, 0)));

        // A second text beside it, in whatever order they are listed, unless it is to be taken before this one
        changed(false, BOOK, folder(file("another.epub", 7, 7), BOOK));
        changed(false, BOOK, folder(BOOK, file("book.fb2", 7, 7)));
        changed(true, file("book.fb2", 100, 5000), folder(file("book.fb2", 100, 5000), BOOK));

        // Not all the audio is there: the folder is still being filled, or was not read as a whole
        List<FolderCopy.Document> part = folder(), more = folder(BOOK);
        part.remove(0);
        more.remove(1);
        changed(false, BOOK, part);
        changed(false, null, more);
        changed(false, BOOK, List.of());

        // A provider with a new date in every list: the book is read again once, not for ever
        BookDocuments.Document again = file("book.epub", 100, 6000), settled = TextChange.settled(BOOK, again);
        changed(false, settled, folder(file("book.epub", 100, 7000)));
        changed(true, settled, folder(file("book.epub", 101, 7000)));
        changed(true, settled, folder());
        eq(again, TextChange.settled(null, again));
        eq(null, TextChange.settled(BOOK, null));
        eq(BOOK, TextChange.settled(BOOK, BOOK));
        for (var other : List.of(file("book.epub", 101, 6000), file("new.epub", 100, 6000), file("book.epub", -1, 6000))) {
            eq(other, TextChange.settled(BOOK, other));
        }

        // The top of a new text is not named as the chapter of a voice that is far in the book
        eq(7, Chapters.named(7, true, 1, 0, 0));
        eq(-1, Chapters.named(-1, true, 1, 0, 0));
        eq(-1, Chapters.named(-1, true, 0, 60_001, 0));
        eq(0, Chapters.named(-1, true, 0, 60_000, 0));
        eq(4, Chapters.named(-1, false, 1, 0, 4));

        heard();
        System.out.println("TextChangeTest: OK");
    }

    static final String TEXT = text("word", 400), OTHER = text("other", 400);

    private static String text(String word, int count) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) text.append(word).append((char) ('a' + i / 26 % 26)).append((char) ('a' + i % 26)).append(i / 676).append(' ');
        return text.toString();
    }

    static LiveMap map(String text) { return new LiveMap(new BookWords(List.of(text)), "Book", AUDIO, new long[]{10, 10}); }

    static HeardText heard(String text, int count) {
        HeardText heard = new HeardText("Book", AUDIO, new long[]{10, 10});
        List<HeardText.Word> words = new ArrayList<>();
        String[] all = text.split(" ");
        for (int i = 0; i < count; i++) words.add(new HeardText.Word("", all[i], "", i * 300L, i * 300L + 200, i * 300L + 200));
        if (count > 0) heard.add(heard.begin(0, 0), words, count * 300L, false);
        return heard;
    }

    private static void heard() throws Exception {
        // The words heard before the text came give it a map at once
        LiveMap empty = map(TEXT), made = TextChange.withHeard(empty, heard(TEXT, 350), map(TEXT));
        eq(350, made.snapshot().size());
        eq(350 * 300L, made.covered());
        // The map that is there stays if it knows as much
        eq(made, TextChange.withHeard(made, heard(TEXT, 350), map(TEXT)));
        eq(made, TextChange.withHeard(made, heard(TEXT, 100), map(TEXT)));
        LiveMap shorter = TextChange.withHeard(map(TEXT), heard(TEXT, 100), map(TEXT));
        eq(350, TextChange.withHeard(shorter, heard(TEXT, 350), map(TEXT)).snapshot().size());
        // Nothing heard, or another book is read aloud
        eq(empty, TextChange.withHeard(empty, heard(TEXT, 0), map(TEXT)));
        eq(empty, TextChange.withHeard(empty, heard(OTHER, 350), map(TEXT)));
        eq(empty, TextChange.withHeard(empty, heard(OTHER, 100), map(TEXT)));
        // Another book again, with a quotation from this one: 30 words of 380 are not enough, 80 of 380 are
        String all = OTHER.substring(0, OTHER.indexOf(OTHER.split(" ")[350])), some = OTHER.substring(0, OTHER.indexOf(OTHER.split(" ")[300]));
        eq(empty, TextChange.withHeard(empty, heard(all + TEXT, 380), map(TEXT)));
        eq(80, TextChange.withHeard(empty, heard(some + TEXT, 380), map(TEXT)).snapshot().size());
    }
}
