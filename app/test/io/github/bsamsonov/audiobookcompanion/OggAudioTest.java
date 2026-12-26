package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Ogg files put together page by page; what is left of one with a cover must be the same file without it. */
final class OggAudioTest {
    private static final int VOICE = 0x8f2450d2, COVER = 0xdba1f4a4, FIRST = 2, LAST = 4;
    private static final String OPUS = "OpusHead", THEORA = "\u0080theora";

    private static byte[] page(int stream, int flags, String packet, int size) {
        int segments = size / 255 + 1;
        byte[] p = new byte[27 + segments + size];
        System.arraycopy("OggS".getBytes(StandardCharsets.ISO_8859_1), 0, p, 0, 4);
        p[5] = (byte) flags;
        for (int i = 0; i < 4; i++) p[14 + i] = (byte) (stream >> 8 * i);
        p[26] = (byte) segments;
        for (int i = 0; i < segments; i++) p[27 + i] = (byte) (i < segments - 1 ? 255 : size % 255);
        for (int i = 0; i < size; i++) p[27 + segments + i] = (byte) (i < packet.length() ? packet.charAt(i) : stream + i * 7);
        return p;
    }

    private static byte[] join(byte[]... pages) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] p : pages) b.write(p);
        return b.toByteArray();
    }

    /** The sound of the file, read in steps of so many bytes; null if the file is to be read as it is. {@code before} stands in front of it. */
    private static byte[] sound(byte[] file, int step, int before, int[] pieces) throws IOException {
        File t = File.createTempFile("ogg", ".opus");
        try {
            Files.write(t.toPath(), join(new byte[before], file));
            try (RandomAccessFile r = new RandomAccessFile(t, "r")) {
                OggAudio a = OggAudio.of(r.getChannel(), before, file.length);
                if (a == null) return null;
                pieces[0] = a.pieces();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buffer = new byte[step + 3];
                for (int n; (n = a.read(r.getChannel(), before, b.size(), buffer, 3, step)) > 0;) b.write(buffer, 3, n);
                eq(a.size(), (long) b.size());
                eq(-1, a.read(r.getChannel(), before, a.size(), buffer, 0, 1));
                eq(0, a.read(r.getChannel(), before, 0, buffer, 0, 0));
                return b.toByteArray();
            }
        } finally {
            t.delete();
        }
    }

    private static void same(byte[] expected, byte[] file, int pieces) throws IOException {
        for (int step : new int[] {1, 100, 1 << 16}) for (int before : new int[] {0, 11}) {
            int[] n = {0};
            byte[] got = sound(file, step, before, n);
            eq(true, Arrays.equals(expected, got));
            eq(pieces, n[0]);
        }
    }

    private static void asItIs(byte[] file) throws IOException { eq(null, sound(file, 100, 0, new int[1])); }

    /** The file has lost its end after it was looked at. */
    private static void shorter(byte[] file, int lost) throws IOException {
        File t = File.createTempFile("ogg", ".opus");
        try {
            Files.write(t.toPath(), file);
            try (RandomAccessFile r = new RandomAccessFile(t, "rw")) {
                OggAudio a = OggAudio.of(r.getChannel(), 0, file.length);
                r.setLength(file.length - lost + 40);
                byte[] buffer = new byte[(int) a.size()];
                int left = buffer.length - lost + 40;
                eq(left, a.read(r.getChannel(), 0, 0, buffer, 0, buffer.length));
                eq(-1, a.read(r.getChannel(), 0, left, buffer, 0, 10));
            }
        } finally {
            t.delete();
        }
    }

    public static void main(String[] args) throws Exception {
        byte[] head = page(VOICE, FIRST, OPUS, 19), tags = page(VOICE, 0, "OpusTags", 490);
        byte[] one = page(VOICE, 0, "", 9000), two = page(VOICE, 0, "", 510), end = page(VOICE, LAST, "", 70);
        byte[] cover = page(COVER, FIRST, THEORA, 42), setup = page(COVER, 0, THEORA, 3268), picture = page(COVER, LAST, "", 5877);
        byte[] plain = join(head, tags, one, two, end);

        // The file of the reader: the head of the cover between those of the sound, the picture before the first words
        same(plain, join(head, cover, tags, setup, picture, one, two, end), 3);
        same(plain, join(cover, head, setup, picture, tags, one, two, end), 2);
        // A whole stream of one page
        same(plain, join(head, page(COVER, FIRST | LAST, THEORA, 42), tags, one, two, end), 2);
        // A real video goes on through the file, and one that never says it has ended
        same(plain, join(head, cover, tags, setup, one, page(COVER, 0, "", 600), two, page(COVER, LAST, "", 5), end), 5);
        same(plain, join(head, cover, tags, setup, one, two, page(COVER, 0, "", 600), end), 4);
        // Two others at once, and a second sound: the first is played
        same(plain, join(page(5, FIRST, "fishead", 64), head, cover, page(5, LAST, "", 0), tags, setup, picture, one, two, end), 3);
        byte[] other = page(7, FIRST, "\u0001vorbis", 30);
        same(plain, join(head, other, tags, one, page(7, LAST, "", 99), two, end), 3);
        // The sound goes on in a new stream
        byte[] later = page(9, FIRST, OPUS, 19), words = page(9, LAST, "", 300);
        same(join(plain, later, words), join(head, cover, tags, setup, one, two, end, later, words), 3);

        // Still being copied: the last page is not all there
        byte[] all = join(head, cover, tags, setup, picture, one);
        same(join(head, tags, Arrays.copyOf(one, 5000)), Arrays.copyOf(all, all.length - one.length + 5000), 3);
        byte[] going = join(head, cover, tags, setup, one);
        same(join(head, tags, Arrays.copyOf(one, 5000)), Arrays.copyOf(going, going.length - one.length + 5000), 3);
        // Garbage while the other stream goes on: from there on as it is
        same(join(head, tags, new byte[400], one), join(head, cover, tags, setup, new byte[400], one), 3);

        // The number of a stream that never ended is taken by the sound that follows
        byte[] taken = page(COVER, FIRST, OPUS, 19), more = page(COVER, 0, "", 300), last = page(COVER, LAST, "", 20);
        same(join(head, tags, one, taken, more, last), join(head, cover, tags, setup, one, taken, more, last), 3);
        // Other kinds of sound
        for (String kind : new String[] {"\u0001vorbis", "\u007fFLAC", "Speex   "}) {
            byte[] first = page(VOICE, FIRST, kind, 30);
            same(join(first, tags, one), join(first, cover, tags, setup, picture, one), 3);
        }
        shorter(join(head, cover, tags, setup, picture, one), one.length);
        // Nothing but the heads yet
        same(head, join(head, cover), 1);

        eq(true, OggAudio.likely("05 - Chapter 4.OPUS", null));
        eq(true, OggAudio.likely("4.ogg", "application/octet-stream"));
        eq(true, OggAudio.likely("chapter", "audio/ogg"));
        eq(true, OggAudio.likely("chapter", "audio/OGG"));
        eq(false, OggAudio.likely("ogg.m4b", "audio/mp4"));
        eq(false, OggAudio.likely("4.mp3", null));

        asItIs(plain);
        asItIs(join(plain, later, words));
        asItIs(join(cover, setup, picture));
        asItIs(new byte[0]);
        asItIs(new byte[1000]);
        asItIs("OggS".getBytes(StandardCharsets.ISO_8859_1));
        asItIs(Arrays.copyOf(plain, 30));
        System.out.println("OggAudioTest: ok");
    }
}
