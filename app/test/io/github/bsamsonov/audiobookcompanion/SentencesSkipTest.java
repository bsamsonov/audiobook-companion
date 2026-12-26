package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/**
 * Back and forward by sentences. Forward goes to the start of the next sentence; back goes to the start of this one if more
 * than 2.5 s of it have passed, else to the one before. Without a map around the place the answer is null: the jump is by time.
 */
final class SentencesSkipTest {
    private static final Sentences SENTENCES = Sentences.of(new Book("Book", "", "en", List.of(
            new Block(Block.PARAGRAPH, 0, "One two three. Four five six. Seven eight nine.", null),
            new Block(Block.PARAGRAPH, 0, "Ten eleven twelve. Last words here.", null)), List.of()));

    // The words of the five sentences, as lines of a map: file, ms, block, offset
    private static final String FIRST = "0 1000 0 0\n0 2000 0 4\n0 3000 0 8\n";
    private static final String SECOND = "0 10000 0 15\n0 11000 0 20\n0 12000 0 25\n";
    private static final String THIRD = "0 20000 0 30\n0 21000 0 36\n0 22000 0 42\n";
    private static final String REST = "1 1000 1 0\n1 2000 1 4\n1 3000 1 11\n1 9000 1 19\n1 10000 1 24\n1 11000 1 30\n";

