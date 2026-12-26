package io.github.bsamsonov.listenreadsound;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * An audio file and the way Android has to be given it: an MP3 from a frame found with its {@link Mp3Index}, an Ogg without the cover
 * beside the sound ({@link OggAudio}), any other file as it is. Whoever plays the file and whoever reads it open it here, or the same
 * word would have different times for them. It does not change; what is found of the file is found when it is made.
 */
public final class SoundFile {
    private static final String TAG = "AudiobookCompanion";

    private final Context context;
    private final Uri uri;
    /** Null if the file is not an MP3 or is to be opened without it. */
    private final Mp3Index index;
    /** Null if there is nothing beside the sound. */
    private final OggAudio ogg;

    private SoundFile(Context context, Uri uri, Mp3Index index, OggAudio ogg) {
        this.context = context;
        this.uri = uri;
        this.index = index;
        this.ogg = ogg;
    }

    /**
     * Not on the main thread: the index of a long MP3 takes seconds the first time, then it is kept in the cache.
     *
     * @param anew the index is built again: a file still being copied may have its whole size from the start
     */
    public static SoundFile read(Context context, Uri uri, boolean anew) throws IOException {
        Mp3Index index = index(context, uri, anew);
        return new SoundFile(context, uri, index, index == null ? OggSound.find(context, uri) : null);
    }

    /** When {@link #read} has failed. Not on the main thread. */
    public static SoundFile withoutIndex(Context context, Uri uri) {
        return new SoundFile(context, uri, null, OggSound.find(context, uri));
    }

    /** The same file to be opened as it is: it does not open from the middle. */
    public SoundFile whole() { return new SoundFile(context, uri, null, null); }

    public Uri uri() { return uri; }

    /** Whether it is an MP3 with an index: then its length is known, and every place in it is opened anew instead of a seek. */
    public boolean indexed() { return index != null; }

    /** Whether it is put together of pieces of the file. They are to be looked up again before it is opened again: more of it may have been copied. */
    public boolean pieced() { return ogg != null; }

    /** The length of the sound; only of a file that is {@link #indexed}. */
    public long durationMs() { return index.durationMs(); }

    /** See {@link Mp3Part#from}; without an index the time itself. */
    public long from(long ms, long need) { return index == null ? ms : Mp3Part.from(index, ms, need); }

    /**
     * Gives the file to the player, not yet prepared.
     *
     * @return the part that holds the time {@code ms}: the player counts from its start. Null if the player has the whole file
     */
    public Mp3Part open(long ms, MediaPlayer player) throws IOException {
        return open(ms, new Target() {
            @Override public void part(FileDescriptor file, long offset, long length) throws IOException { player.setDataSource(file, offset, length); }
            @Override public void source(MediaDataSource source) { player.setDataSource(source); }
            @Override public void file() throws IOException { player.setDataSource(context, uri); }
        });
    }

    /** The same for a {@link SoundReader}. The extractor stays with the caller, also after a failure. */
    public Mp3Part open(long ms, MediaExtractor extractor) throws IOException {
        return open(ms, new Target() {
            @Override public void part(FileDescriptor file, long offset, long length) throws IOException { extractor.setDataSource(file, offset, length); }
            @Override public void source(MediaDataSource source) throws IOException { extractor.setDataSource(source); }
            @Override public void file() throws IOException { extractor.setDataSource(context, uri, null); }
        });
    }

    private interface Target {
        void part(FileDescriptor file, long offset, long length) throws IOException;
        void source(MediaDataSource source) throws IOException;
        void file() throws IOException;
    }

    private Mp3Part open(long ms, Target target) throws IOException {
        if (index != null) {
            try (AssetFileDescriptor file = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                if (file == null) throw new IOException("no file descriptor");
                Mp3Part part = SoundReader.part(file, index, ms);
                target.part(file.getFileDescriptor(), file.getStartOffset() + part.offset(), part.length());
                return part;
            }
        }
        if (ogg != null) OggSound.open(context, uri, ogg, target::source);
        else target.file();
        return null;
    }

    /** For the title, the author or the length of the file. Not on the main thread. */
    public static void open(Context context, Uri uri, MediaMetadataRetriever media) throws IOException {
        if (!OggSound.open(context, uri, media::setDataSource)) media.setDataSource(context, uri);
    }

    /** The same when the name and the type are known: only what may be an Ogg is looked into first. */
    public static void open(Context context, Uri uri, String name, String mime, MediaMetadataRetriever media) throws IOException {
        if (OggAudio.likely(name, mime)) open(context, uri, media);
        else media.setDataSource(context, uri);
    }

    // ---------------------------------------------------------------- the index of an MP3

    /** From the cache or built; null if it is not an MP3. */
    private static Mp3Index index(Context context, Uri uri, boolean anew) throws IOException {
        try (AssetFileDescriptor afd = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (afd == null) return null;
            FileChannel ch = new FileInputStream(afd.getFileDescriptor()).getChannel();   // closed with the descriptor
            long start = afd.getStartOffset();
            long declared = afd.getDeclaredLength();   // less than the rest of the file if the provider hands out a part of it
            long size = declared >= 0 ? Math.min(declared, ch.size() - start) : ch.size() - start;
            File dir = new File(context.getCacheDir(), "mp3index");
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

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
