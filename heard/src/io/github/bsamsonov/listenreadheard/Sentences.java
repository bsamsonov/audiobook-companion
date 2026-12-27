package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Markup;
import io.github.bsamsonov.listenreadkit.core.Words;

import java.text.BreakIterator;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;

/** Sentence ranges in reading order, with UTF-16 offsets into each block. */
public final class Sentences {
    /** Pressing Back within this time of the start of the sentence goes to the one before it. */
    private static final long RESTART_MS = 2500;

    private int[] blocks = new int[64];
    private int[] starts = new int[64];
    private int[] ends = new int[64];
    private int size;

    private Sentences() {}

    public static Sentences of(Book book) {
        Sentences sentences = new Sentences();
        Locale locale = book.lang == null ? Locale.ROOT
                : Locale.forLanguageTag(Words.strip(book.lang).replace('_', '-'));
        BreakIterator iterator = BreakIterator.getSentenceInstance(
                locale.getLanguage().isEmpty() ? Locale.US : locale);
        Matcher abbreviation = Words.ABBREVIATION.matcher("");

        for (int i = 0; i < book.blocks.size(); i++) {
            Block block = book.blocks.get(i);
            if (block.kind == Block.EMPTY || block.text.isEmpty()) continue;
            String text = block.text;
            if (block.kind == Block.HEADING || block.kind == Block.SUBTITLE) {
                sentences.add(i, text, 0, text.length());
                continue;
            }

            iterator.setText(text);
            abbreviation.reset(text);
            int start = iterator.first();
            for (int end = iterator.next(); end != BreakIterator.DONE; end = iterator.next()) {
                if (end < text.length() && abbreviation.region(start, end).matches()) continue;
                sentences.add(i, text, start, end);
                start = end;
            }
        }
        return sentences;
    }

    public int size() { return size; }

    public static boolean canSeek(SyncMap map, Sentences sentences) {
        return map != null && sentences != null && sentences.size() > 0;
    }

    public Position start(int i) {
        Objects.checkIndex(i, size);
        return new Position(blocks[i], starts[i]);
    }

    public Position end(int i) {
        Objects.checkIndex(i, size);
        return new Position(blocks[i], ends[i]);
    }

    /**
     * Where the voice goes on after a word card: {file, ms} of the start of the sentence it stopped in, or null to go on from
     * where it stopped. Null when the start is in another file, after the stop (a gap in the map) or further back than the limit.
     */
    public static long[] restart(long[] stop, long[] sentenceStart, long maxBackMs) {
        if (stop == null || sentenceStart == null || sentenceStart[0] != stop[0]) return null;
        long back = stop[1] - sentenceStart[1];
        return back < 0 || back > maxBackMs ? null : sentenceStart;
    }

    /**
     * {file, ms} of the next sentence, or of the start of this one or the one before; null if there is none or it is not known (yet).
     * times: when a place of the text is heard; sound: what has been listened to, only for a map that is not complete.
     */
    public long[] skip(SyncMap map, Function<Position, long[]> times, Listened<?> sound, int file, long ms, int direction) {
        Position p = map.at(file, ms);
        boolean whole = map.complete();
        if (!whole && (p == null || !sound.follows(map.timeOf(p), file, ms))) return null;
        int s = p == null ? -1 : indexOf(p);
        int target;
        long[] at = null;   // the time of the start of the sentence heard now
        if (direction > 0) {
            target = s + 1;
            if (target == size) return null;
        } else {
            at = s < 0 ? null : times.apply(start(s));
            // Not far into the sentence: the one before; otherwise this one once more
            boolean far = at != null && passed(map, at, file, ms) > RESTART_MS;
            target = far ? s : s - 1;
        }
        target = Math.max(0, target);
        long[] t = times.apply(start(target));
        // A sentence with no word of its own in the map is heard at the time of the next one: go on back until it is before now
        // (not before the playing place: a sentence without words of its own gets the time of the next one, that is of this one)
        long[] limit = at != null ? at : new long[]{file, ms};
        while (direction < 0 && target < s && target > 0
                && (t == null ? whole : t[0] > limit[0] || t[0] == limit[0] && t[1] >= limit[1])) {
            target--;
            t = times.apply(start(target));
        }
        return t;
    }

    /** The sound from this time to the playing place; at least that of the playing file, if the time is in an earlier one. */
    private static long passed(SyncMap map, long[] from, int file, long ms) {
        long passed = ms - from[1];
        for (int i = (int) from[0]; i < file; i++) passed += map.duration(i);
        return from[0] > file ? 0 : from[0] == file ? passed : Math.max(passed, ms);
    }

    /** The sentence after this one or before it; -1 beyond the ends of the book. */
    public int step(int from, int direction) {
        int to = from + direction;
        return to < 0 || to >= size ? -1 : to;
    }

    /** The last sentence that starts at or before the requested position. */
    public int indexOf(Position p) {
        int low = 0, high = size;
        while (low < high) {
            int mid = (low + high) >>> 1;
            int block = blocks[mid];
            if (block < p.block || (block == p.block && starts[mid] <= p.offset)) low = mid + 1;
            else high = mid;
        }
        return low - 1;
    }

    /** Extends the anchor to the pointed word, stopping at the first or last word of the anchor's sentence. */
    public Words selection(String text, int block, Words anchor, Position target) {
        int i = indexOf(new Position(block, anchor.start));
        if (i < 0 || blocks[i] != block || anchor.end > ends[i]) return anchor;
        int offset = target.block < block ? starts[i] : target.block > block ? ends[i] : target.offset;
        int start = anchor.start, end = anchor.end;
        if (offset < start) {
            Words first = Words.next(text, Math.max(starts[i], offset));
            if (first.start < starts[i]) first = Words.next(text, first.end);
            start = first.start;
        } else {
            for (Words w = Words.next(text, end); w != null && w.start <= offset && w.end <= ends[i];
                    w = Words.next(text, w.end)) {
                end = w.end;
            }
        }
        return Words.range(text, start, end);
    }

    private void add(int block, String text, int start, int end) {
        while (start < end && Markup.isSpace(text.charAt(start))) start++;
        while (end > start && Markup.isSpace(text.charAt(end - 1))) end--;
        if (!hasContent(text, start, end)) return;
        if (size == blocks.length) {
            int capacity = size * 2;
            blocks = Arrays.copyOf(blocks, capacity);
            starts = Arrays.copyOf(starts, capacity);
            ends = Arrays.copyOf(ends, capacity);
        }
        blocks[size] = block;
        starts[size] = start;
        ends[size] = end;
        size++;
    }

    private static boolean hasContent(String text, int start, int end) {
        for (int i = start; i < end;) {
            int cp = text.codePointAt(i);
            if (!Markup.isSpace(text.charAt(i)) && !isPunctuation(cp)) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    private static boolean isPunctuation(int cp) {
        return switch (Character.getType(cp)) {
            case Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION,
                    Character.START_PUNCTUATION, Character.END_PUNCTUATION,
                    Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
                    Character.OTHER_PUNCTUATION -> true;
            default -> false;
        };
    }
}
