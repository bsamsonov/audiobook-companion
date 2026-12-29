package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.ListenPlan.Kind;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Place;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Task;
import io.github.bsamsonov.audiobookcompanion.StretchBook.Audio;
import io.github.bsamsonov.audiobookcompanion.StretchBook.Book;
import io.github.bsamsonov.audiobookcompanion.StretchListener.Heard;
import io.github.bsamsonov.listenreadsound.Mp3Part;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.audiobookcompanion.StretchBook.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

public final class StretchBoundsTest {
    public static void main(String[] args) throws IOException {
        knownEndIsNotReadAgain();
        searchStartsAtDamage();
        fileEndStartsAtDamage();
        chapterStartsAtDamageAndStopsAtTarget();
        reportsDamageBeforeKnownSound();
        reportsDamageAtEnd();
        reportsEndAlreadyHere();
        reportsUnreadableSkip();
        reportsEndWithoutPieces();
        bookLeavesDuringDecoding();
        searchCancelledDuringDecoding();
        voiceMovesAwayDuringDecoding();
        voiceDisappearsAfterResuming();
        garbageLeavesTheNextPartUnread();
        indexStartsAfterGarbageNearTheVoice();
        joinSettlesWordsBeforeTheVoice();
        failureSettlesWordsBeforeTheVoice();
        backgroundSavePolicy();
        stopsWithNonEnglishWords();
        stopsAfterThreeMinutesWithoutText();
        System.out.println("StretchBoundsTest: OK");
    }

    private static void knownEndIsNotReadAgain() throws IOException {
        Book b = heard(25_000);
        b.seed(10_300, 25_000, true, "title", 100);
        b.audio = splitMp3(25_000);
        b.listen(task(5000, Kind.FILE_END, Long.MAX_VALUE), (mono, rate) -> says("duplicate", 100));

        eq(List.of("title"), b.words());
        eq(List.of(10_400L), b.times());
        eq(at(0, 5000), b.sound.missing(0, 5000));
        eq(at(1, 0), b.sound.missing(0, 10_300));
        eq(25_000L, b.sound.duration(0));
        b.kept(0, 0);
        eq(0, b.unsaved);
    }

    private static void searchStartsAtDamage() throws IOException {
        Book b = live();
        b.damage(1000);
        b.audio = new Audio(20_000);
        b.place = null;
        b.listener.listen(new Task(at(0, 1000), Kind.SEARCH, -1, 7), MOVES, (mono, rate) -> matched(0));

        eq(at(0, 2100), b.map().timeOf(7));
        eq(at(0, 5600), b.sound.missing(0, 1000));
        eq(120_000L, b.sound.duration(0));
        b.kept(1, 1);
        eq(List.of(true), b.urgency);
    }

    private static void fileEndStartsAtDamage() throws IOException {
        Book b = heard(20_000);
        b.damage(16_000);
        b.listen(task(16_000, Kind.FILE_END), (mono, rate) -> says("number title", 100, 300));

        eq(List.of("number", "title"), b.words());
        eq(List.of(16_100L, 16_300L), b.times());
        eq(at(1, 0), b.sound.missing(0, 16_000));
        eq(20_000L, b.sound.duration(0));
        b.kept(0, 1);
        eq(1, b.changes);
    }

    private static void chapterStartsAtDamageAndStopsAtTarget() throws IOException {
        Book b = live();
        b.damage(1000);
        b.audio = new Audio(20_000);
        b.seed(30_000, 90_000, false, "");
        b.place = new Place(0, 30_000, MOVES, false);
        b.listener.listen(new Task(at(0, 1000), Kind.CHAPTER, -1, 7), MOVES,
                (mono, rate) -> mono.length == 4600 ? matched(0) : matched(8));

        eq(at(0, 2100), b.map().timeOf(7));
        eq(null, b.map().timeOf(8));
        eq(at(0, 5600), b.sound.missing(0, 1000));
        eq(120_000L, b.sound.duration(0));
        b.kept(0, 1);
        eq(List.of(false), b.urgency);
    }

    private static void reportsDamageBeforeKnownSound() throws IOException {
        Book b = heard(20_000);
        b.seed(9500, 12_000, false, "known", 100);
        b.damage(9000);
        b.listen(task(9000, Kind.VOICE), (mono, rate) -> says("unheard", 100));

        eq(List.of("known"), b.words());
        eq(List.of(9600L), b.times());
        eq(at(0, 9000), b.sound.missing(0, 9000));
        eq(at(0, 12_000), b.troubles.missing(b.sound, 0, 9000, MOVES));
        eq(20_000L, b.sound.duration(0));
        b.kept(0, 0);
        eq(0, b.unsaved);
        eq(1, b.changes);
    }

    private static void reportsDamageAtEnd() throws IOException {
        Book b = heard(20_000);
        b.damage(19_500);
        b.listen(task(19_500, Kind.VOICE), (mono, rate) -> says("unheard", 100));

        eq(List.of(), b.words());
        eq(at(0, 19_500), b.sound.missing(0, 19_500));
        eq(20_000L, b.sound.duration(0));
        eq(null, b.plan.atVoice(b.now()));
        b.kept(0, 0);
        eq(0, b.unsaved);
        eq(1, b.changes);
    }

