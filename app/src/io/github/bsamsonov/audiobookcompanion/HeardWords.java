package io.github.bsamsonov.audiobookcompanion;

import java.util.Arrays;
import java.util.regex.Matcher;

/** Recognised words with the time each one starts at. */
final class HeardWords {
    int[] ids = new int[64];
    long[] times = new long[64];
    int size;

    void add(int id, long ms) {
        if (size == ids.length) {
            ids = Arrays.copyOf(ids, size * 2);
            times = Arrays.copyOf(times, size * 2);
        }
        ids[size] = id;
        times[size++] = ms;
    }

    void addAll(HeardWords other) {
        for (int i = 0; i < other.size; i++) add(other.ids[i], other.times[i]);
    }

    void removeFirst(int count) {
        System.arraycopy(ids, count, ids, 0, size - count);
        System.arraycopy(times, count, times, 0, size - count);
        size -= count;
    }

    /**
     * Words of one recognised piece. A token with a leading space (or its sentencepiece mark) starts a word; the
     * underscores LibriHeavy puts around italics are dropped.
     */
    static HeardWords of(String[] tokens, float[] seconds, long startMs, BookWords book) {
        HeardWords words = new HeardWords();
        StringBuilder current = new StringBuilder();
        long start = 0;
        for (int i = 0; i <= tokens.length; i++) {
            String text = i == tokens.length ? " " : tokens[i].replace('\u2581', ' ').replace("_", "");
            if (text.startsWith(" ") && current.length() > 0) {
                for (Matcher m = BookWords.WORD.matcher(current); m.find();) words.add(book.id(m.group()), start);
                current.setLength(0);
            }
            if (current.toString().isBlank() && i < tokens.length) start = startMs + Math.round(seconds[i] * 1000.0);
            current.append(text);
        }
        return words;
    }
}
