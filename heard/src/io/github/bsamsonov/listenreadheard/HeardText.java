package io.github.bsamsonov.listenreadheard;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.RandomAccess;
import java.util.regex.Matcher;

/** Recognised text and its audio, kept independently of the way it is laid out as a book. */
public final class HeardText extends Listened<HeardText.Stretch> {
    public record Word(String before, String text, String after, long start, long first, long last) {}

    public record Part(int file, long from, long to, boolean toEnd, List<Word> words) {
        public Part {
            if (!(words instanceof Chunks)) words = List.copyOf(words);
        }
    }

    public static final class Stretch extends Listened.Stretch {
        private final List<List<Word>> chunks = new ArrayList<>();
        private int count;
        private Part snapshot;

        private Stretch(int file, long from) { super(file, from); }

        private void append(List<Word> words) {
            if (!words.isEmpty()) {
                chunks.add(List.copyOf(words));
                count += words.size();
            }
        }

        private Part part() {
            if (snapshot == null) snapshot = new Part(file, from, to, toEnd, new Chunks(chunks));
            return snapshot;
        }
    }

    /** A snapshot shares the immutable pieces, even when the stretch is still growing. */
    private static final class Chunks extends AbstractList<Word> implements RandomAccess {
        private final List<List<Word>> chunks;
        private final int[] ends;

        Chunks(List<List<Word>> chunks) {
            this.chunks = List.copyOf(chunks);
            ends = new int[chunks.size() + 1];
            for (int i = 0; i < chunks.size(); i++) ends[i + 1] = ends[i] + chunks.get(i).size();
        }

        @Override public int size() { return ends[ends.length - 1]; }

        @Override public Word get(int index) {
            if (index < 0 || index >= size()) throw new IndexOutOfBoundsException();
            int chunk = Arrays.binarySearch(ends, index + 1);
            chunk = chunk >= 0 ? chunk - 1 : -2 - chunk;
            return chunks.get(chunk).get(index - ends[chunk]);
        }
    }

    public final String title;

    public HeardText(String title, List<String> names, long[] sizes) {
        super(names, sizes);
        this.title = title;
    }

    synchronized Stretch begin(int file, long ms) {
        return insert(new Stretch(file, ms));
    }

    synchronized void add(Stretch s, List<Word> words, long to, boolean toEnd) {
        s.append(words);
        s.to = Math.max(s.to, to);
        s.toEnd = toEnd;
        s.snapshot = null;
    }

    public synchronized int wordCount() {
        int count = 0;
        for (Stretch s : stretches) count += s.count;
        return count;
    }

    public synchronized List<Part> snapshot() {
        List<Part> parts = new ArrayList<>(stretches.size());
        for (Stretch s : stretches) parts.add(s.part());
        return List.copyOf(parts);
    }

    static List<Word> words(String[] tokens, float[] seconds, long pieceStartMs) {
        int length = 0;
        for (String token : tokens) length += token.length();
        long[] times = new long[length];
        StringBuilder text = new StringBuilder(length);
        for (int i = 0; i < tokens.length; i++) {
            long ms = pieceStartMs + Math.round(seconds[i] * 1000.0);
            for (int j = 0; j < tokens[i].length(); j++) {
                char c = tokens[i].charAt(j);
                if (c == '_' || c == '*') continue;
                if (c == '\u2581' || Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                    c = ' ';
                    if (text.length() > 0 && text.charAt(text.length() - 1) == ' ') continue;
                }
                times[text.length()] = ms;
                text.append(c);
            }
        }
        return List.copyOf(split(text, (before, word, after, first, last) -> new Word(before, word, after,
                times[first], times[first], times[last])));
    }

    /** first, last: the characters of the word in the text. */
    interface Maker { Word word(String before, String word, String after, int first, int last); }

    static List<Word> split(CharSequence text, Maker maker) {
        List<Word> words = new ArrayList<>();
        Matcher m = BookWords.WORD.matcher(text);
        int before = 0;
        boolean found = m.find();
        while (found) {
            int start = m.start(), end = m.end();
            found = m.find();
            int after = found ? m.start() : text.length();
            for (int i = end; i < after; i++) {
                if (text.charAt(i) == ' ') {
                    after = i;
                    break;
                }
            }
            // A quote following a space starts the next word.
            words.add(maker.word(text.subSequence(before, start).toString(), text.subSequence(start, end).toString(),
                    text.subSequence(end, after).toString(), start, end - 1));
            before = after;
        }
        return words;
    }

    static List<Word> corrected(List<Word> words, float[] piece, int rate, long pieceStartMs) {
        HeardWords heard = new HeardWords();
        for (Word word : words) heard.add(0, word.first - pieceStartMs);
        WordTimes.correct(heard, piece, rate, pieceStartMs);
        List<Word> corrected = new ArrayList<>(words.size());
        for (int i = 0; i < words.size(); i++) {
            Word w = words.get(i);
            corrected.add(new Word(w.before, w.text, w.after, heard.times[i], w.first, w.last));
        }
        return List.copyOf(corrected);
    }

    /** Takes long: the words are looked for without the lock, the screen asks for the places all the time. */
    public void into(LiveMap live) {
        List<Part> parts;
        synchronized (this) {
            for (int f = 0; f < files(); f++) if (durations[f] > 0) live.setDuration(f, durations[f]);
            parts = snapshot();
        }
        if (parts.isEmpty()) live.rebuild();
        for (Part part : parts) find(part.words, live, part.file, part.from, part.to, part.toEnd);
    }

