package io.github.bsamsonov.listenreadfolder;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Questions to a storage provider that may never answer. Whoever asks stops waiting after a time, the question itself goes on;
 * it is not asked a second time while it does.
 */
public final class FolderCalls {
    public static final class NoAnswerException extends IOException {
        NoAnswerException() { super("The folder does not answer"); }
    }

    private record Running(FutureTask<?> answer, long since) {}

    private final Map<Object, Running> running = new ConcurrentHashMap<>();
    private final ExecutorService threads = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "folder-call");
        t.setDaemon(true);
        return t;
    });

    /** @param patienceMs counted from the start of the question, also if it was asked earlier: a silent folder is waited for once */
    @SuppressWarnings("unchecked")
    public <T> T ask(Object question, long patienceMs, Callable<T> call) throws IOException {
        Running asked;
        synchronized (this) {
            asked = running.get(question);
            if (asked == null || asked.answer.isDone()) {   // a late answer is of no use to the next one who asks
                FutureTask<T> task = new FutureTask<>(call) {
                    @Override protected void done() { running.computeIfPresent(question, (q, r) -> r.answer == this ? null : r); }
                };
                running.put(question, asked = new Running(task, System.nanoTime()));
                threads.execute(task);
            }
        }
        long left = patienceMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - asked.since);
        try {
            return (T) asked.answer.get(Math.max(0, left), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new NoAnswerException();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            if (e.getCause() instanceof RuntimeException r) throw r;
            if (e.getCause() instanceof Error error) throw error;
            throw new IOException(e.getCause());
        }
    }
}
