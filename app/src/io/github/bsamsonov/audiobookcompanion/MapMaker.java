package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * Makes the {@link LiveMap} of the open book while it plays: listens ahead of the voice with the {@link SpeechModel} and finds
 * the words in the text. Without a text it keeps the words themselves ({@link HeardText}), and after the place of the voice it
 * listens to both ends of every file, where the headings are, and to the rest of the book. With a text it looks for the starts of
 * the chapters then ({@link ChapterSearch}).
 * One for the process; the methods are for the main thread, the work is done on one thread of its own.
 * <p>
 * To spare the battery a book with a text is done in rounds: when little is left ahead of the voice it makes a quarter of an
 * hour at once, on the slow cores, and lets go of the model. A book without a text is listened to until nothing is left, as long
 * as it plays or is on the screen. Nothing is done while the book is paused behind a dark screen or another app.
 */
final class MapMaker {
    private static final String TAG = "AudiobookCompanion";
    /** With so much left ahead of a playing voice the next round begins, and it ends with so much. */
    static final long PLAY_LOW_MS = 3 * 60_000, PLAY_GOAL_MS = 15 * 60_000;
    /** The same for a paused book on the screen: enough for the text to be there at once when it plays. */
    static final long PAUSE_LOW_MS = 30_000, PAUSE_GOAL_MS = 60_000;
    /** Without a text: the screen must be full of it before it is shown, and a long sentence not finished yet does not count. */
    static final long PAUSE_HEARD_LOW_MS = 2 * 60_000, PAUSE_HEARD_GOAL_MS = 5 * 60_000;
    /** The heading of the next chapter may be so near to the end of a file. */
    private static final long EDGE_MS = 10_000;
    /** At the start of a file the title often comes after a pause, behind the number of the chapter. */
    private static final long TITLE_MS = 15_000;
    /** A silence at which the sound may be cut without cutting a word. */
    private static final long CUT_MS = 600;
    /** So many words are enough to tell English, where one in twenty at least is one of these. */
    private static final int ENGLISH_WORDS = 300, ENGLISH_SHARE = 20;
    private static final Set<String> ENGLISH = Set.of("the", "and", "of", "to");
    /** Less than this ahead of the voice: the fast cores too. */
    private static final long URGENT_MS = 20_000;
    private static final long KEEP_MODEL_MS = 60_000, SAVE_MS = 60_000, RETRY_MS = 1000;
    /** So much sound without a single word of the text: they do not belong together. */
    private static final long MISMATCH_MS = 3 * 60_000;
    /** The voice may be so far past the place reached; the work, being faster, goes on and overtakes it. */
    private static final long BEHIND_MS = 20_000;
    /** Without a text: listening begins so much before the voice, at the start of a word and with something to read before it. */
    private static final long LEAD_MS = 10_000;
    static final int PROBE_PIECES = 3;
    private static final int PROBES = 7, WALK_WORDS = 250;
    private static final long SEARCH_AWAKE_MS = 60_000;

    private static final class Job {
        final String key;
        final Listened<?> sound;
        /** One of the two is the sound, the other null. */
        final LiveMap live;
        final HeardText heard;
        /** null for a book without a text. Used by the worker only. */
        final ChapterSearch chapters;
        final List<Uri> uris;
        final File file;
        final FolderCopy folder;
        final AtomicBoolean queued = new AtomicBoolean();
        /** Ends of files listened to: the number of the file * 2, + 1 for its end. */
        final Set<Integer> edges = ConcurrentHashMap.newKeySet();
        int words, english;
        final Troubles troubles = new Troubles();
        final Set<Integer> measured = ConcurrentHashMap.newKeySet();
        /** {@link ReadAlongPlayer#moves} for which nothing of the text was heard; -1: none. */
        volatile int mismatch = -1;
        long unheardMs;
        int unheardMoves;
        volatile long savedAt;
        /** Something is heard that is not in the file yet. */
        volatile boolean unsaved;
        /** The file is not to be written any more. Read and written holding the job. */
        volatile boolean discarded;

        Job(String key, Listened<?> sound, List<Uri> uris, File file, FolderCopy folder, int[] chapters) {
            this.key = key;
            this.sound = sound;
            live = sound instanceof LiveMap map ? map : null;
            heard = sound instanceof HeardText text ? text : null;
            this.chapters = live == null ? null : new ChapterSearch(live, chapters);
            this.uris = uris;
            this.file = file;
            this.folder = folder;
        }
    }

