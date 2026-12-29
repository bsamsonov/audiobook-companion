package io.github.bsamsonov.listenreadahead;

import io.github.bsamsonov.listenreadahead.ListenPlan.Kind;
import io.github.bsamsonov.listenreadahead.ListenPlan.Now;
import io.github.bsamsonov.listenreadahead.ListenPlan.Place;
import io.github.bsamsonov.listenreadahead.ListenPlan.Task;
import io.github.bsamsonov.listenreadheard.ChapterSearch;
import io.github.bsamsonov.listenreadheard.EndTitle;
import io.github.bsamsonov.listenreadheard.HeardRun;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadsound.AudioPieces;
import io.github.bsamsonov.listenreadsound.Mp3Part;
import io.github.bsamsonov.listenreadsound.SoundReader;

import java.io.IOException;
import java.util.Arrays;

/** Listens to one stretch of a file and puts its words into the book. */
public final class StretchListener {
    private static final int WALK_WORDS = 250;

    public interface Ear { Heard hear(float[] mono, int rate) throws IOException; }
    public record Heard(String[] tokens, float[] seconds) {}

    public interface Sounds { Sound open(int file) throws IOException; }
    public interface Sound {
        boolean indexed();
        long durationMs();   // only with an index
        long from(long ms, long need);
        Reading read(long ms) throws IOException;
    }

    public interface Reading extends AutoCloseable {
        Mp3Part part();   // null: the file is given as it is
        /** The part and the place of the voice are known before the decoder is started. */
        void prepare() throws IOException;
        long startMs();
        boolean read(SoundReader.Sink sink) throws IOException;
        @Override void close();
    }

    public interface Outside {
        Now now();
        boolean left();
        boolean discarded();
        long length(int file);
        void counted(int file, long ms);
        /** Adds the words and marks them unsaved together. False if discarded, with nothing added. */
        boolean add(Runnable words);
        void unsaved();
        void changed();
        void pieceHeard();
        void save();
        void ended();
        void urgent(boolean urgent);
        void log(String what);
        void warn(String what);
    }

    private final Listened<?> sound;
    private final ListenPlan plan;
    private final Troubles troubles;
    private final Sounds sounds;
    private final Outside outside;
    private long heardTo;

    public StretchListener(Listened<?> sound, ListenPlan plan, Troubles troubles, Sounds sounds, Outside outside) {
        this.sound = sound;
        this.plan = plan;
        this.troubles = troubles;
        this.sounds = sounds;
        this.outside = outside;
    }

    public void listen(Task asked, int moves, Ear ear) throws IOException {
        new Stretch(asked, moves, ear).listen();
    }

    /** Where the sound listened to now, or last, ends: a failure is there. */
    public long heardTo() { return heardTo; }

    private final class Stretch {
        private final long t0 = System.nanoTime();
        private final int file, moves;
        private final Ear ear;
        private final Kind kind;
        private final boolean fileEnd, chapter, search;
        private Task task;
        private Sound audio;
        private Mp3Part part;
        private HeardRun found;
        private long start, stop, base = -1, taken, to;
        private boolean skipped, goesOn, reached, done, known;
        private AudioPieces pieces;
        private int rate, count, lost;
        private Place seen;
        private IOException failure;

        Stretch(Task task, int moves, Ear ear) {
            this.task = task;
            this.moves = moves;
            this.ear = ear;
            file = task.from().file();
            kind = task.kind();
            fileEnd = kind == Kind.FILE_END;
            chapter = kind == Kind.CHAPTER;
            search = kind == Kind.SEARCH;
        }

        void listen() throws IOException {
            if (!begin()) return;
            Reading in = audio.read(start);   // not opened: nothing has begun, and nothing ends
            try (in) {
                whereToStop(in.part());
                seen = search ? null : outside.now().place();
                in.prepare();
                if (readPieces(in)) finish();
            } finally {
                ended();
            }
        }

        private long from() { return task.from().ms(); }

        private boolean begin() throws IOException {
            plan.tried(kind, file);
            heardTo = from();   // a file that does not open fails here
            audio = sounds.open(file);
            if (audio.indexed() && (fileEnd || kind == Kind.VOICE && task.by() >= 0)) {
                long ms = audio.from(from(), fileEnd ? Long.MAX_VALUE : task.by());
                if (ms > from()) task = new Task(new Listened.Point(file, ms), kind, -1, task.word());
            }
            heardTo = to = from();
            if (fileEnd && sound.covers(file, from())) return false;   // garbage between a title and its number: these words are known
            start = search || fileEnd || chapter ? from() : troubles.start(file, from());
            long all;
            if (audio.indexed()) {
                all = audio.durationMs();
                outside.counted(file, all);
            } else {
                all = outside.length(file);
            }
            skipped = start > from();
            long passedTo = HeardRun.passedOver(sound, file, from(), start, troubles.nextSkip(file, from(), moves));
            if (passedTo >= 0) {   // the sound after it was read before
                troubles.reached(file, from(), passedTo, moves);
                outside.changed();
            } else if (HeardRun.nothingAfter(sound, file, from(), start, all)) {
                troubles.giveUp(file);
                outside.changed();
            } else if (all > 0 && start >= all - HeardRun.LITTLE_MS) {
                sound.setDuration(file, all);
                if (fileEnd && from() > all) {   // the file is shorter than it says: its end is somewhere else
                    plan.tryAgain(kind, file);
                } else {
                    new HeardRun(sound, file, from(), -1).fileEnded(from(), all);
                    outside.unsaved();
                    outside.changed();
                }
            } else return true;
            return false;
        }

