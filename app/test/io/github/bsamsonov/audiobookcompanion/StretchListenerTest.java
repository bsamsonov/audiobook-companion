package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.ListenPlan.Kind;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Place;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Task;
import io.github.bsamsonov.audiobookcompanion.StretchBook.Audio;
import io.github.bsamsonov.audiobookcompanion.StretchBook.Book;
import io.github.bsamsonov.audiobookcompanion.StretchListener.Ear;
import io.github.bsamsonov.listenreadheard.ChapterSearch;
import io.github.bsamsonov.listenreadheard.EndTitle;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.audiobookcompanion.StretchBook.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The sound and the model are supplied here; the book and the choice of what to listen to are real. */
public final class StretchListenerTest {
    public static void main(String[] args) throws IOException {
        retriesTheRealEnd();
        tooLittleSoundAtTheEnd();
        padsThePieceBeforeKnownSound();
        overlapsAKnownTitle();
        failureBeforeOneSecond();
        failureAfterOneSecond();
        earlyMp3End();
        expectedMp3End();
        damageAtTheEnd();
        damageBeforeKnownSound();
        noSoundAfterDamage();
        soundStartsLaterThanTheSkip();
        discardedDuringRecognition();
        bookChangesDuringTheLastPiece();
        searchReachesTheWord();
        searchEndsTooFarBeforeTheWord();
        searchRunsOutOfPieces();
        searchIgnoresAMovedVoice();
        openingAndRecognitionFailures();
        System.out.println("StretchListenerTest: OK");
    }

    private static void retriesTheRealEnd() throws IOException {
        Book b = heard(50_000);
        b.plan.tried(Kind.FILE_START, 0);
        b.audio = new Audio(35_000);
        b.audio.part = mp3(25_000, 35_000);
        Task over = b.plan.inAdvance(b.now());
        b.listen(over, (mono, rate) -> says("chapter", 1000));
        Task real = b.plan.inAdvance(b.now());
        eq(task(25_000, Kind.FILE_END, Long.MAX_VALUE), real);
        b.listen(real, (mono, rate) -> mono.length == 4600 ? says("chapter", 1000) : says(""));

        eq(35_000L, b.sound.duration(0));
        eq(List.of(26_000L), b.times());
        eq(List.of("chapter"), b.words());
        eq(at(1, 0), b.sound.missing(0, 26_000));
        b.kept(0, 1);
    }

    private static void tooLittleSoundAtTheEnd() throws IOException {
        Book b = heard(20_000);
        b.audio = new Audio(20_000);
        b.listen(task(19_850, Kind.FILE_END), (mono, rate) -> says("word", 50));

        eq(List.of(), b.words());
        eq(at(0, 0), b.sound.missing(0, 0));
        eq(at(1, 0), b.sound.missing(0, 19_850));
        eq(19_850L, b.sound.heardTo(0, 0));
        b.kept(0, 0);
    }

    private static void padsThePieceBeforeKnownSound() throws IOException {
        Book b = heard(10_000);
        b.seed(1300, 4000, false, "after", 100);
        float[] padded = new float[500];
        Arrays.fill(padded, 0, 300, 1f);
        b.listen(task(1000, Kind.VOICE), (mono, rate) ->
                says(Arrays.equals(padded, mono) ? "before" : "after", 100));

        eq(List.of("before", "after"), b.words());
        eq(List.of(1100L, 1400L), b.times());
        eq(at(0, 4000), b.sound.missing(0, 1000));
        b.kept(1, 1);
    }

    private static void overlapsAKnownTitle() throws IOException {
        Book b = heard(40_000);
        b.seed(23_000, 40_000, true, "Holden", 50);
        b.listen(task(20_000, Kind.FILE_END, Long.MAX_VALUE), (mono, rate) ->
                mono.length == 3000 + EndTitle.OVER_MS ? says("Chapter XI Holden", 1000, 1500, 3050) : says("Holden", 1000));

        eq(List.of("Chapter", "XI", "Holden"), b.words());
        eq(List.of(21_000L, 21_500L, 23_050L), b.times());
        eq(at(1, 0), b.sound.missing(0, 21_000));
        b.kept(0, 1);
    }

