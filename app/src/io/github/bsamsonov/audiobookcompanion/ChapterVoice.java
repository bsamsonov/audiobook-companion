package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.TocEntry;

import java.util.Comparator;
import java.util.List;

/**
 * Where the voice goes when a chapter is chosen in the contents. A part nobody reads aloud (a copyright page, a dedication) has no
 * place in the sound: the text shows it, and the voice goes to the nearest chapter after it that is heard.
 */
final class ChapterVoice {
    private ChapterVoice() {}

    /** A search takes many seconds, and a book may have a dozen such parts in a row. */
    private static final int SEARCHES = 2;

    /** at: {file, ms} the chapter is played from; null: it is not known yet whether it is heard, and it is to be looked for in the sound. */
    record Goal(TocEntry chapter, long[] at) {}

    /**
     * The chosen chapter if it is heard, else the nearest one after it; null: the voice stays where it is. live: the map still being
     * made, else null; canSearch: a chapter not known yet can be looked for; missed: those looked for in vain since the choice.
     */
    static Goal of(SyncMap map, LiveMap live, List<TocEntry> toc, TocEntry chosen, boolean canSearch, List<TocEntry> missed) {
        if (map == null) return null;
        List<TocEntry> after = toc.stream().filter(c -> c.block > chosen.block).sorted(Comparator.comparingInt(c -> c.block)).toList();
        for (int i = -1; i < after.size(); i++) {
            TocEntry chapter = i < 0 ? chosen : after.get(i);
            long[] at = ChapterStart.of(map, Chapters.timeOf(map, live, toc, chapter), chapter.block);
            if (at != null) return new Goal(chapter, at);
            if (missed.contains(chapter) || Chapters.textOnly(map, live, toc, chapter)) continue;
            if (!canSearch) return null;   // the next one that is known may be far away
            if (missed.size() < SEARCHES) return new Goal(chapter, null);
        }
        return null;
    }

    /** Whether it is known that the chosen chapter is not heard. */
    static boolean silent(SyncMap map, LiveMap live, List<TocEntry> toc, TocEntry chosen, List<TocEntry> missed) {
        return missed.contains(chosen) || Chapters.textOnly(map, live, toc, chosen);
    }
}
