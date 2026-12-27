package io.github.bsamsonov.audiobookcompanion;

import static android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY;
import static android.media.AudioManager.AUDIOFOCUS_GAIN;
import static android.media.AudioManager.AUDIOFOCUS_LOSS;
import static android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
import static android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK;
import static android.media.AudioManager.AUDIOFOCUS_REQUEST_FAILED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.NotificationManager;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.AudioDeviceInfoBuilder;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {TestPlayers.Player.class, TestPlayers.Storage.class})
public class FocusTest {
    private TestPlayers phone;
    private ReadAlongPlayer player;
    private ShadowAudioManager audio;
    private TestPlayers.Player media;

    @Before public void open() throws IOException {
        phone = new TestPlayers();
        player = phone.player;
        var track = phone.plain("1.wav", 60_000);
        phone.load(phone.book("Oak", track));
        media = phone.ready();
        audio = shadowOf(phone.app.context.getSystemService(AudioManager.class));
    }

    @After public void close() { if (phone != null) phone.close(); }

    /** PLAY-06. */
    @Test public void refusedFocusLeavesSilenceAndNoNotification() {
        audio.setNextFocusRequestResponse(AUDIOFOCUS_REQUEST_FAILED);
        player.play();
        phone.deliver(phone.nextStart());

        silent();
        assertEquals(phone.state() + ", notifications", 0,
                phone.app.context.getSystemService(NotificationManager.class).getActiveNotifications().length);
        assertTrue(phone.state() + ", service should stop", phone.service().isStoppedBySelf());
    }

    /** PLAY-04. */
    @Test public void transientLossResumesOnGain() {
        play();
        focus(AUDIOFOCUS_LOSS_TRANSIENT);
        silent();
        focus(AUDIOFOCUS_GAIN);
        assertTrue(phone.state(), player.playing());
        assertTrue(phone.state(), media.playing());
    }

    /** PLAY-04. */
    @Test public void aReadersPauseDuringTransientLossStaysPaused() {
        play();
        focus(AUDIOFOCUS_LOSS_TRANSIENT);
        player.pause();
        focus(AUDIOFOCUS_GAIN);
        silent();
    }

    @Test public void aQueuedGainAfterAnErrorDoesNotStartAReplacement() {
        play();
        focus(AUDIOFOCUS_LOSS_TRANSIENT);
        media.error();
        player.seek(0, 8_000);
        media = phone.ready();
        focus(AUDIOFOCUS_GAIN);
        silent();
    }

    /** PLAY-04. */
    @Test public void permanentLossPauses() {
        play();
        phone.pass(3_000);
        focus(AUDIOFOCUS_LOSS);
        silent();
        assertFalse(phone.state(), player.wanted());
        focus(AUDIOFOCUS_GAIN);
        silent();
        assertEquals(phone.state(), 3_000, player.ms());
    }

    /** PLAY-04. */
    @Test public void duckAndGainSetBothChannels() {
        play();
        focus(AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
        volume(0.25f);
        assertTrue(phone.state(), media.playing());
        focus(AUDIOFOCUS_GAIN);
        volume(1f);
        assertTrue(phone.state(), media.playing());
    }

    /** PLAY-05. */
    @Test public void unpluggingDuringPlaybackPausesThroughTheServiceReceiver() {
        play();
        phone.pass(3_000);
        removeHeadphones();
        // Android also sends this broadcast on a route change while playing.
        phone.app.context.sendBroadcast(new Intent(ACTION_AUDIO_BECOMING_NOISY));
        phone.idle();

        silent();
        assertEquals(phone.state(), 3_000, player.ms());
    }

    /** PLAY-05. */
    @Test public void unpluggingWhilePausedStaysSilentAtTheSamePlace() {
        play();
        phone.pass(3_000);
        player.pause();
        int pauses = player.pauses();
        removeHeadphones();

        silent();
        assertEquals(phone.state(), 3_000, player.ms());
        assertEquals(phone.state(), pauses + 1, player.pauses());
    }

    /** PLAY-05. The chapter lookup supplies its answer after the route has changed. */
    @Test public void unpluggingDuringAChapterSearchGoesToTheChapterInSilence() {
        play();
        VoiceSearch search = new VoiceSearch(player);
        search.begin(false, false);
        assertTrue(phone.state() + ", playback is expected after the search", search.plays());
        silent();

        removeHeadphones();

        boolean resume = search.take();
        player.seek(0, 18_000);  // the chapter lookup found its start there
        media.seeked();
        if (resume) player.play();
        assertEquals(phone.state(), 18_000, player.ms());
        silent();
    }

    private void play() {
        player.play();
        phone.deliver(phone.nextStart());
        assertTrue(phone.state(), media.playing());
    }

    private void focus(int change) {
        var request = audio.getLastAudioFocusRequest();
        assertNotNull(phone.state() + ", expected a registered focus request", request);
        request.listener.onAudioFocusChange(change);
        phone.idle();
    }

    private void removeHeadphones() {
        var headphones = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES).build();
        // The builder sets the type but leaves the port's input/output role unset.
        ReflectionHelpers.setField(ReflectionHelpers.getField(headphones, "mPort"), "mRole", 2);
        assertTrue("the headphones are an output", headphones.isSink());
        audio.addOutputDevice(headphones, true);
        audio.removeOutputDevice(headphones, true);
        phone.idle();
    }

    private void silent() {
        assertFalse(phone.state(), player.playing());
        assertFalse(phone.state(), media.playing());
    }

    private void volume(float expected) {
        assertEquals(phone.state() + ", left volume", expected, media.getLeftVolume(), 0f);
        assertEquals(phone.state() + ", right volume", expected, media.getRightVolume(), 0f);
    }
}
