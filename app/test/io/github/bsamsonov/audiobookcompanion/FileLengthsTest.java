package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardRun;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadheard.SyncMap;

import java.util.ArrayList;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

public final class FileLengthsTest {
    private static final List<String> FILES = List.of("one", "two");
    private static final long[] SIZES = {1, 1};

    public static void main(String[] args) {
        unknownOnce();
        rebuildAfterLast();
        saveOnlyCovered();
        countedByIndex();
        knownBefore();
        nothingMeasured();
        System.out.println("FileLengthsTest: OK");
    }

    private static void unknownOnce() {
        HeardText sound = heard();
        List<Integer> measured = new ArrayList<>();
        FileLengths lengths = new FileLengths(sound, sound.files(), f -> { measured.add(f); return 0; },
                () -> true, () -> {}, () -> {});
        eq(0, lengths.unmeasured());
        eq(0L, lengths.length(0));
        eq(0L, lengths.length(0));
        eq(List.of(0), measured);
        eq(1, lengths.unmeasured());
    }

    private static void rebuildAfterLast() {
        LiveMap sound = live();
        SyncMap before = sound.snapshot();
        List<SyncMap> changes = new ArrayList<>();
        FileLengths lengths = new FileLengths(sound, sound.files(), f -> 10_000L * (f + 1),
                () -> true, () -> {}, () -> changes.add(sound.snapshot()));
        lengths.length(1);
        eq(true, before == sound.snapshot());
        eq(List.of(), changes);

        lengths.length(0);
        eq(false, before == sound.snapshot());
        eq(List.of(sound.snapshot()), changes);
        eq(-1, lengths.unmeasured());
    }

    private static void saveOnlyCovered() {
        HeardText sound = heard();
        int[] saves = {0};
        FileLengths lengths = new FileLengths(sound, sound.files(), f -> 10_000, () -> true, () -> saves[0]++, () -> {});
        lengths.length(0);
        eq(0, saves[0]);
        new HeardRun(sound, 0, 0, -1).joined(2000);
        lengths.length(1);
        eq(1, saves[0]);

        FileLengths unknown = new FileLengths(sound = heard(), sound.files(), f -> 0, () -> true, () -> saves[0]++, () -> {});
        new HeardRun(sound, 0, 0, -1).joined(2000);
        unknown.length(1);
        eq(1, saves[0]);
    }

    private static void countedByIndex() {
        LiveMap sound = live();
        sound.setDuration(0, 12_000);
        List<Long> times = new ArrayList<>();
        List<SyncMap> changes = new ArrayList<>();
        int[] saves = {0};
        FileLengths lengths = new FileLengths(sound, sound.files(), f -> 12_000,
                () -> true, () -> saves[0]++, () -> {
                    times.add(sound.duration(1));
                    changes.add(sound.snapshot());
                });
        lengths.exact(1, 17_000);
        eq(17_000L, sound.duration(1));
        eq(1, saves[0]);
        eq(List.of(12_000L, 17_000L), times);
        eq(false, changes.get(0) == changes.get(1));
        eq(sound.snapshot(), changes.get(1));
    }

    /** A length kept from the last time is not measured, and what the index counts nearly the same changes nothing. */
    private static void knownBefore() {
        LiveMap sound = live();
        sound.setDuration(0, 12_000);
        sound.setDuration(1, 12_000);
        FileLengths lengths = new FileLengths(sound, sound.files(), f -> { throw new AssertionError("file measured"); },
                () -> true, () -> { throw new AssertionError("saved"); }, () -> { throw new AssertionError("changed"); });
        eq(-1, lengths.unmeasured());
        eq(12_000L, lengths.length(0));
        lengths.exact(1, 12_100);
        eq(12_000L, sound.duration(1));
    }

    private static void nothingMeasured() {
        HeardText sound = heard();
        FileLengths lengths = new FileLengths(sound, sound.files(), f -> 0, () -> false, () -> {}, () -> {});
        eq(-1, lengths.unmeasured());
        eq(-1, lengths.unmeasured(false));
        eq(0, lengths.unmeasured(true));
    }

    private static HeardText heard() { return new HeardText("book", FILES, SIZES); }
    private static LiveMap live() { return new LiveMap(new BookWords(List.of("the words of the book")), "book", FILES, SIZES); }
}
