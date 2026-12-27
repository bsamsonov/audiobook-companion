package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadheard.SyncMap;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class EmptySentencesTest {
    public static void main(String[] args) {
        LiveMap live = new LiveMap(new BookWords(List.of("One word")), "Book", List.of("a.mp3"), new long[]{10});
        SyncMap map = live.snapshot();
        Sentences empty = Sentences.of(new Book("", "", "en", List.of(), List.of()));
        Sentences text = Sentences.of(new Book("", "", "en",
                List.of(new Block(Block.PARAGRAPH, 0, "One word.", new int[0])), List.of()));
        eq(0, empty.size());
        eq(false, Sentences.canSeek(map, empty));
        eq(false, Sentences.canSeek(map, null));
        eq(false, Sentences.canSeek(null, text));
        eq(true, Sentences.canSeek(map, text));
        System.out.println("EmptySentencesTest: OK");
    }
}
