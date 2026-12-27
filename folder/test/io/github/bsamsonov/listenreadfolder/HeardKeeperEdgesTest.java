package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;

import java.io.File;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.Set;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class HeardKeeperEdgesTest {
    public static void main(String[] args) {
        discardedJobStaysUntilItsTurn();
        System.out.println("HeardKeeperEdgesTest: OK");
    }

    private static void discardedJobStaysUntilItsTurn() {
        var outside = new Outside();
        var keeper = new HeardKeeper<HeardKeeper.Job>(new Object(), outside);
        var sound = new HeardText("Book", List.of("chapter.mp3"), new long[]{100});
        var job = new HeardKeeper.Job("book", sound, new File("heard.tsv"), null);
        keeper.open(job, () -> {});
        keeper.open(null, () -> {});
        keeper.discard(job.file);
        keeper.publish(job);
        eq(Set.of(job), keeper.jobs());
        eq(1, outside.tasks.size());
        outside.tasks.remove().run();
        eq(Set.of(), keeper.jobs());
    }

    private static final class Outside implements HeardKeeper.Outside {
        final Queue<Runnable> tasks = new ArrayDeque<>();

        @Override public long now() { return 0; }
        @Override public void write(Listened<?> sound, File file) { throw new AssertionError("Unexpected write"); }
        @Override public void queue(String key, Runnable task) { tasks.add(task); }
        @Override public void later(Runnable task, long ms) { throw new AssertionError("Unexpected retry"); }
        @Override public void changed() { throw new AssertionError("Unexpected change"); }
        @Override public void failed(String what, Exception e) { throw new AssertionError(what, e); }
    }
}
