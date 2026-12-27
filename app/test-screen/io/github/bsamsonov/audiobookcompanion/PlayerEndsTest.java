package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.media.AudioManager;
import android.media.MediaPlayer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.shadows.ShadowMediaPlayer;

import java.io.IOException;
import java.util.List;

/** What is left behind when a file, or the book, is over or does not play. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {PlayerEndsTest.Platform.class, TestPlayers.Storage.class})
public class PlayerEndsTest {
    private TestPlayers phone;
    private ReadAlongPlayer player;

    @Before public void create() throws IOException {
        phone = new TestPlayers();
        player = phone.player;
        Platform.rejectSeek = false;
    }

    @After public void close() { if (phone != null) phone.close(); }

    /** Two of them would be heard together. */
    @Test public void aReplacedFileLetsThePlatformPlayerGo() throws IOException {
        phone.load(phone.book("Oak", phone.plain("1.wav", 60_000), phone.plain("2.wav", 60_000)));
        var first = phone.ready();
        player.play();
        assertTrue(phone.state(), first.playing());

        player.seek(1, 3_000);
        assertEquals(phone.state(), ShadowMediaPlayer.State.END, first.getState());
        phone.ready();
        assertEquals(phone.state(), 1, phone.opened.stream().filter(m -> m.getState() != ShadowMediaPlayer.State.END).count());
    }

    @Test public void theEndOfTheBookGivesTheFocusBack() throws IOException {
        ShadowAudioManager audio = shadowOf(phone.app.context.getSystemService(AudioManager.class));
        phone.load(phone.book("Oak", phone.plain("1.wav", 60_000)));
        var media = phone.ready();
        player.play();
        assertNull(audio.getLastAbandonedAudioFocusRequest());
        media.end();
        assertNotNull(audio.getLastAbandonedAudioFocusRequest());
    }

    /** PLACE-15. */
    @Test public void aFileThatEndsBeforeThePlaceIsAFailureAndThePlaceStays() throws IOException {
        var book = phone.book("Oak", phone.plain("1.wav", 10_000));
        phone.keep(book, 0, 20_000);
        phone.load(book);
        phone.ready();
        player.play();
        phone.ready().end();

        assertEquals(phone.state(), phone.app.context.getString(R.string.file_ends_early, "1.wav"), player.error());
        assertFalse(phone.state(), player.wanted());
        phone.saved(book, 0, 20_000);
    }

    @Test public void theRestOfAJumpGoesOnOverAFileShorterThanIt() throws IOException {
        var book = phone.book("Oak", phone.plain("1.wav", 60_000), phone.plain("2.wav", 3_000), phone.plain("3.wav", 60_000));
        phone.keep(book, 0, 50_000);
        phone.load(book);
        phone.ready();
        player.skip(1);
        phone.ready();
        phone.ready();

        assertEquals(phone.state(), 2, player.file());
        assertEquals(phone.state(), 2_000, player.ms());
        phone.saved(book, 2, 2_000);
    }

    @Test public void aFileThatDoesNotGoToThePlaceIsAFailureAndThePlaceStays() throws IOException {
        var book = phone.book("Oak", phone.plain("1.wav", 60_000));
        phone.keep(book, 0, 20_000);
        phone.load(book);
        Platform.rejectSeek = true;
        phone.ready();

        assertEquals(phone.state(), phone.app.context.getString(R.string.file_not_played, "1.wav"), player.error());
        assertEquals(phone.state(), 20_000, player.ms());
        phone.saved(book, 0, 20_000);
    }

    @Test public void aBookWithoutFilesOpensNothing() {
        player.load("content://none", "None", List.of(), List.of());
        phone.app.settle();
        assertFalse(phone.state(), player.loaded());
        assertEquals(phone.state(), List.of(), phone.opened);
    }

    @Implements(MediaPlayer.class)
    public static class Platform extends TestPlayers.Player {
        static boolean rejectSeek;

        @Implementation @Override protected void seekTo(long ms, int mode) {
            if (rejectSeek) throw new IllegalStateException("seek refused");
            super.seekTo(ms, mode);
        }
    }
}
