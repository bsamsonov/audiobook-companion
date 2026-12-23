package io.github.bsamsonov.audiobookcompanion;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class ReadyMapTest {
    public static void main(String[] args) {
        List<String> audio = List.of("b.mp3", "a.mp3");
        ReadyMap map = new ReadyMap("book.sync.tsv", false), ordered = new ReadyMap("book.sync.tsv", true);
        eq(false, map.gone(List.of("a.mp3", "b.mp3", "book.epub", "book.sync.tsv"), audio, false));
        eq(true, map.gone(List.of("a.mp3", "b.mp3", "book.epub"), audio, false));
        eq(true, map.gone(List.of("a.mp3", "b.mp3", "other.sync.tsv"), audio, false));
        // The folder was not read as a whole
        eq(false, map.gone(List.of("a.mp3"), audio, false));
        eq(false, map.gone(List.of(), audio, false));
        // Without the map the files may play in another order: not while they play
        eq(true, map.gone(List.of("a.mp3", "b.mp3"), audio, true));
        eq(false, ordered.gone(List.of("a.mp3", "b.mp3"), audio, true));
        eq(true, ordered.gone(List.of("a.mp3", "b.mp3"), audio, false));
        System.out.println("ReadyMapTest: OK");
    }
}
