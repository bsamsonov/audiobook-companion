package io.github.bsamsonov.listenreadfolder;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.bsamsonov.listenreadfolder.FolderPlace.Choice.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FolderPlaceEdgesTest {
    private static final String PHONE = "00000000000000a1";
    private static final String AUDIO = "chapter.mp3";
    private static final List<String> NAMES = List.of(AUDIO);
    private static final FolderPlace.Look MISSING = new FolderPlace.Look(
            new FolderPlace.Found(null, null, false), Set.of(AUDIO), true, null);

    public static void main(String[] args) {
        firstSecondIsWorthSaving();
        forwardAtTheLimitSurvivesDeletion();
        backwardAtTheLimitSurvivesDeletion();
        System.out.println("FolderPlaceEdgesTest: OK");
    }

    private static void firstSecondIsWorthSaving() {
        eq(NOTHING, choose(999, null, false));
        eq(WRITE, choose(1000, null, false));
    }

    private static void forwardAtTheLimitSurvivesDeletion() {
        var shared = shared();
        eq(FORGET, choose(shared.ms() + 999, shared, false));
        eq(WRITE, choose(shared.ms() + 1000, shared, false));
    }

    private static void backwardAtTheLimitSurvivesDeletion() {
        var shared = shared();
        eq(FORGET, choose(shared.ms() - 999, shared, true));
        eq(WRITE, choose(shared.ms() - 1000, shared, true));
        eq(FORGET, choose(shared.ms() - 59_999, shared, false));
        eq(WRITE, choose(shared.ms() - 60_000, shared, false));
    }

    private static FolderPlace.Shared shared() {
        return new FolderPlace.Shared(Map.of(PHONE, 1L), 0, 1, AUDIO, 100_000);
    }

    private static FolderPlace.Choice choose(long ms, FolderPlace.Shared shared, boolean heard) {
        var local = new FolderPlace.Local(true, new SavedPlaces.Place(0, ms), shared, PHONE);
        return FolderPlace.choose(local, MISSING, PHONE, heard, NAMES);
    }
}
