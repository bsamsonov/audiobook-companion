package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Looper;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.shadows.ShadowMediaExtractor;
import org.robolectric.shadows.ShadowMessageQueue;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** A real MapMaker, with tagged PCM from Android and words supplied at times in the files. */
@RunWith(RobolectricTestRunner.class)
@Config(instrumentedPackages = "io.github.bsamsonov.audiobookcompanion", shadows = {
        TestRecognition.Model.class, TestRecognition.Recognizer.class, TestRecognition.Extractor.class, TestRecognition.Codec.class
})
public abstract class TestRecognition {
    private static final int RATE = 1000, CHUNK = 1000;
    private static final int TRACK_TAG = 1 << 24, SAMPLE_TAG = 0x38000000;
    private static final long LIMIT = TimeUnit.SECONDS.toNanos(30);
    private static volatile TestRecognition phone;

    @Rule public final TemporaryFolder files = new TemporaryFolder();
    MapMaker maker;
    final Voice voice = new Voice();
    final Runnable screen = () -> {};
    final List<Piece> pieces = new CopyOnWriteArrayList<>();
    final List<String> modelEvents = new CopyOnWriteArrayList<>();
    final List<String> reads = new CopyOnWriteArrayList<>();
    private final List<Track> tracks = new CopyOnWriteArrayList<>();
    private final AtomicReference<Throwable> crash = new AtomicReference<>();
    private final Semaphore hear = new Semaphore(0);
    private volatile Piece held;
    volatile boolean refuseModel;
    private volatile boolean free;
    private Thread worker;
    private long waited = -1;
    private String book;

    @Before public void startRecognition() {
        TestProcess.begin();
        phone = this;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
        for (String mime : List.of("audio/raw", "audio/mpeg")) {
            ShadowMediaCodec.addDecoder(mime, new ShadowMediaCodec.CodecConfig(4 * CHUNK, 4 * CHUNK, (in, out) -> out.put(in)));
        }
        startWorker();
    }

