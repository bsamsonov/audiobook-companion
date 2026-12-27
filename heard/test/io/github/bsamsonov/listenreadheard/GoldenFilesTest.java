package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.listenreadfolder.FolderInsides;
import io.github.bsamsonov.listenreadfolder.FolderPlace;
import io.github.bsamsonov.listenreadfolder.SavedPlaces;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/**
 * Files written by released versions are read as they are. The golden files were made by the code of the tag in the name
 * of their folder and are never written again; a new format gets new files next to them.
 */
final class GoldenFilesTest {
    private static final List<String> TEXT = List.of("The quick brown fox jumps over the lazy dog near the river bank.",
            "It was a bright cold day in April, and the clocks were striking thirteen.");
    private static final List<String> NAMES = List.of("01 The start.mp3", "02 Caf\u00e9.mp3");
    private static final long[] SIZES = {4_000_123, 5_000_456};

    private static byte[] golden(String name) throws IOException {
        return Files.readAllBytes(Path.of("test/golden", name));
    }

    private static InputStream stream(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }

    private static HeardText heard() {
        return new HeardText("A Book", NAMES, SIZES);
    }

    private static LiveMap map() {
        return new LiveMap(new BookWords(TEXT), "A Book", NAMES, SIZES);
    }

    private static HeardText.Word word(String before, String text, String after, long start, long first, long last) {
        return new HeardText.Word(before, text, after, start, first, last);
    }

    private static void part(HeardText.Part part, int file, long from, long to, boolean toEnd, int words) {
        eq(file, part.file());
        eq(from, part.from());
        eq(to, part.to());
        eq(toEnd, part.toEnd());
        eq(words, part.words().size());
    }

    /** What 0.1.0 heard: three stretches, one of them without words. */
    private static void oldHeard(HeardText heard) {
        eq(60_000L, heard.duration(0));
        eq(70_000L, heard.duration(1));
        List<HeardText.Part> parts = heard.snapshot();
        part(parts.get(0), 0, 0, 9000, false, 13);
        part(parts.get(1), 0, 20_000, 30_000, false, 0);
        part(parts.get(parts.size() - 1), 1, 500, 12_000, true, 14);
        List<HeardText.Word> first = parts.get(0).words(), last = parts.get(parts.size() - 1).words();
        eq(word("", "The", "", 400, 410, 700), first.get(0));
        eq(word("", "bank", ".", 6400, 6410, 6700), first.get(12));
        eq(word("", "It", "", 1000, 1010, 1300), last.get(0));
        eq(word("", "April", ",", 5900, 5910, 6200), last.get(7));
        eq(word("", "thirteen", ".", 10_100, 10_110, 10_400), last.get(13));
    }

    private static void heardText() throws IOException {
        HeardText heard = heard();
        eq(true, heard.read(stream(golden("0.1.0/readalong.heard.tsv"))));
        eq(3, heard.snapshot().size());
        eq(27, heard.wordCount());
        oldHeard(heard);

        heard.add(heard.begin(0, 30_000), List.of(word("", "Again", "!", 31_000, 31_010, 31_300)), 35_000, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        heard.write(out);
        HeardText saved = heard();
        eq(true, saved.read(stream(out.toByteArray())));
        eq(4, saved.snapshot().size());
        eq(28, saved.wordCount());
        oldHeard(saved);
        part(saved.snapshot().get(2), 0, 30_000, 35_000, false, 1);
        eq(word("", "Again", "!", 31_000, 31_010, 31_300), saved.snapshot().get(2).words().get(0));
    }

    private static void heardAt(SyncMap map, int file, long ms, int block, int offset) {
        eq(new Position(block, offset), map.heardAt(file, ms));
        long[] time = map.timeOf(new Position(block, offset));
        eq((long) file, time[0]);
        eq(ms, time[1]);
    }

    /** The map of 0.1.0: all words of the two blocks but "bank", which it did not place. */
    private static void oldMap(LiveMap live) {
        eq(60_000L, live.duration(0));
        eq(70_000L, live.duration(1));
        eq(true, live.covers(0, 8999));
        eq(false, live.covers(0, 15_000));
        eq(true, live.covers(0, 25_000));   // listened to, no words
        eq(false, live.covers(1, 300));
        eq(true, live.covers(1, 69_999));   // to the end of the file
        SyncMap map = live.snapshot();
        eq(NAMES, map.names);
        heardAt(map, 0, 400, 0, 0);     // The
        heardAt(map, 0, 1400, 0, 10);   // brown
        heardAt(map, 0, 5900, 0, 53);   // river
        heardAt(map, 1, 1000, 1, 0);    // It
        heardAt(map, 1, 5900, 1, 28);   // April
        heardAt(map, 1, 10_100, 1, 64); // thirteen
    }

    private static void liveMap() throws IOException {
        LiveMap live = map();
        eq(true, live.read(stream(golden("0.1.0/readalong.map.tsv"))));
        eq(26, live.snapshot().size());
        eq(null, live.snapshot().timeOf(new Position(0, 59)));   // bank
        oldMap(live);

        // More of the sound is listened to. All words of the book but one have their places, and one word alone gets none
        eq(false, live.covers(0, 34_000));
        live.update(live.begin(0, 30_000), live.run(0, 30_000), 35_000, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        live.write(out);
        LiveMap saved = map();
        eq(true, saved.read(stream(out.toByteArray())));
        eq(true, saved.covers(0, 34_000));
        eq(26, saved.snapshot().size());
        oldMap(saved);
    }

    private static void place() throws IOException {
        FolderPlace.Found found = FolderInsides.parse("id", golden("0.2.0/readalong.place.tsv"));
        eq(false, found.foreign());
        FolderPlace.Copy copy = found.copy();
        eq(Map.of("00000000000000a1", 3L, "00000000000000b2", 7L), copy.seen());
        eq(1_700_000_000_000L, copy.time());
        eq(1, copy.file());
        eq(2, copy.count());
        eq(12_345L, copy.ms());
        eq("02 Caf\u00e9.mp3", copy.name());
        eq(new SavedPlaces.Place(1, 12_345), copy.in(NAMES));
    }

    public static void main(String[] args) throws IOException {
        heardText();
        liveMap();
        place();
        System.out.println("GoldenFilesTest: OK");
    }
}
