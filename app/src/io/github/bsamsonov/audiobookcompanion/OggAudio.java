package io.github.bsamsonov.audiobookcompanion;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The sound of an Ogg file that has something else beside it. A cover is often kept as a video stream of one picture, and Android
 * finds no sound at all in such a file. The pages of the other streams are left out, those of the sound stay as they are: together
 * they are an Ogg file with nothing but the sound.
 */
final class OggAudio {
    private static final int HEADER = 27, SEGMENTS = 255, NAME = 8;
    private static final int FIRST = 2, LAST = 4;
    /** How the first packet of a stream of sound begins. */
    private static final String[] SOUND = {"OpusHead", "\u0001vorbis", "\u007fFLAC", "Speex   "};

    /** The pieces of the file one after another: where each is in the file, and where it is in the sound (one more: its size). */
    private long[] from = new long[4], at = new long[5];
    private int pieces;

    private OggAudio() {}

    /** Whether the file can be an Ogg by what is told about it: others need not be opened once more to find out. */
    static boolean likely(String name, String mime) {
        String n = name.toLowerCase(Locale.ROOT), type = mime == null ? "" : mime.toLowerCase(Locale.ROOT);
        return n.endsWith(".ogg") || n.endsWith(".opus") || n.endsWith(".oga") || type.contains("ogg") || type.contains("opus");
    }

    /**
     * Null if the file is to be read as it is: not an Ogg file, only one stream in it, or no sound known here.
     *
     * @param length of the file from {@code start} on
     */
    static OggAudio of(FileChannel file, long start, long length) throws IOException {
        OggAudio result = new OggAudio();
        Set<Integer> others = new HashSet<>(), going = new HashSet<>();
        boolean sound = false, mixed = false, heads = true;
        ByteBuffer page = ByteBuffer.allocate(HEADER + SEGMENTS + NAME);
        long pos = 0;
        // The rest of the file is one piece as soon as the other streams have ended: a cover does at the very start
        while (heads || !going.isEmpty()) {
            page.clear();
            while (page.hasRemaining() && file.read(page, start + pos + page.position()) > 0) { }
            byte[] b = page.array();
            int have = (int) Math.min(page.position(), length - pos);
            if (have < HEADER || b[0] != 'O' || b[1] != 'g' || b[2] != 'g' || b[3] != 'S') break;
            int body = HEADER + (b[26] & 0xff);
            if (have < body) break;
            int size = body;
            for (int i = HEADER; i < body; i++) size += b[i] & 0xff;
            int stream = (b[14] & 0xff) | (b[15] & 0xff) << 8 | (b[16] & 0xff) << 16 | (b[17] & 0xff) << 24;
            if ((b[5] & FIRST) != 0) {
                // Two sounds at once: the first. One after the other is another matter, both are kept
                if (sound(b, body, have) && !(heads && sound)) {
                    sound = true;
                    others.remove(stream);
                    going.remove(stream);   // its number may be that of one before that never ended
                } else {
                    mixed = true;
                    others.add(stream);
                    going.add(stream);
                }
            } else {
                heads = false;   // all streams begin before any goes on
                if (!sound || !mixed) return null;
            }
            if (!others.contains(stream)) result.add(pos, Math.min(size, length - pos));
            else if ((b[5] & LAST) != 0) going.remove(stream);
            pos += size;
        }
        if (!sound || !mixed) return null;
        if (pos < length) result.add(pos, length - pos);
        return result;
    }

    private static boolean sound(byte[] page, int body, int have) {
        String name = new String(page, body, Math.min(NAME, have - body), StandardCharsets.ISO_8859_1);
        for (String s : SOUND) if (name.startsWith(s)) return true;
        return false;
    }

    private void add(long pos, long size) {
        if (pieces > 0 && from[pieces - 1] + at[pieces] - at[pieces - 1] == pos) {
            at[pieces] += size;
            return;
        }
        if (pieces == from.length) {
            from = Arrays.copyOf(from, pieces * 2);
            at = Arrays.copyOf(at, pieces * 2 + 1);
        }
        from[pieces] = pos;
        at[pieces + 1] = at[pieces] + size;
        pieces++;
    }

    long size() { return at[pieces]; }

    int pieces() { return pieces; }

    /** Reads the sound from the place in it; how much was read, -1 at the end. The file is the one given to {@link #of}. */
    int read(FileChannel file, long start, long position, byte[] buffer, int offset, int size) throws IOException {
        if (size == 0) return 0;
        if (position < 0 || position >= size()) return -1;
        int i = Arrays.binarySearch(at, 0, pieces, position);
        if (i < 0) i = -i - 2;
        int done = 0;
        while (done < size && i < pieces) {
            long now = position + done;
            int want = (int) Math.min(size - done, at[i + 1] - now);
            int n = file.read(ByteBuffer.wrap(buffer, offset + done, want), start + from[i] + now - at[i]);
            if (n <= 0) break;   // the file has become shorter
            done += n;
            if (n == want) i++;
        }
        return done == 0 ? -1 : done;
    }
}
