package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.PlayerPlace;
import io.github.bsamsonov.listenreadfolder.Relative;
import io.github.bsamsonov.listenreadfolder.SavedPlaces;
import io.github.bsamsonov.listenreadsound.FilePlayer;
import io.github.bsamsonov.listenreadsound.SoundFile;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The audio files of one book played one after another by the platform MediaPlayer. One for the process, main thread only:
 * the screen asks it directly, the {@link ReadAlongService} only shows it in the notification and on the lock screen.
 * The place (file, ms) of every book is kept in the preferences.
 */
final class ReadAlongPlayer implements VoiceSearch.Voice, MapMaker.Voice, PlaceKeeper.Voice, SoundVoice.Player {
    private static final String TAG = "AudiobookCompanion";
    static final String PREFS = SavedPlaces.PREFS;
    private static final long SAVE_MS = 5000;
    /** How far the headset's next and previous buttons jump when the screen with the sentences is gone. */
    static final long JUMP_MS = 15_000;
    /** The CPU is kept on at most this long while a file is being opened. */
    private static final long OPENING_AWAKE_MS = 60_000;

    /** The screen knows the sentences; the buttons of a headset skip by them. */
    interface Skipper { void skip(int direction); }

    private static ReadAlongPlayer instance;

    static ReadAlongPlayer get(Context c) {
        if (instance == null) instance = new ReadAlongPlayer(c.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final AudioManager audio;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private Skipper skipper;

    private String key;
    private String title = "";
    private List<Uri> uris = List.of();
    private List<String> names = List.of();
    private FilePlayer player;
    private final FileOpening opening;
    /** The file in the player (or being prepared), the place in it and the jumps on their way. */
    private final PlayerPlace place = new PlayerPlace();
    private final PlayWish wish = new PlayWish();
    private float speed;
    private String error = "";
    private AudioFocusRequest focus;
    /** From one file to the next, and to a place jumped to: a MediaPlayer keeps the CPU on only while it plays. */
    private final PowerManager.WakeLock awake;
    private final Runnable saver = new Runnable() {
        @Override public void run() {
            save();
            if (playing()) main.postDelayed(this, SAVE_MS);
        }
    };

    private ReadAlongPlayer(Context app) {
        this.app = app;
        opening = new FileOpening(app, main);
        audio = app.getSystemService(AudioManager.class);
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        speed = prefs.getFloat("speed", 1f);
        awake = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudiobookCompanion:opening");
        // While the voice is stopped the system does not send ACTION_AUDIO_BECOMING_NOISY; the playing voice is stopped by that one
        audio.registerAudioDeviceCallback(new AudioDeviceCallback() {
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                for (AudioDeviceInfo d : removed) if (d.isSink() && Headphones.is(d.getType())) wish.headphonesUnplugged();
            }
        }, main);
        awake.setReferenceCounted(false);
    }

    // ---------------------------------------------------------------- the book

    /** Does nothing if this book is already there. The place comes from the preferences. */
    void load(String key, String title, List<Uri> uris, List<String> names) {
        if (key.equals(this.key) && uris.equals(this.uris) && names.equals(this.names)) {
            this.title = title;
            changed();
            return;
        }
        stop();
        this.key = key;
        this.title = title;
        this.uris = List.copyOf(uris);
        this.names = List.copyOf(names);
        error = "";
        place.open(BookPlaces.read(prefs, key, this.names), this.uris.size());
        prepare();
        changed();
    }

    /** No book at all: the notification and the session must not show the previous one. */
    void unload() {
        stop();
        key = null;
        title = "";
        uris = List.of();
        names = List.of();
        place.close();
        error = "";
        changed();
    }

    @Override public boolean loaded() { return key != null && !uris.isEmpty(); }
    @Override public String key() { return key; }
    String title() { return title; }
    String fileName() { return file() < names.size() ? names.get(file()) : ""; }
    @Override public String error() { return error; }
    int files() { return uris.size(); }

    // ---------------------------------------------------------------- state

    @Override public boolean playing() { return wish.playing(); }
    @Override public boolean wanted() { return wish.wanted(); }
    boolean ended() { return place.ended(duration()); }
    /** The place is beyond the end of a file not all there; {@link #ms} may tell that end. */
    boolean unreached() { return place.unreached(settled() ? ms() : PlayerPlace.ON_THE_WAY); }
    /** See {@link PlayerPlace#moves}. */
    @Override public int moves() { return place.moves(); }
    /** Counts the pauses asked for from outside the screen and the headphones unplugged, also when the voice was stopped already. */
    @Override public int pauses() { return wish.pauses(); }
    /** See {@link PlayerPlace#jumps}. */
    @Override public int jumps() { return place.jumps(); }
    /** The player stands at its place; false while it is on the way there and {@link #ms} tells the place asked for. */
    boolean settled() { return player != null && player.settled(); }
    boolean refused() { return wish.refused(); }
    @Override public int file() { return place.file(); }

    @Override public long ms() {
        long now = player == null ? FilePlayer.UNKNOWN_MS : player.ms();
        return now == FilePlayer.UNKNOWN_MS ? place.ms() : now;
    }

    /** 0 until the file is known: from the frame index, else from the prepared player. */
    long duration() {
        SoundFile known = opening.indexed(currentUri());
        if (known != null) return known.durationMs();
        return player == null ? 0 : player.duration();
    }

    private Uri currentUri() { return file() < uris.size() ? uris.get(file()) : null; }

    @Override public float speed() { return speed; }

    @Override public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }
    void setSkipper(Skipper s) { skipper = s; }

