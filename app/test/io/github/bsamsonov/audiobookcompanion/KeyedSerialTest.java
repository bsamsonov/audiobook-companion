package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class KeyedSerialTest {
    public static void main(String[] args) throws Exception {
        KeyedSerial serial = new KeyedSerial("test-serial");
        CountDownLatch answer = new CountDownLatch(1), other = new CountDownLatch(1), all = new CountDownLatch(100);
        List<Integer> order = Collections.synchronizedList(new ArrayList<>());
        serial.execute("a", () -> await(answer));
        for (int i = 0; i < 100; i++) {
            int n = i;
            serial.execute("a", () -> {
                order.add(n);
                all.countDown();
            });
        }
        serial.execute("b", other::countDown);
        await(other);   // the silent folder a does not hold b
        check(order.isEmpty(), "a task did not wait for the earlier one of its book");
        check(threads() <= 2, "waiting tasks take threads");
        answer.countDown();
        await(all);
        for (int i = 0; i < 100; i++) check(order.get(i) == i, "order");

        // A failure goes to the handler of the thread, the next task still runs
        CountDownLatch failed = new CountDownLatch(1), next = new CountDownLatch(1);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> failed.countDown());
        serial.execute("c", () -> { throw new IllegalStateException("on purpose"); });
        serial.execute("c", next::countDown);
        await(failed);
        await(next);
        System.out.println("KeyedSerialTest: OK");
    }

    private static long threads() {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals("test-serial")).count();
    }

    private static void await(CountDownLatch latch) {
        try {
            check(latch.await(10, TimeUnit.SECONDS), "no end");
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
