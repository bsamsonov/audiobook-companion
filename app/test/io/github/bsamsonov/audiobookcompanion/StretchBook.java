package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.ListenPlan.Kind;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Now;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Place;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Task;
import io.github.bsamsonov.audiobookcompanion.StretchListener.Ear;
import io.github.bsamsonov.audiobookcompanion.StretchListener.Heard;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardRun;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadsound.Mp3Part;
import io.github.bsamsonov.listenreadsound.SoundReader;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class StretchBook {
    private static final int RATE = 1000;
    static final int MOVES = 1;
    private static final List<String> FILES = List.of("one", "two");
    private static final long[] SIZES = {1, 1};
    static final IOException DAMAGED = new IOException("damaged sound");

    static Listened.Point at(int file, long ms) { return new Listened.Point(file, ms); }
    static Task task(long from, Kind kind) { return task(from, kind, -1); }
    static Task task(long from, Kind kind, long by) { return new Task(at(0, from), kind, by); }
    static Task search(int word) { return new Task(at(0, 0), Kind.SEARCH, -1, word); }
    static Mp3Part mp3(long start, long end) { return new Mp3Part(start, 0, 1, end, -1); }

    static Heard says(String words, int... times) {
        String[] tokens = words.isEmpty() ? new String[0] : words.split(" ");
        float[] seconds = new float[times.length];
        for (int i = 0; i < tokens.length; i++) {
            tokens[i] = " " + tokens[i];
            seconds[i] = times[i] / 1000f;
        }
        return new Heard(tokens, seconds);
    }

    private static String text(int from, int to) {
        StringBuilder words = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (i > from) words.append(' ');
            words.append("word").append((char) ('a' + i / 26)).append((char) ('a' + i % 26));
        }
        return words.toString();
    }

    static Heard matched(int from) {
        return says(text(from, from + 8), 100, 200, 300, 400, 500, 600, 700, 800);
    }

    static Book heard(long duration) { return new Book(new HeardText("book", FILES, SIZES), duration); }

    static Book live() {
        return new Book(new LiveMap(new BookWords(List.of(text(0, 400))), "book", FILES, SIZES), 120_000);
    }

    interface Attempt { void run() throws IOException; }

    static IOException fails(Attempt attempt) {
        try {
            attempt.run();
        } catch (IOException e) {
            return e;
        }
        throw new AssertionError("The listening did not fail");
    }

    static final class Book implements StretchListener.Outside {
        final Listened<?> sound;
        final Troubles troubles = new Troubles();
        final ListenPlan plan;
        final StretchListener listener;
        Place place = new Place(0, 0, MOVES, true);
        boolean open = true, discarded, searchCancelled;
        Audio audio;
        IOException soundFailure;
        int saves, ends, unsaved, changes;
        final List<Boolean> urgency = new ArrayList<>();
        final List<String> logs = new ArrayList<>(), warnings = new ArrayList<>();

        Book(Listened<?> sound, long duration) {
            this.sound = sound;
            audio = new Audio(duration);
            sound.setDuration(0, duration);
            sound.setDuration(1, 20_000);
            plan = new ListenPlan(sound, sound.files(), new int[0], troubles);
            listener = new StretchListener(sound, plan, troubles, file -> {
                if (soundFailure != null) throw soundFailure;
                return audio;
            }, this);
        }

        void listen(Task task, Ear ear) throws IOException {
            place = new Place(0, task.from().ms(), MOVES, true);
            listener.listen(task, MOVES, ear);
        }

        void seed(long from, long to, boolean end, String word, int... times) {
            HeardRun run = new HeardRun(sound, 0, from, -1);
            Heard heard = says(word, times);
            run.hear(from, heard.tokens(), heard.seconds(), new float[(int) (to - from)], RATE, from);
            if (end) run.fileEnded(to, to);
        }

        void damage(long at) {
            troubles.failed(0, at, MOVES, "damage");
            troubles.failed(0, at, MOVES, "damage");
        }

        LiveMap map() { return (LiveMap) sound; }
        List<HeardText.Word> heard() { return ((HeardText) sound).snapshot().stream().flatMap(p -> p.words().stream()).toList(); }
        List<String> words() { return heard().stream().map(HeardText.Word::text).toList(); }
        List<Long> times() { return heard().stream().map(HeardText.Word::first).toList(); }

        void kept(int saves, int closes) {
            eq(saves, this.saves);
            eq(closes, audio.closes);
        }

        @Override public Now now() { return new Now(open && !discarded, place, true, true, -1); }
        @Override public boolean left() { return !open || discarded || searchCancelled; }
        @Override public boolean discarded() { return discarded; }
        @Override public long length(int file) { return sound.duration(file); }
        @Override public void counted(int file, long ms) { sound.counted(file, ms); }
        @Override public boolean add(Runnable words) {
            if (discarded) return false;
            words.run();
            return true;
        }
        @Override public void unsaved() { unsaved++; }
        @Override public void changed() { changes++; }
        @Override public void pieceHeard() {}
        @Override public void save() { saves++; }
        @Override public void ended() { ends++; }
        @Override public void urgent(boolean urgent) { urgency.add(urgent); }
        @Override public void log(String what) { logs.add(what); }
        @Override public void warn(String what) { warnings.add(what); }
    }

    static final class Audio implements StretchListener.Sound {
        final long end;
        long start;
        Mp3Part part, laterPart;
        int portionMs = Integer.MAX_VALUE;
        IOException openFailure, prepareFailure, failure;
        Runnable decoding = () -> {}, between = () -> {};
        int closes;

        Audio(long end) { this.end = end; }
        @Override public boolean indexed() { return part != null; }
        @Override public long durationMs() { return laterPart == null ? part.end() : laterPart.end(); }
        @Override public long from(long ms, long need) {
            return laterPart != null && ms < laterPart.ms() && laterPart.ms() <= need ? laterPart.ms() : ms;
        }

        @Override public StretchListener.Reading read(long ms) throws IOException {
            if (openFailure != null) throw openFailure;
            Mp3Part opened = laterPart != null && ms >= laterPart.ms() ? laterPart : part;
            long first = opened != null ? opened.ms() : Math.max(ms, start);
            long limit = opened != null && opened.next() >= 0 ? Math.min(end, opened.end()) : end;
            long decoderStart = opened == null ? first : 0;
            return new StretchListener.Reading() {
                private long next = first;

                @Override public Mp3Part part() { return opened; }
                @Override public void prepare() throws IOException {
                    if (prepareFailure != null) throw prepareFailure;
                }
                @Override public long startMs() { return next == first ? -1 : decoderStart; }
                @Override public boolean read(SoundReader.Sink sink) throws IOException {
                    if (next >= limit) return false;
                    (next == first ? decoding : between).run();
                    int ms = (int) Math.min(portionMs, limit - next);
                    next += ms;
                    float[] mono = new float[ms * RATE / 1000];
                    Arrays.fill(mono, 1f);
                    sink.sound(mono, mono.length, RATE);
                    if (failure != null && next == limit) throw failure;
                    return true;
                }
                @Override public void close() { closes++; }
            };
        }
    }
}
