package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.Intent;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.SeekBar;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;

/** SEEK-06, SEEK-07, SEEK-08: the dialog of the speed as a reader uses it, from the menu, with both kinds of voice. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi", shadows = SpeedDialogTest.Player.class)
public class SpeedDialogTest {
    private static final String LIBRARY = "Library", FIRST = LIBRARY + "/Scandal", SECOND = LIBRARY + "/River";
    private static final String OTHER = "River Notes", TEXT = "Garden Notes", MENU = "⋮";
    private static final float DELTA = 0.0001f;

    private TestApp app;
    /** The one the app has made last. */
    private MediaPlayer media;

    @Before public void phone() throws IOException {
        app = new TestApp();
        ShadowMediaPlayer.setCreateListener((made, shadow) -> media = made);
    }

    private void audiobook() throws IOException {
        app.folder(FIRST, TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        app.lastBook(FIRST);
        app.start();
    }

    private void library() {
        app.context.getContentResolver().takePersistableUriPermission(TestFolders.tree(LIBRARY),
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        app.settings().edit().putString(LibraryScanner.PREF_ROOT, TestFolders.tree(LIBRARY).toString()).commit();
    }

    private void openBook(String title) {
        app.press("Books");
        app.choose(title);
        assertTrue(app.shown().toString(), app.shows(title) && app.shows("Play"));
    }

    private void play() {
        app.press("Play");
        app.pass(100);
    }

    private MediaPlayer media() {
        assertNotNull("the book has a MediaPlayer", media);
        return media;
    }

    private void heard(float speed) {
        assertEquals("player speed", speed, app.player().speed(), DELTA);
        assertTrue("the MediaPlayer plays", media().isPlaying());
        assertEquals("MediaPlayer speed", speed, media().getPlaybackParams().getSpeed(), DELTA);
    }

    private void kept(float speed) {
        assertEquals("saved speed", speed, app.settings().getFloat("speed", Float.NaN), DELTA);
    }

    private Dialog openSpeed(String shown) {
        app.press(MENU);
        app.press("Speed: " + shown + "×");
        label(shown);
        return ShadowDialog.getLatestDialog();
    }

    private void label(String speed) {
        assertTrue(app.dialog().toString(), app.dialog().contains("Speed " + speed + "×"));
    }

    private void preview(String shown, float speed) {
        label(shown);
        heard(speed);
        assertFalse("a preview is not saved", app.settings().contains("speed"));
    }

    /** A finger on this fraction of the slider's track, counted from the left. */
    private void slide(float fraction) {
        SeekBar bar = (SeekBar) app.find(v -> v instanceof SeekBar && TextUtils.equals("Speed", v.getContentDescription()));
        assertNotNull("the speed slider", bar);
        assertTrue("the slider is laid out", bar.getWidth() > 0 && bar.getHeight() > 0);
        float x = bar.getPaddingLeft() + fraction * (bar.getWidth() - bar.getPaddingLeft() - bar.getPaddingRight());
        tap(x, bar.getHeight() / 2f, bar::dispatchTouchEvent);
    }

    private void tap(float x, float y, Consumer<MotionEvent> touch) {
        long now = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
            touch.accept(event);
            event.recycle();
        }
        app.settle();
    }

    @Test public void theControlsPreviewWithinTheScale() throws IOException {
        audiobook();
        play();
        openSpeed("1.0");
        app.press("+");
        preview("1.05", 1.05f);
        app.press("−");
        preview("1.0", 1f);
        app.press("−");
        preview("0.95", 0.95f);
        slide(0.5f);
        preview("1.5", 1.5f);
        app.press("Reset speed to 1.0×");
        preview("1.0", 1f);

        slide(0f);
        preview("0.5", 0.5f);
        app.press("−");
        preview("0.5", 0.5f);
        slide(1f);
        preview("2.5", 2.5f);
        app.press("+");
        preview("2.5", 2.5f);
    }

    @Test public void okKeepsTheSpeedAfterRestart() throws IOException {
        audiobook();
        play();
        openSpeed("1.0");
        app.press("+");
        app.press("OK");
        kept(1.05f);
        heard(1.05f);

        restartAtKeptSpeed();
    }

    private void restartAtKeptSpeed() {
        app.die();
        app.start();
        kept(1.05f);
        assertEquals(1.05f, app.player().speed(), DELTA);
        openSpeed("1.05");
        app.press("Cancel");
        play();
        heard(1.05f);
    }

    private void keepFirstChange() {
        openSpeed("1.0");
        app.press("+");
        app.press("OK");
    }

    private Dialog tryAnotherSpeed() throws IOException {
        audiobook();
        play();
        keepFirstChange();
        Dialog dialog = openSpeed("1.05");
        app.press("+");
        heard(1.1f);
        kept(1.05f);
        return dialog;
    }

    private void restored(Dialog dialog) {
        assertFalse("the speed dialog is closed", dialog.isShowing());
        heard(1.05f);
        kept(1.05f);
    }

    @Test public void cancelRestoresTheKeptSpeed() throws IOException {
        Dialog dialog = tryAnotherSpeed();
        app.press("Cancel");
        restored(dialog);
        restartAtKeptSpeed();
    }

    @Test public void backRestoresTheKeptSpeed() throws IOException {
        Dialog dialog = tryAnotherSpeed();
        // Robolectric does not deliver the system's Back to the dialog window.
        OnBackInvokedDispatcher dispatcher = dialog.getWindow().getDecorView().findOnBackInvokedDispatcher();
        OnBackInvokedCallback back = ReflectionHelpers.callInstanceMethod(dispatcher, "getTopCallback");
        assertNotNull("the dialog takes Back", back);
        back.onBackInvoked();
        app.settle();
        restored(dialog);
        restartAtKeptSpeed();
    }

    @Test public void touchingOutsideRestoresTheKeptSpeed() throws IOException {
        Dialog dialog = tryAnotherSpeed();
        tap(-100, -100, dialog::dispatchTouchEvent);
        restored(dialog);
        restartAtKeptSpeed();
    }

    @Test public void destroyingTheScreenRestoresSpeedBeforeDismissIsDelivered() throws IOException {
        Dialog dialog = tryAnotherSpeed();
        ReadAlongActivity screen = app.activity();
        ReadAlongPlayer player = app.player();
        // This runs ahead of the dismiss message that destroy() queues and then drains.
        new Handler(Looper.getMainLooper()).post(() -> {
            assertTrue("the screen has been destroyed", screen.isDestroyed());
            heard(1.05f);
        });
        app.destroy();
        assertSame(player, app.player());
        restored(dialog);
    }

    @Test public void previewOkAndCancelLeaveTheSoundPaused() throws IOException {
        audiobook();
        play();
        app.press("Pause");
        MediaPlayer media = media();

        openSpeed("1.0");
        app.press("+");
        assertPausedAt(media, 1.05f);
        app.press("OK");
        assertPausedAt(media, 1.05f);
        kept(1.05f);

        openSpeed("1.05");
        app.press("+");
        assertPausedAt(media, 1.1f);
        app.press("Cancel");
        assertPausedAt(media, 1.05f);
        kept(1.05f);

        play();
        heard(1.05f);
    }

    private void assertPausedAt(MediaPlayer media, float speed) {
        assertFalse("the MediaPlayer stays paused", media.isPlaying());
        assertTrue(app.shows("Play"));
        assertEquals("the paused player has the new speed", speed, app.player().speed(), DELTA);
    }

    @Test public void theMenuWaitsForOkOrCancel() throws IOException {
        audiobook();
        Dialog dialog = openSpeed("1.0");
        app.press(MENU);
        assertSame("the speed dialog is still on top", dialog, ShadowDialog.getLatestDialog());
        assertTrue(dialog.isShowing());

        app.press("OK");
        assertFalse(dialog.isShowing());
        dialog = openSpeed("1.0");
        app.press("Cancel");
        assertFalse(dialog.isShowing());
        openSpeed("1.0");
        app.press("Cancel");
    }

    /** For a finger on the run, and for TalkBack. */
    @Test public void theButtonsAreLargeAndNamed() throws IOException {
        audiobook();
        openSpeed("1.0");
        int large = Math.round(56 * app.context.getResources().getDisplayMetrics().density);
        for (String[] button : new String[][]{{"−", "Decrease speed"}, {"1.0×", "Reset speed to 1.0×"}, {"+", "Increase speed"},
                {"OK", null}, {"Cancel", null}}) {
            View v = app.find(b -> b instanceof Button t && TextUtils.equals(button[0], t.getText()));
            assertNotNull(button[0] + " among " + app.dialog(), v);
            if (button[1] != null) assertEquals(button[1], v.getContentDescription());
            assertTrue(button[0] + " is " + v.getHeight() + " px high, not " + large, v.getHeight() >= large);
        }
    }

    @Test public void speedIsOffWithoutABook() {
        app.start();
        app.press(MENU);
        View row = app.find(v -> TextUtils.equals("Speed 1.0×", v.getContentDescription()));
        assertNotNull("the speed row", row);
        assertFalse(row.isEnabled());
    }

    @Test public void anotherAudiobookUsesTheKeptSpeed() throws IOException {
        File other = app.folder(SECOND, TestApp.SOUND);
        TestBooks.epub(new File(other, TestApp.TEXT), (name, text) -> text.replace(TestApp.BOOK, OTHER));
        library();
        audiobook();
        play();
        keepFirstChange();
        heard(1.05f);
        String first = app.player().key();

        openBook(OTHER);
        assertFalse("another book is loaded", first.equals(app.player().key()));
        play();
        heard(1.05f);
        openSpeed("1.05");
        app.press("Cancel");
    }

    @Test public void readingAloudHasItsOwnSpeedAndScale() throws IOException {
        app.folder(FIRST, TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        String sentence = "The woman of the house waited by the door. ";
        TestBooks.epub(new File(app.storage, LIBRARY + "/Garden.epub"), TEXT, sentence.repeat(20));
        Aloud.onPhone = true;
        AloudShelf.turn(AloudShelf.prefs(app.context), true);
        library();
        app.start();
        openBook(TestApp.BOOK);
        keepFirstChange();

        openBook(TEXT);
        play();
        assertTrue(Aloud.sounding().startsWith(sentence));
        Aloud.FakeVoice voice = ReflectionHelpers.getStaticField(Aloud.class, "last");
        openSpeed("0.9");   // the test voice's starting speed
        slide(1f);
        label("1.5");
        assertEquals("the voice hears the preview", 1.5f, voice.lastPreview, DELTA);
        assertEquals("the preview is not kept", 0.9f, voice.speed(), DELTA);
        assertEquals("the audiobook speed stands", 1.05f, app.player().speed(), DELTA);
        app.press("+");
        label("1.5");
        app.press("Cancel");
        assertEquals("the voice hears its old speed", 0.9f, voice.lastPreview, DELTA);
        openSpeed("0.9");
        app.press("+");
        label("0.95");
        assertEquals("the voice hears the second preview", 0.95f, voice.lastPreview, DELTA);
        app.press("OK");
        openSpeed("0.95");
        app.press("Cancel");

        kept(1.05f);
        openBook(TestApp.BOOK);
        play();
        heard(1.05f);
    }

    /** Playback params are native on Android. A nonzero speed can also start a paused MediaPlayer. */
    @Implements(MediaPlayer.class)
    public static class Player extends ShadowMediaPlayer {
        private PlaybackParams params = new PlaybackParams().setSpeed(1f);

        @Implementation protected PlaybackParams getPlaybackParams() { return params; }

        @Implementation protected void setPlaybackParams(PlaybackParams params) {
            this.params = params;
            if (getState() == State.PAUSED && params.getSpeed() != 0f) start();
        }
    }
}
