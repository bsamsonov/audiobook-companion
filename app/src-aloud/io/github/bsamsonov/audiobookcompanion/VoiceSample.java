package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;

/** A phrase of a voice, played from the network. A book that sounds waits for its end. Main thread only. */
final class VoiceSample {
    private static final AudioAttributes SPEECH = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();

    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private final Runnable changed;
    private MediaPlayer player;
    private String playing, failed;

    VoiceSample(Context c, Runnable changed) {
        audio = c.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(SPEECH)
                .setOnAudioFocusChangeListener(change -> { if (change < 0) stop(); }, new Handler(Looper.getMainLooper())).build();
        this.changed = changed;
    }

    /** From the tap on, also while it is loaded. */
    boolean playing(String address) { return address.equals(playing); }
    /** Whether the last one asked for did not sound. */
    boolean failed(String address) { return address.equals(failed); }

    void play(String address) {
        silence();   // the focus stays: between two samples a book must not begin to sound
        failed = null;
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            fail(address);
            return;
        }
        playing = address;
        player = new MediaPlayer();
        player.setAudioAttributes(SPEECH);
        player.setOnPreparedListener(p -> { if (p == player) p.start(); });
        player.setOnCompletionListener(p -> { if (p == player) stop(); });
        player.setOnErrorListener((p, what, extra) -> {
            if (p == player) fail(address);
            return true;
        });
        try {
            player.setDataSource(address);
            player.prepareAsync();
            changed.run();
        } catch (IOException | RuntimeException e) {
            Log.w("AudiobookCompanion", "sample of the voice: " + Trace.of(e));
            fail(address);
        }
    }

    void stop() {
        if (player == null) return;
        release();
        changed.run();
    }

    private void fail(String address) {
        release();
        failed = address;
        changed.run();
    }

    private void release() {
        silence();
        audio.abandonAudioFocusRequest(focus);
    }

    private void silence() {
        playing = null;
        if (player == null) return;
        player.release();
        player = null;
    }
}
