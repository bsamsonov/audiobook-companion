package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.AloudBooks;

import java.util.List;

import static io.github.bsamsonov.listenreadfolder.BookFiles.FolderKind.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Which folders are a library once books without audio count, and which of their files are such books. */
final class AloudFolderTest {
    private static final BookDocuments.Document AUDIO = doc("voice.mp3", "audio/mpeg"), BOOK_TEXT = doc("Emma.epub", "application/epub+zip"),
            FOLDER = doc("Emma", "vnd.android.document/directory"), NOTES = doc("notes.txt", "text/plain");

    private static BookDocuments.Document doc(String name, String mime) { return new BookDocuments.Document(name, name, mime, 0, 10); }

    private static BookDocuments.FolderKind kind(boolean texts, List<BookDocuments.Document> files, List<BookDocuments.Document> inside) {
        return BookDocuments.folderKind(files, d -> inside, texts);
    }

    public static void main(String[] args) {
        eq(LIBRARY, kind(true, List.of(BOOK_TEXT), List.of()));
        eq(EMPTY, kind(false, List.of(BOOK_TEXT), List.of()));
        eq(LIBRARY, kind(true, List.of(FOLDER), List.of(BOOK_TEXT)));
        eq(EMPTY, kind(false, List.of(FOLDER), List.of(BOOK_TEXT)));
        eq(BOOK, kind(true, List.of(AUDIO, BOOK_TEXT), List.of()));
        eq(EMPTY, kind(true, List.of(NOTES, FOLDER), List.of(NOTES)));
        // A folder with audio still being copied has no book yet, with or without its text
        var copied = new BookDocuments.Document("a", "a.mp3", "audio/mpeg", 0, 0);
        eq(List.of(), AloudBooks.of(List.of(copied, BOOK_TEXT), false));
        // The files of the library itself: its folders and the audio beside them do not hide a book
        eq(List.of(BOOK_TEXT), AloudBooks.of(List.of(FOLDER, AUDIO, BOOK_TEXT, NOTES), true));
        eq(List.of(), AloudBooks.of(List.of(AUDIO, BOOK_TEXT), false));
        eq(List.of(BOOK_TEXT), AloudBooks.of(List.of(NOTES, BOOK_TEXT), false));
        System.out.println("AloudFolderTest: OK");
    }
}
