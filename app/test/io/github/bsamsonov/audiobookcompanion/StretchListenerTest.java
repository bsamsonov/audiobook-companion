package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.ListenPlan.Kind;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Now;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Place;
import io.github.bsamsonov.audiobookcompanion.ListenPlan.Task;
import io.github.bsamsonov.audiobookcompanion.StretchListener.Ear;
import io.github.bsamsonov.audiobookcompanion.StretchListener.Heard;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.ChapterSearch;
import io.github.bsamsonov.listenreadheard.EndTitle;
import io.github.bsamsonov.listenreadheard.HeardRun;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadsound.Mp3Part;
import io.github.bsamsonov.listenreadsound.SoundReader;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The sound and the model are supplied here; the book and the choice of what to listen to are real. */
public final class StretchListenerTest {
    private static final int RATE = 1000, MOVES = 1;
    private static final List<String> FILES = List.of("one", "two");
    private static final long[] SIZES = {1, 1};
    private static final IOException DAMAGED = new IOException("damaged sound");

    public static void main(String[] args) throws IOException {
        retriesTheRealEnd();
        tooLittleSoundAtTheEnd();
        padsThePieceBeforeKnownSound();
        overlapsAKnownTitle();
        failureBeforeOneSecond();
        failureAfterOneSecond();
        earlyMp3End();
        expectedMp3End();
        damageAtTheEnd();
        damageBeforeKnownSound();
        noSoundAfterDamage();
        soundStartsLaterThanTheSkip();
        discardedDuringRecognition();
        bookChangesDuringTheLastPiece();
        searchReachesTheWord();
        searchEndsTooFarBeforeTheWord();
        searchRunsOutOfPieces();
        searchIgnoresAMovedVoice();
        openingAndRecognitionFailures();
        System.out.println("StretchListenerTest: OK");
    }

    private static void retriesTheRealEnd() throws IOException {
        Book b = heard(50_000);
        b.plan.tried(Kind.FILE_START, 0);
        b.audio = new Audio(35_000);
        b.audio.part = mp3(25_000, 35_000);
        Task over = b.plan.inAdvance(b.now());
        b.listen(over, (mono, rate) -> says("chapter", 1000));
        Task real = b.plan.inAdvance(b.now());
        eq(task(25_000, Kind.FILE_END, Long.MAX_VALUE), real);
        b.listen(real, (mono, rate) -> mono.length == 4600 ? says("chapter", 1000) : says(""));

        eq(35_000L, b.sound.duration(0));
        eq(List.of(26_000L), b.times());
        eq(List.of("chapter"), b.words());
        eq(at(1, 0), b.sound.missing(0, 26_000));
        b.kept(0, 1);
    }

    private static void tooLittleSoundAtTheEnd() throws IOException {
        Book b = heard(20_000);
        b.audio = new Audio(20_000);
        b.listen(task(19_850, Kind.FILE_END), (mono, rate) -> says("word", 50));

        eq(List.of(), b.words());
        eq(at(0, 0), b.sound.missing(0, 0));
        eq(at(1, 0), b.sound.missing(0, 19_850));
        eq(19_850L, b.sound.heardTo(0, 0));
        b.kept(0, 0);
    }

    private static void padsThePieceBeforeKnownSound() throws IOException {
        Book b = heard(10_000);
        b.seed(1300, 4000, false, "after", 100);
        float[] padded = new float[500];
        Arrays.fill(padded, 0, 300, 1f);
        b.listen(task(1000, Kind.VOICE), (mono, rate) ->
                says(Arrays.equals(padded, mono) ? "before" : "after", 100));

        eq(List.of("before", "after"), b.words());
        eq(List.of(1100L, 1400L), b.times());
        eq(at(0, 4000), b.sound.missing(0, 1000));
        b.kept(1, 1);
    }

