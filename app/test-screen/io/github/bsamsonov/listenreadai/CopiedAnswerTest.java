package io.github.bsamsonov.listenreadai;

import io.github.bsamsonov.listenreadkit.core.Words;
import io.github.bsamsonov.listenreadkit.ui.R;
import io.github.bsamsonov.listenreadkit.ui.WordCard;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.os.Looper;
import android.os.PersistableBundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowClipboardManager;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
// Give the module the same clock as Robolectric uses to stamp clipboard entries.
@Config(instrumentedPackages = "io.github.bsamsonov.listenreadai", shadows = CopiedAnswerTest.CountedClipboard.class)
public class CopiedAnswerTest {
    private static final String ANSWER = "синий кобальт", KEY = "chatgpt_copy_to_card";

    public static final class Host extends Activity {}

    @Implements(ClipboardManager.class)
    public static final class CountedClipboard extends ShadowClipboardManager {
        private int descriptions, reads;
        private ClipData nextClip;

        @Override @Implementation protected ClipDescription getPrimaryClipDescription() {
            descriptions++;
            return super.getPrimaryClipDescription();
        }

        @Override @Implementation protected ClipData getPrimaryClip() {
            reads++;
            if (nextClip != null) {
                setPrimaryClip(nextClip);
                nextClip = null;
            }
            return super.getPrimaryClip();
        }
    }

    private ActivityController<Host> controller;
    private Host activity;
    private LinearLayout root;
    private WordCard card;
    private ClipboardManager clipboard;
    private CountedClipboard counted;

    @Before public void setUp() {
        controller = Robolectric.buildActivity(Host.class).setup();
        activity = controller.get();
        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        activity.setContentView(root);
        card = new WordCard(activity, () -> {}, WordCard.Config.builder()
                .defaultDeck("TestDeck").modelName("TestModel").tags("english test").closeLabel(R.string.kit_back).build());
        clipboard = activity.getSystemService(ClipboardManager.class);
        counted = Shadow.extract(clipboard);
    }

    @After public void tearDown() throws Exception {
        settle();
        card.onDestroy();
        controller.pause().stop().destroy();
    }

    @Test public void textCopiedAfterTheTapIsTakenOnFocus() throws Exception {
        open(true);
        ask();
        copy(ClipData.newPlainText("", ANSWER));
        assertEquals(0, counted.reads);
        assertNull(text(card, ANSWER));
        focus();
        assertEquals(1, counted.descriptions);
        assertEquals(1, counted.reads);
        assertNotNull(text(card, ANSWER));
    }

    @Test public void textCopiedBeforeTheTapIsNotRead() throws Exception {
        open(true);
        copy(ClipData.newPlainText("", ANSWER));
        ShadowSystemClock.advanceBy(Duration.ofMillis(1));
        ask();
        focus();
        assertEquals(1, counted.descriptions);
        assertUnread();
    }

    @Test public void noTapMeansNoClipboardAccess() throws Exception {
        open(true);
        copy(ClipData.newPlainText("", ANSWER));
        focus();
        assertUntouched();
    }

    @Test public void closedCardMeansNoClipboardAccess() throws Exception {
        open(true);
        ask();
        card.close();
        copy(ClipData.newPlainText("", ANSWER));
        focus();
        assertUntouched();
    }

    @Test public void offTapForgetsAnEarlierQuestion() throws Exception {
        open(true);
        ask();
        setting(false);
        ask();
        setting(true);
        copy(ClipData.newPlainText("", ANSWER));
        focus();
        assertUntouched();
    }

    @Test public void switchingOffBeforeFocusPreventsClipboardAccess() throws Exception {
        open(true);
        ask();
        setting(false);
        copy(ClipData.newPlainText("", ANSWER));
        focus();
        assertUntouched();
    }

    @Test public void sensitiveClipIsNotRead() throws Exception {
        open(true);
        ask();
        copy(sensitiveClip());
        focus();
        assertEquals(1, counted.descriptions);
        assertUnread();
    }

