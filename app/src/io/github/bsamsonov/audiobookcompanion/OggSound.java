package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaDataSource;
import android.net.Uri;
import android.util.Log;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;

/** An Ogg file with a cover for the players of Android, see {@link OggAudio}. They close it themselves when they are released. */
final class OggSound extends MediaDataSource {
    /** What plays or reads the file. */
    interface Target { void setDataSource(MediaDataSource source) throws IOException; }

    private final AssetFileDescriptor file;
    private final FileChannel channel;
    private final OggAudio sound;

    private OggSound(AssetFileDescriptor file, FileChannel channel, OggAudio sound) {
        this.file = file;
        this.channel = channel;
        this.sound = sound;
    }

    /** Null if the file is to be opened as it is; also if it cannot be read, so that opening it tells why. Not on the main thread. */
    static OggAudio find(Context context, Uri uri) {
        try (AssetFileDescriptor file = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            return file == null ? null : find(file, channel(file));
        } catch (IOException | RuntimeException e) {
            Log.w("AudiobookCompanion", "streams of the file: " + Trace.of(e));
            return null;
        }
    }

    private static OggAudio find(AssetFileDescriptor file, FileChannel channel) throws IOException {
        long rest = channel.size() - file.getStartOffset(), declared = file.getDeclaredLength();
        return OggAudio.of(channel, file.getStartOffset(), declared >= 0 ? Math.min(declared, rest) : rest);
    }

    private static FileChannel channel(AssetFileDescriptor file) {
        return new FileInputStream(file.getFileDescriptor()).getChannel();   // closed with the descriptor
    }

    /** False if the file has nothing beside the sound: the target is to open it as it is. Not on the main thread. */
    static boolean open(Context context, Uri uri, Target target) throws IOException {
        OggAudio sound = find(context, uri);
        if (sound == null) return false;
        open(context, uri, sound, target);
        return true;
    }

    static void open(Context context, Uri uri, OggAudio sound, Target target) throws IOException {
        AssetFileDescriptor file = context.getContentResolver().openAssetFileDescriptor(uri, "r");
        if (file == null) throw new IOException("no file descriptor");
        try {
            target.setDataSource(new OggSound(file, channel(file), sound));
        } catch (IOException | RuntimeException e) {
            file.close();
            throw e;
        }
    }

    @Override public int readAt(long position, byte[] buffer, int offset, int size) throws IOException {
        return sound.read(channel, file.getStartOffset(), position, buffer, offset, size);
    }

    @Override public long getSize() { return sound.size(); }

    @Override public void close() throws IOException { file.close(); }
}
