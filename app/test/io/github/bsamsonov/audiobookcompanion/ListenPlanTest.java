package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.ListenPlan.English;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Kind;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Now;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Place;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Task;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardRun;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class ListenPlanTest {
    public static void main(String[] args) {
        roundLimits();
        blockedAndNewMove();
        edgesBeforeRest();
        fileEdgeLimits();
        passesAGivenUpFile();
        interruptedStartAndFinishedEnd();
        unheardTimeBelongsToMoves();
        englishIsCountedAndReportedOnce();
        voiceMayBeBehind();
        urgentWhileLessThanTwentySecondsAhead();
        aLeadBeforeTheVoice();
        theEndOfAFile();
        aNameAloneAtTheEnd();
        theStartGivesWayAtFifteenSeconds();
        theRestGivesWayToTheVoice();
        nothingWithoutAPlace();
        System.out.println("ListenPlanTest: OK");
    }

    private static void roundLimits() {
        roundLimits(live(), true, 180_000, 900_000);
        roundLimits(heard(), true, 180_000, 900_000);
        roundLimits(live(), false, 30_000, 60_000);
        roundLimits(heard(), false, 120_000, 300_000);
    }

    private static void roundLimits(Listened<?> sound, boolean playing, long low, long goal) {
        ListenPlan plan = plan(sound);
        Now now = new Now(true, new Place(0, 0, 1, playing), !playing, true, -1);
        stretch(sound, 0, 0, low - 1);
        task(Kind.VOICE, 0, low - 1, plan.atVoice(now));
        stretch(sound, 0, 0, low);
        eq(null, plan.atVoice(now));
        stretch(sound, 0, 0, goal - 1);
        eq(true, plan.goOn(now, Kind.VOICE, 0, goal - 1));
        stretch(sound, 0, 0, goal);
        eq(false, plan.goOn(now, Kind.VOICE, 0, goal));
    }

    private static void blockedAndNewMove() {
        ListenPlan plan = plan(heard());
        Place voice = new Place(1, 0, 1, true);
        for (Now now : List.of(new Now(false, voice, true, true, -1), new Now(true, voice, true, false, -1),
                new Now(true, voice, true, true, 1), new Now(true, null, true, true, -1),
                new Now(true, new Place(1, 0, 1, false), false, true, -1))) {
            eq(null, plan.atVoice(now));
            eq(null, plan.inAdvance(now));
        }
        Now newMove = new Now(true, new Place(1, 0, 2, true), false, true, 1);
        task(Kind.VOICE, 1, 0, plan.atVoice(newMove));
        task(Kind.FILE_START, 0, 0, plan.inAdvance(newMove));
    }

    private static void edgesBeforeRest() {
        HeardText sound = heard();
        ListenPlan plan = plan(sound);
        Now now = at(1, 50_000, 1);
        for (int file = 0; file < 2; file++) {
            task(Kind.FILE_START, file, 0, plan.inAdvance(now));
            plan.tried(Kind.FILE_START, file);
            stretch(sound, file, 0, 15_000);
            task(Kind.FILE_END, file, 1_190_000, plan.inAdvance(now));
            plan.tried(Kind.FILE_END, file);
            new HeardRun(sound, file, 1_190_000, -1).fileEnded(1_200_000, 1_200_000);
        }
        task(Kind.REST, 1, 50_000, plan.inAdvance(now));
        stretch(sound, 1, 50_000, 1_190_000);
        task(Kind.REST, 0, 15_000, plan.inAdvance(now));
    }

    private static void fileEdgeLimits() {
        HeardText sound = heard();
        ListenPlan plan = plan(sound);
        Now now = at(1, 0, 1);
        sound.setDuration(0, 20_001);
        stretch(sound, 0, 0, 14_999);
        task(Kind.FILE_START, 0, 14_999, plan.inAdvance(now));
        stretch(sound, 0, 0, 15_000);
        task(Kind.FILE_END, 0, 15_000, plan.inAdvance(now));
        sound.setDuration(0, 20_000);
        task(Kind.FILE_START, 1, 0, plan.inAdvance(now));
    }

    private static void passesAGivenUpFile() {
        HeardText sound = heard();
        Troubles troubles = new Troubles();
        troubles.failed(0, 0, 1, "bad sound");
        troubles.giveUp(0);
        ListenPlan plan = new ListenPlan(sound, 2, new int[0], troubles);
        Now now = at(0, 0, 1);
        eq(null, plan.atVoice(now));
        task(Kind.FILE_START, 1, 0, plan.inAdvance(now));
        plan.tried(Kind.FILE_START, 1);
        plan.tried(Kind.FILE_END, 1);
        task(Kind.REST, 1, 0, plan.inAdvance(now));
        task(Kind.FILE_START, 0, 0, plan.inAdvance(at(0, 0, 2)));
    }

    private static void interruptedStartAndFinishedEnd() {
        ListenPlan plan = plan(heard());
        Now moved = at(1, 0, 2);
        plan.tried(Kind.FILE_START, 0);
        task(Kind.FILE_END, 0, 1_190_000, plan.inAdvance(moved));
        eq(false, plan.goOn(moved, Kind.FILE_START, 0, 14_999));
        task(Kind.FILE_START, 0, 0, plan.inAdvance(moved));
        plan.tried(Kind.FILE_START, 0);
        plan.tried(Kind.FILE_END, 0);
        eq(true, plan.goOn(moved, Kind.FILE_END, 0, 1_195_000));
        task(Kind.FILE_START, 1, 0, plan.inAdvance(moved));
    }

    private static void unheardTimeBelongsToMoves() {
        ListenPlan plan = plan(live());
        Now old = at(0, 0, 1);
        Now moved = at(0, 0, 2);
        eq(false, plan.nothingHeard(old, 179_999));
        task(Kind.VOICE, 0, 0, plan.atVoice(old));
        eq(false, plan.nothingHeard(moved, 1));
        eq(false, plan.nothingHeard(moved, 179_998));
        eq(true, plan.nothingHeard(moved, 1));
        eq(null, plan.atVoice(moved));
        eq(180_000L, plan.noTextHeard(moved));
        eq(true, plan.mismatch(2));
        eq(-1L, plan.noTextHeard(moved));
        task(Kind.VOICE, 0, 0, plan.atVoice(at(0, 0, 3)));
    }

    private static void englishIsCountedAndReportedOnce() {
        ListenPlan plan = plan(heard());
        Now old = at(0, 0, 1);
        Now moved = at(0, 0, 2);
        plan.heard(words(299, "bonjour"));
        eq(null, plan.notEnglish(old));
        plan.heard(words(1, "bonjour"));
        eq(new English(0, 300), plan.notEnglish(old));
        eq(null, plan.notEnglish(old));
        eq(true, plan.mismatch(1));
        eq(null, plan.atVoice(old));
        task(Kind.VOICE, 0, 0, plan.atVoice(moved));
        plan.heard(words(285, "bonjour"));
        plan.heard(words(15, "THE"));
        eq(null, plan.notEnglish(moved));
        plan.heard(words(1, "bonjour"));
        eq(new English(15, 301), plan.notEnglish(moved));
    }

    private static void voiceMayBeBehind() {
        ListenPlan plan = plan(live());
        eq(true, plan.goOn(at(0, 79_999, 2), Kind.VOICE, 0, 60_000));
        eq(true, plan.goOn(at(0, 80_000, 2), Kind.VOICE, 0, 60_000));
        eq(false, plan.goOn(at(0, 80_001, 2), Kind.VOICE, 0, 60_000));
    }

    private static void urgentWhileLessThanTwentySecondsAhead() {
        LiveMap sound = live();
        ListenPlan plan = plan(sound);
        stretch(sound, 0, 0, 20_000);
        eq(false, plan.urgent(at(0, 0, 1)));
        eq(true, plan.urgent(at(0, 1, 1)));
    }

    /** Without a text the words must reach back to the voice, unless the sound begins or was already heard up to there. */
    private static void aLeadBeforeTheVoice() {
        HeardText sound = heard();
        ListenPlan plan = plan(sound);
        by(50_000, task(Kind.VOICE, 0, 40_000, plan.atVoice(at(0, 50_000, 1))));
        by(-1, task(Kind.VOICE, 0, 0, plan.atVoice(at(0, 5_000, 1))));
        stretch(sound, 0, 0, 45_000);
        by(-1, task(Kind.VOICE, 0, 45_000, plan.atVoice(at(0, 50_000, 1))));
    }

    private static void theEndOfAFile() {
        HeardText sound = heard();
        ListenPlan plan = plan(sound);
        Now now = at(1, 0, 1);
        plan.tried(Kind.FILE_START, 0);
        by(Long.MAX_VALUE, task(Kind.FILE_END, 0, 1_190_000, plan.inAdvance(now)));
        stretch(sound, 0, 1_185_000, 1_195_000);
        by(-1, task(Kind.FILE_END, 0, 1_195_000, plan.inAdvance(now)));
        stretch(sound, 0, 1_195_000, 1_199_500);   // the last second does not count
        task(Kind.FILE_START, 1, 0, plan.inAdvance(now));

        Troubles troubles = new Troubles();
        troubles.skipped(0, 1_190_000, 1_192_000, 1);
        plan = new ListenPlan(heard(), 2, new int[0], troubles);
        plan.tried(Kind.FILE_START, 0);
        by(-1, task(Kind.FILE_END, 0, 1_192_000, plan.inAdvance(now)));
    }

    /** The number before it may have been lost; after the last file there is no chapter for it to belong to. */
    private static void aNameAloneAtTheEnd() {
        HeardText sound = heard();
        ListenPlan plan = plan(sound);
        for (int file = 0; file < 2; file++) {
            plan.tried(Kind.FILE_START, file);
            HeardRun run = new HeardRun(sound, file, 1_195_000, -1);
            run.hear(1_195_000, new String[]{" HOLDEN."}, new float[]{0}, new float[5000], 1000, 1_195_000);
            run.fileEnded(1_200_000, 1_200_000);
        }
        Now now = at(1, 0, 1);
        task(Kind.FILE_END, 0, 1_190_000, plan.inAdvance(now));
        plan.tried(Kind.FILE_END, 0);
        task(Kind.REST, 1, 0, plan.inAdvance(now));
    }

    private static void theStartGivesWayAtFifteenSeconds() {
        HeardText sound = heard();
        ListenPlan plan = plan(sound);
        plan.tried(Kind.FILE_START, 0);
        eq(false, plan.goOn(at(1, 0, 1), Kind.FILE_START, 0, 15_000));   // the voice needs it, and the title is over
        task(Kind.FILE_END, 0, 1_190_000, plan.inAdvance(at(1, 0, 1)));
        stretch(sound, 1, 0, 900_000);
        eq(true, plan.goOn(at(1, 0, 1), Kind.FILE_START, 0, 14_999));
        eq(false, plan.goOn(at(1, 0, 1), Kind.FILE_START, 0, 15_000));
    }

    private static void theRestGivesWayToTheVoice() {
        HeardText sound = heard();
        ListenPlan plan = plan(sound);
        stretch(sound, 1, 0, 900_000);
        Place voice = new Place(1, 0, 1, true), paused = new Place(1, 0, 1, false);
        for (Kind kind : List.of(Kind.REST, Kind.CHAPTER)) {
            eq(true, plan.goOn(at(1, 0, 1), kind, 0, 500_000));
            eq(true, plan.goOn(new Now(true, paused, true, true, -1), kind, 0, 500_000));
            eq(false, plan.goOn(new Now(true, paused, false, true, -1), kind, 0, 500_000));
            eq(false, plan.goOn(new Now(false, voice, true, true, -1), kind, 0, 500_000));
            eq(false, plan.goOn(new Now(true, null, true, true, -1), kind, 0, 500_000));
            eq(false, plan.goOn(at(0, 0, 2), kind, 0, 500_000));
        }
    }

    private static void nothingWithoutAPlace() {
        Now nowhere = new Now(true, null, true, true, -1);
        ListenPlan plan = plan(heard());
        plan.heard(words(300, "bonjour"));
        eq(false, plan.urgent(nowhere));
        eq(null, plan.notEnglish(nowhere));
        eq(false, plan.nothingHeard(nowhere, 180_000));
        eq(false, plan.nothingHeard(at(0, 0, 1), 180_000));   // no text to compare with
        eq(false, plan(live()).nothingHeard(nowhere, 180_000));
    }

    private static HeardText heard() {
        return lengths(new HeardText("book", List.of("one", "two"), new long[]{1, 1}));
    }

    private static LiveMap live() {
        return lengths(new LiveMap(new BookWords(List.of("the words of the book")), "book", List.of("one", "two"), new long[]{1, 1}));
    }

    private static <T extends Listened<?>> T lengths(T sound) {
        for (int file = 0; file < sound.files(); file++) sound.setDuration(file, 1_200_000);
        return sound;
    }

    private static ListenPlan plan(Listened<?> sound) {
        return new ListenPlan(sound, sound.files(), new int[0], new Troubles());
    }

    private static Now at(int file, long ms, int moves) {
        return new Now(true, new Place(file, ms, moves, true), false, true, -1);
    }

    private static void stretch(Listened<?> sound, int file, long from, long to) {
        new HeardRun(sound, file, from, -1).joined(to);
    }

    private static List<HeardText.Word> words(int count, String word) {
        return Collections.nCopies(count, new HeardText.Word("", word, "", 0, 0, 0));
    }

    private static void by(long want, Task task) { eq(want, task.by()); }

    private static Task task(Kind kind, int file, long ms, Task task) {
        if (task == null) throw new AssertionError("want " + kind + " at " + file + ":" + ms + ", is null");
        eq(kind, task.kind());
        eq(new Listened.Point(file, ms), task.from());
        return task;
    }

    private static void eq(Object want, Object is) {
        if (!Objects.equals(want, is)) throw new AssertionError("want " + want + ", is " + is);
    }
}
