package io.github.bsamsonov.audiobookcompanion;

import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Looper;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.ShadowMessageQueue;
import org.robolectric.shadows.util.DataSource;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;

/**
 * The app on a computer: its real screen, player and workers in the Android of Robolectric, with folders in place of the storage and a
 * MediaPlayer that keeps the time without a sound. The clock stands still but for {@link #pass}, and nothing waits by the clock of the
 * computer: every step ends when the workers have nothing more to do.
 */
final class TestApp {
    /** The one the app comes with. */
    static final String BOOK = "A Scandal in Bohemia", SOUND = BOOK + ".mp3", TEXT = BOOK + ".epub", MAP = "readalong.map.tsv";
    /** Of the sound above, 64 kbit/s. */
    private static final int BYTES_IN_MS = 8;
    private static final long STEP_MS = 100, STUCK_MS = 60_000;

    final File storage;
    final Context context = RuntimeEnvironment.getApplication();
    private ActivityController<ReadAlongActivity> screen;

    TestApp() throws IOException {
        TestProcess.begin();
        storage = Files.createTempDirectory("screen-test").toFile();
        TestFolders.install(storage);
        int[] ms = {0};
        DataSource.setFileDescriptorTransform((file, offset) -> {
            try {
                ms[0] = (int) ((new FileInputStream(file).getChannel().size() - offset) / BYTES_IN_MS);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            return "from " + offset + " for " + ms[0];
        });
        ShadowMediaPlayer.setMediaInfoProvider(source -> new ShadowMediaPlayer.MediaInfo(ms[0], 5));
    }

    // ---------------------------------------------------------------- the phone

    /** A folder with these files of the book the app comes with. */
    File folder(String name, String... files) throws IOException {
        File made = new File(storage, name);
        Files.createDirectories(made.toPath());
        for (String f : files) Files.copy(Path.of("demo", f), made.toPath().resolve(f));
        return made;
    }

    SharedPreferences settings() { return context.getSharedPreferences(SavedPlaces.PREFS, Context.MODE_PRIVATE); }

    /** The book of the last time: the app opens it when it starts. */
    void lastBook(String folder) {
        Uri tree = TestFolders.tree(folder);
        context.getContentResolver().takePersistableUriPermission(tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        settings().edit().putString("last_tree", tree.toString()).commit();
    }

    /** The place of a book in the settings. */
    long savedMs(String folder) { return settings().getLong(TestFolders.tree(folder) + SavedPlaces.MS, -1); }

    // ---------------------------------------------------------------- the app

    void start() {
        screen = Robolectric.buildActivity(ReadAlongActivity.class).setup();
        settle();
    }

    /** To the screen of the phone: the app is there, but not to be seen. */
    void leave() {
        screen.pause().stop();
        settle();
    }

    void comeBack() {
        screen.restart().start().resume().visible();
        settle();
    }

    /** The system ends the process of the app; what was not written is lost. */
    void die() {
        ((ShadowMessageQueue) Shadow.extract(Looper.getMainLooper().getQueue())).reset();   // nothing asked for later comes
        screen = null;
        TestProcess.startAnew();
    }

    ReadAlongActivity activity() { return screen.get(); }

    ReadAlongPlayer player() { return ReadAlongPlayer.get(context); }

    // ---------------------------------------------------------------- the time

    void pass(long ms) {
        for (long left = ms; left > 0; left -= STEP_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Math.min(left, STEP_MS)));
            settle();
        }
    }

    /** Everything started so far is done, at this moment of the clock. */
    void settle() {
        long limit = System.nanoTime() + STUCK_MS * 1_000_000;
        while (true) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread busy = busy();
            if (busy == null && shadowOf(Looper.getMainLooper()).isIdle()) return;
            if (System.nanoTime() > limit) {
                AssertionError stuck = new AssertionError("still busy: " + busy);
                if (busy != null) stuck.setStackTrace(busy.getStackTrace());
                throw stuck;
            }
            LockSupport.parkNanos(200_000);
        }
    }

    /** A worker with a task, or null. */
    private static Thread busy() {
        for (var one : Thread.getAllStackTraces().entrySet()) {
            if (one.getKey() == Thread.currentThread()) continue;
            boolean worker = false, waits = false;
            for (StackTraceElement at : one.getValue()) {
                if (!at.getClassName().equals("java.util.concurrent.ThreadPoolExecutor")) continue;
                waits |= at.getMethodName().equals("getTask");
                worker |= at.getMethodName().equals("runWorker");
            }
            // One that has just been started has no stack yet
            if (worker && !waits || one.getValue().length == 0 && one.getKey().getState() == Thread.State.RUNNABLE
                    && one.getKey().getThreadGroup() == Thread.currentThread().getThreadGroup()) return one.getKey();
        }
        return null;
    }

    // ---------------------------------------------------------------- the screen

    /** The button with this label or description; it must be there and ready to be pressed. */
    void press(String label) {
        View button = find(v -> v.isClickable() && says(v, label));
        if (button == null) throw new AssertionError("no button \"" + label + "\" among " + shown());
        if (!button.isEnabled()) throw new AssertionError("the button \"" + label + "\" is off");
        button.performClick();
        settle();
    }

    boolean shows(String text) { return find(v -> says(v, text)) != null; }

    private static boolean says(View v, String text) {
        return v.getContentDescription() != null && v.getContentDescription().toString().equals(text)
                || v instanceof TextView t && read(t).equals(text);
    }

    /** Without the letter an icon is drawn over. */
    private static String read(TextView t) {
        if (!(t.getText() instanceof Spanned s)) return t.getText().toString();
        StringBuilder text = new StringBuilder(s);
        for (ImageSpan icon : s.getSpans(0, s.length(), ImageSpan.class)) text.setCharAt(s.getSpanStart(icon), ' ');
        return text.toString().strip();
    }

    View find(Predicate<View> wanted) {
        return all().stream().filter(View::isShown).filter(wanted).findFirst().orElse(null);
    }

    /** What the reader can read, for the message of a failure. */
    List<String> shown() {
        List<String> texts = new ArrayList<>();
        for (View v : all()) {
            if (!v.isShown()) continue;
            if (v.getContentDescription() != null) texts.add("[" + v.getContentDescription() + "]");
            else if (v instanceof TextView t && t.length() > 0) texts.add(read(t));
        }
        return texts;
    }

    private Collection<View> all() {
        List<View> views = new ArrayList<>();
        collect(activity().getWindow().getDecorView(), views);
        return views;
    }

    private static void collect(View v, List<View> to) {
        to.add(v);
        if (v instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), to);
    }
}
