package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * The audio files of one book played one after another by the platform MediaPlayer. One for the process, main thread only:
 * the screen asks it directly, the {@link ReadAlongService} only shows it in the notification and on the lock screen.
 * The place (file, ms) of every book is kept in the preferences.
 *
 * <p>An MP3 is not seeked by the platform: Android finds the byte of a time in the table of contents of the Xing/Info frame in
 * 1/256 steps of the file and then believes it stands exactly at the requested time, which is off by seconds. Instead the
 * player is given the file from the frame at or before the time, found with a {@link Mp3Index}, and the position shown is the
 * time of that frame plus what the player counts from there.
 */
final class ReadAlongPlayer {
    private static final String TAG = "AudiobookCompanion";
    static final String PREFS = "readalong";
    private static final long SAVE_MS = 5000;
    /** How far the headset's next and previous buttons jump when the screen with the sentences is gone. */
    static final long JUMP_MS = 15_000;
    /** The CPU is kept on at most this long while a file is being opened. */
    private static final long OPENING_AWAKE_MS = 60_000;

    interface Listener { void changed(); }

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
    private MediaPlayer mp;
    private boolean prepared;
    /** The frame index of the file {@link #indexUri}, null if that is not an MP3 or could not be read. */
    private Uri indexUri;
    private Mp3Index indexed;
    /** The sound of the same file if there is a cover or something else beside it, else null: see {@link OggAudio}. */
    private OggAudio oggAudio;
    /** The time of the byte the player's data source starts at (0 for a file played as it is). */
    private long baseMs;
    /** The time of the file at which the player is to be opened again when its data source ends (see {@link Mp3Part}); -1: the file ends with it. */
    private long nextPart = -1;
    /** Changes with every opening and release, so that the answer of an index being built for an older one is dropped. */
    private int openGen;
    /** The file whose index is being built or read for the opening in progress; its answer opens the file at the place of that moment. */
    private Uri indexingUri;
    /** The next index is to be built from the file, not taken from the cache. */
    private boolean indexAnew;
    private final KeyedSerial worker = new KeyedSerial("mp3-index");
    /** The file in the player (or being prepared), the place in it and the jumps on their way. */
    private final PlayerPlace place = new PlayerPlace();
    /** What the owner wants; the player may be unable to do it yet (preparing) or for a while (a call). */
    private boolean wantPlay;
    private int pauses;
    /** The last Play did not get the audio focus. */
    private boolean refused;
    /** Paused by another app for a moment: goes on by itself when it ends. */
    private boolean lostTransient;
    private boolean ducked;
    /** A seek is under way: the player still tells the old place. */
    private boolean seeking;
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
        audio = app.getSystemService(AudioManager.class);
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        speed = prefs.getFloat("speed", 1f);
        awake = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudiobookCompanion:opening");
        // While the voice is stopped the system does not send ACTION_AUDIO_BECOMING_NOISY; the playing voice is stopped by that one
        audio.registerAudioDeviceCallback(new AudioDeviceCallback() {
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                for (AudioDeviceInfo d : removed) if (d.isSink() && Headphones.is(d.getType())) pauses++;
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

    boolean loaded() { return key != null && !uris.isEmpty(); }
    String key() { return key; }
    String title() { return title; }
    String fileName() { return file() < names.size() ? names.get(file()) : ""; }
    String error() { return error; }
    int files() { return uris.size(); }

    // ---------------------------------------------------------------- state

    boolean playing() { return wantPlay && !lostTransient; }
    boolean wanted() { return wantPlay; }
    boolean ended() { return place.ended(duration()); }
    /** The place is beyond the end of a file not all there; {@link #ms} may tell that end. */
    boolean unreached() { return place.unreached(settled() ? ms() : PlayerPlace.ON_THE_WAY); }
    /** See {@link PlayerPlace#moves}. */
    int moves() { return place.moves(); }
    /** Counts the pauses asked for from outside the screen and the headphones unplugged, also when the voice was stopped already. */
    int pauses() { return pauses; }
    /** See {@link PlayerPlace#jumps}. */
    int jumps() { return place.jumps(); }
    /** The player stands at its place; false while it is on the way there and {@link #ms} tells the place asked for. */
    boolean settled() { return mp != null && prepared && !seeking; }
    boolean refused() { return refused; }
    int file() { return place.file(); }

    long ms() {
        if (mp != null && prepared && !seeking) {
            try {
                return baseMs + mp.getCurrentPosition();
            } catch (IllegalStateException e) {
                return place.ms();
            }
        }
        return place.ms();
    }

    /** 0 until the file is known: from the frame index, else from the prepared player. */
    long duration() {
        Mp3Index ix = index();
        if (ix != null) return ix.durationMs();
        if (mp == null || !prepared) return 0;
        try {
            return mp.getDuration();
        } catch (IllegalStateException e) {
            return 0;
        }
    }

    float speed() { return speed; }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }
    void setSkipper(Skipper s) { skipper = s; }

    private void changed() { for (Listener l : new ArrayList<>(listeners)) l.changed(); }

    // ---------------------------------------------------------------- commands

    void play() {
        if (!loaded()) return;
        // The service first: from Android 15 on a background app is not given the focus without one
        try {
            app.startForegroundService(new Intent(app, ReadAlongService.class).setData(Uri.parse(key)));
            refused = !requestFocus();
        } catch (IllegalStateException e) {
            refused = true;
            Log.w(TAG, "cannot start playback: " + Trace.of(e));
        }
        if (refused) {
            changed();   // the service lets go of the foreground
            return;
        }
        error = "";
        if (place.play(duration())) {
            release();
        } else if (unreached()) {   // more of the file may have been copied since
            release();
            forgetIndex();
        }
        wantPlay = true;
        lostTransient = false;
        if (mp == null) prepare();
        else if (prepared) start();
        else stayAwake();
        main.removeCallbacks(saver);
        main.postDelayed(saver, SAVE_MS);
        changed();
    }

    void pause() {
        if (!wantPlay && !lostTransient) return;
        wantPlay = false;
        lostTransient = false;
        if (mp != null && prepared) {
            try {
                if (mp.isPlaying()) mp.pause();
            } catch (IllegalStateException e) {
                Log.w(TAG, "pause: " + Trace.of(e));
            }
        }
        abandonFocus();
        main.removeCallbacks(saver);
        save();
        changed();
    }

    /** By a headset, or headphones unplugged while the voice plays; see {@link #pauses}. */
    void pauseFromOutside() {
        pauses++;
        pause();
    }

    void toggle() {
        if (wantPlay) pause();
        else play();
    }

    void seek(int f, long ms) { seek(f, ms, false); }

    /** To a place that is already the saved one: it stays also if its file cannot be opened now. */
    void moveTo(int f, long ms) { seek(f, ms, true); }

    private void seek(int f, long ms, boolean saved) {
        if (!loaded() || f < 0 || f >= uris.size()) return;
        ms = Math.max(0, ms);
        boolean here = f == file();
        place.seek(f, ms, ms(), saved);
        if (here && index() == null && mp != null && prepared) {
            try {
                seeking = true;
                mp.seekTo(place.start(duration()), MediaPlayer.SEEK_CLOSEST);
            } catch (IllegalStateException e) {
                Log.w(TAG, "seek: " + Trace.of(e));
            }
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
    void setSpeed(float s) {
        previewSpeed(s);
        prefs.edit().putFloat("speed", s).apply();
    }

    /** Heard now, but not kept: a speed that is only being tried must not survive the end of the process. */
    void previewSpeed(float s) {
        speed = s;
        applySpeed();
        changed();
    }

    void save() {
        BookPlaces.Place kept = loaded() ? place.toSave(ms()) : null;
        if (kept != null) BookPlaces.save(prefs, key, kept.file(), kept.ms(), names);
    }

    /** Release the files; the place is kept. */
    void stop() {
        if (key != null) {
            place.at(ms());   // the player is gone below: a second save must not write an older place
            save();
        }
        wantPlay = false;
        lostTransient = false;
        main.removeCallbacks(saver);
        release();
        abandonFocus();
    }

    // ---------------------------------------------------------------- the platform player

    private void release() {
        openGen++;
        indexingUri = null;
        baseMs = 0;
        nextPart = -1;
        if (mp != null) {
            try {
                mp.release();
            } catch (RuntimeException e) {
                Log.w(TAG, "release: " + Trace.of(e));
            }
        }
        mp = null;
        prepared = false;
        seeking = false;
    }

    /** The frame index of the current file, if there is one. */
    private Mp3Index index() {
        return indexed != null && file() < uris.size() && uris.get(file()).equals(indexUri) ? indexed : null;
    }

    /** Also the one kept on the disk: a file still being copied may have its whole size from the start. */
    private void forgetIndex() {
        indexAnew = true;
        indexUri = null;
        indexed = null;
        oggAudio = null;
    }

    /** Opens the current file at its place; it starts when ready if the owner wants it. */
    private void prepare() {
        stayAwake();
        // The index of this very file is on its way: starting over would only read it twice; it opens at the place of its arrival
        if (mp == null && loaded() && uris.get(file()).equals(indexingUri)) return;
        release();
        if (!loaded()) return;
        Uri uri = uris.get(file());
        if (uri.equals(indexUri) && oggAudio == null) {   // the pieces of an Ogg are looked up anew: more of it may have been copied
            open();
            return;
        }
        int gen = openGen;
        indexingUri = uri;
        boolean anew = indexAnew;
        indexAnew = false;
        worker.execute(String.valueOf(key), () -> {
            Mp3Index ix = null;
            try {
                ix = loadIndex(uri, anew);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "index: " + Trace.of(e));
            }
            Mp3Index result = ix;
            OggAudio ogg = ix == null ? OggSound.find(app, uri) : null;
            main.post(() -> {
                if (gen != openGen) return;
                indexingUri = null;
                indexUri = uri;
                indexed = result;
                oggAudio = ogg;
                open();
            });
        });
    }

    /** The index from the cache or built; null if it is not an MP3. Not on the main thread. */
    Mp3Index loadIndex(Uri uri) throws IOException { return loadIndex(uri, false); }

    private Mp3Index loadIndex(Uri uri, boolean anew) throws IOException {
        try (AssetFileDescriptor afd = app.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (afd == null) return null;
            FileChannel ch = new FileInputStream(afd.getFileDescriptor()).getChannel();   // closed with the descriptor
            long start = afd.getStartOffset();
            long declared = afd.getDeclaredLength();   // less than the rest of the file if the provider hands out a part of it
            long size = declared >= 0 ? Math.min(declared, ch.size() - start) : ch.size() - start;
            File dir = new File(app.getCacheDir(), "mp3index");
            File cached = new File(dir, hash(uri.toString()) + "-" + size + ".idx");
            if (!anew && cached.isFile()) {
                try (FileInputStream in = new FileInputStream(cached)) {
                    Mp3Index ix = Mp3Index.read(in);
                    if (ix != null && ix.audioEnd() <= size) return ix;
                } catch (IOException e) {
                    Log.w(TAG, "index cache: " + Trace.of(e));
                }
            }
            long t0 = System.currentTimeMillis();
            Mp3Index ix = Mp3Index.build(ch, start, size);
            Log.d(TAG, "index: " + (ix == null ? "not an MP3" : ix.frames() + " frames") + " in "
                    + (System.currentTimeMillis() - t0) + " ms");
            if (ix != null && (dir.isDirectory() || dir.mkdirs())) {
                File tmp = new File(dir, cached.getName() + "." + Thread.currentThread().getId() + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    ix.write(out);
                }
                if (!tmp.renameTo(cached)) tmp.delete();
            }
            return ix;
        }
    }

    static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** With the index of the file known (or known to be missing): the player on the file at its place. */
    private void open() {
        Mp3Index ix = index();
        if (ix != null && !place.resolve(ix.durationMs())) {   // the length is known: no need to wait for the player
            prepare();
            return;
        }
        MediaPlayer player = new MediaPlayer();
        mp = player;
        player.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK);   // the CPU stays on with the screen off
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        player.setOnPreparedListener(p -> {
            if (mp != p) return;
            prepared = true;
            // A file without an index: its length is known only now. So is the end of the book for a Play that came before
            if (!place.resolve(p.getDuration()) || wantPlay && place.startOver(duration())) {
                prepare();
                return;
            }
            boolean jumped = place.opened();
            long rest = place.start(duration()) - baseMs;   // with an index: a frame or a few
            if (rest > 0) {
                seeking = true;
                p.seekTo(rest, MediaPlayer.SEEK_CLOSEST);
            }
            if (jumped) save();
            if (playing()) start();
            else letSleep();
            changed();
        });
        player.setOnSeekCompleteListener(p -> { if (mp == p) seeking = false; });
        player.setOnCompletionListener(p -> {
            if (mp != p) return;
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
                wantPlay = false;
                release();
                abandonFocus();
                main.removeCallbacks(saver);
                save();
            }
            changed();
        });
        player.setOnErrorListener((p, what, extra) -> {
            if (mp != p) return true;
            Log.e(TAG, "MediaPlayer error " + what + "/" + extra);
            if (!prepared && index() != null) {
                // The file does not open from the middle (not a plain file?): once more as it is
                Log.w(TAG, "playing without the frame index");
                indexed = null;
                prepare();
                return true;
            }
            if (settled()) place.at(ms());
            fail(app.getString(R.string.file_not_played, fileName()));
            return true;
        });
        try {
            if (ix != null) {
                long from = place.start(ix.durationMs());
                try (AssetFileDescriptor afd = app.getContentResolver().openAssetFileDescriptor(uris.get(file()), "r")) {
                    if (afd == null) throw new IOException("no file descriptor");
                    Mp3Part part = SoundReader.part(afd, ix, from);
                    baseMs = part.ms();
                    nextPart = part.next();
                    Log.d(TAG, "open at " + from + " ms: a frame starts at " + baseMs + " ms");
                    player.setDataSource(afd.getFileDescriptor(), afd.getStartOffset() + part.offset(), part.length());
                }
            } else if (oggAudio != null) {
                OggSound.open(app, uris.get(file()), oggAudio, player::setDataSource);
            } else {
                player.setDataSource(app, uris.get(file()));
            }
            player.prepareAsync();
        } catch (Exception e) {
            Log.e(TAG, "open: " + Trace.of(e));
            if (ix != null) {
                // The file does not open from the middle: once more as it is, as when the player fails later
                Log.w(TAG, "playing without the frame index");
                indexed = null;
                prepare();
                return;
            }
            fail(app.getString(R.string.file_not_opened, fileName()));
            return;
        }
        changed();
    }

