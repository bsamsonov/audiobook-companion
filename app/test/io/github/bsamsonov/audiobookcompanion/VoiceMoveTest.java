package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.audiobookcompanion.VoiceMove.What.FIND;
import static io.github.bsamsonov.audiobookcompanion.VoiceMove.What.JUMP;
import static io.github.bsamsonov.audiobookcompanion.VoiceMove.What.OFFER_MODEL;
import static io.github.bsamsonov.audiobookcompanion.VoiceMove.What.SEEK;
import static io.github.bsamsonov.audiobookcompanion.VoiceMove.What.SEEK_HEARD;
import static io.github.bsamsonov.audiobookcompanion.VoiceMove.What.STAY;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

import io.github.bsamsonov.listenreadheard.HeardBook;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadheard.SyncMap;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

final class VoiceMoveTest {
    private static final List<String> NAMES = List.of("a.mp3", "b.mp3");
    private static final Sentences SENTENCES = Sentences.of(new Book("Book", "", "en",
            List.of(new Block(Block.PARAGRAPH, 0, "One two. Three four. Five six.", null)), List.of()));
    private static final SyncMap WHOLE = map(3, null), PART = map(2, new int[]{0});

    private static SyncMap map(int size, int[] breaks) {
        return HeardInsides.syncMap("Book", NAMES, new long[]{20_000, 20_000}, new int[]{0, 0, 1}, new long[]{1_000, 10_000, 2_000},
                new int[]{0, 0, 0}, new int[]{SENTENCES.start(0).offset, SENTENCES.start(1).offset, SENTENCES.start(2).offset}, size, breaks);
    }

    public static void main(String[] args) {
        sentences();
        incomplete();
        heard();
        fromHere();
        System.out.println("VoiceMoveTest: OK");
    }

    private static void move(VoiceMove.What what, VoiceMove.Move move, long... at) {
        eq(what, move.what());
        eq(at.length == 0 ? "null" : Arrays.toString(at), Arrays.toString(move.at()));
    }

    private static VoiceMove.Move skip(int file, long ms, int direction) {
        return VoiceMove.skip(SENTENCES, WHOLE, WHOLE::timeOf, null, null, file, ms, direction);
    }

    private static void sentences() {
        move(SEEK, skip(0, 0, -1), 0, 1_000);
        move(SEEK, skip(0, 0, 1), 0, 1_000);
        move(SEEK, skip(0, 12_499, -1), 0, 1_000);
        move(SEEK, skip(0, 12_500, -1), 0, 1_000);
        move(SEEK, skip(0, 12_501, -1), 0, 10_000);
        move(SEEK, skip(0, 19_999, 1), 1, 2_000);
        move(SEEK, skip(1, 2_000, -1), 0, 10_000);
        move(JUMP, skip(1, 2_000, 1));
        move(STAY, VoiceMove.skip(SENTENCES, WHOLE, p -> null, null, null, 0, 1_000, -1));
    }

    private static void incomplete() {
        HeardText sound = new HeardText("Book", NAMES, new long[]{1, 1});
        HeardInsides.add(sound, HeardInsides.begin(sound, 0, 0), List.of(), 13_000, false);
        move(JUMP, VoiceMove.skip(SENTENCES, PART, PART::timeOf, sound, null, 0, 999, -1));
        move(SEEK, VoiceMove.skip(SENTENCES, PART, PART::timeOf, sound, null, 0, 1_000, 1), 0, 10_000);
        move(JUMP, VoiceMove.skip(SENTENCES, PART, PART::timeOf, sound, null, 0, 10_000, 1));
        move(SEEK, VoiceMove.skip(SENTENCES, PART, PART::timeOf, sound, null, 0, 12_999, -1), 0, 10_000);
        move(JUMP, VoiceMove.skip(SENTENCES, PART, PART::timeOf, sound, null, 0, 13_000, -1));
    }

    private static void heard() {
        var word = new HeardText.Word(" ", "Hello", ".", 1_000, 1_000, 1_200);
        List<String> names = List.of("a.mp3");
        HeardText sound = new HeardText("Book", names, new long[]{1});
        HeardInsides.add(sound, HeardInsides.begin(sound, 0, 0), List.of(word), 5_000, false);
        HeardBook heard = HeardBook.of("Book", names, new long[]{20_000}, sound.snapshot(), new HeardBook.Labels() {
                    @Override public String file(int number) { return "File " + number; }
                    @Override public String gap(long ms) { return "Not recognized yet"; }
                });
        Sentences sentences = Sentences.of(heard.book);
        int gap = heard.gapAt(0, 5_000).block();
        Position place = new Position(gap, 0);
        for (int direction : new int[]{-1, 1}) {
            move(JUMP, VoiceMove.skip(sentences, heard.map, p -> { throw new AssertionError(p); }, null, heard, 0, 5_000, direction));
        }
        move(SEEK, VoiceMove.skip(sentences, heard.map, heard::timeOf, sound, heard, 0, 4_999, -1), 0, 1_000);
        BooleanSupplier unasked = () -> { throw new AssertionError("A model was asked for"); };
        move(SEEK_HEARD, VoiceMove.fromHere(place, heard.map, heard, unasked, unasked, unasked), 0, 5_000);
        move(STAY, VoiceMove.fromHere(new Position(gap + 1, 0), heard.map, heard, unasked, unasked, unasked));
    }

    private static void fromHere() {
        Position known = SENTENCES.start(1), unknown = SENTENCES.start(2), after = new Position(0, 100);
        BooleanSupplier unasked = () -> { throw new AssertionError("This question was not needed"); };
        move(SEEK, VoiceMove.fromHere(known, PART, null, unasked, unasked, unasked), 0, 10_000);
        move(FIND, VoiceMove.fromHere(unknown, PART, null, () -> true, unasked, unasked));
        move(STAY, VoiceMove.fromHere(unknown, PART, null, () -> false, () -> false, unasked));
        move(STAY, VoiceMove.fromHere(after, WHOLE, null, () -> true, () -> true, unasked));

        List<String> asked = new ArrayList<>();
        for (boolean missing : new boolean[]{false, true}) {
            move(missing ? OFFER_MODEL : STAY, VoiceMove.fromHere(unknown, PART, null,
                    () -> { asked.add("installed"); return false; },
                    () -> { asked.add("offered"); return true; },
                    () -> { asked.add("missing"); return missing; }));
            eq(List.of("installed", "offered", "missing"), asked);
            asked.clear();
        }
    }
}
