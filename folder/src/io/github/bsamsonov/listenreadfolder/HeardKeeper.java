package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.Listened;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps what is heard: when it is written to the file of the book and copied to its folder, and what must not be written any
 * more. {@code MapMaker} listens and says which book is open.
 * <p>
 * The locks are taken in this order: {@link FolderCopy#lock} of the file, the job, those of the writing itself. The worker saves
 * without the first one: a folder that does not answer would stop the listening for all books.
 * The lock of {@code MapMaker} is taken while the first one is held, never the other way round.
 */
public final class HeardKeeper<J extends HeardKeeper.Job> {
    public static final long RETRY_MS = 1000;
    private static final long SAVE_MS = 60_000;

    /** An open book. What is heard is added holding the job. */
    public static class Job {
        public final String key;
        public final Listened<?> sound;
        final File file;
        /** null: the book has no folder to keep a copy in. */
        final FolderCopy folder;
        /** Something is heard that is not in the file yet. Set after the change. */
        public volatile boolean unsaved;
        /** The file is not to be written any more. Read and written holding the job. */
        public volatile boolean discarded;
        /** The last writing, also one that failed. */
        volatile long savedAt;
        volatile boolean failed;
        final AtomicBoolean queued = new AtomicBoolean();
        /** A new try is on its way. Used holding the list of those not written. */
        boolean retrying;

        public Job(String key, Listened<?> sound, File file, FolderCopy folder) {
            this.key = key;
            this.sound = sound;
            this.file = file;
            this.folder = folder;
        }
    }

    public interface Outside {
        /** Goes on in sleep too. */
        long now();
        void write(Listened<?> sound, File file) throws IOException;
        /** Runs the tasks of one book one after another, not on this thread. */
        void queue(String key, Runnable task);
        /** Runs a short task after so much time. */
        void later(Runnable task, long ms);
        /** The sound of a book is not what it was. */
        void changed();
        void failed(String what, Exception e);
    }

    /** The lock of {@code MapMaker}, under which its worker chooses what to do. */
    private final Object lock;
    private final Outside outside;
    private final Set<J> pending = ConcurrentHashMap.newKeySet();
    /** Written on the main thread, under the lock. */
    private volatile J job;
    /** The job listened to last; its words may be not in the file yet. Written by the worker. */
    private volatile J worked;

    public HeardKeeper(Object lock, Outside outside) {
        this.lock = lock;
        this.outside = outside;
    }

    /** The open book; null: none. */
    public J job() { return job; }

    /** Another book is open now, null: none. also: what else changes with it for the worker. */
    public void open(J next, Runnable also) {
        J old = job;
        boolean left;
        synchronized (lock) {
            job = next;
            also.run();
            left = reserve(old);   // the worker may take the next one at once: the old one must be found by jobs()
        }
        if (left) write(old);
        publish(next);
    }

    /** The worker begins with this job. Under the lock: a job closed right now must be found by {@link #jobs}. */
    public void working(J j) {
        synchronized (lock) { worked = j; }
    }

    /** Those that may have something to write. */
    Set<J> jobs() {
        synchronized (lock) {   // not between two books: the closed one would be in none of the three
            Set<J> all = new HashSet<>(pending);
            if (job != null) all.add(job);
            if (worked != null) all.add(worked);
            return all;
        }
    }

    /** Saves what is still open for this file before reading it again. Not on the main thread. */
    public void restore(FolderCopy folder, Listened<?> sound) throws IOException {
        synchronized (FolderCopy.lock(folder.file)) {
            finish(folder.file);
            try { folder.restore(sound); } finally { outside.changed(); }
        }
    }

    /** The same for a book that has another text now, or none: {@link FolderCopy#leaveOtherText}. Not on the main thread. */
    public void leave(FolderCopy folder) throws IOException {
        synchronized (FolderCopy.lock(folder.file)) {
            finish(folder.file);
            try { folder.leaveOtherText(); } finally { outside.changed(); }
        }
    }

    private void finish(File file) {
        for (J last : jobs()) if (last.file.equals(file)) {
            synchronized (last) {
                last.failed = false;   // no time to wait for the next try
                save(last);
                last.discarded = true;   // a restored copy must not be overwritten by the old job
            }
        }
    }

    /** Stops all saves of the file; a folder operation already under way is checked on the worker. */
    public void discard(File file) {
        for (J j : jobs()) if (j.file.equals(file)) synchronized (j) { j.discarded = true; }
    }

    /** Whether this is the open book and nothing of it is written any more. */
    public boolean retired(Listened<?> sound) {
        J j = job;
        return j != null && j.sound == sound && j.discarded;
    }

    /**
     * Writes what is not in the file yet and copies the file to the folder, on the thread of the book. After a failure the job stays
     * in the list, and this is done again until the words are written.
     */
    public void publish(J j) {
        if (reserve(j)) write(j);
    }

    /** Adds the job to those to be written; false if there is nothing to do or it is on its way. */
    private boolean reserve(J j) {
        if (j == null) return false;
        synchronized (pending) {
            if (j.discarded) {
                if (!j.queued.get() && !j.retrying) pending.remove(j);
                return false;
            }
            if (!j.queued.compareAndSet(false, true)) return false;
            pending.add(j);
            return true;
        }
    }

    private void write(J j) {
        outside.queue(j.key, () -> {
            try {
                synchronized (FolderCopy.lock(j.file)) {
                    j.queued.set(false);
                    if (j.discarded) return;
                    save(j);   // waits for the worker if it is writing right now: that may fail
                    if (j.failed) return;   // the folder is asked after the words are safe: it may not answer
                    if (j.folder != null && j.folder.save(() -> j.discarded) == FolderCopy.Result.GONE) {
                        synchronized (j) { j.discarded = true; }
                        try { j.folder.forget(); } finally { outside.changed(); }
                    }
                }
            } catch (IOException e) {
                outside.failed("cannot keep the folder copy", e);
            } finally {
                letGo(j);
            }
        });
    }

    private void letGo(J j) {
        synchronized (pending) {
            if (j.queued.get() || j.retrying) return;   // until the next try comes the job must be found by jobs()
            if (!j.failed || j.discarded) {
                pending.remove(j);
                return;
            }
            j.retrying = true;
        }
        outside.later(() -> {
            synchronized (pending) { j.retrying = false; }
            publish(j);
        }, RETRY_MS);
    }

    /** Whether the words of the book listened to last are to be written before the worker begins with this one. */
    public boolean leftBehind(J next) { return worked != next && due(); }

    /** Whether the words of the book listened to last can be written now. */
    public boolean due() {
        return owing() && outside.now() - worked.savedAt >= RETRY_MS;
    }

    /** Whether the book listened to last has words that are not in the file. */
    public boolean owing() {
        J j = worked;
        return j != null && !j.discarded && j.unsaved;
    }

    /** Writes the words of the book listened to last. */
    public void keep() { keep(worked); }

    /** Writes the words of a book that may be not open any more. */
    public void keep(J j) {
        save(j);
        if (j != job) publish(j);
    }

    /** Whether so much time has passed since the last writing that the listening is to be interrupted by one. */
    public boolean minutePassed(J j) { return outside.now() - j.savedAt > SAVE_MS; }

    /** Not at once again after a failure: the words stay unsaved until the next try. */
    public void save(J j) {
        synchronized (j) {
            if (j.discarded || !j.unsaved || j.failed && outside.now() - j.savedAt < RETRY_MS) return;
            j.savedAt = outside.now();
            j.unsaved = false;
            try {
                outside.write(j.sound, j.file);
                j.failed = false;
            } catch (IOException e) {
                j.unsaved = true;
                j.failed = true;
                outside.failed("cannot keep the map", e);
            }
        }
    }
}
