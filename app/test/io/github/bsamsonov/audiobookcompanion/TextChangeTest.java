package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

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

    private static void again(boolean expected, boolean playing, ReadyMap ready, BookDocuments.Document opened, List<FolderCopy.Document> files) {
        eq(expected, TextChange.readAgain(ready, playing, opened, files, AUDIO));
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

        // A provider with a new date in every list: the book is read again once, not for ever, also if the size is not told
        for (long size : new long[]{100, -1}) {
            BookDocuments.Document opened = file("book.epub", size, 5000), again = file("book.epub", size, 6000);
            BookDocuments.Document settled = TextChange.settled(opened, again, true);
            changed(false, settled, folder(file("book.epub", size, 7000)));
            changed(true, settled, folder(file("new.epub", size, 7000)));
            changed(true, settled, folder());
            if (size > 0) changed(true, settled, folder(file("book.epub", 101, 7000)));
            // Read again for another reason: the date is still not looked at
            changed(false, TextChange.settled(settled, again, true), folder(file("book.epub", size, 7000)));
            // Another text with the same name and size: its date is looked at, or the next one would not be noticed
            eq(again, TextChange.settled(opened, again, false));
            eq(again, TextChange.settled(settled, again, false));
        }
        BookDocuments.Document again = file("book.epub", 100, 6000);
        eq(again, TextChange.settled(null, again, true));
        eq(null, TextChange.settled(BOOK, null, true));
        eq(BOOK, TextChange.settled(BOOK, BOOK, true));
        eq(file("new.epub", 100, 6000), TextChange.settled(BOOK, file("new.epub", 100, 6000), true));

        eq(true, TextChange.print(book("a", "b")) == TextChange.print(book("a", "b")));
        eq(false, TextChange.print(book("a", "b")) == TextChange.print(book("b", "a")));
        eq(0L, TextChange.print(null));

        // While the voice plays, not if the order of the audio may be another one then: that of a map in the folder
        BookDocuments.Document sync = file("book.sync.tsv", 1, 1);
        ReadyMap same = new ReadyMap(sync.name(), false), own = new ReadyMap(sync.name(), true);
        again(true, true, null, null, folder(BOOK));
        again(false, true, null, null, folder(BOOK, sync));   // its order is not known: without a text it was not read
        again(true, false, null, null, folder(BOOK, sync));
        again(false, false, null, null, folder(sync));
        again(true, true, same, BOOK, folder(sync));
        again(false, true, own, BOOK, folder(sync));
        again(true, false, own, BOOK, folder(sync));
        again(true, true, same, BOOK, folder(BOOK));
        again(false, true, own, BOOK, folder(BOOK));
        again(false, false, own, BOOK, folder(BOOK, sync));

        // Another map has come beside the one in use, or in its place
        BookDocuments.Document newer = file("newer.sync.tsv", 1, 1);
        again(false, true, same, BOOK, folder(BOOK, newer));
        again(true, false, same, BOOK, folder(BOOK, newer));
        again(false, true, same, BOOK, folder(file("book.epub", 101, 6000), sync, newer));
        again(true, true, same, BOOK, folder(file("book.epub", 101, 6000), sync));

        // The top of a new text is not named as the chapter of a voice that is far in the book
        eq(7, Chapters.named(7, true, 1, 0, 0));
        eq(-1, Chapters.named(-1, true, 1, 0, 0));
        eq(-1, Chapters.named(-1, true, 0, 60_001, 0));
        eq(0, Chapters.named(-1, true, 0, 60_000, 0));
        eq(4, Chapters.named(-1, false, 1, 0, 4));

        heard();
        System.out.println("TextChangeTest: OK");
    }

    private static Book book(String... texts) {
        List<Block> blocks = new ArrayList<>();
        for (String text : texts) blocks.add(new Block(Block.PARAGRAPH, 0, text, null));
        return new Book("", "", "en", blocks, List.of());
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

        // Only the words added to the map tell whether they belong to the text, not those it has already
        LiveMap known = TextChange.withHeard(map(TEXT), heard(TEXT, 100), map(TEXT));
        for (int strange : new int[]{250, 300}) {
            String wrong = TEXT.substring(0, TEXT.indexOf(TEXT.split(" ")[100])) + OTHER;
            eq(known, TextChange.withHeard(known, heard(wrong, 100 + strange), map(TEXT)));
        }
        // A long foreword, not in the book, is in the map as listened to; what comes after it is all of the book
        LiveMap foreword = map(TEXT);
        foreword.update(foreword.begin(0, 0), foreword.run(0, 0), 1500 * 300L, false);
        HeardText all1750 = heard(text("other", 1500) + TEXT, 1750);
        eq(250, TextChange.withHeard(foreword, all1750, map(TEXT)).snapshot().size());
        // The last word is put a little later than the end of what was listened to
        HeardText late = new HeardText("Book", AUDIO, new long[]{10, 10});
        List<HeardText.Word> words = new ArrayList<>();
        String[] first = TEXT.split(" ");
        for (int i = 0; i < 100; i++) words.add(new HeardText.Word("", first[i], "", i * 300L + (i == 99 ? 400 : 0), i * 300L + 500, i * 300L + 500));
        late.add(late.begin(0, 0), words, 100 * 300L, false);
        eq(100, TextChange.withHeard(map(TEXT), late, map(TEXT)).snapshot().size());
    }
}