    private void startWorker() {
        waited = -1;
        Set<Thread> before = Thread.getAllStackTraces().keySet();
        maker = MapMaker.get(RuntimeEnvironment.getApplication(), voice);
        worker = Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().equals("map-maker") && !before.contains(t)).findFirst().orElseThrow();
        worker.setUncaughtExceptionHandler((t, e) -> crash.set(e));
        quiet();
    }

    @After public void stopRecognition() throws Exception {
        if (worker == null) return;
        try {
            wake(maker::close);
            free = true;
            hear.release();
            await("worker waiting after close", () -> held == null && waiting());
            pass(60_000);
            quiet();
            deliver();
        } finally {
            stopWorker();
        }
    }

    void restart() throws InterruptedException {
        stopWorker();
        Shadow.<ShadowMessageQueue>extract(Looper.getMainLooper().getQueue()).reset();
        TestProcess.startAnew();
        voice.key = null;
        voice.playing = false;
        startWorker();
    }

    private void stopWorker() throws InterruptedException {
        worker.interrupt();
        worker.join(1000);
        assertTrue(state("worker stopped"), !worker.isAlive());
    }

    static final class Voice implements MapMaker.Voice {
        private BookVoice.Listener listener;
        private String key;
        private int file, moves;
        private long ms;
        private boolean playing;

        @Override public void addListener(BookVoice.Listener l) { listener = l; }
        @Override public String key() { return key; }
        @Override public int file() { return file; }
        @Override public long ms() { return ms; }
        @Override public boolean playing() { return playing; }
        @Override public int moves() { return moves; }
    }

    record Piece(String file, long from, long to) {}

    record Damage(long from, long to) {}

    /** The decoder stands still before the sound at this time until the test lets it go on. */
    static final class Stop {
        private final long at;
        private final CountDownLatch reached = new CountDownLatch(1), go = new CountDownLatch(1);

        Stop(long at) { this.at = at; }

        void letGo() { go.countDown(); }
    }

    void reached(Stop stop) { await("the decoder at " + stop.at + " ms", () -> stop.reached.getCount() == 0); }

    static final class Track {
        final int id;
        final File file;
        final Uri uri;
        final long length;
        final int beforeGap;
        final NavigableMap<Long, String> words = new TreeMap<>();
        volatile boolean refuses;
        volatile Damage damage;
        volatile Stop stop;

        Track(int id, File file, long length, int beforeGap) {
            this.id = id;
            this.file = file;
            this.uri = Uri.fromFile(file);
            this.length = length;
            this.beforeGap = beforeGap;
        }

        Track say(long ms, long step, String text) {
            for (String word : text.split(" ")) {
                words.put(ms, word);
                ms += step;
            }
            return this;
        }

        @Override public String toString() { return file.getName() + " (" + length + " ms)"; }
    }

    Track track(String name, long ms) throws IOException {
        return track(name, ms, -1, new byte[]{'R', 'I', 'F', 'F'});
    }

    Track mp3(String name, int frames, int beforeGap) throws IOException {
        byte[] framesWithGap = TestPlayers.frames(frames, beforeGap);
        framesWithGap[4] = (byte) (tracks.size() + 1);
        return track(name, frameTime(frames), beforeGap, framesWithGap);
    }

    private Track track(String name, long ms, int beforeGap, byte[] bytes) throws IOException {
        File file = files.newFile(name);
        Files.write(file.toPath(), bytes);
        Track track = new Track(tracks.size() + 1, file, ms, beforeGap);
        tracks.add(track);
        return track;
    }

    private static long frameTime(long frame) { return frame * 576_000 / 22_050; }

    static HeardText heard(String title, Track... tracks) {
        return durations(new HeardText(title, names(tracks), sizes(tracks)), tracks);
    }

    static LiveMap map(String title, String text, Track... tracks) {
        return durations(new LiveMap(new BookWords(List.of(text)), title, names(tracks), sizes(tracks)), tracks);
    }

    private static List<String> names(Track[] tracks) { return Arrays.stream(tracks).map(t -> t.file.getName()).toList(); }
    private static long[] sizes(Track[] tracks) { return Arrays.stream(tracks).mapToLong(t -> t.file.length()).toArray(); }

    private static <T extends Listened<?>> T durations(T sound, Track[] tracks) {
        for (int f = 0; f < tracks.length; f++) sound.setDuration(f, tracks[f].length);
        return sound;
    }

    File kept(String name) { return new File(files.getRoot(), "saved/" + name + ".tsv"); }

    void open(String key, Listened<?> sound, File disk, Track... audio) { open(key, sound, disk, new int[0], audio); }

    void open(String key, Listened<?> sound, File disk, int[] chapters, Track... audio) {
        book = key;
        wake(() -> maker.open(key, sound, Arrays.stream(audio).map(t -> t.uri).toList(), disk, null, chapters));
    }

    void move(String key, int file, long ms, boolean playing) {
        wake(() -> {
            voice.key = key;
            voice.file = file;
            voice.ms = ms;
            voice.playing = playing;
            voice.moves++;
            voice.listener.changed();
        });
    }

    void pass(long ms) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(ms));
        wake(voice.listener::changed);
    }

    void deliver() { shadowOf(Looper.getMainLooper()).idle(); }

    boolean waitingFor(Thread owner) {
        ThreadInfo info = workerInfo();
        return info != null && info.getLockOwnerId() == owner.getId();
    }

    void wake(Runnable action) {
        waited = waits();
        action.run();
    }

    Piece piece() {
        await("a piece in the model", () -> held != null);
        return held;
    }

    void release() {
        Piece piece = piece();
        waited = waits();
        hear.release();
        await("release of " + piece, () -> held != piece);
    }

    void finish() {
        await("all available pieces heard", () -> {
            if (held != null) release();
            return waiting();
        });
    }

    void quiet() { await("worker waiting", this::waiting); }

    private ThreadInfo workerInfo() { return ManagementFactory.getThreadMXBean().getThreadInfo(worker.getId(), 1); }

    private long waits() {
        ThreadInfo info = workerInfo();
        return info == null ? -1 : info.getWaitedCount();
    }

    private boolean waiting() {
        ThreadInfo info = workerInfo();
        return info != null && info.getWaitedCount() > waited && info.getStackTrace().length == 1
                && info.getStackTrace()[0].getClassName().equals("java.lang.Object")
                && (info.getThreadState() == Thread.State.WAITING || info.getThreadState() == Thread.State.TIMED_WAITING);
    }

    void await(String expected, BooleanSupplier ready) {
        long until = System.nanoTime() + LIMIT;
        while (true) {
            Throwable failure = crash.get();
            if (failure != null) throw new AssertionError(state(expected), failure);
            if (ready.getAsBoolean()) return;
            if (System.nanoTime() >= until || !worker.isAlive()) {
                AssertionError error = new AssertionError(state(expected) + ", held " + held + ", worker " + worker.getState());
                error.setStackTrace(worker.getStackTrace());
                throw error;
            }
            LockSupport.parkNanos(100_000);
        }
    }

    String state(String expected) {
        return book + ", files " + tracks + ", heard " + pieces + ", reads " + reads + ", model " + modelEvents + ", expected " + expected;
    }

    void check(boolean expected, boolean actual, String what) { assertEquals(state(what), expected, actual); }
    void equal(Object expected, Object actual) { assertEquals(state(String.valueOf(expected)), expected, actual); }

    <T extends Listened<?>> T saved(File disk, T sound) throws IOException {
        try (var in = Files.newInputStream(disk.toPath())) {
            assertTrue(state("a complete save in " + disk), sound.read(in));
        } catch (IOException e) {
            throw new AssertionError(state("a save in " + disk), e);
        }
        return sound;
    }

    /** An existing on-disk stretch. Marks are TSV lines belonging to the given sound. */
    <T extends Listened<?>> T seed(File disk, T sound, String part) throws IOException {
        Files.createDirectories(disk.toPath().getParent());
        try (var out = Files.newOutputStream(disk.toPath())) {
            sound.write(out);
        }
        String empty = Files.readString(disk.toPath());
        Files.writeString(disk.toPath(), empty.replace("#end\n", part + "#end\n"));
        return saved(disk, sound);
    }

    static String text(int first, int end) {
        return IntStream.range(first, end).mapToObj(i -> "word" + i).collect(Collectors.joining(" "));
    }

    static List<String> words(HeardText sound) {
        return sound.snapshot().stream().flatMap(p -> p.words().stream()).map(HeardText.Word::text).toList();
    }

    @Implements(SpeechModel.class)
    public static class Model {
        @Implementation protected static SpeechModel get(Context context) { return Shadow.newInstanceOf(SpeechModel.class); }
        @Implementation protected boolean installed() { return true; }
        @Implementation protected void addListener(Runnable listener) {}
        @Implementation protected SpeechModel.Recognizer open() throws IOException {
            phone.modelEvents.add("open");
            if (phone.refuseModel) throw new IOException("no model");
            return Shadow.newInstanceOf(SpeechModel.Recognizer.class);
        }
    }

    @Implements(SpeechModel.Recognizer.class)
    public static class Recognizer {
        @Implementation protected SpeechModel.Recognizer.Heard hear(float[] pcm, int rate) throws IOException {
            TestRecognition test = phone;
            int first = Float.floatToRawIntBits(pcm[0]) - SAMPLE_TAG;
            int n = pcm.length;
            while (n > 1 && pcm[n - 1] == 0) n--;
            Track track = test.tracks.get(first / TRACK_TAG - 1);
            long at = first % TRACK_TAG;
            long to = at + n;
            Piece piece = new Piece(track.file.getName(), at, to);
            assertEquals(test.state("tagged PCM at 1000 Hz"), RATE, rate);
            int last = Float.floatToRawIntBits(pcm[n - 1]) - SAMPLE_TAG;
            assertEquals(test.state("one continuous piece of PCM"), first + n - 1, last);
            test.pieces.add(piece);
            if (!test.free) {
                test.held = piece;
                try {
                    assertTrue(test.state("release of " + piece), test.hear.tryAcquire(60, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IOException(e);
                } finally {
                    test.held = null;
                }
            }
            var words = track.words.subMap(at, true, to, false);
            String[] tokens = new String[words.size()];
            float[] seconds = new float[words.size()];
            int i = 0;
            for (var word : words.entrySet()) {
                tokens[i] = " " + word.getValue();
                seconds[i++] = (word.getKey() - at) / 1000f;
            }
            return new SpeechModel.Recognizer.Heard(tokens, seconds, String.join("", tokens).strip());
        }

        @Implementation protected void close() { phone.modelEvents.add("close"); }
    }

    @Implements(MediaExtractor.class)
    public static class Extractor extends ShadowMediaExtractor {
        private Track track;
        private long base, at, end;
        private int count;

        @Implementation @Override protected void setDataSource(Context context, Uri uri, Map<String, String> headers) {
            track = phone.tracks.stream().filter(t -> t.uri.equals(uri)).findFirst().orElseThrow();
            phone.reads.add("open " + track.file.getName());
            if (track.refuses) throw new IllegalStateException("file does not open");
            end = track.length;
        }

        @Implementation @Override protected void setDataSource(FileDescriptor fd, long offset, long length) {
            ByteBuffer tag = ByteBuffer.allocate(1);
            try {
                // The descriptor belongs to SoundFile. Read the tag without moving its file position.
                int n = new FileInputStream(fd).getChannel().read(tag, 4);
                if (n != 1) throw new IOException("missing track tag");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            track = phone.tracks.get(Byte.toUnsignedInt(tag.get(0)) - 1);
            long bytes = offset >= (long) track.beforeGap * TestPlayers.FRAME + TestPlayers.GAP ? offset - TestPlayers.GAP : offset;
            long frame = bytes / TestPlayers.FRAME;
            base = at = frameTime(frame);
            end = frameTime(frame + length / TestPlayers.FRAME);
        }

        @Implementation @Override protected int getTrackCount() { return 1; }
        @Implementation @Override protected void selectTrack(int i) {}
        @Implementation protected void release() {}

        @Implementation @Override protected MediaFormat getTrackFormat(int i) {
            MediaFormat format = MediaFormat.createAudioFormat(track.beforeGap < 0 ? "audio/raw" : "audio/mpeg", RATE, 1);
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT);
            return format;
        }

        @Implementation protected void seekTo(long us, int mode) {
            at = base + us / 1000;
            phone.reads.add("seek " + track.file.getName() + " " + at);
        }

        @Implementation protected long getSampleTime() { return (at - base) * 1000; }

        @Implementation @Override protected int readSampleData(ByteBuffer out, int offset) {
            if (at >= end) return -1;
            Stop stop = track.stop;
            if (stop != null && at >= stop.at && stop.reached.getCount() > 0) {
                stop.reached.countDown();
                try {
                    assertTrue(phone.state("the decoder let go"), stop.go.await(60, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            Damage damage = track.damage;
            long available = end - at;
            if (damage != null && at < damage.to()) {
                if (at >= damage.from()) {
                    phone.reads.add("bad " + track.file.getName() + " " + at);
                    throw new IllegalStateException("damaged sound");
                }
                available = Math.min(available, damage.from() - at);
            }
            count = (int) Math.min(CHUNK, available);
            out.order(ByteOrder.nativeOrder()).position(offset);
            int first = SAMPLE_TAG + track.id * TRACK_TAG + (int) at;
            for (int i = 0; i < count; i++) out.putFloat(Float.intBitsToFloat(first + i));
            out.position(offset);
            return count * 4;
        }

        @Implementation @Override protected boolean advance() { return (at += count) < end; }
    }

    @Implements(MediaCodec.class)
    public static class Codec extends ShadowMediaCodec {
        private boolean fed, drained;

        @Implementation @Override protected int native_dequeueInputBuffer(long us) {
            fed = !fed;
            return fed ? super.native_dequeueInputBuffer(us) : MediaCodec.INFO_TRY_AGAIN_LATER;
        }

        @Implementation @Override protected int native_dequeueOutputBuffer(MediaCodec.BufferInfo info, long us) {
            if (drained) {
                drained = false;
                return MediaCodec.INFO_TRY_AGAIN_LATER;
            }
            int index = super.native_dequeueOutputBuffer(info, us);
            drained = index >= 0;
            return index;
        }
    }
}
