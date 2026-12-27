package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig;

import dalvik.system.BaseDexClassLoader;

import io.github.bsamsonov.listenreadheard.HeardBytes;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One per process. Methods without a remark are for the main thread. */
final class SpeechModel {
    private static final String TAG = "AudiobookCompanion";
    private static final String FOLDER = "speech-model";
    private static final SpeechFiles FILES = SpeechFiles.LIBRI;
    private static SpeechModel instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Object fileLock = new Object();
    private final List<Runnable> listeners = new ArrayList<>();
    private volatile boolean installed;
    private volatile long generation;
    private Download active;
    private int percent;
    private String error = "";

    /** Any thread. */
    static synchronized SpeechModel get(Context c) {
        if (instance == null) instance = new SpeechModel(c.getApplicationContext());
        return instance;
    }

    static boolean supported(Context c) {
        return c.getClassLoader() instanceof BaseDexClassLoader
                && ((BaseDexClassLoader) c.getClassLoader()).findLibrary("sherpa-onnx-jni") != null;
    }

    private SpeechModel(Context app) {
        this.app = app;
        if (!supported(app)) return;
        File folder = app.getExternalFilesDir(FOLDER);
        installed = FILES.missing(folder).isEmpty();
        percent = installed ? 100 : 0;
        // An unfinished download of a model that is not there is kept to be gone on with.
        if (installed) worker.execute(this::clean);
    }

    private void clean() {
        synchronized (fileLock) {
            try {
                FILES.clean(app.getExternalFilesDir(FOLDER));
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Cannot clean model folder: " + Trace.of(e));
            }
        }
    }

    /** Any thread, cheap. */
    boolean installed() { return installed; }
    boolean downloading() { return active != null; }
    int percent() { return percent; }
    String error() { return error; }

    void addListener(Runnable l) { if (!listeners.contains(l)) listeners.add(l); }
    void removeListener(Runnable l) { listeners.remove(l); }
    private void changed() {
        for (Runnable l : new ArrayList<>(listeners)) l.run();
    }

    void download() {
        if (!supported(app) || downloading() || installed()) return;
        generation++;
        Download job = new Download();
        active = job;
        percent = 0;
        error = "";
        worker.execute(() -> fetch(job));
        changed();
    }

    private void cancelActive() {
        if (active == null) return;
        active.cancel();
        active = null;
        generation++;
        percent = 0;
    }

    void cancel() {
        if (active == null) return;
        cancelActive();
        worker.execute(this::clean);   // after the cancelled job, before the next one
        changed();
    }

