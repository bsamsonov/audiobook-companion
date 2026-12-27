package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.SavedPlaces;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Looper;

import org.robolectric.Robolectric;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.ShadowService;
import org.robolectric.shadows.util.DataSource;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;

import java.io.FileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/** Real player and index reader, with storage and Android callbacks the test can hold. */
final class TestPlayers implements AutoCloseable {
    // MPEG-2 layer III, 64 kbit/s, 576 samples at 22050 Hz.
    static final int FRAME = 208, GAP = 130_000;

    private static TestPlayers phone;
    final TestApp app;
    final ReadAlongPlayer player;
    final List<Player> opened = new ArrayList<>();
    private final Map<Uri, Track> tracks = new ConcurrentHashMap<>();
    private final Set<Uri> refused = new HashSet<>();
    private final Map<Uri, Reading> held = new ConcurrentHashMap<>();
    private final Map<FileDescriptor, Uri> descriptors = new WeakHashMap<>();
    private ServiceController<ReadAlongService> service;
    private int startId;

    TestPlayers() throws IOException {
        app = new TestApp();
        phone = this;
        player = app.player();
        ShadowMediaPlayer.setCreateListener((made, shadow) -> {
            Player media = (Player) shadow;
            media.media = made;
            media.setSeekDelay(-1);
            opened.add(media);
        });
    }

    record Track(Uri uri, Path path, String name, int duration, int framesBeforeGap) {
        long at(long offset) {
            if (framesBeforeGap < 0) return offset / 8;
            if (framesBeforeGap > 0 && offset >= (long) framesBeforeGap * FRAME + GAP) offset -= GAP;
            return offset / FRAME * 576_000 / 22_050;
        }
    }

    record Book(String key, String title, List<Track> tracks) {
        List<String> names() { return tracks.stream().map(Track::name).toList(); }
    }

    Track plain(String file, int duration) throws IOException {
        return track(file, new byte[]{'R', 'I', 'F', 'F'}, duration, -1);
    }

    Track mp3(String file, int frames, int beforeGap) throws IOException {
        return track(file, frames(frames, beforeGap), (int) (frames * 576_000L / 22_050), beforeGap);
    }

    static byte[] frames(int frames, int beforeGap) {
        byte[] bytes = new byte[frames * FRAME + (beforeGap > 0 ? GAP : 0)];
        for (int i = 0; i < frames; i++) {
            int at = i * FRAME + (beforeGap > 0 && i >= beforeGap ? GAP : 0);
            bytes[at] = (byte) 0xff;
            bytes[at + 1] = (byte) 0xf3;
            bytes[at + 2] = (byte) 0x80;
            bytes[at + 3] = (byte) 0x44;
        }
        return bytes;
    }

    private Track track(String file, byte[] bytes, int duration, int beforeGap) throws IOException {
        Path path = app.storage.toPath().resolve(file);
        Files.createDirectories(path.getParent());
        Files.write(path, bytes);
        Track track = new Track(Uri.fromFile(path.toFile()), path, path.getFileName().toString(), duration, beforeGap);
        tracks.put(track.uri(), track);
        return track;
    }

    void refuse(Track track) { refused.add(track.uri()); }

    Book book(String title, Track... tracks) {
        return new Book(TestFolders.tree(title).toString(), title, List.of(tracks));
    }

    void load(Book book) {
        player.load(book.key(), book.title(), book.tracks().stream().map(Track::uri).toList(), book.names());
    }

    void keep(Book book, int file, long ms) { BookPlaces.save(app.settings(), book.key(), file, ms, book.names()); }

    void saved(Book book, int file, long ms) {
        assertEquals(state() + ", saved in " + book.title(), file, app.settings().getInt(book.key() + SavedPlaces.FILE, -1));
        assertEquals(state() + ", saved in " + book.title(), ms, app.settings().getLong(book.key() + SavedPlaces.MS, -1));
    }

    String state() {
        return player.title() + "/" + player.fileName() + " (" + player.file() + ") at " + player.ms()
                + " ms, playing=" + player.playing() + ", error=" + player.error() + ", media=" + opened;
    }

    Player latest() {
        assertFalse(state() + ", expected a MediaPlayer", opened.isEmpty());
        return opened.get(opened.size() - 1);
    }

    Player ready() {
        app.settle();
        Player media = latest();
        assertEquals(state() + ", expected preparation in progress", ShadowMediaPlayer.State.PREPARING, media.getState());
        media.prepared();
        if (media.getPendingSeek() >= 0) media.seeked();
        return media;
    }

