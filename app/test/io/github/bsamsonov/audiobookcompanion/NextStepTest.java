package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.ListenPlan.Kind;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Now;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Place;
import io.github.bsamsonov.audiobookcompanion.NextStep.What;
import io.github.bsamsonov.listenreadfolder.HeardKeeper;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardRun;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

public final class NextStepTest {
    private static final int MOVES = 3;
    private static final long UNHEARD_MS = 180_250, DURATION_MS = 1_200_000;
    private static final List<String> FILES = List.of("one", "two");
    private static final long[] SIZES = {1, 1};
    private static final Now PLAYING = new Now(true, new Place(1, 0, MOVES, true), false, true, -1);
    private static final Now HIDDEN = new Now(true, new Place(1, 0, MOVES, false), false, true, -1);
    private static final Now NO_BOOK = new Now(false, null, false, true, -1);

    public static void main(String[] args) {
        leftBeforeSearch();
        leftLeavesPlanAlone();
        searchBeforeVoice();
        discardedSearch();
        voiceBeforeLength();
        lengthBeforeAdvance();
        advanceBeforeMismatch();
        mismatchBeforeSave();
        saveBeforeRelease();
        releaseBeforeWait();
        removedModel();
        nothingMeasured();
        modelDeadline();
        owedWait();
        noBook();
        System.out.println("NextStepTest: OK");
    }

    private static void leftBeforeSearch() {
        Keeping keeping = new Keeping();
        keeping.left = true;
        int[] asked = {0};
        eq(What.KEEP, NextStep.choose(null, null, NO_BOOK, () -> { asked[0]++; return false; }, keeping, null).what());
        eq(0, asked[0]);
        keeping.left = false;
        eq(What.SEARCH, NextStep.choose(null, null, NO_BOOK, () -> false, keeping, null).what());
    }

    private static void leftLeavesPlanAlone() {
        Book b = new Book(live());
        Keeping keeping = new Keeping();
        keeping.left = true;
        eq(true, b.plan.nothingHeard(PLAYING, UNHEARD_MS));
        eq(What.KEEP, NextStep.choose(b.plan, b.lengths, PLAYING, null, keeping, null).what());
        eq(false, b.plan.mismatch(MOVES));
        var first = new Book(b.sound).plan.inAdvance(PLAYING);
        eq(Kind.CHAPTER, first.kind());
        keeping.left = false;
        eq(first, NextStep.choose(b.plan, b.lengths, PLAYING, null, keeping, null).task());
    }

    private static void searchBeforeVoice() {
        Book b = new Book(heard());
        eq(What.SEARCH, NextStep.choose(b.plan, b.lengths, PLAYING, () -> false, new Keeping(), null).what());
        listens(Kind.VOICE, b.choose(PLAYING));
    }

    private static void discardedSearch() {
        Book b = new Book(heard());
        NextStep step = NextStep.choose(b.plan, b.lengths, PLAYING, () -> true, new Keeping(), null);
        listens(Kind.VOICE, step);
    }

    private static void voiceBeforeLength() {
        Book b = new Book(heard());
        listens(Kind.VOICE, b.choose(PLAYING));
        NextStep length = b.choose(HIDDEN);
        eq(What.LENGTH, length.what());
        eq(0, length.file());
    }

    private static void lengthBeforeAdvance() {
        Book b = new Book(heard());
        new HeardRun(b.sound, 1, 0, -1).joined(200_000);
        eq(What.LENGTH, b.choose(PLAYING).what());
        b.sound.setDuration(0, DURATION_MS);
        listens(Kind.FILE_START, b.choose(PLAYING));
    }

    private static void advanceBeforeMismatch() {
        Book b = new Book(live());
        eq(true, b.plan.nothingHeard(PLAYING, UNHEARD_MS));
        listens(Kind.CHAPTER, b.choose(PLAYING));
        eq(false, b.plan.mismatch(MOVES));
        while (b.plan.inAdvance(PLAYING) != null) { /* try the rest */ }
        eq(What.NOT_THIS_TEXT, b.choose(PLAYING).what());
    }

    private static void mismatchBeforeSave() {
        Book b = new Book(live());
        for (int f = 0; f < b.sound.files(); f++) new HeardRun(b.sound, f, 0, -1).fileEnded(DURATION_MS, DURATION_MS);
        eq(true, b.plan.nothingHeard(PLAYING, UNHEARD_MS));
        Keeping keeping = new Keeping();
        keeping.due = true;
        eq(new NextStep(What.NOT_THIS_TEXT, null, -1, UNHEARD_MS),
                NextStep.choose(b.plan, b.lengths, PLAYING, null, keeping, null));
        eq(0, keeping.dueChecks);
        eq(What.KEEP, NextStep.choose(b.plan, b.lengths, PLAYING, null, keeping, null).what());
    }