    @Test public void nonTextClipIsNotRead() throws Exception {
        open(true);
        ask();
        copy(new ClipData("", new String[]{"image/png"}, new ClipData.Item(ANSWER)));
        focus();
        assertEquals(1, counted.descriptions);
        assertUnread();
    }

    @Test public void sensitiveReplacementAfterTheDescriptionIsIgnored() throws Exception {
        open(true);
        ask();
        copy(ClipData.newPlainText("", "первый перевод"));
        counted.nextClip = sensitiveClip();
        focus();
        assertEquals(1, counted.reads);
        assertNull(text(card, ANSWER));
        focus();
        assertEquals(1, counted.reads);
    }

    @Test public void unsuitableTextIsReadOnceAndTheNextClipIsTaken() throws Exception {
        open(true);
        ask();
        String link = "https://example.com";
        copy(ClipData.newPlainText("", link));
        focus();
        assertNull(text(card, link));
        assertEquals(1, counted.reads);
        focus();
        assertEquals(1, counted.reads);

        copy(ClipData.newPlainText("", ANSWER));
        focus();
        assertEquals(2, counted.reads);
        assertNotNull(text(card, ANSWER));
    }

    @Test public void afterAnAnswerTheClipboardIsLeftAloneUntilTheNextTap() throws Exception {
        open(true);
        ask();
        copy(ClipData.newPlainText("", ANSWER));
        focus();
        assertEquals(1, counted.reads);

        copy(ClipData.newPlainText("", "чужой текст"));
        focus();
        assertEquals(1, counted.descriptions);
        assertEquals(1, counted.reads);

        ask();
        copy(ClipData.newPlainText("", "синева"));
        focus();
        assertEquals(2, counted.reads);
        assertNotNull(text(card, "синева"));
    }

    @Test public void listenerFollowsTheCardOntoAndOffTheWindow() throws Exception {
        open(false);
        ask();
        root.removeView(card);
        copy(ClipData.newPlainText("", ANSWER));
        focus();
        assertUntouched();
        root.addView(card, 0);
        focus();
        assertEquals(1, counted.reads);
        assertNotNull(text(card, ANSWER));
    }

    private void open(boolean alreadyAttached) throws Exception {
        if (!alreadyAttached) CopiedAnswer.attach(card);
        root.addView(card);
        root.addView(card.buttons);
        assertTrue(card.isAttachedToWindow());
        if (alreadyAttached) CopiedAnswer.attach(card);
        String sentence = "The cobalt sky.";
        card.open(Words.at(sentence, sentence.indexOf("cobalt")), "TestBook");
        settle();
    }

    private void setting(boolean enabled) {
        activity.getSharedPreferences(WordCard.PREFS, Activity.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply();
    }

    private void ask() {
        TextView button = text(root, "ChatGPT");
        assertNotNull(button);
        assertTrue(button.performClick());
    }

    private void copy(ClipData clip) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(1));
        clipboard.setPrimaryClip(clip);
    }

    private static ClipData sensitiveClip() {
        ClipData clip = ClipData.newPlainText("", ANSWER);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        return clip;
    }

    private void focus() throws Exception {
        controller.windowFocusChanged(false).windowFocusChanged(true);
        settle();
    }

    private static void settle() throws Exception {
        ExecutorService worker = ReflectionHelpers.getStaticField(WordCard.class, "WORKER");
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void assertUntouched() {
        assertEquals(0, counted.descriptions);
        assertUnread();
    }

    private void assertUnread() {
        assertEquals(0, counted.reads);
        assertNull(text(card, ANSWER));
    }

    private static TextView text(View view, String wanted) {
        if (!view.isShown()) return null;
        if (view instanceof TextView label && label.getText().toString().equals(wanted)) return label;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = text(group.getChildAt(i), wanted);
                if (found != null) return found;
            }
        }
        return null;
    }
}
