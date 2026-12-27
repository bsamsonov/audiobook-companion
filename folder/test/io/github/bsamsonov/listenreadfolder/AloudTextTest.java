package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.util.ArrayList;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class AloudTextTest {
    static Book book(String lang, String... texts) {
        List<Block> blocks = new ArrayList<>();
        for (String text : texts) blocks.add(new Block(text.isEmpty() ? Block.EMPTY : Block.PARAGRAPH, 0, text, null));
        return new Book("Title", "", lang, blocks, List.of());
    }

    public static void main(String[] args) {
        AloudText text = new AloudText(book("en", "", "One two.", "", "", "Three.", ""));
        eq("One two.\nThree.\n", text.text);
        eq(2, text.paragraphs().size());
        eq("Three.", text.text.substring(text.paragraphs().get(1)[0], text.paragraphs().get(1)[1]));

        // There and back for every place that has a letter
        for (int block : new int[]{1, 4}) {
            for (int offset = 0; offset < 6; offset++) {
                Position p = new Position(block, offset);
                eq(p, text.position(text.place(p)));
            }
        }
        eq(9, text.place(new Position(4, 0)));
        eq(9, text.place(new Position(2, 0)));             // an empty block: the next text
        eq(new Position(4, 0), text.position(9));
        eq(new Position(1, 8), text.position(8));          // the line break belongs to the block before it
        // Outside of the text
        eq(8, text.place(new Position(1, 100)));
        eq(16, text.place(new Position(100, 0)));
        eq(0, text.place(new Position(-1, 0)));
        eq(new Position(1, 0), text.position(-5));
        eq(new Position(4, 6), text.position(1000));

        AloudText none = new AloudText(book("en", "", ""));
        eq("", none.text);
        eq(0, none.paragraphs().size());
        eq(null, none.position(0));
        eq(0, none.place(new Position(1, 0)));
        eq(0, new AloudText(book("en")).place(new Position(0, 0)));

        String english = "The door of the house was open and the man went to the garden.";
        eq(true, AloudText.english(book("en", english)));
        eq(true, AloudText.english(book("ru", english)));
        eq(false, AloudText.english(book("en", "La porte de la maison était ouverte et l'homme alla au jardin.")));
        eq(false, AloudText.english(book("en", "Дверь дома была открыта.")));
        eq(false, AloudText.english(book("en", "")));
        System.out.println("AloudTextTest: OK");
    }
}
