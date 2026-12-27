package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderCalls;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

final class FolderCallsTest {
    public static void main(String[] args) throws Exception {
        FolderCalls calls = new FolderCalls();
        check("name".equals(calls.ask("a", 10_000, () -> "name")), "answer");
        check(calls.ask("a", 10_000, () -> null) == null, "null is an answer, and the earlier one is not kept");

        for (int i = 0; i < 20_000; i++) {   // asked again while the thread of the last question is still finishing
            int now = i;
            check(calls.ask("again", 10_000, () -> now) == now, "the answer to an earlier question");
        }

        CountDownLatch answer = new CountDownLatch(1);
        AtomicInteger asked = new AtomicInteger();
        silent(calls, 50, answer, asked);
        // Not asked again and not waited for again: the time counts from the first question
        long start = System.nanoTime();
        silent(calls, 50, answer, asked);
        check(System.nanoTime() - start < 5_000_000_000L, "waited again");
        check(asked.get() == 1, "asked twice");
        check("b".equals(calls.ask("b", 10_000, () -> "b")), "another folder");
        // With more patience the running question is joined
        answer.countDown();
        String joined = calls.ask("silent", 60_000, () -> "new");
        check(joined.equals("late") || joined.equals("new"), "joined");

        try {
            calls.ask("c", 10_000, () -> { throw new FileNotFoundException("c"); });
            throw new AssertionError("no exception");
        } catch (FileNotFoundException expected) {}
        try {
            calls.ask("c", 10_000, () -> { throw new SecurityException("c"); });
            throw new AssertionError("no exception");
        } catch (SecurityException expected) {}
        rest(calls);
        System.out.println("FolderCallsTest: OK");
    }

    /** Whoever asks second waits only for what is left of his time, counted from the first question. */
    private static void rest(FolderCalls calls) throws IOException {
        CountDownLatch never = new CountDownLatch(1);
        long first = System.nanoTime();
        silent(calls, "slow", 700, never);
        long second = System.nanoTime();
        silent(calls, "slow", 1_100, never);
        long end = System.nanoTime();
        never.countDown();
        check(end - first >= 1_100_000_000L, "the rest was not waited for");
        check(end - second < 900_000_000L, "the time was counted anew");
    }

    private static void silent(FolderCalls calls, String question, long patience, CountDownLatch answer) throws IOException {
        try {
            calls.ask(question, patience, () -> {
                answer.await();
                return "late";
            });
            throw new AssertionError("an answer");
        } catch (FolderCalls.NoAnswerException expected) {}
    }

    private static void silent(FolderCalls calls, long patience, CountDownLatch answer, AtomicInteger asked) throws IOException {
        try {
            calls.ask("silent", patience, () -> {
                asked.incrementAndGet();
                answer.await();
                return "late";
            });
            throw new AssertionError("an answer");
        } catch (FolderCalls.NoAnswerException expected) {}
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
