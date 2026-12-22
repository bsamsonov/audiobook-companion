package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class SyncHeaderTest {
    private static final Book BOOK = new Book("Book", "", "en", List.of(
            new Block(Block.PARAGRAPH, 0, "Don't I’m ½ Ⅻ слово_2", new int[0]),
            new Block(Block.PARAGRAPH, 0, "e\u0301 😀 𐐀", new int[0])), List.of());

    private static SyncMap read(String header) throws IOException {
        return SyncMap.read(new ByteArrayInputStream((header + "0\t0\t0\t0\n")
                .getBytes(StandardCharsets.UTF_8)), BOOK);
    }

    private static void refused(String header, boolean version) throws IOException {
        try {
            read(header);
            throw new AssertionError("Header accepted: " + header);
        } catch (SyncMap.HeaderException expected) {
            eq(version, expected.version);
        }
    }

    public static void main(String[] args) throws IOException {
        eq(7L, SyncMap.wordCount(BOOK));
        eq(1, read("#sync\t1\n#book\tBook\t7\n").size());
        eq(1, read("#sync 1\n#book\tBook\t7\n").size());
        eq(1, read("#book\tBook\n").size());
        eq(1, read("").size());
        refused("#sync\t2\n#book\tBook\t7\n", true);
        refused("#sync 2\n", true);
        refused("#sync\n", true);
        refused("#sync\t1\n#book\tBook\t8\n", false);
        refused("#sync\t1\n#book\tBook\t\n", false);
        System.out.println("SyncHeaderTest: OK");
    }
}
