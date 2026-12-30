package io.github.bsamsonov.listenreadkit.ui;

import io.github.bsamsonov.listenreadkit.anki.AnkiDroid;
import io.github.bsamsonov.listenreadkit.core.Words;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** A bare activity holding one WordCard and its buttons, with helpers for worker sync and visible UI assertions. */
final class TestCard {
    static final String DECK = "TestDeck";
    static final String MODEL = "TestModel";
    static final String TAGS = "english test";
    static final String SOURCE = "TestBook";

    public static final class Host extends Activity {}

    static final class Hold {
        private final CountDownLatch release;
        Hold(CountDownLatch release) { this.release = release; }
        void release() { release.countDown(); }
    }

    /** Private static executor in WordCard; read only to drain pending saves without sleeping. */
    private static final ExecutorService SAVER = readSaver();

    private final ActivityController<Host> controller;
    final Host activity;
    final WordCard card;
    final TestSource source;
    final TestAnki anki;
    private final List<CountDownLatch> workerHolds = new ArrayList<>();

    TestCard(TestSource source, TestAnki anki) {
        this.source = source;
        this.anki = anki;
        grantAnkiPermission();
        controller = Robolectric.buildActivity(Host.class).setup();
        activity = controller.get();
        WordCard.Config config = WordCard.Config.builder()
                .defaultDeck(DECK)
                .modelName(MODEL)
                .tags(TAGS)
                .closeLabel(R.string.kit_back)
                .build();
        card = new WordCard(activity, () -> {}, config, source);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(card.buttons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        activity.setContentView(root);
        idle();
    }

    private static ExecutorService readSaver() {
        try {
            Field f = WordCard.class.getDeclaredField("SAVER");
            f.setAccessible(true);
            return (ExecutorService) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    // ---------------------------------------------------------------- card lifecycle & actions

    void open(String word, String sentence) { open(words(word, sentence)); }

    void open(Words w) { card.open(w, SOURCE); }

    void openAndSettle(String word, String sentence) {
        open(word, sentence);
        settleWorker();
    }

    static Words words(String word, String sentence) {
        int at = sentence.indexOf(word);
        if (at < 0) throw new AssertionError("\"" + word + "\" not found in \"" + sentence + "\"");
        Words w = word.contains(" ") ? Words.range(sentence, at, at + word.length()) : Words.at(sentence, at);
        if (w == null || !w.word().equals(word)) throw new AssertionError("expected \"" + word + "\", got " + (w == null ? null : w.word()));
        return w;
    }

    void close() { card.close(); }

    boolean isOpen() { return card.isOpen(); }

    void onRequestPermissionsResult(int requestCode) { card.onRequestPermissionsResult(requestCode); }

    void grantAnkiPermission() {
        shadowOf((Application) RuntimeEnvironment.getApplication()).grantPermissions(AnkiDroid.PERMISSION);
    }

    void denyAnkiPermission() {
        shadowOf((Application) RuntimeEnvironment.getApplication()).denyPermissions(AnkiDroid.PERMISSION);
    }

    // ---------------------------------------------------------------- threads & looper

    void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    void drainWorker() { drain(WordCard.WORKER, "WordCard.WORKER"); }

    void settleWorker() {
        drainWorker();
        idle();
    }

    void drainSaver() { drain(SAVER, "WordCard.SAVER"); }

    void settleSaver() {
        drainSaver();
        idle();
    }

    Hold holdWorker() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        workerHolds.add(release);
        WordCard.WORKER.execute(() -> {
            entered.countDown();
            await(release, "worker hold was not released");
        });
        await(entered, "worker did not enter hold");
        return new Hold(release);
    }

    private static void drain(ExecutorService executor, String name) {
        try {
            executor.submit(() -> {}).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError("Timed out draining " + name, e);
        }
    }

    static void await(CountDownLatch latch, String message) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError(message);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(message, e);
        }
    }

    void tearDown() {
        for (CountDownLatch latch : workerHolds) latch.countDown();
        workerHolds.clear();
        if (anki != null) anki.releaseAll();
        try {
            drainWorker();
            drainSaver();
        } finally {
            card.onDestroy();
            idle();
            controller.pause().stop().destroy();
            ShadowDialog.reset();
            ShadowToast.reset();
        }
    }

