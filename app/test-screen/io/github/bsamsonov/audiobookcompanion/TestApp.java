package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.SavedPlaces;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Dialog;
import android.app.Notification;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.widget.ListView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;

import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.ShadowMessageQueue;
import org.robolectric.shadows.util.DataSource;
import org.robolectric.util.ReflectionHelpers;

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
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    private ServiceController<ReadAlongService> service;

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
        enableBack();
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
        service = null;
        ShadowDialog.reset();
        boolean voice = Aloud.onPhone;   // the phone, not the process, has it
        TestProcess.startAnew();
        Aloud.onPhone = voice;
    }

    /** The screen is gone for good, the player stays. */
    void destroy() {
        screen.pause().stop().destroy();
        screen = null;
        settle();
    }

    ReadAlongActivity activity() { return screen.get(); }

    ReadAlongPlayer player() { return ReadAlongPlayer.get(context); }

    // ---------------------------------------------------------------- the headset

    /** The next (1) or previous (-1) button of a headset: the session of the service gets its key and passes on only what it has said it can do. */
    void headset(int direction) {
        MediaSession session = ReflectionHelpers.getField(service(), "session");
        KeyEvent key = new KeyEvent(KeyEvent.ACTION_DOWN, direction > 0 ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        ReflectionHelpers.callInstanceMethod(session, "dispatchMediaButton",
                ReflectionHelpers.ClassParameter.from(MediaSessionManager.RemoteUserInfo.class,
                        new MediaSessionManager.RemoteUserInfo("android", 1, 1)),
                ReflectionHelpers.ClassParameter.from(Intent.class, new Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, key)));
        settle();
    }

    /** The same button of the notification, as the service that shows it receives it. */
    void notification(int direction) {
        ReadAlongService running = service();
        Notification shown = shadowOf(running).getLastForegroundNotification();
        Notification.Action button = shown.actions[direction > 0 ? 2 : 0];   // back, play or pause, forward
        running.onStartCommand(new Intent(shadowOf(button.actionIntent).getSavedIntent()), 0, 2);
        settle();
    }

    /** Started for the book that is open. */
    private ReadAlongService service() {
        if (service == null) service = Robolectric.buildService(ReadAlongService.class).create();
        service.get().onStartCommand(new Intent(context, ReadAlongService.class).setData(Uri.parse(player().key())), 0, 1);
        settle();
        return service.get();
    }

    // ---------------------------------------------------------------- the time

    void pass(long ms) {
        for (long left = ms; left > 0; left -= STEP_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Math.min(left, STEP_MS)));
            settle();
        }
    }

    /** While a folder answer is held, wait for a screen or player condition without draining the blocked worker. */
    void until(String expected, BooleanSupplier ready) {
        long limit = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!ready.getAsBoolean()) {
            if (System.nanoTime() >= limit) throw new AssertionError(expected + ", got " + shown() + " at " + player().ms() + " ms");
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5));
            LockSupport.parkNanos(200_000);
        }
    }

    /** The Android picker may return while a previous folder is still reading. */
    void answerFolder(int request, String folder) {
        activity().onActivityResult(request, Activity.RESULT_OK, new Intent().setData(TestFolders.tree(folder))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
    }

    /** Everything started so far is done, at this moment of the clock. */
    void settle() {
        long limit = System.nanoTime() + STUCK_MS * 1_000_000;
        while (true) {
            shadowOf(Looper.getMainLooper()).idle();
            // In this order: what is done with a task before the look at its worker may have left something to the main thread
            boolean waiting = TestQueues.waiting(screen == null ? null : screen.get());
            Thread busy = busy();
            if (!waiting && busy == null && shadowOf(Looper.getMainLooper()).isIdle()) return;
            if (System.nanoTime() > limit) {
                AssertionError stuck = new AssertionError("still busy: " + (busy == null ? "a task waits" : busy));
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
            // On its way out of the queue with a task it is not parked any more
            boolean parked = one.getValue().length > 0 && one.getValue()[0].getMethodName().equals("park");
            for (StackTraceElement at : one.getValue()) {
                worker |= at.getClassName().equals("java.util.concurrent.ThreadPoolExecutor$Worker");   // just started
                if (!at.getClassName().equals("java.util.concurrent.ThreadPoolExecutor")) continue;
                waits |= parked && at.getMethodName().equals("getTask");
                worker |= at.getMethodName().equals("runWorker");
            }
            // One that has just been started has no stack yet, or is not at its task yet
            boolean started = true;
            for (StackTraceElement at : one.getValue()) started &= at.getClassName().equals("java.lang.Thread");
            if (worker && !waits || started && one.getKey().getState() == Thread.State.RUNNABLE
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

    /** Whether some text on the screen has this in it. */
    boolean reads(String part) { return find(v -> v instanceof TextView t && read(t).contains(part)) != null; }

    // ---------------------------------------------------------------- the finger

    /**
     * A finger on the first place in sight where the text of the book has this word. The test must have
     * {@code @GraphicsMode(NATIVE)}: without it a letter is a pixel wide and lines do not break.
     */
    void tap(String word) { tap(word, 1); }

    /** The same on the n-th of the places in sight, from 1. */
    void tap(String word, int nth) {
        ListView list = (ListView) find(v -> v instanceof ListView);
        if (list == null) throw new AssertionError("no text of a book among " + shown());
        Pattern whole = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}])");
        int[] top = new int[2], at = new int[2];
        list.getLocationInWindow(top);
        int left = nth;
        for (int i = 0; i < list.getChildCount(); i++) {
            if (!(list.getChildAt(i) instanceof TextView row) || row.getLayout() == null) continue;
            row.getLocationInWindow(at);
            Layout layout = row.getLayout();
            for (Matcher found = whole.matcher(row.getText()); found.find(); ) {
                int line = layout.getLineForOffset(found.start());
                float from = layout.getPrimaryHorizontal(found.start());
                float to = found.end() < layout.getLineEnd(line) ? layout.getPrimaryHorizontal(found.end()) : layout.getLineRight(line);
                float x = at[0] + row.getTotalPaddingLeft() + (from + to) / 2;
                float y = at[1] + row.getTotalPaddingTop() + (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f;
                if (y < top[1] || y >= top[1] + list.getHeight() || --left > 0) continue;
                touch(x, y);
                return;
            }
        }
        throw new AssertionError("the word \"" + word + "\" (" + nth + ") is not in sight among " + shown());
    }

    private void touch(float x, float y) {
        long down = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
            activity().dispatchTouchEvent(event);
            event.recycle();
        }
        settle();
    }

    /** A finger on a row of a list, the contents or the books, whose own text is not what takes the press. */
    void choose(String text) {
        View v = find(one -> says(one, text) && row(one) != null);
        if (v == null) throw new AssertionError("no row \"" + text + "\" among " + shown());
        View row = row(v);
        if (row.getParent() instanceof ListView list && !row.hasOnClickListeners()) {
            int at = list.getPositionForView(row);
            list.performItemClick(row, at, list.getItemIdAtPosition(at));
        } else row.performClick();
        settle();
    }

    /** The one that takes a press on this view. */
    private static View row(View v) {
        while (v != null && !v.hasOnClickListeners() && !(v.getParent() instanceof ListView)) v = v.getParent() instanceof View up ? up : null;
        return v;
    }

    private ListView text() {
        ListView list = (ListView) collectScreen().stream().filter(v -> v instanceof ListView && v.isShown()).findFirst().orElse(null);
        if (list == null) throw new AssertionError("no text of a book among " + shown());
        return list;
    }

    private Collection<View> collectScreen() {
        List<View> views = new ArrayList<>();
        collect(activity().getWindow().getDecorView(), views);
        return views;
    }

    /** A finger drags the text of the book up by so many of its heights, a half at a time, and rests before it leaves. */
    void scroll(float heights) {
        ListView list = text();
        int[] at = new int[2];
        list.getLocationInWindow(at);
        float x = at[0] + list.getWidth() / 2f, from = at[1] + list.getHeight() * 0.8f;
        for (float left = heights; left > 0; left -= 0.5f) {
            float to = from - list.getHeight() * Math.min(left, 0.5f);
            long down = SystemClock.uptimeMillis();
            motion(down, MotionEvent.ACTION_DOWN, x, from);
            for (int i = 1; i <= 10; i++) {
                pass(50);
                motion(down, MotionEvent.ACTION_MOVE, x, from + (to - from) * i / 10);
            }
            for (int i = 0; i < 5; i++) {
                pass(50);
                motion(down, MotionEvent.ACTION_MOVE, x, to);
            }
            motion(down, MotionEvent.ACTION_UP, x, to);
            settle();
        }
        pass(500);
    }

    private void motion(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        activity().dispatchTouchEvent(event);
        event.recycle();
    }

    /** A short drag with no fling. Negative pixels move back towards the start of the book. */
    void dragText(int pixels) {
        ListView list = text();
        int[] at = new int[2];
        list.getLocationInWindow(at);
        float x = at[0] + list.getWidth() / 2f, from = at[1] + list.getHeight() / 2f;
        int slop = ViewConfiguration.get(context).getScaledTouchSlop();
        float to = from - pixels - Integer.signum(pixels) * slop;
        long down = SystemClock.uptimeMillis();
        motion(down, MotionEvent.ACTION_DOWN, x, from);
        motion(down, MotionEvent.ACTION_MOVE, x, to);
        pass(200);
        motion(down, MotionEvent.ACTION_MOVE, x, to);
        pass(200);
        motion(down, MotionEvent.ACTION_UP, x, to);
        settle();
    }

    /** The text of the book from the line at the top of the screen on. */
    String inSight() {
        ListView list = text();
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < list.getChildCount(); i++) {
            if (!(list.getChildAt(i) instanceof TextView row) || row.getLayout() == null) continue;
            int y = list.getListPaddingTop() - row.getTop() - row.getTotalPaddingTop();
            if (y >= row.getLayout().getHeight()) continue;
            int from = y > 0 ? row.getLayout().getLineStart(row.getLayout().getLineForVertical(y)) : 0;
            all.append(row.getText().toString().substring(from)).append('\n');
        }
        return all.toString();
    }

    // ---------------------------------------------------------------- back

    /** The manifest of the app asks for the Back of Android 13; Robolectric does not pass it on. */
    private void enableBack() {
        try {
            ApplicationInfo.class.getMethod("setEnableOnBackInvokedCallback", boolean.class).invoke(context.getApplicationInfo(), true);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Whether the app has asked Android for Back; if not, the system does with it what it does with any app. */
    boolean takesBack() {
        OnBackInvokedCallback top = backCallback();
        return top != null && top.getClass().getName().startsWith("io.github.bsamsonov.");
    }

    /** Back of the system, as the app that has asked for it receives it. */
    void back() {
        if (!takesBack()) throw new AssertionError("the app does not take Back");
        backCallback().onBackInvoked();
        settle();
    }

    /** The one Android would call now. */
    private OnBackInvokedCallback backCallback() {
        Object dispatcher = activity().getWindow().getDecorView().findOnBackInvokedDispatcher();
        try {
            return (OnBackInvokedCallback) dispatcher.getClass().getMethod("getTopCallback").invoke(dispatcher);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The window on top first, the contents or another dialog, then the screen. */
    private Collection<View> all() {
        List<View> views = new ArrayList<>();
        Dialog top = ShadowDialog.getLatestDialog();
        if (top != null && top.isShowing()) collect(top.getWindow().getDecorView(), views);
        collect(activity().getWindow().getDecorView(), views);
        return views;
    }

    private static void collect(View v, List<View> to) {
        to.add(v);
        if (v instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), to);
    }

    // ---------------------------------------------------------------- a phone that can write the text down; dialogs; a held finger

    /**
     * The library of the recognition is not on a computer, so the app takes it for a phone that cannot run the model. With this among the
     * shadows of a test ({@code @Config}) it can; the model is still not there.
     */
    @Implements(className = "android.app.ContextImpl")
    public static class RunsTheModel extends org.robolectric.shadows.ShadowContextImpl {
        private ClassLoader phone;

        @Implementation protected ClassLoader getClassLoader() {
            if (phone == null) phone = new dalvik.system.PathClassLoader("", TestApp.class.getClassLoader()) {
                @Override public String findLibrary(String name) { return name.equals("sherpa-onnx-jni") ? name : super.findLibrary(name); }
            };
            return phone;
        }
    }

    /** The dialog on the screen: its texts and buttons, empty without one. */
    List<String> dialog() {
        Dialog latest = ShadowDialog.getLatestDialog();
        List<String> texts = new ArrayList<>();
        if (latest == null || !latest.isShowing()) return texts;
        List<View> views = new ArrayList<>();
        collect(latest.getWindow().getDecorView(), views);
        for (View v : views) if (v.isShown() && v instanceof TextView t && t.length() > 0) texts.add(read(t));
        return texts;
    }

    /** A finger put down at the left edge of the text, where no word is, and held there until {@link #liftFinger}. */
    void holdFinger() { finger(MotionEvent.ACTION_DOWN); }

    void liftFinger() { finger(MotionEvent.ACTION_CANCEL); }

    private void finger(int action) {
        View list = find(v -> v instanceof ListView);
        int[] at = new int[2];
        list.getLocationInWindow(at);
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, at[0] + 1, at[1] + list.getHeight() - 1, 0);
        activity().dispatchTouchEvent(event);
        event.recycle();
        settle();
    }

    // ---------------------------------------------------------------- a player that does not open the sound

    /** MediaPlayer refuses every file, or takes them again: for the whole sound of the book. */
    void playerRefuses(boolean refuses) throws IOException {
        int ms = (int) (Files.size(Path.of("demo", SOUND)) / BYTES_IN_MS);
        ShadowMediaPlayer.setMediaInfoProvider(source -> refuses ? null : new ShadowMediaPlayer.MediaInfo(ms, 5));
    }

    // ---------------------------------------------------------------- the window, and a process that dies under a window of the system

    /** The phone is turned, its window resized or its theme changed: {@code "+land"}, {@code "+night"}, as Robolectric writes them. */
    void turn(String qualifiers) {
        RuntimeEnvironment.setQualifiers(qualifiers);
        screen.configurationChange();
        settle();
    }

    /** The system builds the screen anew, the process stays. */
    void recreate() {
        screen.recreate();
        settle();
    }

    /** What the app has asked a window of the system for, the last time. */
    int asked() { return shadowOf(activity()).getNextStartedActivityForResult().requestCode; }

    /** The window of the system covers the app, which saves its state, and the process dies. */
    Bundle dieUnderAWindow() {
        Bundle saved = new Bundle();
        screen.pause().stop().saveInstanceState(saved);
        settle();
        die();
        return saved;
    }

    /** The new process: the screen from what was saved, then the answer of the window, as Android gives them. */
    void startWithAnswer(Bundle saved, int request, Intent data) {
        enableBack();
        screen = Robolectric.buildActivity(ReadAlongActivity.class).create(saved).start().restoreInstanceState(saved).postCreate(saved);
        activity().onActivityResult(request, Activity.RESULT_OK, data);
        screen.resume().visible();
        settle();
    }

    /** Whether a line of the text of the book with this word is in sight. */
    boolean sees(String word) {
        ListView list = (ListView) find(v -> v instanceof ListView);
        int[] top = new int[2], at = new int[2];
        list.getLocationInWindow(top);
        for (int i = 0; i < list.getChildCount(); i++) {
            if (!(list.getChildAt(i) instanceof TextView row) || row.getLayout() == null) continue;
            row.getLocationInWindow(at);
            Layout layout = row.getLayout();
            Matcher found = Pattern.compile("\\b" + Pattern.quote(word) + "\\b").matcher(row.getText());
            while (found.find()) {
                int line = layout.getLineForOffset(found.start()), y = at[1] + row.getTotalPaddingTop();
                if (y + layout.getLineTop(line) >= top[1] && y + layout.getLineBottom(line) <= top[1] + list.getHeight()) return true;
            }
        }
        return false;
    }
}
