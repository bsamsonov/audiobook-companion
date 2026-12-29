package io.github.bsamsonov.audiobookcompanion;

import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.View;
import android.widget.TextView;

import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A provider of chosen text files that can hold a worker in {@code openFile}, and screen steps that do not wait for a held worker.
 */
final class ChosenTextFiles {
    static final String AUTHORITY = "test.chosen.text";

    private static final Map<String, File> FILES = new ConcurrentHashMap<>();
    private static final Map<String, AtomicInteger> OPENS = new ConcurrentHashMap<>();
    private static volatile Hold held;

    private ChosenTextFiles() {}

    static void install() {
        reset();
        ProviderInfo info = new ProviderInfo();
        info.name = Provider.class.getName();
        info.authority = AUTHORITY;
        info.exported = true;
        info.grantUriPermissions = true;
        Robolectric.buildContentProvider(Provider.class).create(info);
    }

    static void reset() {
        Hold h = held;
        if (h != null) h.close();
        FILES.clear();
        OPENS.clear();
    }

    /** Registers a file under this display name and returns its content URI. */
    static Uri put(String name, File file) {
        FILES.put(name, file);
        OPENS.put(name, new AtomicInteger());
        return Uri.parse("content://" + AUTHORITY + "/" + name);
    }

    static int opens(String name) {
        AtomicInteger count = OPENS.get(name);
        return count == null ? 0 : count.get();
    }

    /** Holds the first open of this file until closed. */
    static Hold hold(String name) {
        if (held != null) throw new AssertionError("Already holding " + held.name);
        return held = new Hold(name);
    }

    static final class Hold implements AutoCloseable {
        private final String name;
        private final AtomicBoolean taken = new AtomicBoolean();
        private final CountDownLatch asked = new CountDownLatch(1), release = new CountDownLatch(1);

        private Hold(String name) { this.name = name; }

        void waiting() { await(asked, "file was not opened"); }

        private void enter(String file) {
            if (!name.equals(file) || !taken.compareAndSet(false, true)) return;
            asked.countDown();
            await(release, "file was not released");
        }

        private void await(CountDownLatch latch, String message) {
            try {
                if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError(name + ": " + message);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(name + ": " + message, e);
            }
        }

        @Override public void close() {
            held = null;
            release.countDown();
        }
    }

    public static final class Provider extends ContentProvider {
        @Override public boolean onCreate() { return true; }

        @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sortOrder) {
            String name = uri.getLastPathSegment();
            MatrixCursor cursor = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME});
            if (name != null && FILES.containsKey(name)) cursor.addRow(new Object[]{name});
            return cursor;
        }

        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            String name = uri.getLastPathSegment();
            File file = name == null ? null : FILES.get(name);
            if (file == null || !file.isFile()) throw new FileNotFoundException(String.valueOf(uri));
            OPENS.computeIfAbsent(name, k -> new AtomicInteger()).incrementAndGet();
            Hold h = held;
            if (h != null) h.enter(name);
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        }

        @Override public String getType(Uri uri) { return "application/octet-stream"; }
        @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    }

    // ---------------------------------------------------------------- screen actions without settle()

    /** Presses a button and drains only the main looper so a held worker may stay blocked. */
    static void pressNow(TestApp app, String label) {
        View button = app.find(v -> v.isClickable() && says(v, label));
        if (button == null) throw new AssertionError("no button \"" + label + "\" among " + app.shown());
        if (!button.isEnabled()) throw new AssertionError("the button \"" + label + "\" is off");
        button.performClick();
        idleMain();
    }

    static void answerTextNow(TestApp app, int request, int result, Uri uri) {
        Intent data = uri == null ? null : new Intent().setData(uri);
        app.activity().onActivityResult(request, result, data);
        idleMain();
    }

    static void recreateNow(TestApp app) {
        ActivityController<ReadAlongActivity> controller = ReflectionHelpers.getField(app, "screen");
        controller.recreate();
        idleMain();
    }

    static void destroyNow(TestApp app) {
        ActivityController<ReadAlongActivity> controller = ReflectionHelpers.getField(app, "screen");
        controller.pause().stop().destroy();
        ReflectionHelpers.setField(app, "screen", null);
        idleMain();
    }

    static void startNow(TestApp app) {
        ReflectionHelpers.setField(app, "screen", Robolectric.buildActivity(ReadAlongActivity.class).setup());
        idleMain();
    }

    static void idleMain() { shadowOf(Looper.getMainLooper()).idle(); }

    private static boolean says(View v, String text) {
        return v.getContentDescription() != null && v.getContentDescription().toString().equals(text)
                || v instanceof TextView t && read(t).equals(text);
    }

    private static String read(TextView t) {
        if (!(t.getText() instanceof Spanned s)) return t.getText().toString();
        StringBuilder text = new StringBuilder(s);
        for (ImageSpan icon : s.getSpans(0, s.length(), ImageSpan.class)) text.setCharAt(s.getSpanStart(icon), ' ');
        return text.toString().strip();
    }

    /** Writes enough recognized words (> 300) into readalong.heard.tsv so an unrelated book is refused as a mismatch. */
    static void heardMany(File folder) throws IOException {
        String[] vocab = {"alpha", "bravo", "charlie", "delta", "echo", "foxtrot", "golf", "hotel"};
        StringBuilder file = new StringBuilder("#heard\t1\n#audio\t" + TestApp.SOUND + "\t"
                + new File(folder, TestApp.SOUND).length() + "\t0\n#part\t0\t0\t60000\t0\n");
        long ms = 1_000;
        for (int i = 0; i < 320; i++) {
            String word = vocab[i % vocab.length];
            String after = (i + 1) % 8 == 0 ? "." : "";
            file.append('\t').append(word).append('\t').append(after)
                    .append('\t').append(ms).append('\t').append(ms).append('\t').append(ms + 100).append('\n');
            ms += 150;
        }
        Files.writeString(new File(folder, "readalong.heard.tsv").toPath(), file.append("#end\n"));
    }
}