    private static void failureBeforeOneSecond() {
        Book b = heard(20_000);
        b.audio = new Audio(2899);
        b.audio.failure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(2000, Kind.VOICE), (mono, rate) -> says("unheard", 100))));

        eq(List.of(), b.words());
        eq(at(0, 2000), b.sound.missing(0, 2000));
        eq(2000L, b.listener.heardTo());
        b.kept(0, 1);
    }

    private static void failureAfterOneSecond() {
        Book b = heard(20_000);
        b.audio = new Audio(12_500);
        b.audio.failure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(2000, Kind.VOICE), (mono, rate) ->
                says(mono.length == 4600 ? "first" : "last", 100))));

        eq(List.of("first", "last"), b.words());
        eq(List.of(2100L, 6700L), b.times());
        eq(at(0, 12_500), b.sound.missing(0, 2000));
        eq(12_500L, b.listener.heardTo());
        b.kept(1, 1);
    }

    private static void earlyMp3End() {
        Book b = heard(30_000);
        b.audio = new Audio(24_000);
        b.audio.part = mp3(20_000, 30_000);
        eq("The sound ends at 24000 ms of 30000",
                fails(() -> b.listen(task(20_000, Kind.FILE_END), (mono, rate) -> says("short", 100))).getMessage());

        eq(List.of("short"), b.words());
        eq(List.of(20_100L), b.times());
        eq(at(0, 24_000), b.sound.missing(0, 20_000));
        eq(24_000L, b.listener.heardTo());
        b.kept(0, 1);
    }

    private static void expectedMp3End() throws IOException {
        Book b = heard(30_000);
        b.audio = new Audio(29_600);
        b.audio.part = mp3(22_000, 30_000);
        b.listen(task(22_000, Kind.FILE_END), (mono, rate) -> says("end", 100));

        eq(List.of("end"), b.words());
        eq(List.of(22_100L), b.times());
        eq(at(1, 0), b.sound.missing(0, 22_000));
        eq(30_000L, b.sound.duration(0));
        b.kept(0, 1);
    }

    private static void damageAtTheEnd() throws IOException {
        Book b = heard(20_000);
        b.damage(19_600);
        b.listen(task(19_600, Kind.VOICE), (mono, rate) -> says("unheard", 100));

        eq(List.of(), b.words());
        eq(at(0, 19_600), b.sound.missing(0, 19_600));
        eq(null, b.plan.atVoice(b.now()));
        b.kept(0, 0);
    }

    private static void damageBeforeKnownSound() throws IOException {
        Book b = heard(20_000);
        b.seed(15_000, 20_000, true, "known", 100);
        b.damage(14_600);
        b.listen(task(14_600, Kind.VOICE), (mono, rate) -> says("unheard", 100));

        eq(List.of("known"), b.words());
        eq(List.of(15_100L), b.times());
        eq(at(0, 14_600), b.sound.missing(0, 14_600));
        eq(at(1, 0), b.troubles.missing(b.sound, 0, 14_600, MOVES));
        b.kept(0, 0);
    }

    private static void noSoundAfterDamage() throws IOException {
        Book b = heard(40_000);
        b.audio = new Audio(20_000);
        b.damage(19_700);
        b.listen(task(19_700, Kind.VOICE), (mono, rate) -> says("unheard", 100));

        eq(List.of(), b.words());
        eq(40_000L, b.sound.duration(0));
        eq(at(0, 19_700), b.sound.missing(0, 19_700));
        eq(null, b.plan.atVoice(b.now()));
        b.kept(0, 1);
    }

    private static void soundStartsLaterThanTheSkip() throws IOException {
        Book b = heard(21_000);
        b.seed(0, 5000, false, "before", 100);
        b.damage(5000);
        b.audio = new Audio(20_000);
        b.audio.start = 6200;
        b.listen(task(5000, Kind.VOICE), (mono, rate) -> says(mono.length == 4600 ? "after" : "later", 100));

        eq(List.of("before", "after", "later"), b.words());
        eq(List.of(100L, 6300L, 10_900L), b.times());
        eq(at(0, 5000), b.sound.missing(0, 0));
        eq(at(0, 5900), b.sound.missing(0, 5900));
        eq(at(1, 0), b.troubles.missing(b.sound, 0, 5000, MOVES));
        b.kept(1, 1);
    }

    private static void discardedDuringRecognition() throws IOException {
        Book b = heard(20_000);
        b.seed(0, 1000, false, "known", 100);
        b.listen(task(1000, Kind.VOICE), (mono, rate) -> {
            b.discarded = true;
            return says("discarded", 100);
        });

        eq(List.of("known"), b.words());
        eq(List.of(100L), b.times());
        eq(at(0, 1000), b.sound.missing(0, 0));
        b.kept(0, 1);
    }

    private static void bookChangesDuringTheLastPiece() throws IOException {
        Book b = heard(20_000);
        b.audio.decoding = () -> b.place = new Place(1, 0, MOVES + 1, true);
        b.listen(task(16_000, Kind.FILE_END), (mono, rate) -> {
            b.open = false;
            b.place = null;
            return says("ending", 100);
        });

        eq(List.of("ending"), b.words());
        eq(List.of(16_100L), b.times());
        eq(at(1, 0), b.sound.missing(0, 16_000));
        b.kept(0, 1);
    }

    private static void searchReachesTheWord() throws IOException {
        Book b = live();
        b.audio = new Audio(20_000);
        b.listen(search(7), (mono, rate) -> mono.length == 4600 ? matched(0) : matched(8));

        eq(at(0, 1100), b.map().timeOf(7));
        eq(null, b.map().timeOf(8));
        eq(at(0, 4600), b.sound.missing(0, 0));
        b.kept(1, 1);
    }

    private static void searchEndsTooFarBeforeTheWord() throws IOException {
        Book b = live();
        b.audio = new Audio(20_000);
        b.listen(search(350), (mono, rate) -> mono.length == 4600 ? matched(0) : matched(343));

        eq(at(0, 1100), b.map().timeOf(7));
        eq(null, b.map().timeOf(350));
        eq(at(0, 4600), b.sound.missing(0, 0));
        b.kept(1, 1);
    }

    private static void searchRunsOutOfPieces() throws IOException {
        Book b = live();
        b.audio = new Audio(60_000);
        b.listen(search(350), (mono, rate) -> says("unscripted", 100));

        eq(0, b.map().snapshot().size());
        eq(at(0, 4600 + (ChapterSearch.PROBE_PIECES - 1) * 12_600L), b.sound.missing(0, 0));
        b.kept(1, 1);
    }

    private static void searchIgnoresAMovedVoice() throws IOException {
        Book b = live();
        b.audio = new Audio(20_000);
        b.audio.decoding = () -> b.place = new Place(0, 90_000, MOVES + 1, true);
        b.listen(search(25), (mono, rate) -> mono.length == 4600 ? matched(0) : matched(18));

        eq(at(0, 5700), b.map().timeOf(25));
        eq(at(0, 20_000), b.sound.missing(0, 0));
        b.kept(1, 1);
    }

    private static void openingAndRecognitionFailures() {
        Book b = heard(20_000);
        Ear words = (mono, rate) -> says("unheard", 100);
        b.soundFailure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(1250, Kind.VOICE), words)));
        eq(1250L, b.listener.heardTo());
        b.kept(0, 0);
        eq(0, b.ends);

        b.soundFailure = null;
        b.audio.openFailure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(1500, Kind.VOICE), words)));
        eq(1500L, b.listener.heardTo());
        b.kept(0, 0);
        eq(0, b.ends);

        b.audio.openFailure = null;
        b.audio.prepareFailure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(2000, Kind.VOICE), words)));
        eq(2000L, b.listener.heardTo());
        b.kept(0, 1);
        eq(1, b.ends);

        b.audio.prepareFailure = null;
        Ear badEar = (mono, rate) -> { throw DAMAGED; };
        eq(DAMAGED, fails(() -> b.listen(task(2500, Kind.VOICE), badEar)));
        eq(List.of(), b.words());
        eq(at(0, 2500), b.sound.missing(0, 2500));
        eq(2500L, b.listener.heardTo());
        b.kept(0, 2);
        eq(2, b.ends);
    }
}
