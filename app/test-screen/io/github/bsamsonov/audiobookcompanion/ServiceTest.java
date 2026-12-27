package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.SavedPlaces;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.os.PowerManager;
import android.os.SystemClock;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowAlarmManager;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.shadows.ShadowContextImpl;
import org.robolectric.shadows.ShadowPowerManager;
import org.robolectric.shadows.ShadowMediaSession;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {TestPlayers.Player.class, TestPlayers.Storage.class, ServiceTest.StartContext.class,
        ServiceTest.Audio.class, ServiceTest.Session.class})
public class ServiceTest {
    private static final long TEN_MINUTES = 600_000;
    private TestPlayers phone;
    private ReadAlongPlayer player;
    private TestPlayers.Book book;
    private TestPlayers.Track first, second;
    private PowerManager.WakeLock opening;

    @Before public void open() throws IOException {
        StartContext.foregroundStart = null;
        phone = new TestPlayers();
        player = phone.player;
        opening = ShadowPowerManager.getLatestWakeLock();
        first = phone.plain("Oak/First.wav", 900_000);
        second = phone.plain("Oak/Second.wav", 900_000);
        book = phone.book("Oak", first, second);
        phone.load(book);
        phone.ready();
    }

    @After public void close() { if (phone != null) phone.close(); }

    /** PLAY-06, PLAY-13. */
    @Test public void playRequestsTheForegroundServiceBeforeFocusAndShowsBookAndFile() {
        player.play();
        Intent start = phone.nextStart();
        var audio = (Audio) shadowOf(phone.app.context.getSystemService(AudioManager.class));
        assertSame(phone.state() + ", the service request was already queued at the focus request", start, audio.startAtFocus);
        assertSame(phone.state() + ", foreground service start", start, StartContext.foregroundStart);
        assertEquals(phone.state(), new ComponentName(phone.app.context, ReadAlongService.class), start.getComponent());
        assertEquals(phone.state(), book.key(), start.getDataString());
        phone.deliver(start);

        assertNotification(book.title(), first.name());
        player.seek(1, 9_000);
        phone.ready();
        assertNotification(book.title(), second.name());
    }

    private void assertNotification(String title, String file) {
        Notification notification = phone.notification();
        assertEquals(phone.state(), title, notification.extras.getString(Notification.EXTRA_TITLE));
        assertEquals(phone.state(), file, notification.extras.getString(Notification.EXTRA_TEXT));
    }

    @Test public void aQueuedNotificationCommandFromTheOldBookDoesNothing() throws IOException {
        play();
        Intent forward = new Intent(shadowOf(phone.notification().actions[2].actionIntent).getSavedIntent());
        assertEquals(phone.state(), book.key(), forward.getDataString());
        var other = phone.book("Elm", phone.plain("Elm/Chapter.wav", 90_000));
        phone.keep(other, 0, 12_000);
        phone.load(other);
        var media = phone.ready();
        play();

        phone.deliver(forward);
        assertEquals(phone.state(), 12_000, player.ms());
        assertEquals(phone.state(), other.key(), player.key());
        assertTrue(phone.state(), media.playing());
        phone.saved(other, 0, 12_000);
    }

    /** PLAY-09. */
    @Test public void tenMinutesPausedRemoveTheServiceAndNotification() {
        ShadowAlarmManager.setAutoSchedule(true);
        play();
        player.pause();
        long paused = SystemClock.elapsedRealtime();
        assertEquals(phone.state(), paused + TEN_MINUTES, alarms().peekNextScheduledAlarm().getTriggerAtMs());

        phone.pass(TEN_MINUTES - 1);
        assertFalse(phone.state() + ", service should still be here", phone.service().isStoppedBySelf());
        assertNotification(book.title(), first.name());
        phone.pass(1);

        assertTrue(phone.state() + ", service should stop", phone.service().isStoppedBySelf());
        assertTrue(phone.state() + ", leaves foreground", phone.service().isForegroundStopped());
        assertEquals(phone.state(), 0, phone.app.context.getSystemService(NotificationManager.class).getActiveNotifications().length);
    }

    /** PLAY-09. */
    @Test public void playingBeforeTheIdleAlarmKeepsTheService() {
        ShadowAlarmManager.setAutoSchedule(true);
        play();
        player.pause();
        var idle = alarms().peekNextScheduledAlarm();
        assertNotNull(phone.state() + ", expected the idle alarm", idle);
        phone.pass(TEN_MINUTES - 1);
        play();
        assertNull(phone.state() + ", the idle alarm has been cancelled", alarms().peekNextScheduledAlarm());
        phone.pass(1);
        // Android may already have queued delivery when the service cancels an alarm.
        idle.onAlarmListener.onAlarm();

        assertFalse(phone.state() + ", service should still be here", phone.service().isStoppedBySelf());
        assertTrue(phone.state(), phone.latest().playing());
        assertNotification(book.title(), first.name());
    }

