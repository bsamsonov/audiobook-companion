package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The text of a book as one string for the voice, and the way between a place in it and a {@link Position} on the screen. */
public final class AloudText {
    /** The texts of the blocks, a line break after each. */
    public final String text;
    private final int[] starts, ends;

    public AloudText(Book book) {
        StringBuilder all = new StringBuilder();
        int n = book.blocks.size();
        starts = new int[n];
        ends = new int[n];
        for (int i = 0; i < n; i++) {
            Block block = book.blocks.get(i);
            starts[i] = all.length();
            if (block.kind != Block.EMPTY && !block.text.isEmpty()) all.append(block.text);
            ends[i] = all.length();
            if (ends[i] > starts[i]) all.append('\n');
        }
        text = all.toString();
    }

    /** {start, end} of every block with a text, in order: a sentence of the voice never goes over two of them. */
    public List<int[]> paragraphs() {
        List<int[]> paragraphs = new ArrayList<>();
        for (int i = 0; i < starts.length; i++) if (ends[i] > starts[i]) paragraphs.add(new int[]{starts[i], ends[i]});
        return paragraphs;
    }

    /** Where the position is in {@link #text}; one of another edition of the book goes to the nearest place there is. */
    public int place(Position p) {
        if (starts.length == 0 || p.block < 0) return 0;
        if (p.block >= starts.length) return text.length();
        return Math.min(ends[p.block], starts[p.block] + Math.max(0, p.offset));
    }

    /** The block of a place always has a text; null when the book has none. */
    public Position position(int place) {
        if (text.isEmpty()) return null;
        int at = Math.max(0, Math.min(text.length() - 1, place));
        int i = Arrays.binarySearch(starts, at);
        if (i < 0) i = -i - 2;
        while (ends[i] == starts[i]) i++;   // the blocks without a text start where the next one does, and any of them may be found
        return new Position(i, Math.min(at, ends[i]) - starts[i]);
    }

    /** Whether the voice can read it. Only the words tell: some files name a wrong language, and those that name none pass for English. */
    static boolean english(Book book) { return BookWords.english(texts(book)); }

    /** The same by the beginning of the book; null if all of it is to be read. */
    static Boolean surelyEnglish(Book beginning) { return BookWords.surelyEnglish(texts(beginning)); }

    private static List<String> texts(Book book) {
        List<String> texts = new ArrayList<>();
        for (Block block : book.blocks) texts.add(block.kind == Block.EMPTY ? null : block.text);
        return texts;
    }
}
