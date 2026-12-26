package io.github.bsamsonov.audiobookcompanion;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A complete map written down for a test: {@code #book title}, {@code #audio name duration_ms}, then
 * {@code file \t ms \t block \t offset} per word, increasing in both (file, ms) and (block, offset). Broken lines are skipped.
 */
final class SyncMapText {
    private SyncMapText() {}

    static SyncMap read(InputStream in) throws IOException {
        String title = "";
        List<String> names = new ArrayList<>();
        List<Long> lengths = new ArrayList<>();
        List<long[]> words = new ArrayList<>();
        long[] last = {-1, -1, -1, -1};
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        for (String line; (line = reader.readLine()) != null;) {
            String[] p = line.split("\t");
            if (line.startsWith("#book") && p.length > 1) title = p[1];
            if (line.startsWith("#audio") && p.length > 1) {
                names.add(p[1]);
                lengths.add(p.length > 2 ? number(p[2]) : 0);
            }
            if (line.startsWith("#") || p.length < 4) continue;
            long[] w = {number(p[0]), number(p[1]), number(p[2]), number(p[3])};
            if (w[0] < 0 || w[1] < 0 || w[2] < 0 || w[3] < 0 || !names.isEmpty() && w[0] >= names.size()) continue;
            if (w[0] > Integer.MAX_VALUE || w[2] > Integer.MAX_VALUE || w[3] > Integer.MAX_VALUE) continue;
            if (w[0] < last[0] || w[0] == last[0] && w[1] < last[1] || w[2] < last[2] || w[2] == last[2] && w[3] < last[3]) continue;
            words.add(last = w);
        }
        return new SyncMap(title, List.copyOf(names), lengths.stream().mapToLong(l -> l).toArray(), ints(words, 0),
                words.stream().mapToLong(w -> w[1]).toArray(), ints(words, 2), ints(words, 3), words.size(), null);
    }

    private static int[] ints(List<long[]> words, int field) { return words.stream().mapToInt(w -> (int) w[field]).toArray(); }

    private static long number(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