    private static void overlapsAKnownTitle() throws IOException {
        Book b = heard(40_000);
        b.seed(23_000, 40_000, true, "Holden", 50);
        b.listen(task(20_000, Kind.FILE_END, Long.MAX_VALUE), (mono, rate) ->
                mono.length == 3000 + EndTitle.OVER_MS ? says("Chapter XI Holden", 1000, 1500, 3050) : says("Holden", 1000));

        eq(List.of("Chapter", "XI", "Holden"), b.words());
        eq(List.of(21_000L, 21_500L, 23_050L), b.times());
        eq(at(1, 0), b.sound.missing(0, 21_000));
        b.kept(0, 1);
    }

    private static void failureBeforeOneSecond() {
        Book b = heard(20_000);
        b.audio = new Audio(2899);
        b.audio.failure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(2000, Kind.VOICE), (mono, rate) -> says("unheard", 100))));

        eq(List.of(), b.words());
        eq(at(0, 2000), b.sound.missing(0, 2000));
        eq(2000L, b.listener.heardTo());
        b.kept(0, 1);
    }

    private static void failureAfterOneSecond() {
        Book b = heard(20_000);
        b.audio = new Audio(12_500);
        b.audio.failure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(2000, Kind.VOICE), (mono, rate) ->
                says(mono.length == 4600 ? "first" : "last", 100))));

        eq(List.of("first", "last"), b.words());
        eq(List.of(2100L, 6700L), b.times());
        eq(at(0, 12_500), b.sound.missing(0, 2000));
        eq(12_500L, b.listener.heardTo());
        b.kept(1, 1);
    }

    private static void earlyMp3End() {
        Book b = heard(30_000);
        b.audio = new Audio(24_000);
        b.audio.part = mp3(20_000, 30_000);
        eq("The sound ends at 24000 ms of 30000",
                fails(() -> b.listen(task(20_000, Kind.FILE_END), (mono, rate) -> says("short", 100))).getMessage());

        eq(List.of("short"), b.words());
        eq(List.of(20_100L), b.times());
        eq(at(0, 24_000), b.sound.missing(0, 20_000));
        eq(24_000L, b.listener.heardTo());
        b.kept(0, 1);
    }

    private static void expectedMp3End() throws IOException {
        Book b = heard(30_000);
        b.audio = new Audio(29_600);
        b.audio.part = mp3(22_000, 30_000);
        b.listen(task(22_000, Kind.FILE_END), (mono, rate) -> says("end", 100));

        eq(List.of("end"), b.words());
        eq(List.of(22_100L), b.times());
        eq(at(1, 0), b.sound.missing(0, 22_000));
        eq(30_000L, b.sound.duration(0));
        b.kept(0, 1);
    }

    private static void damageAtTheEnd() throws IOException {
        Book b = heard(20_000);
        b.damage(19_600);
        b.listen(task(19_600, Kind.VOICE), (mono, rate) -> says("unheard", 100));

        eq(List.of(), b.words());
        eq(at(0, 19_600), b.sound.missing(0, 19_600));
        eq(null, b.plan.atVoice(b.now()));
        b.kept(0, 0);
    }

    private static void damageBeforeKnownSound() throws IOException {
        Book b = heard(20_000);
        b.seed(15_000, 20_000, true, "known", 100);
        b.damage(14_600);
        b.listen(task(14_600, Kind.VOICE), (mono, rate) -> says("unheard", 100));

        eq(List.of("known"), b.words());
        eq(List.of(15_100L), b.times());
        eq(at(0, 14_600), b.sound.missing(0, 14_600));
        eq(at(1, 0), b.troubles.missing(b.sound, 0, 14_600, MOVES));
        b.kept(0, 0);
    }

    private static void noSoundAfterDamage() throws IOException {
        Book b = heard(40_000);
        b.audio = new Audio(20_000);
        b.damage(19_700);
        b.listen(task(19_700, Kind.VOICE), (mono, rate) -> says("unheard", 100));

        eq(List.of(), b.words());
        eq(40_000L, b.sound.duration(0));
        eq(at(0, 19_700), b.sound.missing(0, 19_700));
        eq(null, b.plan.atVoice(b.now()));
        b.kept(0, 1);
    }

    private static void soundStartsLaterThanTheSkip() throws IOException {
        Book b = heard(21_000);
        b.seed(0, 5000, false, "before", 100);
        b.damage(5000);
        b.audio = new Audio(20_000);
        b.audio.start = 6200;
        b.listen(task(5000, Kind.VOICE), (mono, rate) -> says(mono.length == 4600 ? "after" : "later", 100));

        eq(List.of("before", "after", "later"), b.words());
        eq(List.of(100L, 6300L, 10_900L), b.times());
        eq(at(0, 5000), b.sound.missing(0, 0));
        eq(at(0, 5900), b.sound.missing(0, 5900));
        eq(at(1, 0), b.troubles.missing(b.sound, 0, 5000, MOVES));
        b.kept(1, 1);
    }

    private static void discardedDuringRecognition() throws IOException {
        Book b = heard(20_000);
        b.seed(0, 1000, false, "known", 100);
        b.listen(task(1000, Kind.VOICE), (mono, rate) -> {
            b.discarded = true;
            return says("discarded", 100);
        });

        eq(List.of("known"), b.words());
        eq(List.of(100L), b.times());
        eq(at(0, 1000), b.sound.missing(0, 0));
        b.kept(0, 1);
    }

    private static void bookChangesDuringTheLastPiece() throws IOException {
        Book b = heard(20_000);
        b.audio.decoding = () -> b.place = new Place(1, 0, MOVES + 1, true);
        b.listen(task(16_000, Kind.FILE_END), (mono, rate) -> {
            b.open = false;
            b.place = null;
            return says("ending", 100);
        });

        eq(List.of("ending"), b.words());
        eq(List.of(16_100L), b.times());
        eq(at(1, 0), b.sound.missing(0, 16_000));
        b.kept(0, 1);
    }

    private static void searchReachesTheWord() throws IOException {
        Book b = live();
        b.audio = new Audio(20_000);
        b.listen(search(7), (mono, rate) -> mono.length == 4600 ? matched(0) : matched(8));

        eq(at(0, 1100), b.map().timeOf(7));
        eq(null, b.map().timeOf(8));
        eq(at(0, 4600), b.sound.missing(0, 0));
        b.kept(1, 1);
    }

    private static void searchEndsTooFarBeforeTheWord() throws IOException {
        Book b = live();
        b.audio = new Audio(20_000);
        b.listen(search(350), (mono, rate) -> mono.length == 4600 ? matched(0) : matched(343));

        eq(at(0, 1100), b.map().timeOf(7));
        eq(null, b.map().timeOf(350));
        eq(at(0, 4600), b.sound.missing(0, 0));
        b.kept(1, 1);
    }

    private static void searchRunsOutOfPieces() throws IOException {
        Book b = live();
        b.audio = new Audio(60_000);
        b.listen(search(350), (mono, rate) -> says("unscripted", 100));

        eq(0, b.map().snapshot().size());
        eq(at(0, 4600 + (ChapterSearch.PROBE_PIECES - 1) * 12_600L), b.sound.missing(0, 0));
        b.kept(1, 1);
    }

    private static void searchIgnoresAMovedVoice() throws IOException {
        Book b = live();
        b.audio = new Audio(20_000);
        b.audio.decoding = () -> b.place = new Place(0, 90_000, MOVES + 1, true);
        b.listen(search(25), (mono, rate) -> mono.length == 4600 ? matched(0) : matched(18));

        eq(at(0, 5700), b.map().timeOf(25));
        eq(at(0, 20_000), b.sound.missing(0, 0));
        b.kept(1, 1);
    }

    private static void openingAndRecognitionFailures() {
        Book b = heard(20_000);
        Ear words = (mono, rate) -> says("unheard", 100);
        b.soundFailure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(1250, Kind.VOICE), words)));
        eq(1250L, b.listener.heardTo());
        b.kept(0, 0);
        eq(0, b.ends);

        b.soundFailure = null;
        b.audio.openFailure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(1500, Kind.VOICE), words)));
        eq(1500L, b.listener.heardTo());
        b.kept(0, 0);
        eq(0, b.ends);

        b.audio.openFailure = null;
        b.audio.prepareFailure = DAMAGED;
        eq(DAMAGED, fails(() -> b.listen(task(2000, Kind.VOICE), words)));
        eq(2000L, b.listener.heardTo());
        b.kept(0, 1);
        eq(1, b.ends);

        b.audio.prepareFailure = null;
        Ear badEar = (mono, rate) -> { throw DAMAGED; };
        eq(DAMAGED, fails(() -> b.listen(task(2500, Kind.VOICE), badEar)));
        eq(List.of(), b.words());
        eq(at(0, 2500), b.sound.missing(0, 2500));
        eq(2500L, b.listener.heardTo());
        b.kept(0, 2);
        eq(2, b.ends);
    }

    private static Listened.Point at(int file, long ms) { return new Listened.Point(file, ms); }
    private static Task task(long from, Kind kind) { return task(from, kind, -1); }
    private static Task task(long from, Kind kind, long by) { return new Task(at(0, from), kind, by); }
    private static Task search(int word) { return new Task(at(0, 0), Kind.SEARCH, -1, word); }
    private static Mp3Part mp3(long start, long end) { return new Mp3Part(start, 0, 1, end, -1); }

    private static Heard says(String words, int... times) {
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

    private static Heard matched(int from) {
        return says(text(from, from + 8), 100, 200, 300, 400, 500, 600, 700, 800);
    }

    private static Book heard(long duration) { return new Book(new HeardText("book", FILES, SIZES), duration); }

    private static Book live() {
        return new Book(new LiveMap(new BookWords(List.of(text(0, 400))), "book", FILES, SIZES), 120_000);
    }

    private interface Attempt { void run() throws IOException; }

    private static IOException fails(Attempt attempt) {
        try {
            attempt.run();
        } catch (IOException e) {
            return e;
        }
        throw new AssertionError("The listening did not fail");
    }

    private static final class Book implements StretchListener.Outside {
        final Listened<?> sound;
        final Troubles troubles = new Troubles();
        final ListenPlan plan;
        final StretchListener listener;
        Place place = new Place(0, 0, MOVES, true);
        boolean open = true, discarded;
        Audio audio;
        IOException soundFailure;
        int saves, ends;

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

        void seed(long from, long to, boolean end, String word, int time) {
            HeardRun run = new HeardRun(sound, 0, from, -1);
            Heard heard = says(word, time);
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
        @Override public boolean left() { return !open || discarded; }
        @Override public boolean discarded() { return discarded; }
        @Override public long length(int file) { return sound.duration(file); }
        @Override public void counted(int file, long ms) { sound.counted(file, ms); }
        @Override public boolean add(Runnable words) {
            if (discarded) return false;
            words.run();
            return true;
        }
        @Override public void unsaved() {}
        @Override public void changed() {}
        @Override public void pieceHeard() {}
        @Override public void save() { saves++; }
        @Override public void ended() { ends++; }
        @Override public void urgent(boolean urgent) {}
        @Override public void log(String what) {}
        @Override public void warn(String what) {}
    }

    private static final class Audio implements StretchListener.Sound {
        final long end;
        long start;
        Mp3Part part;
        IOException openFailure, prepareFailure, failure;
        Runnable decoding = () -> {};
        int closes;

        Audio(long end) { this.end = end; }
        @Override public boolean indexed() { return part != null; }
        @Override public long durationMs() { return part.end(); }
        @Override public long from(long ms, long need) { return ms; }

        @Override public StretchListener.Reading read(long ms) throws IOException {
            if (openFailure != null) throw openFailure;
            long first = part != null ? part.ms() : Math.max(ms, start);
            return new StretchListener.Reading() {
                private boolean decoded;

                @Override public Mp3Part part() { return part; }
                @Override public void prepare() throws IOException {
                    if (prepareFailure != null) throw prepareFailure;
                }
                @Override public long startMs() { return decoded ? first : -1; }
                @Override public boolean read(SoundReader.Sink sink) throws IOException {
                    if (decoded || first >= end) return false;
                    decoded = true;
                    decoding.run();
                    float[] mono = new float[(int) (end - first)];
                    Arrays.fill(mono, 1f);
                    sink.sound(mono, mono.length, RATE);
                    if (failure != null) throw failure;
                    return true;
                }
                @Override public void close() { closes++; }
            };
        }
    }
}