    private static void reportsEndAlreadyHere() throws IOException {
        Book b = heard(20_000);
        b.listen(task(19_850, Kind.FILE_END), (mono, rate) -> says("unheard", 100));

        eq(List.of(), b.words());
        eq(at(0, 0), b.sound.missing(0, 0));
        eq(at(1, 0), b.sound.missing(0, 19_850));
        eq(20_000L, b.sound.duration(0));
        b.kept(0, 0);
        eq(1, b.unsaved);
        eq(1, b.changes);
    }

    private static void reportsUnreadableSkip() throws IOException {
        Book b = heard(40_000);
        b.audio = new Audio(20_000);
        b.damage(19_700);
        b.listen(task(19_700, Kind.VOICE), (mono, rate) -> says("unheard", 100));

        eq(List.of(), b.words());
        eq(at(0, 19_700), b.sound.missing(0, 19_700));
        eq(40_000L, b.sound.duration(0));
        eq(null, b.plan.atVoice(b.now()));
        b.kept(0, 1);
        eq(0, b.unsaved);
        eq(1, b.changes);
    }

    private static void reportsEndWithoutPieces() throws IOException {
        Book b = heard(20_000);
        b.audio = new Audio(5000);
        b.listen(task(5000, Kind.FILE_END), (mono, rate) -> says("unheard", 100));

        eq(List.of(), b.words());
        eq(at(0, 0), b.sound.missing(0, 0));
        eq(at(1, 0), b.sound.missing(0, 5000));
        eq(5000L, b.sound.duration(0));
        b.kept(0, 1);
        eq(1, b.unsaved);
        eq(1, b.changes);
    }

    private static void bookLeavesDuringDecoding() throws IOException {
        Book b = heard(20_000);
        b.audio.decoding = () -> {
            b.open = false;
            b.place = null;
        };
        b.listen(task(0, Kind.VOICE), (mono, rate) -> { throw new AssertionError("Model asked after leaving"); });

        eq(List.of(), b.words());
        eq(at(0, 0), b.sound.missing(0, 0));
        eq(20_000L, b.sound.duration(0));
        b.kept(0, 1);
        eq(0, b.unsaved);
        eq(0, b.changes);
    }

    private static void searchCancelledDuringDecoding() throws IOException {
        Book b = live();
        b.audio.decoding = () -> b.searchCancelled = true;
        b.listen(search(7), (mono, rate) -> { throw new AssertionError("Model asked after cancelling"); });

        eq(null, b.map().timeOf(7));
        eq(at(0, 0), b.sound.missing(0, 0));
        eq(120_000L, b.sound.duration(0));
        b.kept(0, 1);
        eq(0, b.unsaved);
        eq(0, b.changes);
    }

    private static void voiceMovesAwayDuringDecoding() throws IOException {
        Book b = heard(20_000);
        b.audio.portionMs = 10_000;
        b.audio.between = () -> b.place = new Place(1, 0, MOVES + 1, true);
        b.listen(task(0, Kind.VOICE), (mono, rate) -> says(mono.length == 4600 ? "first" : "later", 100));

        eq(List.of("first"), b.words());
        eq(List.of(100L), b.times());
        eq(at(0, 4600), b.sound.missing(0, 0));
        eq(20_000L, b.sound.duration(0));
        b.kept(1, 1);
        eq(List.of(true), b.urgency);
    }

    private static void voiceDisappearsAfterResuming() throws IOException {
        Book b = heard(20_000);
        // The job stays open even while the voice has no position.
        b.place = null;
        b.audio.portionMs = 10_000;
        b.audio.decoding = () -> b.place = new Place(0, 0, MOVES, true);
        b.audio.between = () -> b.place = null;
        b.listener.listen(task(0, Kind.VOICE), MOVES, (mono, rate) -> says(mono.length == 4600 ? "first" : "later", 100));

        eq(List.of("first"), b.words());
        eq(List.of(100L), b.times());
        eq(at(0, 4600), b.sound.missing(0, 0));
        eq(20_000L, b.sound.duration(0));
        b.kept(1, 1);
    }

    private static Audio splitMp3(long decodedEnd) {
        Audio audio = new Audio(decodedEnd);
        audio.part = new Mp3Part(5000, 0, 1, 10_000, 10_300);
        audio.laterPart = mp3(10_300, 25_000);
        return audio;
    }

    private static void garbageLeavesTheNextPartUnread() throws IOException {
        Book b = heard(20_000);
        b.audio = splitMp3(25_000);
        b.listen(task(5000, Kind.VOICE), (mono, rate) -> says("before", 100));

        eq(List.of("before"), b.words());
        eq(List.of(5100L), b.times());
        eq(at(0, 10_300), b.sound.missing(0, 5000));
        eq(25_000L, b.sound.duration(0));
        b.kept(1, 1);
        eq(1, b.changes);

        Task next = b.plan.atVoice(b.now());
        eq(at(0, 10_300), next.from());
        b.listen(next, (mono, rate) -> mono.length == 4600 ? says("after", 100) : says(""));

        eq(List.of("before", "after"), b.words());
        eq(List.of(5100L, 10_400L), b.times());
        eq(at(1, 0), b.sound.missing(0, 5000));
        eq(25_000L, b.sound.duration(0));
        b.kept(2, 2);
    }

