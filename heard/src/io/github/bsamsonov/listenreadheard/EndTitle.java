package io.github.bsamsonov.listenreadheard;

import java.util.ArrayList;
import java.util.List;

/**
 * The title of the next file at the end of this one, saved without its number: earlier versions took "Chapter XI" for a word cut
 * in two and kept "HOLDEN." only. The sound before it is listened to once more, and the two join into one title.
 */
public final class EndTitle {
    /** So much of the words known already is heard again: they may begin before the last word of the number is over. */
    public static final long OVER_MS = 100;
    /** Less sound than this has no number in it. */
    private static final long NUMBER_MS = 500;

    private EndTitle() {}

    /** {@link HeardRun}'s {@code by} for the end of a file: the first word may be cut in two, except where the sound known already ends. */
    public static long by(Listened<?> sound, int file, long from, long start) {
        return from > start || sound.endsAt(file, from) ? -1 : Long.MAX_VALUE;
    }

    /** Where to listen from, {@code start} or later, up to the words known; -1: there is nothing to look for at the end of this file. */
    public static long again(List<HeardText.Part> parts, int file, long start) {
        List<HeardText.Word> words = new ArrayList<>();
        long from = -1, to = -1, before = 0;   // of the last sound without a gap, and the end of what is before it
        boolean toEnd = false;
        for (HeardText.Part p : parts) {
            if (p.file() != file) continue;
            if (from < 0 || p.from() - to > Listened.JOIN_MS) {
                before = Math.max(before, to);
                from = p.from();
                words.clear();
            }
            if (words.size() <= HeardBook.END_TITLE_WORDS) words.addAll(p.words());   // more is not a title, however many
            to = Math.max(to, p.to());
            toEnd = p.toEnd();
        }
        long ms = Math.max(start, before);
        if (!words.isEmpty() && words.get(0).first() > from) return -1;   // the sound right before the name is known
        return toEnd && from - ms >= NUMBER_MS && HeardBook.nameOnly(words) ? ms : -1;
    }
}
