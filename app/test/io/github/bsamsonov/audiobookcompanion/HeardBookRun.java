package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.TocEntry;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;

/** java -cp build/test:../kit/build/test io.github.bsamsonov.audiobookcompanion.HeardBookRun tokens.tsv|words kept by the app [out.txt] */
final class HeardBookRun {
    private static final HeardBook.Labels LABELS = new HeardBook.Labels() {
        public String file(int n) { return "File " + n; }
        public String gap(long ms) { return ms < 0 ? "[Gap]" : "[Gap " + ms + " ms]"; }
    };

    public static void main(String[] args) throws Exception {
        Path input = Path.of(args[0]);
        List<String> names = new ArrayList<>();
        List<Long> sizes = new ArrayList<>();
        try (BufferedReader in = Files.newBufferedReader(input, StandardCharsets.UTF_8)) {
            for (String line; (line = in.readLine()) != null;) {
                if (line.startsWith("#file\t")) names.add(line.split("\t", 3)[2]);
                if (!line.startsWith("#audio\t")) continue;
                names.add(line.split("\t")[1]);
                sizes.add(Long.parseLong(line.split("\t")[2]));
            }
        }
        String title = input.getFileName().toString().replaceFirst("\\.tokens\\.tsv$", "");
        HeardText heard = new HeardText(title, names, sizes.isEmpty() ? new long[names.size()]
                : sizes.stream().mapToLong(Long::longValue).toArray());
        if (!sizes.isEmpty()) {
            try (var in = Files.newInputStream(input)) {
                if (!heard.read(in)) throw new IllegalArgumentException("damaged");
            }
        } else try (BufferedReader in = Files.newBufferedReader(input, StandardCharsets.UTF_8)) {
            HeardText.Stretch stretch = null;
            List<String> tokens = new ArrayList<>();
            List<Long> times = new ArrayList<>();
            int file = -1;
            long start = 0, last = 0;
            for (String line; (line = in.readLine()) != null;) {
                if (line.startsWith("#file\t")) {
                    if (stretch != null) append(heard, stretch, tokens, times, start, last, true);
                    stretch = heard.begin(++file, 0);
                    start = last = 0;
                } else if (line.startsWith("#piece\t")) {
                    long next = Long.parseLong(line.substring(7));
                    if (!tokens.isEmpty()) append(heard, stretch, tokens, times, start, next, false);
                    start = last = next;
                } else {
                    int tab = line.indexOf('\t');
                    last = Long.parseLong(line.substring(0, tab));
                    times.add(last);
                    tokens.add(line.substring(tab + 1));
                }
            }
            if (stretch != null) append(heard, stretch, tokens, times, start, last, true);
        }
        List<HeardText.Part> parts = heard.snapshot();
        long[] durations = new long[names.size()];
        for (int i = 0; i < durations.length; i++) durations[i] = heard.duration(i);
        long before = System.nanoTime();
        HeardBook book = HeardBook.of(title, names, durations, parts, LABELS);
        double elapsed = (System.nanoTime() - before) / 1e6;
        List<Integer> lengths = new ArrayList<>();
        for (Block block : book.book.blocks) {
            if (block.kind != Block.PARAGRAPH) continue;
            int count = 0;
            for (Matcher m = BookWords.WORD.matcher(block.text); m.find();) count++;
            if (count > 0) lengths.add(count);
        }
        lengths.sort(Integer::compare);
        int n = lengths.size();
        double median = n == 0 ? 0 : (lengths.get((n - 1) / 2) + lengths.get(n / 2)) / 2.0;
        System.out.printf(Locale.ROOT, "%d words, %d mapped, %d paragraphs, median %.1f, 90%% %d, max %d; build %.1f ms%n",
                heard.wordCount(), book.map.size(), n, median, n == 0 ? 0 : lengths.get((int) Math.ceil(n * .9) - 1),
                n == 0 ? 0 : lengths.get(n - 1), elapsed);
        for (TocEntry entry : book.book.toc) {
            long[] at = book.timeOf(entry);
            System.out.printf(Locale.ROOT, "%2d %8.3fs %s%n", at[0] + 1, at[1] / 1000.0, entry.title);
        }
        if (args.length > 1) {
            try (BufferedWriter out = Files.newBufferedWriter(Path.of(args[1]), StandardCharsets.UTF_8)) {
                for (Block block : book.book.blocks) {
                    out.write(block.text);
                    out.write("\n\n");
                }
            }
        }
    }

    private static void append(HeardText heard, HeardText.Stretch stretch, List<String> tokens, List<Long> times,
                               long start, long to, boolean toEnd) {
        float[] seconds = new float[times.size()];
        for (int i = 0; i < seconds.length; i++) seconds[i] = (times.get(i) - start) / 1000f;
        heard.add(stretch, HeardText.words(tokens.toArray(new String[0]), seconds, start), to, toEnd);
        tokens.clear();
        times.clear();
    }
}
