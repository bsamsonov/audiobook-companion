package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** What the app asks of the text and of its times at the edges: the first and the last sentence, a block without words, a place not listened to. */
final class TextTimesTest {
    public static void main(String[] args) {
        step();
        inBlock();
        before();
        follows();
        System.out.println("TextTimesTest: ok");
    }

    private static void step() {
        Sentences s = Sentences.of(new Book("Book", null, "en", List.of(new Block(Block.PARAGRAPH, 0, "One. Two. Three.", new int[0])), List.of()));
        eq(1, s.step(0, 1));
        eq(1, s.step(2, -1));
        eq(2, s.step(1, 1));
        eq(-1, s.step(2, 1));
        eq(-1, s.step(0, -1));
        eq(0, s.step(-1, 1));   // before the first one
        eq(-1, s.step(-1, -1));
    }

    private static void inBlock() {
        SyncMap map = map(null);
        eq("[0, 1000]", text(map.timeInBlock(new Position(1, 0))));
        eq("[0, 2000]", text(map.timeInBlock(new Position(1, 5))));
        eq("[0, 2000]", text(map.timeInBlock(new Position(1, 6))));
        eq("null", text(map.timeInBlock(new Position(1, 7))));   // the next word is in another block
        eq("null", text(map.timeInBlock(new Position(2, 0))));
        eq("null", text(map.timeInBlock(new Position(3, 1))));   // after the last word
        eq("[0, 1000]", text(map(new int[]{0, 1, 2}).timeInBlock(new Position(1, 0))));   // whatever is known around it
    }

    private static void before() {
        eq("[-1, 0]", text(map(null).timeBefore(new Position(0, 0))));
        eq("null", text(map(new int[]{1}).timeBefore(new Position(0, 0))));   // nobody has listened to what comes before
        eq("[0, 2000]", text(map(null).timeBefore(new Position(2, 0))));
        eq("[0, 2000]", text(map(new int[]{1}).timeBefore(new Position(2, 0))));
        eq("null", text(map(new int[]{2}).timeBefore(new Position(2, 0))));   // not listened to between the two words
        eq("null", text(map(null).timeBefore(new Position(4, 0))));
    }

    private static void follows() {
        Listened<Listened.Stretch> sound = new Listened<>(List.of("a", "b"), new long[]{1, 1}) {
            @Override public String head() { return ""; }
            @Override public void write(OutputStream out) {}
            @Override public boolean read(InputStream in) { return false; }
        };
        Listened.Stretch first = new Listened.Stretch(0, 0), second = new Listened.Stretch(1, 0);
        first.to = 10_000;
        first.toEnd = true;
        second.to = 5000;
        sound.stretches.add(first);
        sound.stretches.add(second);
        long[] word = {0, 9000};
        eq(true, sound.follows(word, 0, 9000));
        eq(true, sound.follows(word, 1, 4999));   // on through the end of the file
        eq(false, sound.follows(word, 1, 5000));
        eq(false, sound.follows(word, 0, 8999));   // the word comes later
        eq(false, sound.follows(new long[]{1, 0}, 0, 9500));
        eq(false, sound.follows(null, 0, 0));
        first.toEnd = false;
        eq(false, sound.follows(word, 1, 0));
        second.toEnd = first.toEnd = true;
        eq(true, sound.follows(word, 1, 900_000));   // all has been listened to
    }

    /** Words at 1:0 and 1:6 in the first file, at 3:0 in the second. */
    private static SyncMap map(int[] breaks) {
        return new SyncMap("Book", List.of("a", "b"), new long[]{10_000, 10_000}, new int[]{0, 0, 1}, new long[]{1000, 2000, 500},
                new int[]{1, 1, 3}, new int[]{0, 6, 0}, 3, breaks);
    }

    private static String text(long[] time) { return Arrays.toString(time); }
}
