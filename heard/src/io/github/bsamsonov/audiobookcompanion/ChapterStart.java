package io.github.bsamsonov.audiobookcompanion;

/**
 * Where to play a chapter from so that its title is heard. The map has only the words of the voice that are in the text too, and
 * the first of them in a chapter is often not the first one said. But the title is always said after the last word of the chapter
 * before, and there is a pause in front of it: the chapter is played from that pause, or from the start of its file.
 */
final class ChapterStart {
    private ChapterStart() {}

    /** A chapter that begins so soon after the start of its file is played from the start of the file. */
    private static final long FILE_START_MS = 10_000;
    /** A title takes longer than this: if there is less before the first word made out, it is at the end of the file before. */
    private static final long TITLE_MS = 2000;
    /** So far back when the title was made out, and when it was not. */
    private static final long HEARD_MS = 3000, UNHEARD_MS = 8000;
    /** The last word before the chapter is over so long after its time. */
    private static final long WORD_MS = 700;
    /** The first sound of a word may come before its time. */
    private static final long LEAD_MS = 300;

    /**
     * first: {file, ms} of the first word made out in the chapter; whole: it is the very first word of the chapter; before: the
     * last word made out before the chapter, null if it is not known what is said between them; length: of the file before.
     */
    static long[] of(long[] first, boolean whole, long[] before, long length) {
        long file = first[0], at = first[1];
        boolean sameFile = before != null && before[0] == file;
        if (!sameFile && at <= FILE_START_MS) {
            if (whole || at >= TITLE_MS || file == 0 || length <= 0 || before != null && before[0] != file - 1) return new long[]{file, 0};
            long from = Math.max(before == null ? 0 : before[1] + WORD_MS, length + at - UNHEARD_MS);
            return length - from < TITLE_MS ? new long[]{file, 0} : new long[]{file - 1, from};
        }
        long from = at - (before == null ? LEAD_MS : whole ? HEARD_MS : UNHEARD_MS);
        return new long[]{file, Math.min(at, sameFile ? Math.max(from, before[1] + WORD_MS) : from)};
    }

    /** The same for a chapter that begins with this block; first is null if the audio does not have it. */
    static long[] of(SyncMap map, long[] first, int block) {
        if (first == null) return null;
        Position start = new Position(block, 0);
        if (first[1] == 0) {   // the start of the file may stand for a word said later, see LiveMap.find
            Position word = map.next((int) first[0], 0);
            long[] said = word == null ? null : map.timeInBlock(word);
            if (said != null && said[0] == first[0]) {
                if (said[1] >= TITLE_MS) return first;
                first = said;
            }
        }
        return of(first, start.equals(map.wordFrom(start)), map.timeBefore(start), map.duration((int) first[0] - 1));
    }
}
