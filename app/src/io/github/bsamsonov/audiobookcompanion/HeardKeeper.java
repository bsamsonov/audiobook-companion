package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps what is heard: when it is written to the file of the book and copied to its folder, and what must not be written any
 * more. {@link MapMaker} listens and says which book is open.
 * <p>
 * The locks are taken in this order: {@link FolderCopy#lock} of the file, the job, those of the writing itself. The worker saves
 * without the first one: a folder that does not answer would stop the listening for all books.
 */
final class HeardKeeper<J extends HeardKeeper.Job> {
    static final long RETRY_MS = 1000;
    private static final long SAVE_MS = 60_000;

    /** An open book. What is heard is added holding the job. */
    static class Job {
        final String key;
        final Listened<?> sound;
        final File file;
        /** null: the book has no folder to keep a copy in. */
        final FolderCopy folder;
        /** Something is heard that is not in the file yet. Set after the change. */
        volatile boolean unsaved;
        /** The file is not to be written any more. Read and written holding the job. */
        volatile boolean discarded;
        volatile long savedAt;
        final AtomicBoolean queued = new AtomicBoolean();

        Job(String key, Listened<?> sound, File file, FolderCopy folder) {
            this.key = key;
            this.sound = sound;
            this.file = file;
            this.folder = folder;
        }
    }

    interface Outside {
        /** Goes on in sleep too. */
        long now();
        void write(Listened<?> sound, File file) throws IOException;
        /** Runs the tasks of one book one after another, not on this thread. */
        void queue(String key, Runnable task);
        /** The sound of a book is not what it was. */
        void changed();
        void failed(String what, Exception e);
    }

    /** The lock of {@link MapMaker}, under which its worker chooses what to do. */
    private final Object lock;
    private final Outside outside;
    private final Set<J> pending = ConcurrentHashMap.newKeySet();
    /** Written on the main thread, under the lock. */
    private volatile J job;
    /** The job listened to last; its words may be not in the file yet. Written by the worker. */
    private volatile J worked;

    HeardKeeper(Object lock, Outside outside) {
        this.lock = lock;
        this.outside = outside;
    }

    /** The open book; null: none. */
    J job() { return job; }

    /** Another book is open now, null: none. also: what else changes with it for the worker. */
    void open(J next, Runnable also) {
        J old = job;
        synchronized (lock) {
            job = next;
            also.run();
        }
        publish(old);
        publish(next);
    }

    /** The worker begins with this job. Under the lock: a job closed right now must be found by {@link #jobs}. */
    void working(J j) {
        synchronized (lock) { worked = j; }
    }

    private Set<J> jobs() {
        Set<J> all = new HashSet<>(pending);
        J current = job, last = worked;
        if (current != null) all.add(current);
        if (last != null) all.add(last);
        return all;
    }

    /** Saves what is still open for this file before reading it again. Not on the main thread. */
    void restore(FolderCopy folder, Listened<?> sound) throws IOException {
        synchronized (FolderCopy.lock(folder.file)) {
            for (J last : jobs()) if (last.file.equals(folder.file)) {
                synchronized (last) {
                    save(last);
                    last.discarded = true;   // a restored copy must not be overwritten by the old job
                }
            }
            try { folder.restore(sound); } finally { outside.changed(); }
        }
    }

    /** Stops all saves of the file; a folder operation already under way is checked on the worker. */
    void discard(File file) {
        for (J j : jobs()) if (j.file.equals(file)) synchronized (j) { j.discarded = true; }
    }

    /** Whether this is the open book and nothing of it is written any more. */
    boolean retired(Listened<?> sound) {
        J j = job;
        return j != null && j.sound == sound && j.discarded;
    }

    /** Writes what is not in the file yet and copies the file to the folder, on the thread of the book. */
    void publish(J j) {
        if (j == null || j.discarded) return;
        synchronized (pending) {
            if (!j.queued.compareAndSet(false, true)) return;
            pending.add(j);
        }
        outside.queue(j.key, () -> {
            try {
                synchronized (FolderCopy.lock(j.file)) {
                    j.queued.set(false);
                    if (j.discarded) return;
                    if (j.unsaved) save(j);
                    if (j.folder != null && j.folder.save(() -> j.discarded) == FolderCopy.Result.GONE) {
                        synchronized (j) { j.discarded = true; }
                        try { j.folder.forget(); } finally { outside.changed(); }
                    }
                }
            } catch (IOException e) {
                outside.failed("cannot keep the folder copy", e);
            } finally {
                synchronized (pending) { if (!j.queued.get()) pending.remove(j); }
            }
        });
    }

    /** Whether the words of the book listened to last are to be written before the worker begins with this one. */
    boolean leftBehind(J next) { return worked != next && due(); }

    /** Whether the words of the book listened to last can be written now. */
    boolean due() {
        return owing() && outside.now() - worked.savedAt >= RETRY_MS;
    }

    /** Whether the book listened to last has words that are not in the file. */
    boolean owing() {
        J j = worked;
        return j != null && !j.discarded && j.unsaved;
    }

    /** Writes the words of the book listened to last. */
    void keep() {
        J j = worked;
        save(j);
        if (j != job) publish(j);
    }

    /** Whether so much time has passed since the last writing that the listening is to be interrupted by one. */
    boolean minutePassed(J j) { return outside.now() - j.savedAt > SAVE_MS; }

    void save(J j) {
        synchronized (j) {
            if (j.discarded || !j.unsaved) return;
            j.savedAt = outside.now();
            j.unsaved = false;
            try {
                outside.write(j.sound, j.file);
            } catch (IOException e) {
                j.unsaved = true;
                outside.failed("cannot keep the map", e);
            }
        }
    }
}
