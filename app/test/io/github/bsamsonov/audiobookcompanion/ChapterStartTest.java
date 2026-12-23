package io.github.bsamsonov.audiobookcompanion;

import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class ChapterStartTest {
    public static void main(String[] args) {
        // A file for each chapter: from the start of the file, whatever was made out of the title
        eq("[2, 0]", of(2, 160, true, at(1, 1_366_000), 1_375_712));
        eq("[2, 0]", of(2, 2852, false, at(1, 1_366_000), 1_375_712));
        eq("[2, 0]", of(2, 6868, false, null, 1_375_712));
        eq("[0, 0]", of(0, 80, false, null, 0));

        // The title is the last thing said in the file before: 4 seconds before its end
        eq("[1, 1367792]", of(2, 80, false, at(1, 1_366_000), 1_375_712));
        eq("[1, 1368712]", of(2, 1000, false, at(1, 1_366_000), 1_375_712));
        eq("[1, 1370700]", of(2, 80, false, at(1, 1_370_000), 1_375_712));   // not before the last word there
        // The end of the file before has not been listened to yet, as in most maps made by a phone
        eq("[1, 1367792]", of(2, 80, false, null, 1_375_712));
        eq("[2, 0]", of(2, 80, true, null, 1_375_712));
        eq("[2, 0]", of(2, 80, false, null, 0));
        eq("[1, 0]", of(2, 80, false, null, 5000));
        // No room for it there, or not known
        eq("[2, 0]", of(2, 80, false, at(1, 1_374_000), 1_375_712));
        eq("[2, 0]", of(2, 80, false, at(0, 1_366_000), 1_375_712));
        eq("[2, 0]", of(2, 80, false, at(1, 1_366_000), 0));

        // Many chapters in a file: from the pause before the chapter
        eq("[0, 897000]", of(0, 900_000, true, at(0, 890_000), 0));
        eq("[0, 898700]", of(0, 900_000, true, at(0, 898_000), 0));
        eq("[0, 892000]", of(0, 900_000, false, at(0, 800_000), 0));
        eq("[0, 895700]", of(0, 900_000, false, at(0, 895_000), 0));
        eq("[0, 900000]", of(0, 900_000, true, at(0, 899_800), 0));   // no pause
        eq("[0, 899700]", of(0, 900_000, false, null, 0));   // the words of the chapter before may be right there
        eq("[1, 5000]", of(1, 8000, true, at(1, 3000), 700_000));
        eq("[1, 17000]", of(1, 20_000, true, at(0, 690_000), 700_000));   // something else is said at the start of the file
        inMap();
        startOfFile();
        System.out.println("ChapterStartTest: ok");
    }

    private static void inMap() {
        // The last word of a chapter; the title in block 1 was not made out
        SyncMap map = map(null);
        eq("[0, 52080]", Arrays.toString(ChapterStart.of(map, at(1, 80), 1)));
        eq("[1, 0]", Arrays.toString(ChapterStart.of(map, at(1, 80), 2)));
        eq("[0, 0]", Arrays.toString(ChapterStart.of(map, at(0, 7000), 0)));
        eq(null, ChapterStart.of(map, null, 1));
        // Not listened to between the two words
        eq("[0, 52080]", Arrays.toString(ChapterStart.of(map(new int[]{0, 1}), at(1, 80), 1)));
        // The chapter starts with a word of the map, but the sound before it was not listened to: the word before is not the last one said
        SyncMap parts = oneFile(20_000, 60_000, new int[]{0, 1});
        eq(null, parts.timeBefore(new Position(1, 0)));
        eq("[0, 59700]", Arrays.toString(ChapterStart.of(parts, at(0, 60_000), 1)));
        eq("[0, 57000]", Arrays.toString(ChapterStart.of(oneFile(20_000, 60_000, null), at(0, 60_000), 1)));
        // Nothing of the book is heard before its first chapter, and all the sound was listened to: the title may be there
        eq("[0, 12000]", Arrays.toString(ChapterStart.of(oneFile(20_000, 60_000, null), at(0, 20_000), 0)));
        eq("[0, 19700]", Arrays.toString(ChapterStart.of(oneFile(20_000, 60_000, new int[]{0}), at(0, 20_000), 0)));
    }

    /** The title of a chapter was not made out, and its place in the live map is the start of its file, not a word said there. */
    private static void startOfFile() {
        for (long said : new long[]{4500, 12_000}) {
            SyncMap map = new SyncMap("Book", List.of("a", "b"), new long[]{60_000, 50_000}, new int[]{1}, new long[]{said}, new int[]{1},
                    new int[]{30}, 1, new int[]{0});
            eq("[1, 0]", Arrays.toString(ChapterStart.of(map, at(1, 0), 1)));
        }
        // But a word said at once: the title is at the end of the file before
        SyncMap map = new SyncMap("Book", List.of("a", "b"), new long[]{60_000, 50_000}, new int[]{1}, new long[]{80}, new int[]{1},
                new int[]{30}, 1, new int[]{0});
        eq("[0, 52080]", Arrays.toString(ChapterStart.of(map, at(1, 0), 1)));
    }

    /** A word in the middle of block 0 and the first word of block 1, in one file. */
    private static SyncMap oneFile(long first, long second, int[] breaks) {
        return new SyncMap("Book", List.of("a"), new long[]{600_000}, new int[]{0, 0}, new long[]{first, second}, new int[]{0, 1},
                new int[]{9, 0}, 2, breaks);
    }

    private static SyncMap map(int[] breaks) {
        return new SyncMap("Book", List.of("a", "b"), new long[]{60_000, 50_000}, new int[]{0, 1}, new long[]{50_000, 80}, new int[]{0, 2},
                new int[]{9, 0}, 2, breaks);
    }

    private static String of(int file, long ms, boolean whole, long[] before, long length) {
        return Arrays.toString(ChapterStart.of(at(file, ms), whole, before, length));
    }

    private static long[] at(int file, long ms) { return new long[]{file, ms}; }
}
