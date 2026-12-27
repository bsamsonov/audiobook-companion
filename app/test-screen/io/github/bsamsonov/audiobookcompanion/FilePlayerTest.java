package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadsound.FilePlayer;
import io.github.bsamsonov.listenreadsound.SoundFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.media.MediaPlayer;
import android.media.PlaybackParams;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FilePlayerTest.Platform.class, TestPlayers.Storage.class})
public class FilePlayerTest {
    private TestPlayers phone;
    private FilePlayer file;
    private final List<String> answers = new ArrayList<>();

    @Before public void setUp() throws IOException { phone = new TestPlayers(); }

    @After public void close() {
        if (file != null) file.release();
        if (phone != null) phone.close();
    }

    private Platform open(TestPlayers.Track track, long from) throws IOException {
        SoundFile sound = SoundFile.read(phone.app.context, track.uri(), false);
        file = new FilePlayer(phone.app.context, sound, from, new FilePlayer.Listener() {
            @Override public void ready(long duration) { answers.add("ready " + duration); }
            @Override public void ended(long nextPart) { answers.add("ended " + nextPart); }
            @Override public void failed(boolean prepared) { answers.add("failed " + prepared); }
        });
        return (Platform) phone.latest();
    }

    @Test public void timeIncludesTheStartOfTheData() throws IOException {
        Platform media = open(phone.mp3("voice.mp3", 800, 0), 8_000);
        assertEquals(FilePlayer.UNKNOWN_MS, file.ms());
        media.prepared();
        assertTrue(media.fromMs() > 0);
        media.setCurrentPosition(1_200);
        assertEquals(media.fromMs() + 1_200, file.ms());
        assertTrue(file.seek(media.fromMs() + 2_500));
        assertEquals(2_500, media.getPendingSeek());
    }

    @Test public void seekingHidesTheOldTimeUntilTheAnswer() throws IOException {
        Platform media = open(phone.plain("voice.wav", 60_000), 0);
        media.prepared();
        media.setCurrentPosition(1_200);
        assertTrue(file.seek(2_500));
        assertFalse(file.settled());
        assertEquals(FilePlayer.UNKNOWN_MS, file.ms());
        media.seeked();
        assertTrue(file.settled());
        assertEquals(2_500, file.ms());
    }

    @Test public void releaseSilencesLatePlatformAnswers() throws IOException {
        Platform media = open(phone.plain("voice.wav", 60_000), 0);
        file.release();
        media.prepared();
        media.seeked();
        media.error();
        media.end();
        assertEquals(List.of(), answers);
        assertFalse(file.settled());
        assertEquals(FilePlayer.UNKNOWN_MS, file.ms());
    }

    @Test public void speedDoesNotStartAPausedFile() throws IOException {
        Platform media = open(phone.plain("voice.wav", 60_000), 0);
        media.prepared();
        file.start(1.25f, 0.25f);
        assertTrue(media.playing());
        assertEquals(1.25f, media.speed(), 0f);
        assertEquals(0.25f, media.getLeftVolume(), 0f);
        assertEquals(0.25f, media.getRightVolume(), 0f);
        file.pause(true);
        file.speed(1.5f);
        assertFalse(media.playing());
        assertEquals(1, media.starts);
    }

    @Test public void platformRefusalsStayInsideTheFilePlayer() throws IOException {
        Platform media = open(phone.plain("voice.wav", 60_000), 0);
        media.prepared();
        file.start(1f, 1f);
        media.rejectSpeed = true;
        file.speed(1.5f);
        assertEquals(1f, media.speed(), 0f);

        media.setInvalidStateBehavior(Platform.InvalidStateBehavior.EMULATE);
        media.setState(Platform.State.END);
        assertEquals(FilePlayer.UNKNOWN_MS, file.ms());
        assertEquals(0, file.duration());
        file.start(1f, 1f);
        file.pause(true);
        file.pause(false);
        file.speed(1.5f);
        file.volume(0.25f);
        assertFalse(file.seek(2_500));
        assertEquals(FilePlayer.UNKNOWN_MS, file.ms());

        media.rejectRelease = true;
        file.release();
        file.start(1f, 1f);
        file.pause(false);
        file.speed(1.5f);
        file.volume(0.25f);
        assertFalse(file.seek(2_500));
        assertEquals(FilePlayer.UNKNOWN_MS, file.ms());
        assertEquals(0, file.duration());
        assertFalse(file.seekOnOpen(0));
        file.release();
        assertEquals(List.of("ready 60000"), answers);
    }

    @Test public void aRefusedDurationDuringPreparationIsAnError() throws IOException {
        Platform media = open(phone.plain("voice.wav", 60_000), 0);
        media.rejectDuration = true;
        media.prepared();
        assertEquals(List.of("failed false"), answers);
        assertFalse(file.settled());
    }

    @Implements(MediaPlayer.class)
    public static class Platform extends TestPlayers.Player {
        boolean rejectSpeed, rejectRelease, rejectDuration;

        @Implementation @Override protected void setPlaybackParams(PlaybackParams params) {
            if (rejectSpeed) throw new IllegalArgumentException("speed refused");
            super.setPlaybackParams(params);
            if (getState() == State.PAUSED && params.getSpeed() != 0f) start();
        }

        @Implementation @Override protected void _release() {
            super._release();
            if (rejectRelease) throw new IllegalStateException("release refused");
        }

        @Implementation @Override protected int getDuration() {
            if (rejectDuration) throw new IllegalStateException("duration refused");
            return super.getDuration();
        }
    }
}