    private static void find(List<Word> words, LiveMap live, int file, long from, long to, boolean toEnd) {
        MapRun run = live.run(file, from);
        LiveMap.Stretch stretch = live.begin(file, from);
        HeardWords piece = new HeardWords();
        for (Word word : words) {
            piece.add(live.book().id(word.text), word.start);
            if (piece.size == 60) {
                run.add(piece);
                piece.size = 0;
            }
        }
        if (piece.size > 0) run.add(piece);
        live.update(stretch, run, to, toEnd);
    }

    /**
     * The same for a map that knows some of the sound: only what is missing in it is taken from here, as if it was listened to now.
     * Returns how many words were taken, -1 if nothing is missing.
     */
    public int fill(LiveMap live) {
        int taken = -1;
        for (Part part : snapshot()) {
            long ms = part.from;
            for (;;) {
                Point gap = live.missing(part.file, ms);
                if (gap == null || gap.file() != part.file || gap.ms() >= part.to) break;
                long next = live.nextFrom(part.file, gap.ms()), to = Math.min(next, part.to);
                List<Word> words = new ArrayList<>();
                // The last word may begin a little after the end of what was listened to
                for (Word word : part.words) if (word.start >= gap.ms() && (word.start < to || to == part.to)) words.add(word);
                find(words, live, part.file, gap.ms(), to, part.toEnd && next == Long.MAX_VALUE);
                taken = Math.max(taken, 0) + words.size();
                ms = to;
            }
        }
        return taken;
    }

    @Override public String head() { return "#heard\t1"; }

    @Override String savedName(int f) { return escape(names.get(f)); }

    public synchronized void write(OutputStream out) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        writer.write(head() + "\n");
        for (int f = 0; f < files(); f++) writer.write(audioLine(f));
        for (Part p : snapshot()) {
            writer.write("#part\t" + p.file + "\t" + p.from + "\t" + p.to + "\t" + (p.toEnd ? 1 : 0) + "\n");
            for (Word w : p.words) {
                writer.write(escape(w.before) + "\t" + escape(w.text) + "\t" + escape(w.after) + "\t"
                        + w.start + "\t" + w.first + "\t" + w.last + "\n");
            }
        }
        writer.write("#end\n");
        writer.flush();
    }

    /** Only publish a fully read file that belongs to the same audio. */
    public synchronized boolean read(InputStream in) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8.newDecoder()));
        List<Stretch> read = new ArrayList<>();
        long[] lengths = new long[durations.length];
        try {
            if (!head().equals(reader.readLine())) return false;
            for (int f = 0; f < files(); f++) {
                String line = reader.readLine();
                if (line == null) return false;
                AudioLine audio = AudioLine.parse(line);
                if (!sameAudio(audio, f)) return false;
                lengths[f] = audio.ms();
            }
            Stretch s = null;
            List<Word> words = new ArrayList<>();
            for (;;) {
                reader.mark(8);
                String line = reader.readLine();
                if (line == null) return false;
                if (line.equals("#end") || line.startsWith("#part\t")) {
                    if (s != null) s.append(HeardBytes.repaired(words));
                    words.clear();
                    if (line.equals("#end")) {
                        // The end marker itself must be a complete line.
                        reader.reset();
                        for (int i = 0; i < line.length(); i++) reader.read();
                        int newline = reader.read();
                        if (newline == '\r') newline = reader.read();
                        if (newline != '\n' || reader.read() != -1) return false;
                        System.arraycopy(lengths, 0, durations, 0, lengths.length);
                        stretches.clear();
                        stretches.addAll(read);
                        return true;
                    }
                    String[] p = line.split("\t", -1);
                    if (p.length != 5) return false;
                    Stretch next = new Stretch(Integer.parseInt(p[1]), nonnegative(p[2]));
                    next.to = nonnegative(p[3]);
                    if (next.file < 0 || next.file >= files() || next.to < next.from
                            || !p[4].equals("0") && !p[4].equals("1")
                            || s != null && !before(s, next.file, next.from)) return false;
                    next.toEnd = p[4].equals("1");
                    read.add(s = next);
                } else {
                    String[] w = line.split("\t", -1);
                    if (s == null || w.length != 6) return false;
                    Word word = new Word(unescape(w[0]), unescape(w[1]), unescape(w[2]),
                            nonnegative(w[3]), nonnegative(w[4]), nonnegative(w[5]));
                    if (!BookWords.isWord(word.text) || word.first > word.last
                            || BookWords.hasWord(word.before) || BookWords.hasWord(word.after)) return false;
                    words.add(word);
                }
            }
        } catch (IllegalArgumentException | CharacterCodingException e) {
            return false;
        }
    }

    private static long nonnegative(String s) {
        long n = Long.parseLong(s);
        if (n < 0) throw new IllegalArgumentException("Negative time");
        return n;
    }

    public static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
    }

    public static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                if (++i == s.length()) throw new IllegalArgumentException("Incomplete escape");
                c = switch (s.charAt(i)) {
                    case '\\' -> '\\';
                    case 't' -> '\t';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    default -> throw new IllegalArgumentException("Bad escape");
                };
            }
            value.append(c);
        }
        return value.toString();
    }
}
