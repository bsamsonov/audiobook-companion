package io.github.bsamsonov.audiobookcompanion;

import org.junit.Test;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public class RecognitionShowingTest extends TestRecognition {
    @Test public void showingDuringAHiddenTurnMakesTheVoiceFirst() throws Exception {
        Track first = track("first.wav", 90_000);
        Track voiceFile = track("voice.wav", 90_000);
        var sound = heard("showing", first, voiceFile);
        open("showing", sound, kept("showing"), first, voiceFile);
        quiet();

        var field = MapMaker.class.getDeclaredField("lock");
        field.setAccessible(true);
        Object lock = field.get(maker);
        Thread main = Thread.currentThread();
        var threads = ManagementFactory.getThreadMXBean();
        var held = new CountDownLatch(1);
        var holdSound = new FutureTask<Void>(() -> {
            synchronized (sound) {
                held.countDown();
                await("show blocked in look", () -> {
                    ThreadInfo info = threads.getThreadInfo(main.getId());
                    return info.getThreadState() == Thread.State.BLOCKED && info.getLockInfo() != null
                            && info.getLockInfo().getIdentityHashCode() == System.identityHashCode(lock);
                });
            }
            return null;
        });
        Thread holder = new Thread(holdSound, "hold-duration");
        holder.setDaemon(true);
        synchronized (lock) {
            holder.start();
            check(true, held.await(10, TimeUnit.SECONDS), "sound held");
            move("showing", 1, 0, false);
        }
        // The hidden turn has passed the voice and is reading the duration before choosing work in advance.
        await("worker reading the duration", () -> waitingFor(holder));
        wake(() -> maker.show(screen));
        holdSound.get(10, TimeUnit.SECONDS);

        equal("voice.wav", piece().file());
        equal(0L, piece().from());
    }
}