    private void changed() { for (Listener l : new ArrayList<>(listeners)) l.changed(); }

    // ---------------------------------------------------------------- commands

    @Override public void play() {
        if (!loaded()) return;
        // The service first: from Android 15 on a background app is not given the focus without one
        try {
            app.startForegroundService(new Intent(app, ReadAlongService.class).setData(Uri.parse(key)));
            wish.focusRequestResult(requestFocus());
        } catch (IllegalStateException e) {
            wish.focusRequestResult(false);
            Log.w(TAG, "cannot start playback: " + Trace.of(e));
        }
        if (refused()) {
            changed();   // the service lets go of the foreground
            return;
        }
        error = "";
        if (place.play(duration())) {
            release();
        } else if (unreached()) {   // more of the file may have been copied since
            release();
            opening.forget();
        }
        wish.play();
        if (player == null) prepare();
        else if (player.prepared()) start();
        else stayAwake();
        main.removeCallbacks(saver);
        main.postDelayed(saver, SAVE_MS);
        changed();
    }

    @Override public void pause() { if (wish.pause()) pausePlayback(); }

    private void pausePlayback() {
        if (player != null) player.pause(true);
        abandonFocus();
        main.removeCallbacks(saver);
        save();
        changed();
    }

    /** By a headset, or headphones unplugged while the voice plays; see {@link #pauses}. */
    void pauseFromOutside() { if (wish.pauseFromOutside()) pausePlayback(); }

    void toggle() {
        if (wanted()) pause();
        else play();
    }

    void seek(int f, long ms) { seek(f, ms, false); }

    /** To a place that is already the saved one: it stays also if its file cannot be opened now. */
    @Override public void moveTo(int f, long ms) { seek(f, ms, true); }

    private void seek(int f, long ms, boolean saved) {
        if (!loaded() || f < 0 || f >= uris.size()) return;
        ms = Math.max(0, ms);
        boolean here = f == file();
        place.seek(f, ms, ms(), saved);
        if (here && opening.indexed(currentUri()) == null && player != null && player.prepared()) {
            player.seek(place.start(duration()));
        } else {
            // With an index also in the same file: the player starts over from the frame before the time, no seek of the platform to be off
            prepare();
        }
        save();
        changed();
    }

    /** Opens the file of {@code r} and goes to the place when its length is known. */
    private void seekRelative(Relative r) {
        place.seek(r, ms());
        prepare();
        changed();   // not saved: the place is not known yet
    }

    /**
     * Within the book: over the end of a file into the next, before the start into the end of the previous one; the rest of the jump
     * goes along, over short files too. Jumps made before the file is ready add up.
     */
    void seekBy(long delta) {
        if (!loaded()) return;
        Relative pending = place.pending();
        Log.d(TAG, "seekBy " + delta + " file=" + file() + " ms=" + ms() + (pending == null ? "" : " waiting, "
                + (pending.fromEnd ? "before the end of file " : "after the start of file ") + pending.file + ": " + pending.offset));
        if (place.add(delta)) return;
        Relative r = place.skip(ms(), duration(), delta, unreached());
        if (r == null) return;
        if (r.isDone()) seek(r.file, r.ms());
        else seekRelative(r);   // another file, or this one while its length is not known
    }

    /** The headset's next and previous. */
    void skip(int direction) {
        if (skipper != null) skipper.skip(direction);
        else seekBy(direction * JUMP_MS);
    }

    /** Kept for the next time. */
    @Override public void setSpeed(float s) {
        previewSpeed(s);
        prefs.edit().putFloat("speed", s).apply();
    }

    /** Heard now, but not kept: a speed that is only being tried must not survive the end of the process. */
    @Override public void previewSpeed(float s) {
        speed = s;
        if (player != null) player.speed(s);
        changed();
    }

    @Override public void save() {
        BookPlaces.Place kept = loaded() ? place.toSave(ms()) : null;
        if (kept != null) BookPlaces.save(prefs, key, kept.file(), kept.ms(), names);
    }

