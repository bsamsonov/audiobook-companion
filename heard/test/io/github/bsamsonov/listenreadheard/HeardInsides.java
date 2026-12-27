package io.github.bsamsonov.listenreadheard;

import java.util.List;
import java.util.function.IntToLongFunction;

/** Access to the text and its times from tests in other packages. */
public final class HeardInsides {
    private HeardInsides() {}

    public static HeardText.Stretch begin(HeardText heard, int file, long from) { return heard.begin(file, from); }

    public static void add(HeardText heard, HeardText.Stretch stretch, List<HeardText.Word> words, long to, boolean end) {
        heard.add(stretch, words, to, end);
    }

    public static void hear(LiveMap map, int file, long from, long to, boolean end) {
        map.update(map.begin(file, from), map.run(file, from), to, end);
    }

    public static LiveMap.Stretch begin(LiveMap map, int file, long from) { return map.begin(file, from); }
    public static MapRun run(LiveMap map, int file, long from) { return map.run(file, from); }
    public static HeardWords words() { return new HeardWords(); }
    public static void add(HeardWords words, int id, long ms) { words.add(id, ms); }
    public static boolean add(MapRun run, HeardWords words) { return run.add(words); }

    public static void update(LiveMap map, LiveMap.Stretch stretch, MapRun run, long to, boolean end) {
        map.update(stretch, run, to, end);
    }

    public static int id(BookWords book, String word) { return book.id(word); }
    public static int offset(BookWords book, int word) { return book.offset(word); }
    public static long stretchStart(Listened<?> sound, int index) { return sound.stretches.get(index).from; }
    public static Listened.Point guess(LiveMap map, int word, IntToLongFunction length) { return map.guess(word, length); }

    public static SyncMap syncMap(String title, List<String> names, long[] durations, int[] files, long[] times, int[] blocks,
                                  int[] offsets, int size, int[] breaks) {
        return new SyncMap(title, names, durations, files, times, blocks, offsets, size, breaks);
    }
}
