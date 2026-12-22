package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.TocEntry;

import java.util.List;
import java.util.Locale;

/** Where the chapters of the table of contents are heard. */
final class Chapters {
    private Chapters() {}

    /** The same current entry as the table of contents for this block. */
    static TocEntry current(List<TocEntry> toc, int block) {
        TocEntry current = null;
        for (TocEntry entry : toc) {
            if (entry.block <= block) current = entry;
        }
        return current;
    }

    /**
     * {file, ms} of the first word of the map inside the chapter; null when the audio does not have it (a preface nobody reads,
     * say). The chapter ends where the next entry of the same or a higher level begins, so a part heading with no words of its
     * own leads to the first chapter of the part.
     */
    static long[] timeOf(SyncMap map, List<TocEntry> toc, TocEntry chapter) {
        Position start = new Position(chapter.block, 0);
        Position word = map.wordFrom(start);
        if (word == null) return null;
        // The nearest such entry in the text, not in the list: a contents may list chapters out of the text order
        int end = Integer.MAX_VALUE;
        for (TocEntry next : toc) {
            if (next.level <= chapter.level && next.block > chapter.block) end = Math.min(end, next.block);
        }
        return word.block >= end ? null : map.timeOf(start);
    }

    /** True when the map confirms that the chapter is not read aloud. */
    static boolean textOnly(SyncMap map, List<TocEntry> toc, TocEntry chapter) {
        return map != null && map.knows(new Position(chapter.block, 0)) && timeOf(map, toc, chapter) == null;
    }

    /** When the chapter starts, from the start of the book: m:ss, or h:mm:ss from an hour on; empty when not known. */
    static String startClock(SyncMap map, List<TocEntry> toc, TocEntry chapter) {
        return map == null ? "" : clock(map, timeOf(map, toc, chapter));
    }

    static String clock(SyncMap map, long[] at) {
        long ms = at == null ? -1 : map.bookTime((int) at[0], at[1]);
        if (ms < 0) return "";
        long s = ms / 1000;
        return s < 3600 ? String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }
}