    void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    void until(BooleanSupplier done) {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!done.getAsBoolean()) {
            idle();
            if (System.nanoTime() >= limit) fail(state() + ", waiting for the MediaPlayer to open");
            LockSupport.parkNanos(200_000);
        }
    }

    Reading hold(Track track) {
        Reading read = new Reading(track.uri());
        assertNull("one hold per file: " + track, held.putIfAbsent(track.uri(), read));
        return read;
    }

    final class Reading {
        private final Uri uri;
        private final CountDownLatch waiting = new CountDownLatch(1), go = new CountDownLatch(1);

        Reading(Uri uri) { this.uri = uri; }

        void waiting() { await(waiting, "index worker opens " + uri); }

        void release() {
            held.remove(uri, this);
            go.countDown();
        }

        private void await(CountDownLatch latch, String what) {
            try {
                assertTrue(what, latch.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(what, e);
            }
        }
    }

    Intent nextStart() {
        Intent intent = shadowOf((Application) app.context).getNextStartedService();
        assertNotNull(state() + ", expected a service start", intent);
        return intent;
    }

    ReadAlongService deliver(Intent intent) {
        if (service == null) service = Robolectric.buildService(ReadAlongService.class, intent).create();
        service.get().onStartCommand(intent, 0, ++startId);
        idle();
        return service.get();
    }

    ShadowService service() { return shadowOf(service.get()); }

    Notification notification() {
        Notification shown = shadowOf(app.context.getSystemService(NotificationManager.class))
                .getNotification(service().getLastForegroundNotificationId());
        assertNotNull(state() + ", expected a notification", shown);
        return shown;
    }

    @Override public void close() {
        for (Reading read : held.values()) read.release();
        if (service != null) service.destroy();
        player.unload();
        app.settle();
        ShadowMediaPlayer.setCreateListener(null);
        phone = null;
    }

    @Implements(ContentResolver.class)
    public static class Storage extends ShadowContentResolver {
        @RealObject private ContentResolver resolver;

        @Implementation protected AssetFileDescriptor openAssetFileDescriptor(Uri uri, String mode) throws FileNotFoundException {
            TestPlayers test = phone;
            boolean main = Looper.myLooper() == Looper.getMainLooper();
            Reading read = test == null || main ? null : test.held.get(uri);
            if (read != null) {
                read.waiting.countDown();
                read.await(read.go, "test releases the index of " + uri);
            }
            AssetFileDescriptor file = reflector(OpenFile.class, resolver).openAssetFileDescriptor(uri, mode);
            if (test != null && main && file != null) test.descriptors.put(file.getFileDescriptor(), uri);
            return file;
        }
    }

    @ForType(ContentResolver.class)
    interface OpenFile {
        @Direct AssetFileDescriptor openAssetFileDescriptor(Uri uri, String mode) throws FileNotFoundException;
    }

    @Implements(MediaPlayer.class)
    public static class Player extends ShadowMediaPlayer {
        private MediaPlayer media;
        private PlaybackParams params = new PlaybackParams().setSpeed(1f);
        private Uri uri;
        private long offset, fromMs;
        private boolean whole;
        int starts;

        @Implementation @Override protected void setDataSource(Context context, Uri uri) throws IOException {
            source(uri, 0, -1, true);
        }

        @Implementation @Override protected void setDataSource(FileDescriptor fd, long offset, long length) throws IOException {
            Uri uri = phone.descriptors.get(fd);
            assertNotNull("storage URI for file descriptor at byte " + offset, uri);
            source(uri, offset, length, false);
        }

        private void source(Uri uri, long offset, long length, boolean whole) throws IOException {
            this.uri = uri;
            this.offset = offset;
            this.whole = whole;
            Track track = phone.tracks.get(uri);
            fromMs = track == null ? offset / 8 : track.at(offset);
            int duration = track == null ? 280_000 : Math.max(1, track.duration() - (int) fromMs);
            if (track != null && track.framesBeforeGap() > 0 && offset < (long) track.framesBeforeGap() * FRAME)
                duration = (int) ((track.framesBeforeGap() * (long) FRAME - offset) / FRAME * 576_000 / 22_050);
            if (phone.refused.contains(uri)) throw new FileNotFoundException(uri.toString());
            String source = uri + " at byte " + offset + " for " + length;
            DataSource data = DataSource.toDataSource(source);
            addMediaInfo(data, new MediaInfo(duration, -1));
            super.setDataSource(data);
        }

        @Implementation @Override protected void start() {
            starts++;
            super.start();
        }

        @Implementation protected PlaybackParams getPlaybackParams() { return params; }
        @Implementation protected void setPlaybackParams(PlaybackParams params) { this.params = params; }

        void prepared() { invokePreparedListener(); }
        void seeked() { invokeSeekCompleteListener(); }
        void error() { invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_IO); }
        void end() {
            doStop();
            setCurrentPosition(getDurationRaw());
            invokeCompletionListener();
        }

        Uri file() { return uri; }
        long fromMs() { return fromMs; }
        long offset() { return offset; }
        boolean whole() { return whole; }
        boolean playing() { return isReallyPlaying(); }
        float speed() { return media.getPlaybackParams().getSpeed(); }

        @Override public String toString() {
            return uri + " from " + fromMs + " ms (" + getState() + ", " + getCurrentPositionRaw() + " ms)";
        }
    }
}
