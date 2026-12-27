package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.ListenPlan.Kind;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Now;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Place;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Task;
import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.HeardKeeper;
import io.github.bsamsonov.listenreadfolder.KeptFiles;
import io.github.bsamsonov.listenreadheard.ChapterSearch;
import io.github.bsamsonov.listenreadheard.Chapters;
import io.github.bsamsonov.listenreadheard.EndTitle;
import io.github.bsamsonov.listenreadheard.HeardRun;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadsound.AudioPieces;
import io.github.bsamsonov.listenreadsound.Mp3Part;
import io.github.bsamsonov.listenreadsound.SoundFile;
import io.github.bsamsonov.listenreadsound.SoundReader;

import android.content.Context;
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
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final int PROBES = 7, WALK_WORDS = 250;
    private static final long SEARCH_AWAKE_MS = 60_000;

    /** The voice it listens ahead of. */
    interface Voice extends BookVoice {
        /** Changes with every Play and jump: a failure is tried again then. */
        int moves();
    }

    private static final class Job extends HeardKeeper.Job {
        final LiveMap live;
        final List<Uri> uris;
        final Troubles troubles = new Troubles();
        final ListenPlan plan;
        final Set<Integer> measured = ConcurrentHashMap.newKeySet();

        Job(String key, Listened<?> sound, List<Uri> uris, File file, FolderCopy folder, int[] chapters) {
            super(key, sound, file, folder);
            live = sound instanceof LiveMap map ? map : null;
            plan = new ListenPlan(sound, uris.size(), chapters, troubles);
            this.uris = uris;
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
    /** Where the sound listened to now, or last, ends. The worker's own. */
    private long heardTo;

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
                    j = job();
                    Now now = new Now(j != null && !j.discarded, place, visible, speech.installed(), modelFailed);
                    moves = now.place() == null ? -1 : now.place().moves();
                    s = search;
                    keep = keeper.leftBehind(j);   // another book is open now
                    if (keep) break;
                    if (s != null && !s.job.discarded) break;
                    s = null;
                    task = j == null ? null : j.plan.atVoice(now);
                    if (task != null) break;
                    length = unmeasured(j, now.open() && now.model());
                    if (length >= 0) break;
                    task = j == null ? null : j.plan.inAdvance(now);
                    if (task != null) break;
                    long unheard = j == null ? -1 : j.plan.noTextHeard(now);
                    if (unheard >= 0) {
                        Log.w(TAG, "no word of the text in " + unheard + " ms");
                        changed();
                        continue;
                    }
                    keep = keeper.due();
                    if (keep) break;
                    long left = model == null ? 0 : now.model() ? used + KEEP_MODEL_MS - SystemClock.elapsedRealtime() : -1;
                    if (model != null && left <= 0) break;
                    if (keeper.owing()) left = left == 0 ? HeardKeeper.RETRY_MS : Math.min(left, HeardKeeper.RETRY_MS);
                    try {
                        lock.wait(left);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (!keep && (s != null || task != null || length >= 0)) keeper.working(s != null ? s.job : j);
            }
            if (keep) {
                keeper.keep();
                continue;
            }
            if (s == null && task == null) {
                if (length >= 0) {
                    length(j, length);
                    if (unmeasured(j) < 0 || j != job()) keeper.keep(j);   // a closed book has no other time
                } else {
                    if (j != null) keeper.keep(j);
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
                if (s != null) found = search(s, moves, model);
                else listen(j, task, moves, null, model);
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
        int file = task.from().file();
        // Only listened to in advance: an end not once more, the probes of a chapter are counted
        if (task.kind() == Kind.FILE_END || task.kind() == Kind.CHAPTER) return;
        if (task.kind() == Kind.FILE_START) j.plan.tryAgain(task.kind(), file);
        Throwable cause = e;
        while (cause.getCause() != null) cause = cause.getCause();
        String details = cause instanceof MediaCodec.CodecException c ? " " + c.getDiagnosticInfo() : "";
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

    private Now now(Job j, Place p) {
        return new Now(j != null && j == job() && !j.discarded, p, visible, speech.installed(), modelFailed);
    }

    static LiveMap.Point next(Listened<?> live, int file, long ms, boolean playing, boolean visible, boolean working, IntPredicate broken) {
        return ListenPlan.next(live, file, ms, playing, visible, working, broken, p -> p);
    }

    private int unmeasured(Job j) {
        return unmeasured(j, j != null && !j.discarded && speech.installed());
    }

    private int unmeasured(Job j, boolean measure) {
        if (!measure) return -1;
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

    private LiveMap.Point search(Search s, int moves, SpeechModel.Recognizer model) throws IOException {
        Job j = s.job;
        long start = SystemClock.elapsedRealtime();
        for (int probe = 0; ; probe++) {
            LiveMap.Point p = j.live.timeOf(s.word);
            LiveMap.Point at = p != null || probe == PROBES || search != s ? null : guess(j, s.word, moves);
            if (at == null) {
                Log.d(TAG, "search result " + p + " after " + probe + " probes, " + (SystemClock.elapsedRealtime() - start) + " ms");
                return p;
            }
            listen(j, new Task(at, Kind.SEARCH), moves, s, model);
        }
    }

    /** The lengths of the files are read outside the lock of the map: the screen asks it all the time. */
    private LiveMap.Point guess(Job j, int word, int moves) {
        for (;;) {
            int[] unknown = {-1};
            LiveMap.Point p = j.live.guess(word, f -> {
                long ms = j.sound.duration(f);
                if (ms <= 0 && !j.measured.contains(f)) unknown[0] = f;
                return ms;
            }, at -> j.troubles.past(j.sound, at, moves));
            if (unknown[0] < 0) return p;
            length(j, unknown[0]);
        }
    }

    /**
     * Listens from the place on, not further than the next stretch listened to before: for the voice while {@link ListenPlan#goOn} says so,
     * for a search until the text around it is known, and up to the word if it is not far. The same for a chapter, but not for long.
     */
    private void listen(Job j, Task asked, int moves, Search s, SpeechModel.Recognizer model) throws IOException {
        long t0 = SystemClock.elapsedRealtime();
        boolean fileEnd = asked.kind() == Kind.FILE_END;
        int file = asked.from().file();
        j.plan.tried(asked.kind(), file);
        heardTo = asked.from().ms();   // a file that does not open fails here
        SoundFile audio = SoundFile.read(app, j.uris.get(file), false);
        Task task = asked;
        if (audio.indexed() && (fileEnd || asked.kind() == Kind.VOICE && asked.by() >= 0)) {
            long ms = audio.from(asked.from().ms(), fileEnd ? Long.MAX_VALUE : asked.by());
            if (ms > asked.from().ms()) task = new Task(new Listened.Point(file, ms), asked.kind(), -1, asked.word());
        }
        LiveMap.Point from = task.from();
        heardTo = from.ms();
        if (fileEnd && j.sound.covers(file, from.ms())) return;   // garbage between a title and its number: these words are known
        boolean chapter = task.kind() == Kind.CHAPTER;
        long start = s == null && !fileEnd && !chapter ? j.troubles.start(file, from.ms()) : from.ms();   // past a damaged place
        long all = audio.indexed() ? exact(j, file, audio.durationMs()) : j.sound.duration(file);
        boolean skipped = start > from.ms();
        long passedTo = HeardRun.passedOver(j.sound, file, from.ms(), start, j.troubles.nextSkip(file, from.ms(), moves));
        if (passedTo >= 0) {   // the sound after it was read before
            j.troubles.reached(file, from.ms(), passedTo, moves);
            changed();
            return;
        }
        if (HeardRun.nothingAfter(j.sound, file, from.ms(), start, all)) {
            j.troubles.giveUp(file);
            changed();
            return;
        }
        if (all > 0 && start >= all - HeardRun.LITTLE_MS) {
            j.sound.setDuration(file, all);
            if (fileEnd && from.ms() > all) {   // the file is shorter than it says: its end is somewhere else
                j.plan.tryAgain(asked.kind(), file);
                return;
            }
            new HeardRun(j.sound, file, from.ms(), -1).fileEnded(from.ms(), all);
            j.unsaved = true;
            changed();
            return;
        }
        long[] base = {-1};
        Mp3Part part = null;
        MediaExtractor extractor = new MediaExtractor();
        try {
            part = audio.open(start, extractor);
            if (part != null) {
                base[0] = part.ms();
                // No frame to open from at the place itself, only after it
                if (skipped) start = Math.max(start, base[0]);
            }
        } catch (IOException | RuntimeException e) {
            extractor.release();
            throw e;
        }
        HeardRun found = new HeardRun(j.sound, file, from.ms(), start, task.by());
        // The words of the run end where the next stretch begins: past it nothing would be found, and all marked as listened to
        // The same where the sound goes on after garbage: it is opened anew there
        boolean goesOn = part != null && part.next() >= 0;
        long next = j.sound.nextFrom(file, from.ms());
        if (fileEnd && next != Long.MAX_VALUE) {
            found.upTo(next);
            next += EndTitle.OVER_MS;
        }
        long stop = Math.min(goesOn ? part.next() : Long.MAX_VALUE, Math.min(next, j.troubles.nextSkip(file, from.ms(), moves)));
        long[] taken = {0};
        boolean[] reached = {false};
        AudioPieces[] pieces = {null};
        int[] rate = {0};
        int count = 0, lost = 0;
        long to = from.ms();
        Place seen = place;
        boolean done = false;
        IOException failure = null;
        try (SoundReader in = new SoundReader(extractor, part != null ? 0 : start)) {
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
                if (search != s || job() != j || j.discarded) return;
                Place p = place;
                if (s == null && p != seen) {   // the voice may have been moved
                    seen = p;
                    if (j.discarded || !j.plan.goOn(now(j, p), task.kind(), file, to)) return;
                }
                if (pieces[0] == null) continue;
                while (!done) {
                    long at = base[0] + pieces[0].startMs();
                    float[] piece = pieces[0].take(!more);
                    if (piece == null) break;
                    if (skipped && count == 0 && base[0] > start) {   // the sound begins later than asked for
                        start = base[0];
                        found = new HeardRun(j.sound, file, from.ms(), start, task.by());
                    }
                    priority(s != null || j.plan.urgent(now(j, place)));
                    SpeechModel.Recognizer.Heard heard = model.hear(
                            // the rest before a stretch or the end may be too short for the model
                            piece.length < rate[0] / 2 ? Arrays.copyOf(piece, rate[0] / 2) : piece, rate[0]);
                    long length = piece.length * 1000L / rate[0];
                    heardTo = to = at + length;
                    boolean known;
                    synchronized (j) {   // words saved without the time they reach to would be heard twice
                        if (j.discarded) return;
                        known = found.hear(base[0], heard.tokens(), heard.seconds(), piece, rate[0], at);
                        j.plan.heard(found.latest());
                        j.unsaved = true;
                    }
                    // Read past the damaged place: before goOn() asks where to listen next
                    if (skipped && count == 0) j.troubles.skipped(file, from.ms(), start, moves);
                    if (!known) {
                        lost++;
                        Log.d(TAG, "not in the text, file " + file + " at " + at + " ms");
                    }
                    if (count++ == 0) Log.d(TAG, "first piece after " + (SystemClock.elapsedRealtime() - t0) + " ms, " + found.size() + " words");
                    changed();
                    if (keeper.minutePassed(j)) keeper.save(j);
                    if (s != null) {
                        int last = found.lastPlace();
                        done = lost >= ChapterSearch.PROBE_PIECES || last >= s.word || last >= 0 && s.word - last > WALK_WORDS;
                    } else {
                        Now now = now(j, place);
                        if (chapter) {
                            done = ChapterSearch.over(task.word(), found.lastPlace(), lost, to - from.ms())
                                    || j.discarded || !j.plan.goOn(now, task.kind(), file, to);
                        } else {
                            ListenPlan.English english = j.plan.notEnglish(now);
                            if (english != null) {
                                Log.w(TAG, "not English: " + english.common() + " of " + english.words());
                                changed();
                            }
                            done = english != null || j.plan.nothingHeard(now, length)
                                    || j.discarded || !j.plan.goOn(now, task.kind(), file, to);
                        }
                    }
                }
            }
            if (failure == null && !done && !reached[0] && part != null) {
                long at = base[0] + (rate[0] == 0 ? 0 : taken[0] * 1000 / rate[0]);
                if (part.early(at)) failure = new IOException("The sound ends at " + at + " ms of " + part.end());
            }
            if (failure != null) {
                if (!done && count > 0) {
                    found.broken(to);
                    j.unsaved = true;
                    changed();
                }
                throw failure;
            }
            boolean joined = reached[0] || goesOn;
            if (!done && skipped && count == 0) {   // the file ends before it, or the sound known already begins
                j.troubles.nothingRead(file, from.ms(), joined ? stop : -1, moves);
                changed();
                return;
            }
            if (!done && task.kind() == Kind.VOICE) found.settle(Math.max(to, Math.max(start, task.by())));
            if (!done && joined) {
                found.joined(stop);
                j.unsaved = true;
                changed();
            } else if (!done) {   // the end of the file
                found.fileEnded(to, audio.indexed() ? audio.durationMs() : to);
                changed();
                j.unsaved = true;
            }
        } finally {
            if (count > 0) {
                j.unsaved = true;   // the last words are settled after the last piece
                if (task.kind() != Kind.FILE_START && !fileEnd && !chapter) keeper.save(j);   // these are many and short: saved together
                long ms = SystemClock.elapsedRealtime() - t0;
                Log.d(TAG, task.kind() + " file " + file + " " + from.ms() + ".." + to + " ms in " + ms + " ms, "
                        + count + " pieces, " + lost + " not in the text, " + found.size() + " words");
            }
            Place p = place;   // nobody is there: the folder may be copied now, with the words heard after the last save too
            if (j != job() || p == null || !p.playing() && !visible) keeper.publish(j);
        }
    }

    /** See {@link KeptFiles#write}. */
    static void write(Listened<?> sound, File file, File noBackup) throws IOException { KeptFiles.write(sound, file, noBackup); }
}