    /** PLAY-11. */
    @Test public void theLockScreenSliderMovesThePlace() {
        play();
        MediaSession.Token token = phone.notification().extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token.class);
        assertNotNull(phone.state() + ", notification has a media session", token);
        MediaSession session = Session.latest;
        assertEquals(phone.state(), session.getSessionToken(), token);
        // Robolectric does not route the controller's binder call. Deliver it to the Android session, as with a headset key.
        ReflectionHelpers.callInstanceMethod(session, "dispatchSeekTo",
                from(MediaSessionManager.RemoteUserInfo.class, new MediaSessionManager.RemoteUserInfo("android", 1, 1)), from(long.class, 19_000L));
        phone.idle();
        var media = phone.latest();
        assertEquals(phone.state() + ", the slider requests a seek", 19_000, media.getPendingSeek());
        media.seeked();

        assertEquals(phone.state(), 19_000, player.ms());
        assertTrue(phone.state(), media.playing());
        phone.saved(book, 0, 19_000);
    }

    /** PLAY-02. */
    @Test public void theCpuStaysAwakeBetweenFilesForAtMostSixtySeconds() {
        nextFile();
        phone.pass(59_999);
        assertTrue(phone.state() + ", CPU held while opening the next file", opening.isHeld());
        phone.pass(2);  // Robolectric counts the deadline itself as held.
        assertFalse(phone.state() + ", opening lock expires at 60 s", opening.isHeld());
    }

    /** PLAY-02. */
    @Test public void theOpeningLockIsReleasedWhenTheNextFileStarts() {
        nextFile().prepared();
        assertTrue(phone.state(), phone.latest().playing());
        assertFalse(phone.state() + ", CPU opening lock released at start", opening.isHeld());
    }

    /** PLAY-02. */
    @Test public void theOpeningLockIsReleasedWhenTheNextFileFails() {
        nextFile().error();
        assertFalse(phone.state() + ", CPU opening lock released on failure", opening.isHeld());
        assertFalse(phone.state(), player.playing());
        assertEquals(phone.state(), "Cannot play the file Second.wav", player.error());
    }

    private TestPlayers.Player nextFile() {
        play();
        assertFalse(phone.state() + ", the opening lock is off during playback", opening.isHeld());
        phone.latest().end();
        phone.app.settle();
        var next = phone.latest();
        assertEquals(phone.state(), second.uri(), next.file());
        assertTrue(phone.state() + ", CPU held while opening the next file", opening.isHeld());
        return next;
    }

    /** PLACE-02. */
    @Test public void playingSavesAtIntervalsAndPauseAndJumpSaveImmediately() {
        play();
        phone.pass(11_000);
        savedWithinFiveSeconds(11_000);
        phone.pass(8_000);
        savedWithinFiveSeconds(19_000);
        phone.pass(8_000);
        savedWithinFiveSeconds(27_000);
        player.pause();
        phone.saved(book, 0, 27_000);

        player.seek(1, 42_000);
        phone.ready();
        phone.saved(book, 1, 42_000);
    }

    private void savedWithinFiveSeconds(long elapsed) {
        assertEquals(phone.state(), 0, phone.app.settings().getInt(book.key() + SavedPlaces.FILE, -1));
        long saved = phone.app.settings().getLong(book.key() + SavedPlaces.MS, -1);
        assertTrue(phone.state() + ", expected a saved place within 5 s of " + elapsed + ", was " + saved,
                saved >= elapsed - 5_000 && saved <= elapsed);
    }

    private ShadowAlarmManager alarms() { return shadowOf(phone.app.context.getSystemService(AlarmManager.class)); }

    private ReadAlongService play() {
        player.play();
        return phone.deliver(phone.nextStart());
    }

    @Implements(MediaSession.class)
    public static class Session extends ShadowMediaSession {
        private static MediaSession latest;
        @RealObject private MediaSession session;

        @Implementation @Override protected void __constructor__(Context context, String tag) {
            super.__constructor__(context, tag);
            latest = session;
        }
    }

    @Implements(className = "android.app.ContextImpl")
    public static class StartContext extends ShadowContextImpl {
        private static Intent foregroundStart;

        @Implementation @Override protected ComponentName startForegroundService(Intent intent) {
            foregroundStart = intent;
            return super.startForegroundService(intent);
        }
    }

    @Implements(AudioManager.class)
    public static class Audio extends ShadowAudioManager {
        private Intent startAtFocus;

        @Implementation @Override protected int requestAudioFocus(android.media.AudioFocusRequest request) {
            startAtFocus = shadowOf(RuntimeEnvironment.getApplication()).peekNextStartedService();
            return super.requestAudioFocus(request);
        }
    }
}