    private static void indexStartsAfterGarbageNearTheVoice() throws IOException {
        Book b = heard(25_000);
        b.audio = splitMp3(25_000);
        b.place = new Place(0, 15_000, MOVES, true);
        Task voice = b.plan.atVoice(b.now());
        eq(task(5000, Kind.VOICE, 15_000), voice);
        b.listener.listen(voice, MOVES, (mono, rate) -> mono.length == 4600 ? says("needed", 100) : says(""));

        eq(List.of("needed"), b.words());
        eq(List.of(10_400L), b.times());
        eq(at(0, 5000), b.sound.missing(0, 5000));
        eq(at(1, 0), b.sound.missing(0, 15_000));
        eq(25_000L, b.sound.duration(0));
        b.kept(1, 1);
    }

    private static void joinSettlesWordsBeforeTheVoice() throws IOException {
        Book b = heard(25_000);
        // The decoder stops a little before the indexed boundary.
        b.audio = new Audio(18_800);
        b.audio.part = new Mp3Part(9800, 0, 1, 20_000, 20_300);
        b.audio.laterPart = mp3(20_300, 25_000);
        b.place = new Place(0, 19_800, MOVES, true);
        b.listener.listen(b.plan.atVoice(b.now()), MOVES, (mono, rate) -> says("cut whole", 100, 300));

        eq(List.of("whole"), b.words());
        eq(List.of(10_100L), b.times());
        eq(at(0, 9800), b.sound.missing(0, 9800));
        eq(at(0, 20_300), b.sound.missing(0, 10_100));
        eq(25_000L, b.sound.duration(0));
        b.kept(1, 1);
    }

    private static void failureSettlesWordsBeforeTheVoice() {
        Book b = heard(25_000);
        b.audio = new Audio(18_800);
        b.audio.failure = DAMAGED;
        b.place = new Place(0, 19_800, MOVES, true);
        IOException failure = fails(() -> b.listener.listen(b.plan.atVoice(b.now()), MOVES,
                (mono, rate) -> says("cut whole", 100, 300)));

        eq(List.of("whole"), b.words());
        eq(List.of(10_100L), b.times());
        eq(at(0, 9800), b.sound.missing(0, 9800));
        eq(at(0, 18_800), b.sound.missing(0, 10_100));
        eq(25_000L, b.sound.duration(0));
        eq(DAMAGED, failure);
        b.kept(1, 1);
        eq(1, b.changes);
    }

    private static void backgroundSavePolicy() throws IOException {
        for (Kind kind : List.of(Kind.FILE_START, Kind.REST)) {
            Book b = heard(160_000);
            b.seed(8000, 140_000, false, "known", 100);
            b.place = new Place(0, 8000, MOVES, false);
            b.listener.listen(task(0, kind), MOVES, (mono, rate) -> says("before", 100));

            eq(List.of("before", "known"), b.words());
            eq(List.of(100L, 8100L), b.times());
            eq(at(0, 140_000), b.sound.missing(0, 0));
            eq(160_000L, b.sound.duration(0));
            b.kept(kind == Kind.FILE_START ? 0 : 1, 1);
            eq(true, b.unsaved > 0);
        }
    }

    private static void stopsWithNonEnglishWords() throws IOException {
        Book b = heard(30_000);
        // The cached duration is shorter than the sound available to the decoder.
        b.audio = new Audio(130_000);
        b.listen(task(20_000, Kind.FILE_END), (mono, rate) -> nonEnglish(mono.length * 1000 / rate));

        eq(318, b.words().size());
        eq(true, b.words().stream().allMatch("und"::equals));
        eq(20_100L, b.times().get(0));
        eq(at(0, 100_200), b.sound.missing(0, 20_000));
        eq(30_000L, b.sound.duration(0));
        b.kept(0, 1);
        eq(List.of("not English: 0 of 318"), b.warnings);
        eq(1, b.changes);
    }

    private static Heard nonEnglish(int ms) {
        String[] tokens = new String[ms / 250];
        Arrays.fill(tokens, " und");
        float[] seconds = new float[tokens.length];
        for (int i = 0; i < seconds.length; i++) seconds[i] = 0.1f + i * 0.25f;
        return new Heard(tokens, seconds);
    }

    private static void stopsAfterThreeMinutesWithoutText() throws IOException {
        Book b = live();
        b.sound.setDuration(0, 240_000);
        b.audio = new Audio(240_000);
        b.listen(task(0, Kind.VOICE), (mono, rate) -> says("unscripted", 100));

        eq(0, b.map().snapshot().size());
        eq(at(0, 181_000), b.sound.missing(0, 0));
        eq(240_000L, b.sound.duration(0));
        b.kept(1, 1);
        eq(List.of(), b.warnings);
        eq(true, b.logs.stream().anyMatch(log -> log.startsWith("not in the text")));
    }
}
