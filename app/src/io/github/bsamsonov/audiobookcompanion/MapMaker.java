package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadahead.FileLengths;
import io.github.bsamsonov.listenreadahead.ListenPlan;
import io.github.bsamsonov.listenreadahead.ListenPlan.Kind;
import io.github.bsamsonov.listenreadahead.ListenPlan.Now;
import io.github.bsamsonov.listenreadahead.ListenPlan.Place;
import io.github.bsamsonov.listenreadahead.ListenPlan.Task;
import io.github.bsamsonov.listenreadahead.NextStep;
import io.github.bsamsonov.listenreadahead.StretchListener;
import io.github.bsamsonov.listenreadahead.Troubles;
import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.HeardKeeper;
import io.github.bsamsonov.listenreadfolder.KeptFiles;
import io.github.bsamsonov.listenreadheard.ChapterSearch;
import io.github.bsamsonov.listenreadheard.Chapters;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import android.content.Context;
import android.media.MediaCodec;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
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
    private static final long KEEP_MODEL_MS = 60_000, RETRY_MS = 1000;
    private static final int PROBES = 7;
    private static final long SEARCH_AWAKE_MS = 60_000;

    /** The voice it listens ahead of. */
    interface Voice extends BookVoice {
        /** Changes with every Play and jump: a failure is tried again then. */
        int moves();
    }

    private final class Job extends HeardKeeper.Job {
        final LiveMap live;
        final Troubles troubles = new Troubles();
        final ListenPlan plan;
        final StretchListener stretch;
        final FileLengths lengths;

        Job(String key, Listened<?> sound, List<Uri> uris, File file, FolderCopy folder, int[] chapters) {
            super(key, sound, file, folder);
            live = sound instanceof LiveMap map ? map : null;
            plan = new ListenPlan(sound, uris.size(), chapters, troubles);
            lengths = new FileLengths(sound, uris.size(), f -> BookDocuments.audioDuration(app, uris.get(f)),
                    () -> !discarded && speech.installed(), () -> unsaved = true, MapMaker.this::changed);
            stretch = new StretchListener(sound, plan, troubles, new BookSounds(app, uris), new StretchListener.Outside() {
                @Override public Now now() {
                    Place p = place;
                    return new Now(Job.this == job() && !discarded, p, visible, speech.installed(), modelFailed);
                }
                @Override public boolean left() { return search != listeningFor || job() != Job.this || discarded; }
                @Override public boolean discarded() { return discarded; }
                @Override public long length(int file) { return sound.duration(file); }
                @Override public void counted(int file, long ms) { lengths.exact(file, ms); }
                @Override public boolean add(Runnable words) {
                    synchronized (Job.this) {   // words saved without the time they reach to would be heard twice
                        if (discarded) return false;
                        words.run();
                        unsaved = true;
                        return true;
                    }
                }
                @Override public void unsaved() { unsaved = true; }
                @Override public void changed() { MapMaker.this.changed(); }
                @Override public void pieceHeard() {
                    changed();
                    if (keeper.minutePassed(Job.this)) save();
                }
                @Override public void save() { keeper.save(Job.this); }
                @Override public void ended() {
                    Place p = place;   // nobody is there: the folder may be copied now, with the words heard after the last save too
                    if (Job.this != job() || p == null || !p.playing() && !visible) keeper.publish(Job.this);
                }
                @Override public void urgent(boolean urgent) { priority(urgent); }
                @Override public void log(String what) { Log.d(TAG, what); }
                @Override public void warn(String what) { Log.w(TAG, what); }
            });
        }
    }

    private record Search(Job job, int word, Consumer<LiveMap.Point> answer) {}

    private static volatile MapMaker instance;

    static MapMaker get(Context c, Voice voice) {
        if (instance == null) instance = new MapMaker(c.getApplicationContext(), voice);
        return instance;
    }

    private final Context app;
    private final Voice player;
    private final SpeechModel speech;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PowerManager.WakeLock awake;
    private final Runnable pulse = this::look;
    private final Object lock = new Object();
    private final HeardKeeper<Job> keeper = new HeardKeeper<>(lock, new HeardKeeper.Outside() {
        private final KeyedSerial folders = new KeyedSerial("book-folder");

        @Override public long now() { return SystemClock.elapsedRealtime(); }
        @Override public void write(Listened<?> sound, File file) throws IOException { KeptFiles.write(sound, file, app.getNoBackupFilesDir()); }
        @Override public void queue(String key, Runnable task) { folders.execute(key, task); }
        @Override public void later(Runnable task, long ms) { main.postDelayed(task, ms); }
        @Override public void changed() { MapMaker.this.changed(); }
        @Override public void failed(String what, Exception e) { Log.w(TAG, what + ": " + Trace.of(e)); }
    });
    private Runnable listener;
    private volatile Search search;
    private volatile Place place;
    private volatile boolean visible;
    /** {@link Voice#moves} for which the model did not load; -1: none. The next Play or jump is a new try. */
    private volatile int modelFailed = -1;
    /** The search taken by the worker; null for its other work. */
    private Search listeningFor;

    private MapMaker(Context app, Voice player) {
        this.app = app;
        FolderCopy.migrateLocalFiles(app.getFilesDir(), app.getNoBackupFilesDir());
        this.player = player;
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

    /** Saves a still open job for this file before reading it again. Not on the main thread. */
    static void restore(FolderCopy folder, Listened<?> sound) throws IOException {
        MapMaker maker = instance;
        if (maker == null) folder.restore(sound);
        else maker.keeper.restore(folder, sound);
    }

    /** The book has another text now, or none: see {@link FolderCopy#leaveOtherText}. Not on the main thread. */
    static void leaveOtherText(FolderCopy folder) throws IOException {
        MapMaker maker = instance;
        if (maker == null) folder.leaveOtherText();
        else maker.keeper.leave(folder);
    }

    private Job job() { return keeper.job(); }

    /** chapters: the first words of the chapters, see {@link Chapters#words}; none for a book without a text. */
    void open(String key, Listened<?> sound, List<Uri> uris, File file, FolderCopy folder, int[] chapters) {
        Job j = job();
        if (j != null && j.sound == sound) return;
        cancelFind();
        keeper.open(new Job(key, sound, List.copyOf(uris), file, folder, chapters), () -> modelFailed = -1);
        look();
    }

    void close() {
        cancelFind();
        keeper.open(null, () -> {});
        look();
    }

    /** Stops all saves of the file; a folder operation already under way is checked on the worker. */
    void discard(File file) {
        keeper.discard(file);
        close();
    }

    boolean retired(Listened<?> sound) { return keeper.retired(sound); }

    /** The screen of the book is on; the listener is told of every change of the map. */
    void show(Runnable listener) {
        this.listener = listener;
        visible = true;
        keeper.publish(job());
        look();
    }

    void hide(Runnable listener) {
        if (this.listener != listener) return;   // the next screen is there already
        this.listener = null;
        visible = false;
        keeper.publish(job());
        look();
    }

    /** Nothing of the text is heard at this place; without a text: the voice is not English. */
    boolean mismatch() { Job j = job(); return j != null && j.plan.mismatch(player.moves()); }
    boolean failed() { return modelFailed == player.moves(); }
    boolean unreadable(int file) { Job j = job(); return j != null && j.troubles.gaveUp(file, player.moves()); }
    boolean finding() { return search != null; }

    /**
     * Listens here and there until the word is found; the answer is null if it is not.
     * A newer search or a cancel drops it. False: no search, no answer.
     */
    boolean find(int word, Consumer<LiveMap.Point> answer) {
        Job j = job();
        if (j == null || j.discarded) return false;
        awake.acquire(SEARCH_AWAKE_MS);   // the book is paused meanwhile, and the screen may go dark
        synchronized (lock) {
            search = new Search(j, word, answer);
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
        Job j = job();
        boolean here = j != null && j.key.equals(player.key());
        Place p = here ? new Place(player.file(), player.ms(), player.moves(), player.playing()) : null;
        Place previous = place;
        if (previous != null && (p == null || previous.file() != p.file() || previous.playing() && !p.playing())) keeper.publish(j);
        synchronized (lock) {
            place = p;
            lock.notifyAll();
        }
        if (p != null && (p.playing() || visible)) main.postDelayed(pulse, j.sound.covers(p.file(), p.ms()) ? 10_000 : 1000);
    }

    private void changed() {
        main.post(() -> { if (listener != null) listener.run(); });
    }

    // ---------------------------------------------------------------- the worker

    private record Turn(Job job, Search search, NextStep step, int moves) {}

    private void work() {
        WorkerModel model = new WorkerModel();
        try {
            for (;;) {
                Turn turn = takeStep(model);
                Job j = turn.job;
                NextStep step = turn.step;
                switch (step.what()) {
                    case KEEP -> keeper.keep();
                    case LENGTH -> measure(j, step.file());
                    case LISTEN, SEARCH -> listen(turn, model);
                    case RELEASE -> model.release(j);
                    case NOT_THIS_TEXT, WAIT -> throw new AssertionError(step);
                }
            }
        } catch (InterruptedException e) {
            // The worker has been stopped.
        }
    }

    private Turn takeStep(WorkerModel model) throws InterruptedException {
        synchronized (lock) {
            for (;;) {
                Job j = job();
                Now now = new Now(j != null && !j.discarded, place, visible, speech.installed(), modelFailed);
                int moves = now.place() == null ? -1 : now.place().moves();   // a failure belongs to the place the task was chosen for
                Search s = search;
                NextStep.Keeping keeping = new NextStep.Keeping() {
                    @Override public boolean leftBehind() { return keeper.leftBehind(j); }   // another book is open now
                    @Override public boolean due() { return keeper.due(); }
                    @Override public boolean owing() { return keeper.owing(); }
                };
                NextStep step = NextStep.choose(j == null ? null : j.plan, j == null ? null : j.lengths, now,
                        s == null ? null : () -> s.job.discarded, keeping, model.recognizer == null ? null : model::remaining);
                switch (step.what()) {
                    case WAIT -> lock.wait(step.ms());
                    case NOT_THIS_TEXT -> {
                        Log.w(TAG, "no word of the text in " + step.ms() + " ms");
                        changed();
                    }
                    default -> {
                        if (step.what() == NextStep.What.SEARCH) keeper.working(s.job);
                        if (step.what() == NextStep.What.LISTEN || step.what() == NextStep.What.LENGTH) keeper.working(j);
                        return new Turn(j, step.what() == NextStep.What.SEARCH ? s : null, step, moves);
                    }
                }
            }
        }
    }

    private void measure(Job j, int file) {
        j.lengths.length(file);
        if (j.lengths.unmeasured() < 0 || j != job()) keeper.keep(j);   // a closed book has no other time
    }

    private void listen(Turn turn, WorkerModel model) throws InterruptedException {
        Job j = turn.job;
        Search s = turn.search;
        Task task = turn.step.task();
        int moves = turn.moves;
        LiveMap.Point found = null;
        try {
            if (!model.open(moves)) return;
            listeningFor = s;
            StretchListener.Ear ear = model.ear();
            if (s != null) found = search(s, moves, ear);
            else j.stretch.listen(task, moves, ear);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "cannot listen: " + Trace.of(e));
            if (task != null) failed(j, task, moves, e);   // a search takes a failure for "not found"
        } finally {
            listeningFor = null;
            model.used = SystemClock.elapsedRealtime();
            priority(false);
            if (s != null) awaitAnswer(s, found);
        }
    }

    private void awaitAnswer(Search s, LiveMap.Point found) throws InterruptedException {
        main.post(() -> answer(s, found));
        synchronized (lock) {   // not once more while the answer is on its way
            while (search == s) lock.wait();
        }
    }

    private final class WorkerModel {
        private SpeechModel.Recognizer recognizer;
        private long used;

        long remaining() { return used + KEEP_MODEL_MS - SystemClock.elapsedRealtime(); }

        boolean open(int moves) {
            if (recognizer != null) return true;
            long t = SystemClock.elapsedRealtime();
            priority(true);
            try {
                recognizer = speech.open();
            } catch (IOException e) {
                Log.w(TAG, "the model does not load: " + Trace.of(e));
                modelFailed = moves;
                changed();
                return false;
            }
            Log.d(TAG, "model loaded in " + (SystemClock.elapsedRealtime() - t) + " ms");
            return true;
        }

        StretchListener.Ear ear() {
            SpeechModel.Recognizer model = recognizer;
            return (mono, rate) -> {
                SpeechModel.Recognizer.Heard heard = model.hear(mono, rate);
                return new StretchListener.Heard(heard.tokens(), heard.seconds());
            };
        }

        void release(Job j) {
            if (j != null) keeper.keep(j);
            recognizer.close();
            recognizer = null;
            Log.d(TAG, "model released");
        }
    }

    /** Not at once again: what is missing, a decoder for example, may be there a moment later. */
    private void failed(Job j, Task task, int moves, Exception e) {
        int file = task.from().file();
        // Only listened to in advance: an end not once more, the probes of a chapter are counted
        if (task.kind() == Kind.FILE_END || task.kind() == Kind.CHAPTER) return;
        if (task.kind() == Kind.FILE_START) j.plan.tryAgain(task.kind(), file);
        Throwable cause = e;
        while (cause.getCause() != null) cause = cause.getCause();
        String details = cause instanceof MediaCodec.CodecException c ? " " + c.getDiagnosticInfo() : "";
        long heardTo = j.stretch.heardTo();
        String why = String.format(Locale.ROOT, "%d:%02d %s%s", heardTo / 60_000, heardTo / 1000 % 60, cause.getClass().getName(), details);
        Log.w(TAG, "file " + file + " at " + why);
        j.troubles.failed(file, heardTo, moves, why);
        changed();
        long until = SystemClock.elapsedRealtime() + RETRY_MS;
        synchronized (lock) {
            for (long left; job() == j && search == null && place != null && place.moves() == moves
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

    static LiveMap.Point next(Listened<?> live, int file, long ms, boolean playing, boolean visible, boolean working, IntPredicate broken) {
        return ListenPlan.next(live, file, ms, playing, visible, working, broken, p -> p);
    }

    private LiveMap.Point search(Search s, int moves, StretchListener.Ear ear) throws IOException {
        Job j = s.job;
        long start = SystemClock.elapsedRealtime();
        for (int probe = 0; ; probe++) {
            LiveMap.Point p = j.live.timeOf(s.word);
            LiveMap.Point at = p != null || probe == PROBES || search != s ? null : guess(j, s.word, moves);
            if (at == null) {
                Log.d(TAG, "search result " + p + " after " + probe + " probes, " + (SystemClock.elapsedRealtime() - start) + " ms");
                return p;
            }
            j.stretch.listen(new Task(at, Kind.SEARCH, -1, s.word), moves, ear);
        }
    }

    /** The lengths of the files are read outside the lock of the map: the screen asks it all the time. */
    private LiveMap.Point guess(Job j, int word, int moves) {
        for (;;) {
            int[] unknown = {-1};
            LiveMap.Point p = j.live.guess(word, f -> {
                long ms = j.sound.duration(f);
                if (j.lengths.unmeasured(f, ms)) unknown[0] = f;
                return ms;
            }, at -> j.troubles.past(j.sound, at, moves));
            if (unknown[0] < 0) return p;
            j.lengths.length(unknown[0]);
        }
    }

    /** See {@link KeptFiles#write}. */
    static void write(Listened<?> sound, File file, File noBackup) throws IOException { KeptFiles.write(sound, file, noBackup); }
}
