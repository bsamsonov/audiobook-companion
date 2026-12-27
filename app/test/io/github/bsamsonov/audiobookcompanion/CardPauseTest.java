package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadheard.SyncMap;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** After a word card the voice plays on only if it played before, from the start of the sentence it stopped in (WORD-05, WORD-06). */
final class CardPauseTest {
    private static final Sentences SENTENCES = Sentences.of(new Book("Book", "", "en", List.of(
            new Block(Block.PARAGRAPH, 0, "One two three. Four five six.", null)), List.of()));
    private static final List<String> NAMES = List.of("a.mp3", "b.mp3");

    public static void main(String[] args) {
        pause();
        holds();
        sentenceStart();
        partial();
        System.out.println("CardPauseTest: OK");
    }

    private static void pause() {
        CardPause c = new CardPause();
        eq(false, c.resumes());
        eq(null, c.takeStop());

        CardPause.Stop stop = new CardPause.Stop(1, 5000, 7);
        c.opened(true, stop);
        eq(true, c.resumes());
        eq(stop, c.takeStop());
        eq(null, c.takeStop());   // once
        eq(true, c.resumes());

        c.opened(true, stop);
        c.stayStopped();   // a search behind the card came to nothing
        eq(false, c.resumes());
        eq(stop, c.takeStop());

        c.opened(true, stop);
        c.forget();   // a chapter was chosen, or another book
        eq(false, c.resumes());
        eq(null, c.takeStop());
    }

    private static void holds() {
        CardPause.Stop stop = new CardPause.Stop(1, 5000, 7);
        eq(true, stop.holds(1, 5000, 7, false));
        eq(true, stop.holds(1, 6000, 7, false));   // the player settles
        eq(true, stop.holds(1, 4000, 7, false));
        eq(false, stop.holds(1, 6001, 7, false));   // played on with the headset
        eq(false, stop.holds(1, 3999, 7, false));
        eq(false, stop.holds(1, 5000, 8, false));   // moved, even if to the same place
        eq(false, stop.holds(0, 5000, 7, false));
        eq(false, stop.holds(1, 5000, 7, true));   // Play starts the book over
    }

    /** The words of the two sentences: three from the first ms on, a second apart, and three from the second. */
    private static SyncMap map(long first, long second, int file, int[] breaks) {
        return HeardInsides.syncMap("Book", NAMES, new long[]{600_000, 600_000}, new int[]{0, 0, 0, file, file, file},
                new long[]{first, first + 1000, first + 2000, second, second + 1000, second + 2000},
                new int[6], new int[]{0, 4, 8, 15, 20, 25}, 6, breaks);
    }

    private static void to(Long ms, SyncMap map, Listened<?> sound, int file, long stoppedAt) {
        long[] start = new CardPause.Stop(file, stoppedAt, 0).sentenceStart(map, SENTENCES, sound, map::timeOf);
        eq(ms, start == null ? null : start[1]);
        if (start != null) eq((long) file, start[0]);
    }

    private static void sentenceStart() {
        SyncMap map = map(1000, 10_000, 0, null);
        to(1000L, map, null, 0, 3500);
        to(10_000L, map, null, 0, 12_500);
        to(null, map, null, 0, 10_000);   // it is there already
        to(null, map, null, 0, 500);   // before the first word
        to(null, map, null, 0, 40_000);   // long after the last word heard
        to(null, map, null, 1, 3500);   // a file without words
        // The words of one sentence too far apart, or in two files
        SyncMap far = HeardInsides.syncMap("Book", NAMES, new long[]{600_000, 600_000}, new int[]{0, 0, 1},
                new long[]{1000, 90_000, 500}, new int[3], new int[]{0, 4, 8}, 3, null);
        to(null, far, null, 0, 90_500);
        to(null, far, null, 1, 600);
        eq(null, new CardPause.Stop(0, 3500, 0).sentenceStart(map, SENTENCES, null, p -> null));
    }

    /** A map still being made: the word heard last must be known to be the last one before the stop. */
    private static void partial() {
        HeardText sound = new HeardText("Book", NAMES, new long[]{1, 1});
        HeardInsides.add(sound, HeardInsides.begin(sound, 0, 0), List.of(), 13_000, false);
        SyncMap map = map(1000, 10_000, 0, new int[]{0});
        to(10_000L, map, sound, 0, 12_500);
        to(null, map, sound, 0, 14_000);   // not listened to so far
    }
}
