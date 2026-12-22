package io.github.bsamsonov.audiobookcompanion;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class SyncMapTest {
    private static final String MAP = String.join("\n",
            "#sync 1",
            "#book\tA Study\t9",
            "#audio\tch1.mp3\t10000",
            "#audio\tch2.mp3\t20000",
            "0\t500\t0\t0",
            "0\t900\t0\t6",
            "garbage",
            "0\t1\t2",               // too short
            "0\tx\t0\t9",            // not a number
            "0\t700\t1\t0",          // goes back in time: skipped
            "0\t2000\t1\t0",
            "1\t100\t1\t7",
            "1\t4000\t3\t2",
            "5\t9000\t4\t0",         // no such file: skipped
            "1\t5000\t2147483648\t0",  // a block that does not fit an int: skipped
            "1\t6000\t4\t2147483648",  // the same for the offset
            "");

    public static void main(String[] args) throws IOException {
        SyncMap map = SyncMap.read(new ByteArrayInputStream(MAP.getBytes(StandardCharsets.UTF_8)));
        eq("A Study", map.title);
        eq(List.of("ch1.mp3", "ch2.mp3"), map.names);
        eq(10000L, map.duration(0));
        eq(20000L, map.duration(1));
        eq(0L, map.duration(2));
        eq(5, map.size());
        eq(1, map.lastFile());
        eq(3, map.lastBlock());

        List<String> reversed = List.of("ch2.mp3", "ch1.mp3");
        eq(List.of(1, 0), map.audioOrder(reversed, i -> i == 0 ? 20000 : 10000));
        eq(List.of(1, 0), map.audioOrder(reversed, i -> i == 0 ? 20001 : 9999));  // rounding
        eq(null, map.audioOrder(reversed, i -> i == 0 ? 20000 : 15000));   // same names, different audio
        eq(List.of(1, 0), map.audioOrder(reversed, i -> i == 0 ? 20000 : 0));   // a length that cannot be read, the other one matches
        eq(null, map.audioOrder(reversed, i -> 0));   // no length could be read
        eq(null, map.audioOrder(reversed, i -> i == 0 ? 22001 : 10000));   // over 2 s off a short file
        SyncMap longFiles = SyncMap.read(new ByteArrayInputStream(
                "#audio\ta.mp3\t500000\n#audio\tb.mp3\t3600000\n".getBytes(StandardCharsets.UTF_8)));
        List<String> ab = List.of("a.mp3", "b.mp3");
        eq(List.of(0, 1), longFiles.audioOrder(ab, i -> i == 0 ? 509000 : 3600000));   // 2 % of 509 s
        eq(null, longFiles.audioOrder(ab, i -> i == 0 ? 511000 : 3600000));   // over 2 %
        eq(List.of(0, 1), longFiles.audioOrder(ab, i -> i == 0 ? 500000 : 3614000));   // a long file: up to 15 s
        eq(null, longFiles.audioOrder(ab, i -> i == 0 ? 500000 : 3616000));   // not 2 % of an hour
        eq(List.of(1, 0), map.audioOrder(reversed, i -> i == 0 ? 21900 : 10000));   // older map: the last word, not the end
        eq(null, map.audioOrder(List.of("ch1.mp3", "other.mp3"), i -> 10000));
        eq(null, map.audioOrder(List.of("ch1.mp3"), i -> 10000));
        eq(null, map.audioOrder(List.of("ch1.mp3", "ch1.mp3"), i -> 10000));
        eq(List.of(1, 0), map.audioOrder(reversed, null));   // a map in the book folder

        SyncMap unknownLength = SyncMap.read(new ByteArrayInputStream(
                "#audio\tch1.mp3\n#audio\tch2.mp3\t0\n".getBytes(StandardCharsets.UTF_8)));
        eq(List.of(1, 0), unknownLength.audioOrder(reversed, i -> {
            throw new AssertionError("no duration in the map");
        }));
        SyncMap duplicate = SyncMap.read(new ByteArrayInputStream(
                "#audio\tch1.mp3\n#audio\tch1.mp3\n".getBytes(StandardCharsets.UTF_8)));
        eq(null, duplicate.audioOrder(reversed, i -> 0));
        SyncMap noHeader = SyncMap.read(new ByteArrayInputStream("0\t0\t0\t0\n".getBytes(StandardCharsets.UTF_8)));
        eq(null, noHeader.audioOrder(reversed, i -> 0));

        // Before the first word, on it, between words, after the last one.
        eq(null, map.at(0, 0));
        eq(null, map.at(0, 499));
        eq(new Position(0, 0), map.at(0, 500));
        eq(new Position(0, 0), map.at(0, 899));
        eq(new Position(0, 6), map.at(0, 900));
        eq(new Position(0, 6), map.at(0, 1999));
        eq(new Position(1, 0), map.at(0, 2000));
        eq(new Position(1, 0), map.at(0, 999_999));   // the end of a file: its last word still
        // The next file: its first word comes only when it is reached.
        eq(new Position(1, 0), map.at(1, 99));
        eq(new Position(1, 7), map.at(1, 100));
        eq(new Position(3, 2), map.at(1, 123_456));
        eq(null, SyncMap.read(new ByteArrayInputStream("#sync 1\n".getBytes(StandardCharsets.UTF_8))).at(0, 5));

        // Heard now: the same, but not in a gap of over 10 s and not from the file before.
        eq(null, map.heardAt(0, 499));
        eq(new Position(0, 0), map.heardAt(0, 500));
        eq(new Position(1, 0), map.heardAt(0, 12_000));
        eq(null, map.heardAt(0, 12_001));
        eq(null, map.heardAt(1, 99));
        eq(new Position(1, 7), map.heardAt(1, 100));
        eq(new Position(3, 2), map.heardAt(1, 14_000));
        eq(null, map.heardAt(1, 14_001));

        // Position to time: the first word at or after it.
        eq(500L, map.timeOf(new Position(0, 0))[1]);
        eq(900L, map.timeOf(new Position(0, 1))[1]);       // between words: the next one
        eq(900L, map.timeOf(new Position(0, 6))[1]);
        eq(2000L, map.timeOf(new Position(0, 7))[1]);      // in the next block
        eq(2000L, map.timeOf(new Position(1, 0))[1]);
        long[] second = map.timeOf(new Position(1, 5));
        eq(1L, second[0]);
        eq(100L, second[1]);
        eq(4000L, map.timeOf(new Position(2, 0))[1]);
        eq(4000L, map.timeOf(new Position(3, 2))[1]);
        eq(null, map.timeOf(new Position(3, 3)));
        eq(null, map.timeOf(new Position(9, 0)));
        eq(0L, map.timeOf(new Position(0, 0))[0]);
        System.out.println("SyncMapTest: ok");
    }
}