    /** Release the files; the place is kept. */
    void stop() {
        if (key != null) {
            place.at(ms());   // the player is gone below: a second save must not write an older place
            save();
        }
        wish.stop();
        main.removeCallbacks(saver);
        release();
        abandonFocus();
    }

    // ---------------------------------------------------------------- the platform player

    private void release() {
        opening.cancel();
        releasePlayer();
    }

    private void releasePlayer() {
        if (player != null) player.release();
        player = null;
    }

    /** Opens the current file at its place; it starts when ready if the owner wants it. */
    private void prepare() {
        stayAwake();
        if (!loaded()) {
            release();
            return;
        }
        releasePlayer();
        opening.request(key, currentUri(), this::open);
    }

    /** With the current file known: the player on it at its place. */
    private void open(SoundFile file) {
        if (file.indexed() && !place.resolve(file.durationMs())) {   // the length is known: no need to wait for the player
            prepare();
            return;
        }
        try {
            long from = file.indexed() ? place.start(file.durationMs()) : 0;   // a file without an index is seeked when it is prepared
            player = new FilePlayer(app, file, from, new FilePlayer.Listener() {
                @Override public void ready(long duration) { fileReady(duration); }
                @Override public void ended(long nextPart) { fileEnded(nextPart); }
                @Override public void failed(boolean prepared) { fileError(prepared); }
            });
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "open: " + Trace.of(e));
            if (file.indexed()) retryWhole();
            else fail(app.getString(R.string.file_not_opened, fileName()));
            return;
        }
        changed();
    }

    private void fileReady(long length) {
        // A file without an index: its length is known only now. So is the end of the book for a Play that came before
        if (!place.resolve(length) || wanted() && place.startOver(duration())) {
            prepare();
            return;
        }
        if (!player.seekOnOpen(place.start(duration()))) {
            fail(app.getString(R.string.file_not_played, fileName()));
            return;
        }
        if (place.opened()) save();
        if (playing()) start();
        else letSleep();
        changed();
    }

    private void fileEnded(long nextPart) {
        if (nextPart >= 0) {   // only garbage in the file: the voice goes on after it
            Log.d(TAG, "the sound goes on at " + nextPart + " ms");
            place.at(nextPart);
            prepare();
        } else if (unreached()) {
            fail(app.getString(R.string.file_ends_early, fileName()));
            return;
        } else if (place.finished(duration())) {
            prepare();
        } else {
            wish.voiceEnded();
            release();
            abandonFocus();
            main.removeCallbacks(saver);
            save();
        }
        changed();
    }

    private void fileError(boolean prepared) {
        if (!prepared && opening.indexed(currentUri()) != null) {
            retryWhole();
            return;
        }
        if (settled()) place.at(ms());
        fail(app.getString(R.string.file_not_played, fileName()));
    }

    /** The file does not open from the middle: once more as it is. */
    private void retryWhole() {
        Log.w(TAG, "playing without the frame index");
        opening.whole();
        prepare();
    }

    /** The file cannot be played: stopped, with the jump that was waiting for it (it would never be settled). */
    private void fail(String message) {
        error = message;
        place.failed();
        opening.forget();   // a retry reads the file again (the failure may have been for a moment)
        wish.voiceEnded();
        release();
        abandonFocus();
        main.removeCallbacks(saver);
        save();   // the place gone back to: the jump may have kept an older one from being saved
        changed();
    }

    private void start() {
        player.start(speed, wish.volume());
        letSleep();   // the player itself keeps the CPU on now
    }

    private void stayAwake() {
        if (loaded() && playing()) awake.acquire(OPENING_AWAKE_MS);
    }

    private void letSleep() {
        if (awake.isHeld()) awake.release();
    }

    // ---------------------------------------------------------------- audio focus

    private boolean requestFocus() {
        if (focus == null) {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setOnAudioFocusChangeListener(this::onFocus, main).build();
        }
        return audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    /** Nothing is going to play. */
    private void abandonFocus() {
        letSleep();
        wish.focusAbandoned();
        if (focus != null) audio.abandonAudioFocusRequest(focus);
    }

    private void onFocus(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_GAIN:
                boolean resume = wish.focusGained();
                if (player != null) player.volume(wish.volume());
                if (resume) {
                    if (player != null && player.prepared()) start();
                    else stayAwake();
                    main.removeCallbacks(saver);
                    main.postDelayed(saver, SAVE_MS);
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                wish.askedToBeQuiet();
                if (player != null) player.volume(wish.volume());
                return;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (wish.focusLostTransiently()) {
                    if (player != null) player.pause(false);
                    save();
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS:
                pause();
                return;
            default:
                return;
        }
        changed();
    }
}
