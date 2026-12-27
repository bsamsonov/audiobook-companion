package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** The tests wait for a task from the moment it is given, not from the moment its worker wakes up. */
public class TestQueuesTest {
    @Test public void aTaskOfASleepingWorkerIsSeen() {
        KeyedSerial serial = new KeyedSerial("test");
        AtomicInteger done = new AtomicInteger();
        for (int i = 1; i <= 2_000; i++) {
            serial.execute("book", done::incrementAndGet);
            while (TestQueues.waiting(serial)) Thread.onSpinWait();
            assertEquals(i, done.get());
        }
    }

    @Test public void aTaskBehindAnotherOneIsSeen() throws InterruptedException {
        ExecutorService one = Executors.newSingleThreadExecutor();
        CountDownLatch started = new CountDownLatch(1), end = new CountDownLatch(1);
        one.execute(() -> {
            started.countDown();
            try { end.await(); } catch (InterruptedException e) { throw new AssertionError(e); }
        });
        started.await();
        assertFalse(TestQueues.waiting(one));   // its worker is seen at work
        one.execute(() -> {});
        assertTrue(TestQueues.waiting(one));
        end.countDown();
        one.shutdown();
    }
}