    /** The file cannot be played: stopped, with the jump that was waiting for it (it would never be settled). */
    private void fail(String message) {
        error = message;
        place.failed();
        forgetIndex();   // a retry reads the file again (the failure may have been for a moment)
        wantPlay = false;
        release();
        abandonFocus();
        main.removeCallbacks(saver);
        save();   // the place gone back to: the jump may have kept an older one from being saved
        changed();
    }

    private void start() {
        try {
            mp.start();
            applySpeed();
            applyVolume();
        } catch (IllegalStateException e) {
            Log.w(TAG, "start: " + Trace.of(e));
        }
        letSleep();   // the player itself keeps the CPU on now
    }

    private void stayAwake() {
        if (loaded() && playing()) awake.acquire(OPENING_AWAKE_MS);
    }

    private void letSleep() {
        if (awake.isHeld()) awake.release();
    }

    /** Only while playing: on some versions a speed set to a paused player starts it. */
    private void applySpeed() {
        if (mp == null || !prepared) return;
        try {
            if (mp.isPlaying()) mp.setPlaybackParams(new PlaybackParams().setSpeed(speed));
        } catch (IllegalStateException | IllegalArgumentException e) {
            Log.w(TAG, "speed: " + Trace.of(e));
        }
    }

    private void applyVolume() {
        if (mp == null || !prepared) return;
        float v = ducked ? 0.25f : 1f;
        try {
            mp.setVolume(v, v);
        } catch (IllegalStateException e) {
            Log.w(TAG, "volume: " + Trace.of(e));
        }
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
        ducked = false;
        if (focus != null) audio.abandonAudioFocusRequest(focus);
    }

    private void onFocus(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_GAIN:
                ducked = false;
                applyVolume();
                if (lostTransient && wantPlay) {
                    lostTransient = false;
                    if (mp != null && prepared) start();
                    else stayAwake();
                    main.removeCallbacks(saver);
                    main.postDelayed(saver, SAVE_MS);
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                ducked = true;
                applyVolume();
                return;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (wantPlay && !lostTransient) {
                    lostTransient = true;
                    if (mp != null && prepared) {
                        try {
                            mp.pause();
                        } catch (IllegalStateException e) {
                            Log.w(TAG, "pause: " + Trace.of(e));
                        }
                    }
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
