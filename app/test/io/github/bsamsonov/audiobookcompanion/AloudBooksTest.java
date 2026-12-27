package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.AloudBooks;

import java.util.ArrayList;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class AloudBooksTest {
    private static BookDocuments.Document file(String name, long size) { return new BookDocuments.Document("id/" + name, name, "application/octet-stream", 1, size); }

    private static List<String> books(boolean library, String... names) {
        List<BookDocuments.Document> files = new ArrayList<>();
        for (String name : names) files.add(file(name, 5));
        return AloudBooks.of(files, library).stream().map(BookDocuments.Document::name).toList();
    }

    public static void main(String[] args) {
        eq(List.of("Emma.epub", "Kim.fb2"), books(true, "Emma.epub", "notes.txt", "Kim.fb2", "cover.jpg", "Emma.place.tsv", "readalong.place.tsv"));
        // The text of the audio beside it is not a book of its own; in the folder of books itself it is
        eq(List.of(), books(false, "Emma.epub", "01.mp3"));
        eq(List.of("Emma.epub"), books(true, "Emma.epub", "01.mp3"));
        eq(List.of("Emma.epub"), books(false, "Emma.epub"));
        // One book in several formats, and two books
        eq(List.of("Emma.epub"), books(false, "Emma.fb2.zip", "emma.fb2".toUpperCase(), "Emma.epub"));
        eq(List.of("Emma.epub"), books(false, "Emma.epub", "EMMA.epub"));
        eq(List.of("Emma.fb2", "Emma 2.fb2"), books(false, "Emma.fb2", "Emma 2.fb2"));
        // Still being copied; an unknown size is not an empty file
        eq(0, AloudBooks.of(List.of(file("Emma.epub", 0)), true).size());
        eq(1, AloudBooks.of(List.of(file("Emma.epub", -1)), true).size());
        System.out.println("AloudBooksTest: OK");
    }
}