    private record Place(int file, long ms, int moves, boolean playing) {}
    private enum Kind { VOICE, SEARCH, FILE_START, FILE_END, REST, CHAPTER }
    /**
     * by: the place the words must reach back to, when the start may be in the middle of a word; -1: it is not.
     * word: the first one of the chapter looked for, -1 for any other work.
     */
    private record Task(Listened.Point from, Kind kind, long by, int word) {
        Task(Listened.Point from, Kind kind, long by) { this(from, kind, by, -1); }
        Task(Listened.Point from, Kind kind) { this(from, kind, -1); }
    }
    private record Search(Job job, int word, Consumer<LiveMap.Point> answer) {}

    private static volatile MapMaker instance;

    static MapMaker get(Context c) {
        if (instance == null) instance = new MapMaker(c.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final ReadAlongPlayer player;
    private final SpeechModel speech;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PowerManager.WakeLock awake;
    private final Runnable pulse = this::look;
    private final Object lock = new Object();
    private final KeyedSerial folders = new KeyedSerial("book-folder");
    private final Set<Job> pending = ConcurrentHashMap.newKeySet();
    private Runnable listener;
    /** Written on the main thread, under the lock. */
    private volatile Job job;
    /** The job listened to last; its words may be not in the file yet. Written by the worker. */
    private volatile Job worked;
    private volatile Search search;
    private volatile Place place;
    private volatile boolean visible;
    /** {@link ReadAlongPlayer#moves} for which the model did not load; -1: none. The next Play or jump is a new try. */
    private volatile int modelFailed = -1;
    /** Where the sound listened to now, or last, ends. The worker's own. */
    private long heardTo;

    private MapMaker(Context app) {
        this.app = app;
        FolderCopy.migrateLocalFiles(app.getFilesDir(), app.getNoBackupFilesDir());
        player = ReadAlongPlayer.get(app);
        speech = SpeechModel.get(app);
        awake = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudiobookCompanion:search");
        awake.setReferenceCounted(false);
        player.addListener(this::look);
        speech.addListener(() -> {
            if (!speech.installed()) modelFailed = -1;
            look();
        });
        Thread t = new Thread(this::work, "map-maker");
        t.setDaemon(true);
        t.start();
    }

    // ---------------------------------------------------------------- main thread

    /** Where the map of the book with this {@link BookDocuments#positionKey} is kept. */
    static File file(Context c, String key) {
        return new File(new File(c.getFilesDir(), "livemap"), ReadAlongPlayer.hash(key) + ".tsv");
    }

    /** The same for the words of a book without a text. */
    static File heardFile(Context c, String key) {
        return new File(new File(c.getFilesDir(), "heard"), ReadAlongPlayer.hash(key) + ".tsv");
    }

    /** Save a still open job for this file before reading it again. Not on the main thread. */
    static void restore(FolderCopy folder, Listened<?> sound) throws IOException {
        synchronized (FolderCopy.lock(folder.file)) {
            MapMaker maker = instance;
            if (maker != null) {
                for (Job last : maker.jobs()) if (last.file.equals(folder.file)) {
                    synchronized (last) {
                        maker.save(last);
                        last.discarded = true;   // a restored copy must not be overwritten by the old job
                    }
                }
            }
            try { folder.restore(sound); } finally { if (maker != null) maker.changed(); }
        }
    }

    private Set<Job> jobs() {
        Set<Job> all = new java.util.HashSet<>(pending);
        Job current = job, last = worked;
        if (current != null) all.add(current);
        if (last != null) all.add(last);
        return all;
    }

    /** chapters: the first words of the chapters, see {@link Chapters#words}; none for a book without a text. */
    void open(String key, Listened<?> sound, List<Uri> uris, File file, FolderCopy folder, int[] chapters) {
        if (job != null && job.sound == sound) return;
        cancelFind();
        Job old = job;
        synchronized (lock) {
            job = new Job(key, sound, List.copyOf(uris), file, folder, chapters);
            modelFailed = -1;
        }
        publish(old);
        publish(job);
        look();
    }

    void close() {
        cancelFind();
        Job old = job;
        synchronized (lock) { job = null; }
        publish(old);
        look();
    }

    /** Stops all saves of the file; a folder operation already under way is checked on the worker. */
    void discard(File file) {
        for (Job j : jobs()) if (j.file.equals(file)) synchronized (j) { j.discarded = true; }
        close();
    }

    boolean retired(Listened<?> sound) {
        Job j = job;
        return j != null && j.sound == sound && j.discarded;
    }

    private void publish(Job j) {
        if (j == null || j.discarded) return;
        synchronized (pending) {
            if (!j.queued.compareAndSet(false, true)) return;
            pending.add(j);
        }
        folders.execute(j.key, () -> {
            try {
                synchronized (FolderCopy.lock(j.file)) {
                    j.queued.set(false);
                    if (j.discarded) return;
                    if (j.unsaved) save(j);
                    if (j.folder != null && j.folder.save(() -> j.discarded) == FolderCopy.Result.GONE) {
                        synchronized (j) { j.discarded = true; }
                        try { j.folder.forget(); } finally { changed(); }
                    }
                }
            } catch (IOException e) {
                Log.w(TAG, "cannot keep the folder copy: " + Trace.of(e));
            } finally {
                synchronized (pending) { if (!j.queued.get()) pending.remove(j); }
            }
        });
    }

    /** The screen of the book is on; the listener is told of every change of the map. */
    void show(Runnable listener) {
        this.listener = listener;
        visible = true;
        publish(job);
        look();
    }

    void hide(Runnable listener) {
        if (this.listener != listener) return;   // the next screen is there already
        this.listener = null;
        visible = false;
        publish(job);
        look();
    }

    /** Nothing of the text is heard at this place; without a text: the voice is not English. */
    boolean mismatch() { return job != null && job.mismatch == player.moves(); }
    boolean failed() { return modelFailed == player.moves(); }
    boolean unreadable(int file) { return job != null && job.troubles.gaveUp(file, player.moves()); }
    /** Why the file could not be read; null if it could. */
    String trouble(int file) { return job == null ? null : job.troubles.why(file); }
    boolean finding() { return search != null; }

    /** Listens here and there until the word is found; the answer is null if it is not. A newer search or a cancel drops it. False: no search, no answer. */
    boolean find(int word, Consumer<LiveMap.Point> answer) {
        if (job == null || job.discarded) return false;
        awake.acquire(SEARCH_AWAKE_MS);   // the book is paused meanwhile, and the screen may go dark
        synchronized (lock) {
            search = new Search(job, word, answer);
            lock.notifyAll();
        }
        return true;
    }

    void cancelFind() {
        synchronized (lock) {
            search = null;
            lock.notifyAll();
        }
        if (awake.isHeld()) awake.release();
    }

    private void answer(Search s, LiveMap.Point found) {
        if (search != s) return;
        cancelFind();
        s.answer.accept(found);
    }

    /** Tells the worker where the voice is, and comes back while there is something to follow. */
    private void look() {
        main.removeCallbacks(pulse);
        Job j = job;
        boolean here = j != null && j.key.equals(player.key());
        Place p = here ? new Place(player.file(), player.ms(), player.moves(), player.playing()) : null;
        Place previous = place;
        if (previous != null && (p == null || previous.file != p.file || previous.playing && !p.playing)) publish(j);
        synchronized (lock) {
            place = p;
            lock.notifyAll();
        }
        if (p != null && (p.playing || visible)) main.postDelayed(pulse, j.sound.covers(p.file, p.ms) ? 10_000 : 1000);
    }

    private void changed() {
        main.post(() -> { if (listener != null) listener.run(); });
    }

    // ---------------------------------------------------------------- the worker

    private void work() {
        SpeechModel.Recognizer model = null;
        long used = 0;
        for (;;) {
            Job j;
            Search s;
            Task task = null;
            int length = -1;
            boolean keep = false;
            int moves;   // a failure belongs to the place the task was chosen for
            synchronized (lock) {
                for (;;) {
                    moves = place == null ? -1 : place.moves;
                    j = job;
                    s = search;
                    keep = worked != j && due(worked);   // another book is open now
                    if (keep) break;
                    if (s != null && !s.job.discarded) break;
                    s = null;
                    LiveMap.Point from = next(j, false);
                    if (from != null && !doubt(j)) {
                        task = voice(j, from);
                        break;
                    }
                    length = unmeasured(j);
                    if (length >= 0) break;
                    Place p = place;
                    boolean spare = spare(j, p);   // once: the screen may be opened meanwhile, and nothing tried would look like all tried
                    if (spare) task = j.heard != null ? chore(j, p) : chapter(j, p);
                    if (task != null) break;
                    if (spare && doubt(j)) {   // not a long introduction: the rest of the book is tried too
                        Log.w(TAG, "no word of the text in " + j.unheardMs + " ms");
                        j.mismatch = j.unheardMoves;
                        changed();
                        continue;
                    }
                    keep = due(worked);
                    if (keep) break;
                    long left = model == null ? 0 : speech.installed() ? used + KEEP_MODEL_MS - SystemClock.elapsedRealtime() : -1;
                    if (model != null && left <= 0) break;
                    if (worked != null && worked.unsaved && !worked.discarded) {
                        left = left == 0 ? RETRY_MS : Math.min(left, RETRY_MS);
                    }
                    try {
                        lock.wait(left);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                // Under the lock: a job closed right now must be found by jobs()
                if (!keep && (s != null || task != null || length >= 0)) worked = s != null ? s.job : j;
            }
            if (keep) {
                save(worked);
                if (worked != job) publish(worked);
                continue;
            }
            if (s == null && task == null) {
                if (length >= 0) {
                    length(j, length);
                    if (unmeasured(j) < 0) save(j);
                } else {
                    if (j != null) save(j);
                    model.close();
                    model = null;
                    Log.d(TAG, "model released");
                }
                continue;
            }
            LiveMap.Point found = null;
            try {
                if (model == null) {
                    long t = SystemClock.elapsedRealtime();
                    priority(true);
                    try {
                        model = speech.open();
                    } catch (IOException e) {
                        Log.w(TAG, "the model does not load: " + Trace.of(e));
                        modelFailed = moves;
                        changed();
                        continue;
                    }
                    Log.d(TAG, "model loaded in " + (SystemClock.elapsedRealtime() - t) + " ms");
                }
                if (s != null) found = search(s, model);
                else listen(j, task, null, model);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "cannot listen: " + Trace.of(e));
                if (task != null) failed(j, task, moves, e);   // a search takes a failure for "not found"
            } finally {
                used = SystemClock.elapsedRealtime();
                priority(false);
                if (s != null) {
                    Search asked = s;
                    LiveMap.Point p = found;
                    main.post(() -> answer(asked, p));
                    synchronized (lock) {   // not once more while the answer is on its way
                        while (search == s) {
                            try {
                                lock.wait();
                            } catch (InterruptedException e) {
                                return;
                            }
                        }
                    }
                }
            }
        }
    }

    /** Not at once again: what is missing, a decoder for example, may be there a moment later. */
    private void failed(Job j, Task task, int moves, Exception e) {
        int file = task.from.file();
        // Only listened to in advance: an end not once more, the probes of a chapter are counted
        if (task.kind == Kind.FILE_END || task.kind == Kind.CHAPTER) return;
        if (task.kind == Kind.FILE_START) j.edges.remove(file * 2);
        Throwable cause = e;
        while (cause.getCause() != null) cause = cause.getCause();
        String details = cause instanceof MediaCodec.CodecException c ? " " + c.getDiagnosticInfo() : "";
        j.troubles.failed(file, heardTo, moves, String.format(Locale.ROOT, "%d:%02d %s%s", heardTo / 60_000, heardTo / 1000 % 60, cause, details));
        changed();
        long until = SystemClock.elapsedRealtime() + RETRY_MS;
        synchronized (lock) {
            for (long left; job == j && search == null && place != null && place.moves == moves
                    && (left = until - SystemClock.elapsedRealtime()) > 0;) {
                try {
                    lock.wait(left);
                } catch (InterruptedException x) {
                    return;
                }
            }
        }
    }

    private static void priority(boolean urgent) {
        Process.setThreadPriority(urgent ? Process.THREAD_PRIORITY_DEFAULT : Process.THREAD_PRIORITY_BACKGROUND);
    }

    /** Where to listen now, null if nowhere; working: in the middle of a round. */
    private LiveMap.Point next(Job j, boolean working) {
        Place p = place;
        if (j == null || j.discarded || j != job || p == null || modelFailed == p.moves || !speech.installed() || j.mismatch == p.moves) return null;
        return next(j.sound, p.file, p.ms, p.playing, visible, working, f -> j.troubles.gaveUp(f, p.moves));
    }

    static LiveMap.Point next(Listened<?> live, int file, long ms, boolean playing, boolean visible, boolean working, IntPredicate broken) {
        if (!playing && !visible) return null;
        LiveMap.Point p = live.missing(file, ms);
        if (p == null || broken.test(p.file())) return null;
        boolean text = live instanceof LiveMap;
        long goal = playing ? working ? PLAY_GOAL_MS : PLAY_LOW_MS
                : text ? working ? PAUSE_GOAL_MS : PAUSE_LOW_MS : working ? PAUSE_HEARD_GOAL_MS : PAUSE_HEARD_LOW_MS;
        return live.between(file, ms, p) < goal ? p : null;
    }

    private Task voice(Job j, LiveMap.Point p) {
        if (j.heard == null) return new Task(p, Kind.VOICE);
        LiveMap.Point from = j.sound.before(p.file(), p.ms(), LEAD_MS);
        return new Task(from, Kind.VOICE, from.ms() == 0 || j.sound.endsAt(from.file(), from.ms()) ? -1 : p.ms());
    }

    /** What to do for a book without a text while the voice has enough ahead of it. */
    private Task chore(Job j, Place p) {
        for (int f = 0; f < j.uris.size(); f++) {
            if (j.troubles.gaveUp(f, p.moves)) continue;
            Listened.Point start = j.edges.contains(f * 2) ? null : j.sound.missing(f, 0);
            if (start != null && start.file() == f && start.ms() < TITLE_MS) return new Task(start, Kind.FILE_START);
            long end = j.sound.duration(f);
            if (end > 2 * EDGE_MS && !j.edges.contains(f * 2 + 1) && !j.sound.covers(f, end - 1000)) {
                long from = j.sound.heardTo(f, end - EDGE_MS);
                return new Task(new Listened.Point(f, from), Kind.FILE_END, from > end - EDGE_MS ? -1 : Long.MAX_VALUE);
            }
        }
        Listened.Point rest = missing(j, p.file, p.ms, p.moves);
        if (rest == null) rest = missing(j, 0, 0, p.moves);
        return rest == null ? null : new Task(rest, Kind.REST);
    }

    /**
     * The next probe for the chapters of a book with a text while the voice has enough ahead of it; first for any word of the
     * text, if the voice is in something that is not in it.
     */
    private Task chapter(Job j, Place p) {
        if (j.chapters == null) return null;
        IntPredicate broken = f -> j.troubles.gaveUp(f, p.moves);
        ChapterSearch.Target t = j.chapters.first(p.moves, broken);
        if (t == null) t = j.chapters.next(p.file, p.ms, broken);
        return t == null ? null : new Task(t.from(), Kind.CHAPTER, -1, t.word());
    }

    /** Whether to work in advance for this book. */
    private boolean spare(Job j, Place p) {
        return j != null && !j.discarded && j == job && p != null && (p.playing || visible)
                && modelFailed != p.moves && speech.installed() && j.mismatch != p.moves;
    }

    private static Listened.Point missing(Job j, int file, long ms, int moves) {
        Listened.Point p = j.sound.missing(file, ms);
        while (p != null && j.troubles.gaveUp(p.file(), moves)) p = j.sound.missing(p.file() + 1, 0);
        return p;
    }

    /** Whether the sound after this place is still what is needed most. */
    private boolean goOn(Job j, Kind kind, int file, long ms) {
        if (j.discarded) return false;
        if (kind == Kind.FILE_END) return true;
        if (kind == Kind.FILE_START) {
            if (next(j, false) == null) return ms < TITLE_MS;
            if (ms < TITLE_MS) j.edges.remove(file * 2);   // the voice first, then the rest of the title
            return false;
        }
        if (kind == Kind.REST || kind == Kind.CHAPTER) {
            Place p = place;
            return j == job && p != null && (p.playing || visible) && (next(j, false) == null || doubt(j));
        }
        LiveMap.Point p = next(j, true);
        return p != null && p.file() == file && p.ms() >= ms - 100 && p.ms() <= ms + BEHIND_MS;
    }

    private int unmeasured(Job j) {
        if (j == null || j.discarded || !speech.installed()) return -1;
        for (int f = 0; f < j.uris.size(); f++) if (j.sound.duration(f) <= 0 && !j.measured.contains(f)) return f;
        return -1;
    }

    private long length(Job j, int file) {
        if (j.sound.duration(file) <= 0 && j.measured.add(file)) {
            long ms = BookDocuments.audioDuration(app, j.uris.get(file));
            j.sound.setDuration(file, ms);
            if (ms > 0 && j.sound.covered() > 0) j.unsaved = true;
            if (j.live != null && unmeasured(j) < 0) {   // the times of the chapters are counted from the start of the book
                j.live.rebuild();
                changed();
            }
        }
        return j.sound.duration(file);
    }

    /** What the index counted: the file itself may tell something else. */
    private long exact(Job j, int file, long ms) {
        length(j, file);
        if (j.sound.counted(file, ms)) {
            j.unsaved = true;
            if (j.live != null && unmeasured(j) < 0) {
                j.live.rebuild();
                changed();
            }
        }
        return ms;
    }

    private LiveMap.Point search(Search s, SpeechModel.Recognizer model) throws IOException {
        Job j = s.job;
        long start = SystemClock.elapsedRealtime();
        for (int probe = 0; ; probe++) {
            LiveMap.Point p = j.live.timeOf(s.word);
            LiveMap.Point at = p != null || probe == PROBES || search != s ? null : guess(j, s.word);
            if (at == null) {
                Log.d(TAG, "search result " + p + " after " + probe + " probes, " + (SystemClock.elapsedRealtime() - start) + " ms");
                return p;
            }
            listen(j, new Task(at, Kind.SEARCH), s, model);
        }
    }

    /** The lengths of the files are read outside the lock of the map: the screen asks it all the time. */
    private LiveMap.Point guess(Job j, int word) {
        for (;;) {
            int[] unknown = {-1};
            LiveMap.Point p = j.live.guess(word, f -> {
                long ms = j.sound.duration(f);
                if (ms <= 0 && !j.measured.contains(f)) unknown[0] = f;
                return ms;
            });
            if (unknown[0] < 0) return p;
            length(j, unknown[0]);
        }
    }

    /**
     * Listens from the place on, not further than the next stretch listened to before: for the voice while {@link #goOn} says so,
     * for a search until the text around it is known, and up to the word if it is not far. The same for a chapter, but not for long.
     */
    private void listen(Job j, Task task, Search s, SpeechModel.Recognizer model) throws IOException {
        long t0 = SystemClock.elapsedRealtime();
        LiveMap.Point from = task.from;
        boolean fileEnd = task.kind == Kind.FILE_END;
        if (task.kind == Kind.FILE_START || fileEnd) j.edges.add(from.file() * 2 + (fileEnd ? 1 : 0));
        int file = from.file();
        heardTo = from.ms();
        boolean chapter = task.kind == Kind.CHAPTER;
        long start = s == null && !fileEnd && !chapter ? j.troubles.start(file, from.ms()) : from.ms();   // past a damaged place
        Mp3Index ix = player.loadIndex(j.uris.get(file));
        long all = ix != null ? exact(j, file, ix.durationMs()) : j.sound.duration(file);
        boolean skipped = start > from.ms();
        if (skipped && start >= Math.min(all > 0 ? all - 200 : Long.MAX_VALUE, j.sound.nextFrom(file, from.ms()))) {
            j.troubles.giveUp(file);   // no sound after the damaged place: what was not heard is not marked as heard
            changed();
            return;
        }
        if (all > 0 && start >= all - 200) {   // too little for a decoder to open
            j.sound.setDuration(file, all);
            if (fileEnd && from.ms() > all) {   // the file is shorter than it says: its end is somewhere else
                j.edges.remove(file * 2 + 1);
                return;
            }
            Found found = new Found(j, file, from.ms(), -1);
            found.begin(from.ms());
            found.reach(from.ms(), true);
            j.unsaved = true;
            changed();
            return;
        }
        long[] base = {-1};
        MediaExtractor extractor = new MediaExtractor();
        try {
            if (ix != null) {   // the same way as the player, or the times would differ
                try (AssetFileDescriptor afd = app.getContentResolver().openAssetFileDescriptor(j.uris.get(file), "r")) {
                    if (afd == null) throw new IOException("no file descriptor");
                    int frame = SoundReader.startFrame(afd, ix, Math.min(start, ix.durationMs()));
                    base[0] = ix.timeMs(frame);
                    extractor.setDataSource(afd.getFileDescriptor(), afd.getStartOffset() + ix.offset(frame), ix.audioEnd() - ix.offset(frame));
                }
            } else {
                extractor.setDataSource(app, j.uris.get(file), null);
            }
        } catch (IOException | RuntimeException e) {
            extractor.release();
            throw e;
        }
        Found found = new Found(j, file, from.ms(), task.by);
        // The words of the run end where the next stretch begins: past it nothing would be found, and all marked as listened to
        long stop = j.sound.nextFrom(file, from.ms());
        long[] taken = {0};
        boolean[] reached = {false};
        AudioPieces[] pieces = {null};
        int[] rate = {0};
        int count = 0, lost = 0;
        long to = from.ms();
        Place seen = place;
        boolean done = false;
        IOException failure = null;
        try (SoundReader in = new SoundReader(extractor, ix != null ? 0 : start)) {
            for (boolean more = true; more && !done;) {
                try {
                    more = !reached[0] && in.read((mono, n, hz) -> {
                        if (pieces[0] == null) {
                            pieces[0] = new AudioPieces(rate[0] = hz);
                            if (base[0] < 0) base[0] = in.startMs();
                        }
                        if (stop != Long.MAX_VALUE) {
                            long room = Math.max(0, (stop - base[0]) * hz / 1000 - taken[0]);
                            reached[0] = n >= room;
                            n = (int) Math.min(n, room);
                        }
                        taken[0] += n;
                        pieces[0].add(mono, n);
                    });
                } catch (IOException e) {   // what is decoded by now is good
                    failure = e;
                    more = false;
                    // Next to nothing: with it the place passed over would be taken for listened to
                    if (rate[0] == 0 || taken[0] < rate[0]) pieces[0] = null;
                }
                if (search != s || job != j || j.discarded) return;
                if (s == null && place != seen) {   // the voice may have been moved
                    seen = place;
                    if (!goOn(j, task.kind, file, to)) return;
                }
                if (pieces[0] == null) continue;
                while (!done) {
                    long at = base[0] + pieces[0].startMs();
                    float[] piece = pieces[0].take(!more);
                    if (piece == null) break;
                    priority(s != null || ahead(j) < URGENT_MS);
                    SpeechModel.Recognizer.Heard heard = model.hear(
                            // the rest before a stretch or the end may be too short for the model
                            piece.length < rate[0] / 2 ? Arrays.copyOf(piece, rate[0] / 2) : piece, rate[0]);
                    long length = piece.length * 1000L / rate[0];
                    heardTo = to = at + length;
                    boolean known;
                    synchronized (j) {   // words saved without the time they reach to would be heard twice
                        if (j.discarded) return;
                        found.begin(Math.min(base[0], from.ms()));
                        known = found.add(heard, piece, rate[0], at);
                        found.reach(to, false);
                        j.unsaved = true;
                    }
                    if (!known) {
                        lost++;
                        Log.d(TAG, "not in the text, file " + file + " at " + at + " ms");
                    }
                    if (count++ == 0) Log.d(TAG, "first piece after " + (SystemClock.elapsedRealtime() - t0) + " ms, " + found.size() + " words");
                    changed();
                    if (SystemClock.elapsedRealtime() - j.savedAt > SAVE_MS) save(j);
                    if (s != null) {
                        int last = found.lastPlace();
                        done = lost >= PROBE_PIECES || last >= s.word || last >= 0 && s.word - last > WALK_WORDS;
                    } else if (chapter) {
                        done = ChapterSearch.over(task.word, found.lastPlace(), lost, to - from.ms()) || !goOn(j, task.kind, file, to);
                    } else {
                        done = nothingHeard(j, length) || !goOn(j, task.kind, file, to);
                    }
                }
            }
            if (failure != null) {
                if (!done && count > 0) {
                    found.end(to);
                    found.begin(from.ms());
                    found.reach(to, false);
                    j.unsaved = true;
                    changed();
                }
                throw failure;
            }
            if (!done && skipped && count == 0) {   // the file ends before it
                j.troubles.giveUp(file);
                changed();
                return;
            }
            if (!done && task.kind == Kind.VOICE) found.settle(Math.max(to, task.by));
            if (!done && reached[0]) {
                found.begin(from.ms());
                found.reach(stop, false);
                j.unsaved = true;
                changed();
            } else if (!done) {   // the end of the file
                found.end(to);
                found.begin(from.ms());
                j.sound.setDuration(file, ix != null ? ix.durationMs() : to);
                found.reach(to, true);
                changed();
                j.unsaved = true;
            }
        } finally {
            if (count > 0) {
                j.unsaved = true;   // the last words are settled after the last piece
                if (task.kind != Kind.FILE_START && !fileEnd && !chapter) save(j);   // these are many and short: saved together
                long ms = SystemClock.elapsedRealtime() - t0;
                Log.d(TAG, task.kind + " file " + file + " " + from.ms() + ".." + to + " ms in " + ms + " ms, "
                        + count + " pieces, " + lost + " not in the text, " + found.size() + " words");
            }
            Place p = place;   // nobody is there: the folder may be copied now, with the words heard after the last save too
            if (j != job || p == null || !p.playing && !visible) publish(j);
        }
    }

    /** What is found in one stretch: places in the text, or the words themselves. */
    private static final class Found {
        private final Job job;
        private final int file;
        private final long from;
        private final MapRun run;
        private LiveMap.Stretch places;
        private HeardText.Stretch words;
        private int count;
        /** Begun in the middle of a word: the words of the stretch start after the first silence, or so that they reach {@link #by}. */
        private final long by;
        /** Heard before such a start is found; null: found, or not needed. */
        private List<HeardText.Word> cut;

        Found(Job job, int file, long from, long by) {
            this.job = job;
            this.file = file;
            this.from = from;
            run = job.live == null ? null : job.live.run(file, from);
            this.by = by;
            if (by >= 0 && job.heard != null) cut = new ArrayList<>();
        }

        int size() { return run != null ? run.size() : count; }
        int lastPlace() { return run == null || run.size() == 0 ? -1 : run.place(run.size() - 1); }

        void begin(long ms) {
            if (run != null) {
                if (places == null) places = job.live.begin(file, ms);
            } else if (words == null && cut == null) {
                words = job.heard.begin(file, ms);
            }
        }

        /** False if none of the words are in the text. */
        boolean add(SpeechModel.Recognizer.Heard heard, float[] piece, int rate, long at) {
            if (run != null) {
                HeardWords found = HeardWords.of(heard.tokens(), heard.seconds(), 0, job.live.book());
                WordTimes.correct(found, piece, rate, at);
                return run.add(found);
            }
            List<HeardText.Word> found = HeardText.corrected(HeardText.words(heard.tokens(), heard.seconds(), at), piece, rate, at);
            count += found.size();
            for (HeardText.Word w : found) if (ENGLISH.contains(BookWords.norm(w.text()))) job.english++;
            job.words += found.size();
            if (cut == null) {
                job.heard.add(words, found, at, false);
                return true;
            }
            cut.addAll(found);
            for (int i = 1; i < cut.size(); i++) {
                if (cut.get(i).first() > by) break;
                if (cut.get(i).first() - cut.get(i - 1).last() < CUT_MS) continue;
                start(i, at);
                return true;
            }
            settle(at + piece.length * 1000L / rate);
            return true;
        }

        /** Listened to this place: if the words must reach back to a place before it, they start without a silence. */
        void settle(long to) {
            if (cut == null || to < by) return;
            // The first word may be cut in two
            start(cut.size() > 1 && cut.get(1).first() <= by ? 1 : 0, to);
        }

        /** The end of the file is here and no silence was found: all but the first word, which may be cut in two. */
        void end(long to) {
            if (cut == null) return;
            if (cut.size() > 1) {
                start(1, to);
                return;
            }
            long ms = cut.isEmpty() ? from : Math.min(to, cut.get(0).last() + CUT_MS);
            cut = null;
            words = job.heard.begin(file, ms);
        }

        private void start(int i, long to) {
            List<HeardText.Word> rest = List.copyOf(cut.subList(i, cut.size()));
            cut = null;
            words = job.heard.begin(file, rest.isEmpty() ? by : Math.min(by, rest.get(0).first()));
            job.heard.add(words, rest, to, false);
        }

        void reach(long to, boolean toEnd) {
            if (run != null) job.live.update(places, run, to, toEnd);
            else if (words != null) job.heard.add(words, List.of(), to, toEnd);
        }
    }

    private long ahead(Job j) {
        Place p = place;
        if (p == null) return Long.MAX_VALUE;
        LiveMap.Point m = j.sound.missing(p.file, p.ms);
        return m == null ? Long.MAX_VALUE : j.sound.between(p.file, p.ms, m);
    }

    /** Whether to stop: the text and the sound may not belong together. A new place chosen by the reader is a new try. */
    private boolean nothingHeard(Job j, long ms) {
        Place p = place;
        if (p == null) return false;
        if (j.heard != null) {
            if (j.words < ENGLISH_WORDS || j.english * ENGLISH_SHARE >= j.words) return false;
            Log.w(TAG, "not English: " + j.english + " of " + j.words);
            j.words = j.english = 0;   // a place chosen by the reader is a new try
            j.mismatch = p.moves;
            changed();
            return true;
        }
        if (j.live.snapshot().size() > 0) return false;
        if (p.moves != j.unheardMoves) j.unheardMs = 0;
        j.unheardMoves = p.moves;
        j.unheardMs += ms;
        return j.unheardMs >= MISMATCH_MS;   // see doubt()
    }

    /** So much is heard at the voice without a word of the text that the rest of the book is to be tried before going on here. */
    private boolean doubt(Job j) {
        Place p = place;
        return j != null && j.live != null && p != null && p.moves == j.unheardMoves && j.unheardMs >= MISMATCH_MS && j.live.snapshot().size() == 0;
    }

    private static boolean due(Job j) {
        return j != null && !j.discarded && j.unsaved && SystemClock.elapsedRealtime() - j.savedAt >= RETRY_MS;
    }

    private void save(Job j) {
        synchronized (j) {
            if (j.discarded || !j.unsaved) return;
            j.savedAt = SystemClock.elapsedRealtime();
            j.unsaved = false;
            try {
                write(j.sound, j.file, app.getNoBackupFilesDir());
            } catch (IOException e) {
                j.unsaved = true;
                Log.w(TAG, "cannot keep the map: " + Trace.of(e));
            }
        }
    }

    static synchronized void write(Listened<?> sound, File file, File noBackup) throws IOException {
        File dir = file.getParentFile(), tmp = FolderCopy.privateFile(noBackup, file, ".tmp");
        File tempDir = tmp.getParentFile();
        try {
            if (!dir.isDirectory() && !dir.mkdirs() || !tempDir.isDirectory() && !tempDir.mkdirs()) throw new IOException("no folder");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                sound.write(out);
                out.getFD().sync();
            }
            FolderCopy.preserveInvalid(file, sound);
            if (!tmp.renameTo(file)) throw new IOException("rename");
        } finally {
            tmp.delete();
        }
    }
}