    private static void saveBeforeRelease() {
        Keeping keeping = new Keeping();
        keeping.due = true;
        eq(What.KEEP, NextStep.choose(null, null, NO_BOOK, null, keeping, () -> 0).what());
        keeping.due = false;
        eq(What.RELEASE, NextStep.choose(null, null, NO_BOOK, null, keeping, () -> 0).what());
    }

    private static void releaseBeforeWait() {
        Keeping keeping = new Keeping();
        keeping.owing = true;
        eq(What.RELEASE, NextStep.choose(null, null, NO_BOOK, null, keeping, () -> 0).what());
        eq(0, keeping.owingChecks);
    }

    private static void removedModel() {
        Now removed = new Now(false, null, false, false, -1);
        eq(What.RELEASE, NextStep.choose(null, null, removed, null, new Keeping(), () -> 10_000).what());
    }

    /** Files with an unknown length are left alone without a model, and in a book thrown away. */
    private static void nothingMeasured() {
        Book b = new Book(heard());
        Now noModel = new Now(true, HIDDEN.place(), false, false, -1), discarded = new Now(false, HIDDEN.place(), false, true, -1);
        eq(What.LENGTH, b.choose(HIDDEN).what());
        waitFor(0, b.choose(noModel));
        waitFor(0, b.choose(discarded));
        eq(What.RELEASE, NextStep.choose(b.plan, b.lengths, noModel, null, new Keeping(), () -> 10_000).what());
        waitFor(10_000, NextStep.choose(b.plan, b.lengths, discarded, null, new Keeping(), () -> 10_000));
    }

    private static void modelDeadline() {
        Keeping keeping = new Keeping();
        waitFor(1, NextStep.choose(null, null, NO_BOOK, null, keeping, () -> 1));
        eq(What.RELEASE, NextStep.choose(null, null, NO_BOOK, null, keeping, () -> 0).what());
        eq(What.RELEASE, NextStep.choose(null, null, NO_BOOK, null, keeping, () -> -1).what());
    }

    private static void owedWait() {
        long retry = HeardKeeper.RETRY_MS;
        Keeping keeping = new Keeping();
        keeping.owing = true;
        waitFor(retry, NextStep.choose(null, null, NO_BOOK, null, keeping, null));
        waitFor(retry, NextStep.choose(null, null, NO_BOOK, null, keeping, () -> retry + 1));
        waitFor(1, NextStep.choose(null, null, NO_BOOK, null, keeping, () -> 1));
    }

    private static void noBook() {
        waitFor(0, NextStep.choose(null, null, NO_BOOK, null, new Keeping(), null));
        waitFor(50_000, NextStep.choose(null, null, NO_BOOK, null, new Keeping(), () -> 50_000));
    }

    private static void listens(Kind kind, NextStep step) {
        eq(What.LISTEN, step.what());
        eq(kind, step.task().kind());
    }

    private static void waitFor(long ms, NextStep step) { eq(new NextStep(What.WAIT, null, -1, ms), step); }

    private static HeardText heard() {
        HeardText sound = new HeardText("book", FILES, SIZES);
        sound.setDuration(1, DURATION_MS);
        return sound;
    }

    private static LiveMap live() {
        LiveMap sound = new LiveMap(new BookWords(List.of("word ".repeat(256))), "book", FILES, SIZES);
        for (int f = 0; f < sound.files(); f++) sound.setDuration(f, DURATION_MS);
        return sound;
    }

    private static final class Book {
        final Listened<?> sound;
        final ListenPlan plan;
        final FileLengths lengths;

        Book(Listened<?> sound) {
            this.sound = sound;
            plan = new ListenPlan(sound, sound.files(), new int[0], new Troubles());
            lengths = new FileLengths(sound, sound.files(), f -> { throw new AssertionError("file measured"); },
                    () -> true, () -> {}, () -> {});
        }

        NextStep choose(Now now) { return NextStep.choose(plan, lengths, now, null, new Keeping(), null); }
    }

    private static final class Keeping implements NextStep.Keeping {
        boolean left, due, owing;
        int dueChecks, owingChecks;

        @Override public boolean leftBehind() { return left; }
        @Override public boolean due() { dueChecks++; return due; }
        @Override public boolean owing() { owingChecks++; return owing; }
    }
}
