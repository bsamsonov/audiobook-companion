package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderInsides;

import java.util.List;

import static io.github.bsamsonov.listenreadfolder.BookFiles.FolderKind.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FolderKindTest {
    private static BookDocuments.Document doc(String name, String mime) {
        return new BookDocuments.Document(name, name, mime, 0, 10);
    }

    public static void main(String[] args) {
        var audio = doc("voice.mp3", "application/octet-stream");
        var text = doc("book.epub", "application/epub+zip");
        var playlist = doc("play.m3u", "audio/mpegurl");
        var child = doc("book", "vnd.android.document/directory");
        var empty = doc("other", "vnd.android.document/directory");
        eq(BOOK, FolderInsides.folderKind(List.of(text, child, audio), d -> {
            throw new AssertionError("A book takes precedence over its subfolders");
        }));
        eq(LIBRARY, FolderInsides.folderKind(List.of(text, playlist, empty, child),
                d -> d.equals(child) ? List.of(audio) : List.of(text)));
        eq(EMPTY, FolderInsides.folderKind(List.of(), d -> List.of()));
        eq(EMPTY, FolderInsides.folderKind(List.of(text, playlist), d -> List.of(audio)));
        eq(EMPTY, FolderInsides.folderKind(List.of(child), d -> List.of(text, empty)));
        System.out.println("FolderKindTest: OK");
    }
}