    void delete() {
        cancelActive();
        long deleting = ++generation;
        installed = false;
        percent = 0;
        error = "";
        worker.execute(() -> {
            synchronized (fileLock) {
                try {
                    FILES.delete(app.getExternalFilesDir(FOLDER));
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "Cannot delete model: " + Trace.of(e));
                    main.post(() -> {
                        if (generation != deleting) return;
                        error = app.getString(R.string.speech_delete_failed);
                        changed();
                    });
                }
            }
        });
        changed();
    }

    private void fetch(Download job) {
        String failure = "";
        synchronized (fileLock) {
            try {
                job.check();
                File folder = app.getExternalFilesDir(FOLDER);
                if (folder == null) throw new IOException("No model folder");
                List<String> missing = new ArrayList<>();
                long done = 0;
                for (String name : FILES.names) {
                    job.check();
                    if (FILES.valid(folder, name, () -> job.cancelled)) {
                        done += FILES.size(name);
                        Files.deleteIfExists(new File(folder, name + ".part").toPath());
                    } else {
                        // A same-size file with a bad hash must not survive an interrupted repair.
                        Files.deleteIfExists(new File(folder, name).toPath());
                        missing.add(name);
                    }
                }
                long kept = 0;
                for (String name : missing) kept += FILES.kept(folder, name);
                job.progress(done + kept);
                for (String name : missing) {
                    job.check();
                    fetchFile(job, folder, name, done);
                    done += FILES.size(name);
                    job.progress(done);
                }
            } catch (IOException | RuntimeException e) {
                if (!job.cancelled) {
                    Log.w(TAG, "Cannot download model: " + Trace.of(e));
                    failure = app.getString(R.string.speech_download_failed);
                }
            }
        }
        String result = failure;
        main.post(() -> {
            if (active != job) return;
            active = null;
            error = result;
            installed = result.isEmpty();
            if (installed) percent = 100;
            changed();
        });
    }

    private void fetchFile(Download job, File folder, String name, long done) throws IOException {
        try {
            FILES.fetchPatiently(from -> request(job, name, from), folder, name, () -> job.cancelled,
                    bytes -> job.progress(done + bytes), job::sleep);
        } finally {
            job.connection = null;
        }
    }

    private SpeechFiles.Reply request(Download job, String name, long from) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(SpeechFiles.URL + name).openConnection();
        job.connection = connection;
        boolean replied = false;
        try {
            job.check();
            connection.setInstanceFollowRedirects(true);
            // The server may be silent for 20 s before a small file; a cancel does not wait for it, it closes the connection.
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(45_000);
            connection.setRequestProperty("Accept-Encoding", "identity");
            if (from > 0) connection.setRequestProperty("Range", "bytes=" + from + "-");
            job.check();
            int code = connection.getResponseCode();
            if (!"https".equals(connection.getURL().getProtocol())) throw new IOException("Download failed");
            SpeechFiles.Reply reply = new SpeechFiles.Reply(code, connection.getHeaderField("Content-Range"),
                    connection::getInputStream, connection::disconnect);
            replied = true;
            return reply;
        } finally {
            if (!replied) connection.disconnect();
        }
    }

    private final class Download {
        volatile boolean cancelled;
        volatile HttpURLConnection connection;
        private long lastProgress = -250;

        void check() throws IOException { SpeechFiles.checkCancelled(() -> cancelled); }

        /** A cancel ends it at once. */
        synchronized void sleep(long ms) throws IOException {
            Log.d(TAG, "model download goes on in " + ms + " ms");
            long until = SystemClock.elapsedRealtime() + ms;
            try {
                for (long left; !cancelled && (left = until - SystemClock.elapsedRealtime()) > 0;) wait(left);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Download interrupted");
            }
        }

        void cancel() {
            synchronized (this) {
                cancelled = true;
                notifyAll();
            }
            HttpURLConnection c = connection;
            // disconnect() can wait for a read; keep it off the main thread.
            if (c != null) new Thread(() -> {
                try {
                    c.disconnect();
                } catch (RuntimeException e) {
                    Log.w(TAG, "Cannot disconnect model download: " + Trace.of(e));
                }
            }, "Speech cancel").start();
        }

        void progress(long bytes) {
            long now = SystemClock.elapsedRealtime();
            if (now - lastProgress < 250) return;
            lastProgress = now;
            int value = (int) (100 * bytes / FILES.total());
            main.post(() -> {
                if (active != this || value == percent) return;
                percent = value;
                changed();
            });
        }
    }

    /** Any one worker thread. */
    Recognizer open() throws IOException {
        if (!installed()) throw new IOException("Speech model is not installed");
        synchronized (fileLock) {
            if (!installed()) throw new IOException("Speech model is not installed");
            long opening = generation;
            try {
                File folder = app.getExternalFilesDir(FOLDER);
                for (String name : FILES.names) {
                    if (folder != null && FILES.valid(folder, name, () -> !installed())) continue;
                    main.post(() -> {
                        if (generation != opening) return;
                        installed = false;
                        percent = 0;
                        error = app.getString(R.string.speech_damaged);
                        changed();
                    });
                    throw new IOException("Missing or damaged model file: " + name);
                }
                Os.setenv("ORT_DISABLE_TELEMETRY", "1", true);
                OfflineRecognizer recognizer = new OfflineRecognizer(OfflineRecognizerConfig.builder()
                        .setFeatureConfig(FeatureConfig.builder().setSampleRate(16000).setFeatureDim(80).build())
                        .setOfflineModelConfig(OfflineModelConfig.builder()
                                .setTransducer(OfflineTransducerModelConfig.builder()
                                        .setEncoder(new File(folder, FILES.names[0]).getPath())
                                        .setDecoder(new File(folder, FILES.names[1]).getPath())
                                        .setJoiner(new File(folder, FILES.names[2]).getPath()).build())
                                .setTokens(new File(folder, FILES.names[3]).getPath())
                                .setModelType("transducer").setNumThreads(1).setDebug(false).build())
                        .setDecodingMethod("greedy_search").build());
                if (!installed()) {
                    recognizer.release();
                    throw new IOException("Speech model was deleted");
                }
                return new Recognizer(recognizer);
            } catch (ErrnoException | RuntimeException | LinkageError e) {
                throw new IOException("Cannot load speech model", e);
            }
        }
    }

    static final class Recognizer implements AutoCloseable {
        record Heard(String[] tokens, float[] seconds, String text) {}

        private OfflineRecognizer recognizer;

        private Recognizer(OfflineRecognizer recognizer) { this.recognizer = recognizer; }

        Heard hear(float[] mono, int rate) throws IOException {
            if (recognizer == null) throw new IOException("Recognizer is closed");
            try {
                OfflineStream stream = recognizer.createStream();
                try {
                    stream.acceptWaveform(mono, rate);
                    recognizer.decode(stream);
                    OfflineRecognizerResult result = recognizer.getResult(stream);
                    return new Heard(HeardBytes.decoded(result.getTokens()), result.getTimestamps(), result.getText());
                } finally {
                    stream.release();
                }
            } catch (RuntimeException | LinkageError e) {
                throw new IOException("Cannot recognise speech", e);
            }
        }

        @Override public void close() {
            if (recognizer == null) return;
            OfflineRecognizer closing = recognizer;
            recognizer = null;
            closing.release();
        }
    }
}
