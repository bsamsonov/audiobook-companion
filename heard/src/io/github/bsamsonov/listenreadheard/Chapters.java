package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.listenreadkit.text.TocEntry;
import io.github.bsamsonov.listenreadkit.text.TocTree;

import java.util.List;
import java.util.Locale;
import java.util.function.ToIntFunction;

/** Where the chapters of the table of contents are heard. */
public final class Chapters {
    private Chapters() {}

    /** The same current entry as the table of contents for this block. */
    public static TocEntry current(List<TocEntry> toc, int block) {
        TocEntry current = null;
        for (TocEntry entry : toc) {
            if (entry.block <= block) current = entry;
        }
        return current;
    }

    /**
     * Folds in the new tree what was folded among the rows shown before; moved: the new number of an entry. The number of the first
     * of those rows among the visible ones now.
     */
    public static int refold(List<TocTree.Node> before, int first, TocTree tree, ToIntFunction<TocEntry> moved) {
        List<TocTree.Node> all = tree.visible();   // of the two levels of a heard book none is folded in a new tree
        for (TocTree.Node node : before) {
            if (!node.hasChildren || node.expanded) continue;
            TocTree.Node now = all.get(moved.applyAsInt(node.entry));
            if (now.parent != null) now = now.parent;   // the first chapter may have the time of the title
            if (now.expanded) tree.toggle(now);
        }
        if (first >= before.size()) return 0;
        TocTree.Node top = all.get(moved.applyAsInt(before.get(first).entry));
        return tree.visible().indexOf(top.parent == null || top.parent.expanded ? top : top.parent);
    }

    /** So far from its start the book is still at its beginning. */
    private static final long BEGINNING_MS = 60_000;

    /**
     * The block whose chapter is named above the text. heard: that of the voice, -1 if it is not known; following: the text goes
     * after the voice; visible: the first one on the screen. -1: none, the voice is far in the book at a place not known yet, and
     * the text on the screen is not that place.
     */
    public static int named(int heard, boolean following, int file, long ms, int visible) {
        if (heard >= 0) return heard;
        return following && (file > 0 || ms > BEGINNING_MS) ? -1 : visible;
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
        return word.block >= end(toc, chapter) ? null : map.timeOf(start);
    }

    /**
     * The same for a map that may still be made (live; else null). The first words of a chapter are often not made out: one soon
     * after them is enough, but not one of the next chapter, or a title page would get the time of the first chapter.
     */
    static long[] timeOf(SyncMap map, LiveMap live, List<TocEntry> toc, TocEntry chapter) {
        if (map == null) return null;
        long[] at = timeOf(map, toc, chapter);
        if (at != null || live == null) return at;
        LiveMap.Found found = live.find(live.book().indexFrom(chapter.block, 0));
        return found == null || live.book().block(found.word()) >= end(toc, chapter) ? null
                : new long[]{found.at().file(), found.at().ms()};
    }

    /** {file, ms} of any first word made out in the chapter, however far from its start: for one that was looked for already. */
    static long[] anyTimeOf(SyncMap map, List<TocEntry> toc, TocEntry chapter) {
        return map.timeInBlocks(chapter.block, end(toc, chapter));
    }

    /** The block where the chapter ends. */
    private static int end(List<TocEntry> toc, TocEntry chapter) {
        // The nearest such entry in the text, not in the list: a contents may list chapters out of the text order
        int end = Integer.MAX_VALUE;
        for (TocEntry next : toc) {
            if (next.level <= chapter.level && next.block > chapter.block) end = Math.min(end, next.block);
        }
        return end;
    }

    /**
     * The first words of the chapters in the order of the text, each once. A chapter with no words of its own adds none: the
     * first word after it is that of the next chapter.
     */
    public static int[] words(BookWords book, List<TocEntry> toc) {
        return toc.stream().mapToInt(chapter -> book.indexFrom(chapter.block, 0)).filter(word -> word < book.size())
                .sorted().distinct().toArray();
    }

    /** True when the map confirms that the chapter is not read aloud. */
    static boolean textOnly(SyncMap map, List<TocEntry> toc, TocEntry chapter) {
        return map != null && map.knows(new Position(chapter.block, 0)) && timeOf(map, toc, chapter) == null;
    }

    /**
     * The same for a map that may still be made (live; else null): also when the chapter ends before the first word of the book the
     * voice says, and the sound has been listened to from its start; or begins after the last one, and it has been up to its end.
     */
    public static boolean textOnly(SyncMap map, LiveMap live, List<TocEntry> toc, TocEntry chapter) {
        if (textOnly(map, toc, chapter)) return true;
        if (map == null || live == null) return false;
        int first = live.firstHeard(), last = live.lastHeard();
        return first >= 0 && end(toc, chapter) <= live.book().block(first)
                || last >= 0 && chapter.block > live.book().block(last);
    }

    /** When the chapter starts, from the start of the book: m:ss, or h:mm:ss from an hour on; empty when not known. */
    static String startClock(SyncMap map, List<TocEntry> toc, TocEntry chapter) {
        return startClock(map, null, toc, chapter);
    }

    public static String startClock(SyncMap map, LiveMap live, List<TocEntry> toc, TocEntry chapter) {
        return map == null ? "" : clock(map, timeOf(map, live, toc, chapter));
    }

    public static String clock(SyncMap map, long[] at) {
        long ms = at == null ? -1 : map.bookTime((int) at[0], at[1]);
        if (ms < 0) return "";
        long s = ms / 1000;
        return s < 3600 ? String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }
}