        private void whereToStop(Mp3Part part) {
            this.part = part;
            if (part != null) {
                base = part.ms();
                // No frame to open from at the place itself, only after it
                if (skipped) start = Math.max(start, base);
            }
            found = new HeardRun(sound, file, from(), start, task.by());
            // The words of the run end where the next stretch begins: past it nothing would be found, and all marked as listened to
            // The same where the sound goes on after garbage: it is opened anew there
            goesOn = part != null && part.next() >= 0;
            long next = sound.nextFrom(file, from());
            if (fileEnd && next != Long.MAX_VALUE) {
                found.upTo(next);
                next += EndTitle.OVER_MS;
            }
            stop = Math.min(goesOn ? part.next() : Long.MAX_VALUE, Math.min(next, troubles.nextSkip(file, from(), moves)));
        }

        private boolean readPieces(Reading in) throws IOException {
            for (boolean more = true; more && !done;) {
                try {
                    more = !reached && in.read((mono, n, hz) -> takeSound(in, mono, n, hz));
                } catch (IOException e) {   // what is decoded by now is good
                    failure = e;
                    more = false;
                    // Next to nothing: with it the place passed over would be taken for listened to
                    if (rate == 0 || taken < rate) pieces = null;
                }
                if (outside.left()) return false;
                if (!search) {
                    Now now = outside.now();
                    if (now.place() != seen) {   // the voice may have been moved
                        seen = now.place();
                        if (outside.discarded() || !plan.goOn(now, kind, file, to)) return false;
                    }
                }
                while (pieces != null && !done) {
                    long at = base + pieces.startMs();
                    float[] piece = pieces.take(!more);
                    if (piece == null) break;
                    if (!hear(piece, at)) return false;
                }
            }
            return true;
        }

        private void takeSound(Reading in, float[] mono, int n, int hz) {
            if (pieces == null) {
                pieces = new AudioPieces(rate = hz);
                if (base < 0) base = in.startMs();
            }
            if (stop != Long.MAX_VALUE) {
                long room = Math.max(0, (stop - base) * hz / 1000 - taken);
                reached = n >= room;
                n = (int) Math.min(n, room);
            }
            taken += n;
            pieces.add(mono, n);
        }

        private boolean hear(float[] piece, long at) throws IOException {
            if (skipped && count == 0 && base > start) {   // the sound begins later than asked for
                start = base;
                found = new HeardRun(sound, file, from(), start, task.by());
            }
            outside.urgent(search || plan.urgent(outside.now()));
            // The rest before a stretch or the end may be too short for the model
            Heard heard = ear.hear(piece.length < rate / 2 ? Arrays.copyOf(piece, rate / 2) : piece, rate);
            long length = piece.length * 1000L / rate;
            heardTo = to = at + length;
            if (!outside.add(() -> {
                known = found.hear(base, heard.tokens(), heard.seconds(), piece, rate, at);
                plan.heard(found.latest());
            })) return false;
            // Read past the damaged place: before goOn() asks where to listen next
            if (skipped && count == 0) troubles.skipped(file, from(), start, moves);
            if (!known) {
                lost++;
                outside.log("not in the text, file " + file + " at " + at + " ms");
            }
            if (count++ == 0) outside.log("first piece after " + elapsed() + " ms, " + found.size() + " words");
            outside.pieceHeard();
            done = stopAfter(length);
            return true;
        }

        private boolean stopAfter(long length) {
            if (search) {
                int last = found.lastPlace();
                return lost >= ChapterSearch.PROBE_PIECES || last >= task.word() || last >= 0 && task.word() - last > WALK_WORDS;
            }
            Now now = outside.now();
            if (chapter) {
                return ChapterSearch.over(task.word(), found.lastPlace(), lost, to - from())
                        || outside.discarded() || !plan.goOn(now, kind, file, to);
            }
            ListenPlan.English english = plan.notEnglish(now);
            if (english != null) {
                outside.warn("not English: " + english.common() + " of " + english.words());
                outside.changed();
            }
            return english != null || plan.nothingHeard(now, length) || outside.discarded() || !plan.goOn(now, kind, file, to);
        }

        private void finish() throws IOException {
            if (failure == null && !done && !reached && part != null) {
                long at = base + (rate == 0 ? 0 : taken * 1000 / rate);
                if (part.early(at)) failure = new IOException("The sound ends at " + at + " ms of " + part.end());
            }
            if (failure != null) {
                if (!done && count > 0) {
                    found.broken(to);
                    outside.unsaved();
                    outside.changed();
                }
                throw failure;
            }
            if (done) return;
            boolean joined = reached || goesOn;
            if (skipped && count == 0) {   // the file ends before it, or the sound known already begins
                troubles.nothingRead(file, from(), joined ? stop : -1, moves);
                outside.changed();
                return;
            }
            if (kind == Kind.VOICE) found.settle(Math.max(to, Math.max(start, task.by())));
            if (joined) {
                found.joined(stop);
                outside.unsaved();
                outside.changed();
            } else {   // the end of the file
                found.fileEnded(to, audio.indexed() ? audio.durationMs() : to);
                outside.changed();
                outside.unsaved();
            }
        }

        private long elapsed() { return (System.nanoTime() - t0) / 1_000_000; }

        private void ended() {
            if (count > 0) {
                outside.unsaved();   // the last words are settled after the last piece
                if (kind != Kind.FILE_START && !fileEnd && !chapter) outside.save();   // these are many and short: saved together
                outside.log(kind + " file " + file + " " + from() + ".." + to + " ms in " + elapsed() + " ms, "
                        + count + " pieces, " + lost + " not in the text, " + found.size() + " words");
            }
            outside.ended();
        }
    }
}
