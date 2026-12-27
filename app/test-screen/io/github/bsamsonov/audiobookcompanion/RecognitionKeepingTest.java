package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Listened;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class RecognitionKeepingTest extends TestRecognition {
    @Test public void theSaveAndTheEndOfAPieceAgree() throws Exception {
        Track audio = track("keeping.wav", 80_000).say(500, 200, "the first").say(5200, 200, "the second");
        StoppedFile disk = new StoppedFile(kept("keeping"));
        open("keeping", heard("keeping", audio), disk, audio);
        move("keeping", 0, 0, true);
        wake(() -> maker.show(screen));
        release();
        Piece second = piece();

        disk.stop = true;
        wake(() -> maker.hide(screen));
        try {
            await("the save on its way to disk", () -> disk.writer != null);
            release();
            await("the piece waiting for the save", () -> waitingFor(disk.writer) || pieces.size() > 2);
            equal(2, pieces.size());
        } finally {
            disk.go.countDown();
        }

        Piece third = piece();
        var onDisk = saved(disk, heard("keeping", audio));
        equal(List.of("the", "first"), words(onDisk));
        equal(new Listened.Point(0, second.from()), onDisk.missing(0, 0));
        move("keeping", 0, third.from(), false);
        finish();
        restart();

        var readAgain = saved(disk, heard("keeping", audio));
        equal(List.of("the", "first", "the", "second"), words(readAgain));
        long reached = third.to();
        equal(new Listened.Point(0, reached), readAgain.missing(0, 0));
        open("keeping", readAgain, disk, audio);
        move("keeping", 0, 0, true);
        equal(reached, piece().from());
        finish();
        equal(List.of("the", "first", "the", "second"), words(saved(disk, heard("keeping", audio))));
    }

    @Test public void aRefusedSaveIsWrittenLater() throws Exception {
        Track audio = track("retry-save.wav", 8000).say(1000, 200, "the first");
        var disk = kept("retry-save");
        Files.writeString(disk.getParentFile().toPath(), "directory temporarily unavailable");
        open("retry-save", heard("retry-save", audio), disk, audio);
        move("retry-save", 0, 0, true);
        finish();
        check(false, disk.isFile(), "the save refused by the filesystem");

        Files.delete(disk.getParentFile().toPath());
        pass(1000);
        quiet();
        equal(List.of("the", "first"), words(saved(disk, heard("retry-save", audio))));
        equal(null, saved(disk, heard("retry-save", audio)).missing(0, 0));
    }

    @Test public void savesAfterAMinuteWithTheScreenOn() throws Exception {
        Track audio = track("minute.wav", 120_000).say(1000, 200, "the first").say(5200, 200, "the second");
        var disk = kept("minute");
        open("minute", heard("minute", audio), disk, audio);
        wake(() -> maker.show(screen));
        move("minute", 0, 0, true);
        release();
        Piece second = piece();
        pass(60_001);
        release();
        piece();

        var onDisk = saved(disk, heard("minute", audio));
        equal(List.of("the", "first", "the", "second"), words(onDisk));
        equal(new Listened.Point(0, second.to()), onDisk.missing(0, 0));
    }

    @Test public void savesTheLastPieceAndEndOfFile() throws Exception {
        Track audio = track("short.wav", 11_600).say(10_500, 200, "the end");
        var disk = kept("short");
        open("short", heard("short", audio), disk, audio);
        move("short", 0, 0, true);
        finish();

        var onDisk = saved(disk, heard("short", audio));
        equal(List.of("the", "end"), words(onDisk));
        equal(11_600L, onDisk.heardTo(0, 0));
        check(true, onDisk.snapshot().get(0).toEnd(), "the end of file saved");
    }

    /** Holds the real writer at its destination check, after it has taken the snapshot. */
    private static final class StoppedFile extends File {
        volatile boolean stop;
        volatile Thread writer;
        final CountDownLatch go = new CountDownLatch(1);

        StoppedFile(File file) { super(file.getPath()); }

        @Override public boolean isFile() {
            if (stop && writer == null) {
                writer = Thread.currentThread();
                try {
                    if (!go.await(60, TimeUnit.SECONDS)) throw new AssertionError("save was not let go");
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
            return super.isFile();
        }
    }
}
