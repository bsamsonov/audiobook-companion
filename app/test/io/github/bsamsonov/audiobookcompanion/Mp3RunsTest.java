package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;

/**
 * Garbage inside an MP3 longer than the platform looks through for the next frame: the file is given to it in parts, and the end
 * of a part is not the end of the file.
 */
final class Mp3RunsTest {
    private static final int FRAME = 208;   // MPEG-2 layer III, 64 kbit/s, 22050 Hz, 576 samples: 26 ms

    /** Runs of frames with garbage between them: frames, garbage bytes, frames and so on. */
    private static Mp3Index index(int... parts) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int i = 0; i < parts.length; i++) {
            if (i % 2 == 1) {
                b.write(new byte[parts[i]]);
                continue;
            }
            for (int k = 0; k < parts[i]; k++) {
                byte[] f = new byte[FRAME];
                f[0] = (byte) 0xff;
                f[1] = (byte) 0xf3;
                f[2] = (byte) 0x80;
                f[3] = 0x44;
                b.write(f);
            }
        }
        File t = File.createTempFile("mp3runs", ".mp3");
        try {
            Files.write(t.toPath(), b.toByteArray());
            try (RandomAccessFile r = new RandomAccessFile(t, "r")) {
                return Mp3Index.build(r.getChannel(), 0);
            }
        } finally {
            t.delete();
        }
    }

    public static void main(String[] args) throws Exception {
        whole();
        oneGap();
        twoGaps();
        gapLength();
        shortRuns();
        opens();
        early();
        needed();
        walk();
        System.out.println("Mp3RunsTest: OK");
    }

    private static void whole() throws Exception {
        Mp3Index x = index(100);
        Mp3Part p = Mp3Part.of(x, 10);
        eq(x.timeMs(10), p.ms());
        eq(x.offset(10), p.offset());
        eq(x.audioEnd() - x.offset(10), p.length());
        eq(-1L, p.next());
        eq(x.durationMs(), p.end());
    }

    private static void oneGap() throws Exception {
        Mp3Index x = index(100, 300_000, 50);
        eq(150, x.frames());
        for (int f : new int[]{0, 50, 99}) {
            Mp3Part p = Mp3Part.of(x, f);
            eq(x.offset(100) - x.offset(f), p.length());   // not a byte of the frames after the garbage
            eq(x.timeMs(100), p.next());
            eq(x.timeMs(100), p.end());
        }
        Mp3Part last = Mp3Part.of(x, 100);
        eq(50L * FRAME, last.length());
        eq(-1L, last.next());
        eq(x.durationMs(), last.end());
        // eight frames are kept behind the start in its own part, and the place after the garbage is not left for one before it
        eq(80, x.startFrame(x.timeMs(80)));
        eq(92, x.startFrame(x.timeMs(92)));
        eq(92, x.startFrame(x.timeMs(99)));
        eq(92, x.startFrame(x.timeMs(100) - 1));
        eq(100, x.startFrame(x.timeMs(100)));
        eq(101, x.startFrame(x.timeMs(101)));
        eq(142, x.startFrame(10_000_000));
    }

    private static void twoGaps() throws Exception {
        Mp3Index x = index(100, 200_000, 40, 500_000, 60);
        eq(x.timeMs(100), Mp3Part.of(x, 7).next());
        eq(x.timeMs(140), Mp3Part.of(x, 100).next());
        eq(x.offset(140) - x.offset(120), Mp3Part.of(x, 120).length());
        eq(-1L, Mp3Part.of(x, 140).next());
        eq(132, x.startFrame(x.timeMs(139)));
        eq(140, x.startFrame(x.timeMs(140)));
    }

    /** The platform gets over short garbage itself. */
    private static void gapLength() throws Exception {
        eq(-1L, Mp3Part.of(index(100, 63 << 10, 50), 0).next());
        Mp3Index x = index(100, 65 << 10, 50);
        eq(x.timeMs(100), Mp3Part.of(x, 0).next());
    }

    /** A part too short to be opened is passed over. */
    private static void shortRuns() throws Exception {
        Mp3Index x = index(100, 100_000, 5, 100_000, 50);
        eq(x.timeMs(105), Mp3Part.of(x, 0).next());
        eq(x.timeMs(100), Mp3Part.of(x, 0).end());
        eq(105, x.startFrame(x.timeMs(100)));
        eq(105, x.startFrame(x.timeMs(104)));
        eq(8, Mp3Index.MIN_FRAMES);
        // at the end of the file: its sound ends with the part before
        Mp3Index y = index(100, 100_000, 5);
        eq(-1L, Mp3Part.of(y, 0).next());
        eq(92, y.startFrame(y.timeMs(102)));
        eq(100L * FRAME, Mp3Part.of(y, 0).length() - 100_000);
        // nothing but short parts
        eq(0, index(5, 100_000, 5).startFrame(0));
        eq(2, index(5, 100_000, 5).startFrame(10_000));
    }

    /** A frame the platform does not know for MP3 is not replaced by one of the part before. */
    private static void opens() throws Exception {
        Mp3Index x = index(100, 300_000, 50);
        eq(103, x.startFrame(x.timeMs(100), f -> f < 100 || f > 102));
        eq(100, x.startFrame(x.timeMs(102), f -> f <= 100));
        eq(89, x.startFrame(x.timeMs(92), f -> f < 90 || f >= 100));
        eq(92, x.startFrame(x.timeMs(92), f -> f >= 93));   // too near to the garbage: not from there
    }

    /** The sound that ends long before the part does was not read to its end. */
    private static void early() throws Exception {
        Mp3Index x = index(1000, 300_000, 1000);   // 26 s each
        Mp3Part p = Mp3Part.of(x, 0);
        eq(false, p.early(p.end()));
        eq(false, p.early(p.end() - 5000));
        eq(true, p.early(p.end() - 5001));
        Mp3Part last = Mp3Part.of(x, 1000);
        eq(true, last.early(p.end()));
        eq(false, last.early(x.durationMs() - 100));
    }

    /** A place a little after garbage is not come to from before it. */
    private static void needed() throws Exception {
        Mp3Index x = index(1000, 300_000, 100, 300_000, 1000);
        long second = x.timeMs(1000), third = x.timeMs(1100);
        eq(second - 5000, Mp3Part.from(x, second - 5000, second - 1));
        eq(second, Mp3Part.from(x, second - 5000, second));
        eq(second, Mp3Part.from(x, second - 5000, second + 1000));
        eq(second + 500, Mp3Part.from(x, second + 500, second + 1000));
        eq(third, Mp3Part.from(x, second - 5000, third + 1000));   // over two
        eq(third, Mp3Part.from(x, third - 100, Long.MAX_VALUE));
        eq(third + 100, Mp3Part.from(x, third + 100, Long.MAX_VALUE));
        eq(100L, Mp3Part.from(index(1000), 100, Long.MAX_VALUE));
        // a place in a part that is passed over: not after the place, or it would be asked for again and again
        Mp3Index y = index(1000, 100_000, 5, 100_000, 1000);
        eq(20_000L, Mp3Part.from(y, 20_000, y.timeMs(1002)));
    }

    /** From any place the parts lead to the end of the file, each beginning after the one before. */
    private static void walk() throws Exception {
        int[][] files = {{100}, {100, 300_000, 50}, {5, 70_000, 3, 70_000, 20, 90_000, 2}, {3, 70_000, 3}, {8, 70_000, 8, 70_000, 8}};
        for (int[] file : files) {
            Mp3Index x = index(file);
            for (int f = 0; f < x.frames(); f++) {
                int steps = 0;
                long at = x.timeMs(f);
                while (at >= 0) {
                    Mp3Part p = Mp3Part.of(x, x.startFrame(at));
                    if (p.next() >= 0) eq(true, p.next() > at);
                    at = p.next();
                    eq(true, ++steps < 5);
                }
            }
        }
    }
}