    // ---------------------------------------------------------------- UI interaction & inspection

    void press(String label) {
        View button = find(v -> v.isClickable() && says(v, label));
        if (button == null) throw new AssertionError("no button \"" + label + "\" among " + shown());
        if (!button.isEnabled()) throw new AssertionError("the button \"" + label + "\" is off");
        button.performClick();
    }

    void tapSense(String translation) {
        for (TextView row : senseViews()) {
            if (firstLine(row).equals(translation)) {
                row.performClick();
                return;
            }
        }
        throw new AssertionError("no sense \"" + translation + "\" among " + senseRows());
    }

    boolean enabled(String label) {
        View button = find(v -> v.isClickable() && says(v, label));
        if (button == null) throw new AssertionError("no button \"" + label + "\" among " + shown());
        return button.isEnabled();
    }

    boolean shows(String label) { return find(v -> says(v, label)) != null; }

    boolean reads(String part) { return find(v -> v instanceof TextView t && t.getText().toString().contains(part)) != null; }

    String title() {
        List<View> views = new ArrayList<>();
        collect(card, views);
        for (View v : views) if (v.isShown() && v.getClass() == TextView.class) return ((TextView) v).getText().toString();
        return "";
    }

    List<String> senseRows() {
        List<String> out = new ArrayList<>();
        for (TextView row : senseViews()) out.add(firstLine(row));
        return out;
    }

    List<String> chosen() {
        List<String> out = new ArrayList<>();
        for (TextView row : senseViews()) if (row.getBackground() != null) out.add(firstLine(row));
        return out;
    }

    boolean fieldOpen() { return findField() != null; }

    String fieldText() {
        EditText field = findField();
        if (field == null) throw new AssertionError("own translation field is not open");
        return field.getText().toString();
    }

    /** Done on the keyboard, not the button of the card. */
    void pressKeyboardDone() {
        findField().onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    }

    void type(String text) {
        EditText field = findField();
        if (field == null) throw new AssertionError("own translation field is not open");
        field.setText(text);
    }

    String lastToast() { return ShadowToast.getTextOfLatestToast(); }

    int toastCount() { return ShadowToast.shownToastCount(); }

    Intent nextStartedActivity() { return shadowOf(activity).getNextStartedActivity(); }

    ShadowActivity.PermissionsRequest lastPermissionRequest() { return shadowOf(activity).getLastRequestedPermission(); }

    List<String> shown() {
        List<String> texts = new ArrayList<>();
        for (View v : all()) {
            if (!v.isShown()) continue;
            if (v.getContentDescription() != null) texts.add("[" + v.getContentDescription() + "]");
            else if (v instanceof TextView t && t.length() > 0) texts.add(t.getText().toString());
        }
        return texts;
    }

    private EditText findField() {
        List<View> views = new ArrayList<>();
        collect(card, views);
        for (View v : views) if (v.isShown() && v instanceof EditText field) return field;
        return null;
    }

    private List<TextView> senseViews() {
        List<View> views = new ArrayList<>();
        collect(card, views);
        List<TextView> out = new ArrayList<>();
        for (View v : views) {
            if (v.isShown() && v.getClass() == TextView.class && v.hasOnClickListeners()) out.add((TextView) v);
        }
        return out;
    }

    private static String firstLine(TextView row) {
        String text = row.getText().toString();
        int nl = text.indexOf('\n');
        return nl < 0 ? text : text.substring(0, nl);
    }

    private View find(Predicate<View> wanted) {
        return all().stream().filter(View::isShown).filter(wanted).findFirst().orElse(null);
    }

    private static boolean says(View v, String text) {
        return v.getContentDescription() != null && v.getContentDescription().toString().equals(text)
                || v instanceof TextView t && t.getText().toString().equals(text);
    }

    private List<View> all() {
        List<View> views = new ArrayList<>();
        Dialog top = ShadowDialog.getLatestDialog();
        if (top != null && top.isShowing()) collect(top.getWindow().getDecorView(), views);
        collect(activity.getWindow().getDecorView(), views);
        return views;
    }

    private static void collect(View v, List<View> to) {
        to.add(v);
        if (v instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), to);
    }
}