    private static SyncMap map(String words) throws IOException {
        String text = "#sync\t1\n#audio\ta.mp3\t60000\n#audio\tb.mp3\t60000\n" + words.replace(' ', '\t');
        return SyncMapText.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static void skip(SyncMap map, Listened<?> sound, int file, long ms, int direction, int toFile, long toMs) {
        long[] to = SENTENCES.skip(map, map::timeOf, sound, file, ms, direction);
        eq(toFile + ":" + toMs, to == null ? "null" : to[0] + ":" + to[1]);
    }

    private static void none(SyncMap map, Listened<?> sound, int file, long ms, int direction) {
        eq(null, SENTENCES.skip(map, map::timeOf, sound, file, ms, direction));
    }

    private static void whole() throws IOException {
        SyncMap map = map(FIRST + SECOND + THIRD + REST);
        eq(15, map.size());
        // Back: the threshold, counted from the start of the sentence, not from its last word
        skip(map, null, 0, 10_000, -1, 0, 1000);
        skip(map, null, 0, 12_499, -1, 0, 1000);
        skip(map, null, 0, 12_500, -1, 0, 1000);
        skip(map, null, 0, 12_501, -1, 0, 10_000);
        skip(map, null, 0, 19_999, -1, 0, 10_000);
        // Forward, however far into the sentence
        skip(map, null, 0, 10_000, 1, 0, 20_000);
        skip(map, null, 0, 19_999, 1, 0, 20_000);
        // The first sentence has none before it
        skip(map, null, 0, 1500, -1, 0, 1000);
        skip(map, null, 0, 8000, -1, 0, 1000);
        skip(map, null, 0, 1500, 1, 0, 10_000);
        // Over the border of the files, both ways
        skip(map, null, 0, 21_000, 1, 1, 1000);
        skip(map, null, 1, 2000, -1, 0, 20_000);
        skip(map, null, 1, 3501, -1, 1, 1000);
        // The last sentence: back as everywhere, and forward does not lead further on
        skip(map, null, 1, 10_000, -1, 1, 1000);
        skip(map, null, 1, 11_501, -1, 1, 9000);
        long[] on = SENTENCES.skip(map, map::timeOf, null, 1, 10_000, 1);
        eq(true, on == null || on[0] == 1 && on[1] <= 10_000);
    }

    /** The second sentence has no word in the map: its place in the sound is that of the next word. */
    private static void unheardSentence() throws IOException {
        SyncMap map = map(FIRST + THIRD + REST);
        skip(map, null, 0, 2000, 1, 0, 20_000);
        // Back must not stay where it is: it goes over the sentence without a time
        skip(map, null, 0, 20_000, -1, 0, 1000);
        skip(map, null, 0, 22_500, -1, 0, 1000);
        skip(map, null, 0, 22_501, -1, 0, 20_000);
    }

    /** A sentence that begins in one file and ends in the next: its time runs over the border. */
    private static void acrossFiles() throws IOException {
        String words = FIRST + SECOND + "0 58000 0 30\n1 500 0 36\n1 4000 0 42\n1 6000 1 0\n1 7000 1 4\n";
        SyncMap map = map(words);
        skip(map, null, 1, 3000, -1, 0, 58_000);
        skip(map, null, 1, 501, -1, 0, 58_000);
        skip(map, null, 1, 500, -1, 0, 10_000);   // 2 s of the first file and 0.5 s of this one
        skip(map, null, 0, 59_999, -1, 0, 10_000);
        skip(map, null, 1, 3000, 1, 1, 6000);
        // The length of the first file is not known: only the time in this file counts
        map = SyncMapText.read(new ByteArrayInputStream(("#sync\t1\n#audio\ta.mp3\t0\n#audio\tb.mp3\t60000\n"
                + words.replace(' ', '\t')).getBytes(StandardCharsets.UTF_8)));
        skip(map, null, 1, 2500, -1, 0, 10_000);
        skip(map, null, 1, 2501, -1, 0, 58_000);
    }

    /** Forward never leads back: after the last sentence there is nothing to go to, and the jump is by time. */
    private static void end() throws IOException {
        SyncMap map = map(FIRST + SECOND + THIRD + REST);
        none(map, null, 1, 9000, 1);
        none(map, null, 1, 10_000, 1);
        none(map, null, 1, 59_000, 1);
        // The last sentence is not read aloud
        map = map(FIRST + SECOND + THIRD + "1 1000 1 0\n1 2000 1 4\n1 3000 1 11\n");
        none(map, null, 1, 2000, 1);
    }

    /** A map that is still being made: the first 13 s of the first file have been listened to. */
    private static void partial() {
        SyncMap map = new SyncMap("Book", List.of("a.mp3", "b.mp3"), new long[]{60_000, 60_000},
                new int[]{0, 0, 0, 0, 0, 0}, new long[]{1000, 2000, 3000, 10_000, 11_000, 12_000},
                new int[]{0, 0, 0, 0, 0, 0}, new int[]{0, 4, 8, 15, 20, 25}, 6, new int[]{0});
        HeardText sound = new HeardText("Book", map.names, new long[]{1, 1});
        sound.add(sound.begin(0, 0), List.of(), 13_000, false);

        skip(map, sound, 0, 2000, 1, 0, 10_000);
        skip(map, sound, 0, 12_501, -1, 0, 10_000);
        skip(map, sound, 0, 12_500, -1, 0, 1000);
        none(map, sound, 0, 11_000, 1);    // the next sentence has not been heard
        for (int direction : new int[]{-1, 1}) {
            none(map, sound, 0, 30_000, direction);   // the voice has gone past what was listened to
            none(map, sound, 1, 5000, direction);     // a file not listened to
            none(map, sound, 0, 500, direction);      // before the first word
        }
    }

    /** The last sentence of the text while the map is still being made: forward never leads back. */
    private static void partialEnd() {
        SyncMap map = new SyncMap("Book", List.of("a.mp3"), new long[]{60_000}, new int[]{0, 0, 0},
                new long[]{1000, 2000, 3000}, new int[]{1, 1, 1}, new int[]{19, 24, 30}, 3, new int[]{0});
        HeardText sound = new HeardText("Book", map.names, new long[]{1});
        sound.add(sound.begin(0, 0), List.of(), 13_000, false);
        long[] on = SENTENCES.skip(map, map::timeOf, sound, 0, 2000, 1);
        eq(true, on == null || on[1] > 2000);
    }

    public static void main(String[] args) throws IOException {
        eq(5, SENTENCES.size());
        whole();
        unheardSentence();
        acrossFiles();
        end();
        partial();
        partialEnd();
        System.out.println("SentencesSkipTest: OK");
    }
}
