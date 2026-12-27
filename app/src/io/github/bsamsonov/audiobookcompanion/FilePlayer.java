package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadsound.Mp3Part;
import io.github.bsamsonov.listenreadsound.SoundFile;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.PowerManager;
import android.util.Log;

import java.io.IOException;

/**
 * One opening of an audio file, on the main thread. The platform's Xing/Info seek is coarse. An indexed MP3 is
 * opened at a frame, and the time in the file is the time of that frame plus what the player counts from there.
 */
final class FilePlayer {
    private static final String TAG = "AudiobookCompanion";
    static final long UNKNOWN_MS = -1;

    interface Listener {
        void ready(long duration);
        /** A negative time means the file itself has ended. */
        void ended(long nextPart);
        void failed(boolean prepared);
    }

    private MediaPlayer mp;
    private boolean prepared;
    private boolean seeking;
    /** The time in the file at which the player's data starts. */
    private long baseMs;
    private long nextPart = -1;

    FilePlayer(Context app, SoundFile file, long from, Listener listener) throws IOException {
        MediaPlayer player = new MediaPlayer();
        mp = player;
        try {
            player.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK);   // the CPU stays on with the screen off
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setOnPreparedListener(p -> {
                if (mp != p) return;
                int length;
                try {
                    length = p.getDuration();
                } catch (IllegalStateException e) {
                    Log.w(TAG, "duration: " + Trace.of(e));
                    listener.failed(false);
                    return;
                }
                prepared = true;
                listener.ready(length);
            });
            player.setOnSeekCompleteListener(p -> { if (mp == p) seeking = false; });
            player.setOnCompletionListener(p -> { if (mp == p) listener.ended(nextPart); });
            player.setOnErrorListener((p, what, extra) -> {
                if (mp == p) {
                    Log.e(TAG, "MediaPlayer error " + what + "/" + extra);
                    listener.failed(prepared);
                }
                return true;
            });
            Mp3Part part = file.open(from, player);
            if (part != null) {
                baseMs = part.ms();
                nextPart = part.next();
                Log.d(TAG, "open at " + from + " ms: a frame starts at " + baseMs + " ms");
            }
            player.prepareAsync();
        } catch (IOException | RuntimeException e) {
            release();
            throw e;
        }
    }

    void release() {
        MediaPlayer player = mp;
        mp = null;
        prepared = false;
        seeking = false;
        if (player == null) return;
        try {
            player.release();
        } catch (RuntimeException e) {
            Log.w(TAG, "release: " + Trace.of(e));
        }
    }

    boolean prepared() { return prepared; }
    boolean settled() { return prepared && !seeking; }

    void start(float speed, float volume) {
        if (!prepared) return;
        try {
            mp.start();
            speed(speed);
            volume(volume);
        } catch (IllegalStateException e) {
            Log.w(TAG, "start: " + Trace.of(e));
        }
    }

    void pause(boolean onlyIfPlaying) {
        if (!prepared) return;
        try {
            if (!onlyIfPlaying || mp.isPlaying()) mp.pause();
        } catch (IllegalStateException e) {
            Log.w(TAG, "pause: " + Trace.of(e));
        }
    }

    /** On opening, a seek is needed only for the time left from the start of the data. */
    boolean seekOnOpen(long ms) { return prepared && (ms <= baseMs || seek(ms)); }

    boolean seek(long ms) {
        if (!prepared) return false;
        try {
            seeking = true;
            mp.seekTo(Math.max(0, ms - baseMs), MediaPlayer.SEEK_CLOSEST);
            return true;
        } catch (IllegalStateException e) {
            Log.w(TAG, "seek: " + Trace.of(e));
            return false;
        }
    }

    long ms() {
        if (!settled()) return UNKNOWN_MS;
        try {
            return baseMs + mp.getCurrentPosition();
        } catch (IllegalStateException e) {
            return UNKNOWN_MS;
        }
    }

    long duration() {
        if (!prepared) return 0;
        try {
            return mp.getDuration();
        } catch (IllegalStateException e) {
            return 0;
        }
    }

    /** Only while playing: on some versions a speed set to a paused player starts it. */
    void speed(float speed) {
        if (!prepared) return;
        try {
            if (mp.isPlaying()) mp.setPlaybackParams(new PlaybackParams().setSpeed(speed));
        } catch (IllegalStateException | IllegalArgumentException e) {
            Log.w(TAG, "speed: " + Trace.of(e));
        }
    }

    void volume(float volume) {
        if (!prepared) return;
        try {
            mp.setVolume(volume, volume);
        } catch (IllegalStateException e) {
            Log.w(TAG, "volume: " + Trace.of(e));
        }
    }
}
