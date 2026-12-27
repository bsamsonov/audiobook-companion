package io.github.bsamsonov.listenreadheard;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A sync map that is made while the book plays: stretches of audio that have been listened to, with the words found in them.
 * The stretches do not overlap and are kept in playing order. Thread-safe; the screen reads {@link #snapshot()}.
 */
public final class LiveMap extends Listened<LiveMap.Stretch> {
    public static final class Stretch extends Listened.Stretch {
        private long[] times = {};
        private int[] places = {};
        /**
         * Whether its words tell what is around it. Not if there are none, or if they are in doubt: they may be a quotation in
         * something that is not in the text. As of the last {@link #weigh}.
         */
        private boolean tells;

        private Stretch(int file, long from) { super(file, from); }
    }

    /** A word this near after the wanted one is where the wanted one is heard. */
    private static final int NEAR_WORDS = 40;
    /** The search aims at a place so many words before the wanted one, and listens on from there. */
    private static final int LEAD_WORDS = 30;
    /** So many words tell the pace of the voice; it may differ so many times from that of the whole book and audio. */
    private static final int RATE_WORDS = 50;
    /** Words at the start of a file that may stay unheard: "Chapter Three: Prax" and a name. */
    private static final int START_WORDS = 12;
    private static final double PACE_DIFFERS = 1.3;
    /** Words are in doubt when for each of them so much sound around was listened to: a voice needs half a second for one. */
    private static final long SPARSE_MS = 5000;

    private final BookWords book;
    private final String title;
    private volatile SyncMap snapshot;
    private int givenUp;

    /** sizes: of the audio files, in bytes. */
    public LiveMap(BookWords book, String title, List<String> names, long[] sizes) {
        super(names, sizes);
        this.book = book;
        this.title = title.replaceAll("\\s+", " ");
        rebuild();
    }

    public BookWords book() { return book; }
    public SyncMap snapshot() { return snapshot; }

    /** How many times words found before were given up or came to be in doubt: what could not be looked for then may be found now. */
    synchronized int givenUp() { return givenUp; }

    // ---------------------------------------------------------------- adding

    synchronized Stretch begin(int file, long ms) {
        return insert(new Stretch(file, ms));
    }

    /** The words found in the stretch so far; it has been listened to up to {@code to}. */
    synchronized void update(Stretch s, MapRun run, long to, boolean toEnd) {
        s.times = new long[run.size()];
        s.places = new int[run.size()];
        for (int i = 0; i < run.size(); i++) {
            s.times[i] = run.time(i);
            s.places[i] = run.place(i);
        }
        run.giveUpOthers();
        s.to = Math.max(s.to, to);
        s.toEnd = toEnd;
        rebuild();
    }

    /** A new run for the audio from this place on: the words before and after it bound the part of the book it looks in. */
    synchronized MapRun run(int file, long ms) {
        int low = 0, high = book.size(), expected = -1;
        List<Stretch> before = new ArrayList<>(), after = new ArrayList<>();
        for (Stretch s : stretches) if (s.places.length > 0) (before(s, file, ms) ? before : after).add(s);
        for (Stretch s : stretches) {
            if (before(s, file, ms)) {
                if (s.places.length > 0) low = s.places[s.places.length - 1] + 1;
                boolean adjacent = s.file == file ? s.to >= ms - JOIN_MS : s.file == file - 1 && s.toEnd && ms <= JOIN_MS;
                expected = adjacent && low > 0 ? low : -1;
            } else if (s.places.length > 0) {
                high = s.places[0];
                break;
            }
        }
        return new MapRun(book, low, Math.max(low, high), expected, new Around(before, after));
    }

    /** The stretches with words before and after a run in the sound, as they were when it began. */
    private final class Around implements MapRun.Others {
        private final List<Stretch> before, after;

        Around(List<Stretch> before, List<Stretch> after) {
            this.before = before;
            this.after = after;
        }

        @Override public int against(int first, int last) {
            synchronized (LiveMap.this) {
                int count = 0;
                for (Stretch s : before) if (s.tells) count += s.places.length - from(s, first);
                for (Stretch s : after) if (s.tells) count += from(s, last + 1);
                return count;
            }
        }

        @Override public int doubtful(int first, int last) {
            synchronized (LiveMap.this) {
                int count = 0;
                for (Stretch s : before) if (!s.tells) count += s.places.length - from(s, first);
                for (Stretch s : after) if (!s.tells) count += from(s, last + 1);
                return count;
            }
        }

        @Override public int against(int first, int last, int[] places, int size) {
            synchronized (LiveMap.this) {
                int count = 0;
                for (Stretch s : before) if (s.tells) count += without(s, from(s, first), s.places.length, places, size);
                for (Stretch s : after) if (s.tells) count += without(s, 0, from(s, last + 1), places, size);
                return count;
            }
        }

        private int without(Stretch s, int from, int to, int[] places, int size) {
            int count = 0;
            for (int i = from; i < to; i++) if (Arrays.binarySearch(places, 0, size, s.places[i]) < 0) count++;
            return count;
        }

        @Override public int after(int last) {
            synchronized (LiveMap.this) {
                for (Stretch s : after) {   // also those in doubt: they give way only to more words, see MapRun.move
                    int i = from(s, last + 1);
                    if (i < s.places.length) return s.places[i];
                }
                return book.size();
            }
        }

        @Override public void giveUp(int first, int last) {
            synchronized (LiveMap.this) {
                boolean changed = false;
                for (Stretch s : before) changed |= keep(s, 0, from(s, first));
                for (Stretch s : after) changed |= keep(s, from(s, last + 1), s.places.length);
                if (changed) givenUp++;
            }
        }

        /** The number of the first mark of the stretch at this word or after it. */
        private int from(Stretch s, int word) {
            int i = Arrays.binarySearch(s.places, word);
            return i < 0 ? -1 - i : i;
        }

        private boolean keep(Stretch s, int from, int to) {
            if (from == 0 && to == s.places.length) return false;
            s.times = Arrays.copyOfRange(s.times, from, to);
            s.places = Arrays.copyOfRange(s.places, from, to);
            return true;
        }
    }

    /** Where the word is heard: its own time or that of one soon after it; null if not known. */
    public Point timeOf(int word) {
        Found found = find(word);
        return found == null ? null : found.at;
    }

    /** word: the one whose time it is. */
    record Found(int word, Point at) {}

    /** The same with the word that was made out. */
    synchronized Found find(int word) {
        for (Stretch s : stretches) {
            int i = Arrays.binarySearch(s.places, word);
            if (i < 0) i = -1 - i;
            if (i < s.places.length && s.places[i] - word <= NEAR_WORDS && (i > 0 || s.places[i] - word <= unheardBefore(s))) {
                // Not made out at the start of a file: it is played from its start
                boolean start = i == 0 && s.places[0] - word > 3 && unheardBefore(s) == START_WORDS;
                return new Found(s.places[i], new Point(s.file, start ? 0 : s.times[i]));
            }
        }
        return null;
    }

    /**
     * So many words before the first one of the stretch cannot be heard before it: the sound up to there has been listened to,
     * and they were not made out. Often it is the heading and a name at the start of a file.
     */
    private int unheardBefore(Stretch first) {
        long from = first.from;
        for (int i = stretches.indexOf(first) - 1; i >= 0 && from > JOIN_MS; i--) {
            Stretch s = stretches.get(i);
            if (s.file != first.file || from - s.to > JOIN_MS) return 3;
            if (s.places.length > 0) return NEAR_WORDS;
            from = s.from;
        }
        return from <= JOIN_MS ? START_WORDS : 3;
    }

    /** The first word of the book that is heard; -1 if none is found for certain, or the sound before it has not all been listened to. */
    synchronized int firstHeard() {
        Point end = new Point(0, 0);
        for (Stretch s : stretches) {
            if (s.file != end.file() || s.from - end.ms() > JOIN_MS) return -1;
            if (s.tells) return s.places[0];
            end = s.toEnd ? new Point(s.file + 1, 0) : new Point(s.file, s.to);
        }
        return -1;
    }

    /** The last word of the book that is heard; -1 if none is found for certain, or the sound after it has not all been listened to. */
    synchronized int lastHeard() {
        for (int i = stretches.size() - 1; i >= 0; i--) {
            Stretch s = stretches.get(i);
            if (s.tells) return missing(s.file, s.from) == null ? s.places[s.places.length - 1] : -1;
        }
        return -1;
    }

    /** Whether any words of the text are found for certain. */
    synchronized boolean tells() {
        for (Stretch s : stretches) if (s.tells) return true;
        return false;
    }

    /** How many stretches without a word of the text, or with doubtful ones, lie between the words found before and after this one. */
    synchronized int emptyAround(int word) {
        int empty = 0;
        for (Stretch s : stretches) {
            if (!s.tells) empty++;
            else if (s.places[s.places.length - 1] < word) empty = 0;
            else break;
        }
        return empty;
    }

    /** The end of the last stretch with words before this one; -1 if there is none. */
    synchronized int foundBefore(int word) {
        int found = -1;
        for (Stretch s : stretches) {
            if (!s.tells) continue;
            int last = s.places[s.places.length - 1];
            if (last >= word) break;
            found = last;
        }
        return found;
    }

    /** Whether the place is after all the words found that come before this one, and before the others. */
    synchronized boolean fits(int word, Point p) {
        for (Stretch s : stretches) {
            if (s.tells && before(s, p.file(), p.ms()) != s.places[s.places.length - 1] < word) return false;
        }
        return true;
    }

    /** Where the word is if the whole text is read at one pace, whatever is found or listened to. length: as below. */
    Point evenly(int word, java.util.function.IntToLongFunction length) {
        double all = 0;
        for (long size : sizes) all += size;
        return place(all / Math.max(1, book.size()) * Math.max(0, word - LEAD_WORDS), length);
    }

    /** The place with so much of the sizes of the files before it. */
    private Point place(double x, java.util.function.IntToLongFunction length) {
        int file = 0;
        while (file < sizes.length - 1 && x >= sizes[file]) x -= sizes[file++];
        return new Point(file, sizes[file] <= 0 ? 0 : (long) (x / sizes[file] * length.applyAsLong(file)));
    }

    /**
     * Where to look for the word, by its place among the words already found and the sizes of the files. null: there is nothing
     * left to listen to between the words found around it. length: of a file, 0 if it is not known; must be quick.
     */
    Point guess(int word, java.util.function.IntToLongFunction length) { return guess(word, length, p -> p); }

    /** past: a place itself, or the first one after it where listening makes sense, null if there is none. */
    public synchronized Point guess(int word, java.util.function.IntToLongFunction length, java.util.function.UnaryOperator<Point> past) {
        double lowAt = 0, highAt = 0;
        for (long size : sizes) highAt += size;
        int low = 0, high = book.size();
        Point after = new Point(0, 0);
        Stretch before = null, next = null;
        double spokenSize = 0;
        int spokenWords = 0;
        for (Stretch s : stretches) {
            if (!s.tells) continue;
            spokenSize += at(s.file, s.times[s.places.length - 1], length) - at(s.file, s.times[0], length);
            spokenWords += s.places[s.places.length - 1] - s.places[0];
        }
        for (Stretch s : stretches) {
            if (!s.tells) continue;
            int last = s.places.length - 1;
            if (s.places[last] < word) {
                low = s.places[last];
                lowAt = at(s.file, s.times[last], length);
                before = s;
                after = new Point(s.file, s.to);
                if (s.toEnd) after = new Point(s.file + 1, 0);
            } else {
                if (s.places[0] <= word) return null;   // inside a stretch, and not read there
                high = s.places[0];
                highAt = at(s.file, s.times[0], length);
                next = s;
                break;
            }
        }
        int target = Math.max(low, word - LEAD_WORDS);
        double perWord = (highAt - lowAt) / Math.max(1, high - low), x = lowAt + perWord * (target - low);
        if ((before == null) != (next == null) && spokenWords >= RATE_WORDS && spokenSize > 0) {
            // The folder may hold only a part of the book: then the pace of the voice tells more than the ends of the book
            double spoken = spokenSize / spokenWords;
            if (perWord < spoken / PACE_DIFFERS || perWord > spoken * PACE_DIFFERS) {
                x = before != null ? lowAt + spoken * (target - low) : highAt - spoken * (high - target);
                double all = 0;
                for (long size : sizes) all += size;
                x = Math.max(0, Math.min(x, all * 0.99));
            }
        }
        Point even = place(x, length);
        int file = even.file();
        long ms = even.ms();
        if (file < after.file() || file == after.file() && ms < after.ms()) {
            file = after.file();
            ms = after.ms();
        }
        // Tried here before, and nothing was found
        Point p = file < files() ? past(missing(file, ms), past) : null;
        if (p == null || next != null && (p.file() > next.file || p.file() == next.file && p.ms() >= next.from)) {
            p = past(missing(after.file(), after.ms()), past);
            if (p == null || next != null && (p.file() > next.file || p.file() == next.file && p.ms() >= next.from)) return null;
        }
        return p;
    }

    private static Point past(Point p, java.util.function.UnaryOperator<Point> past) { return p == null ? null : past.apply(p); }

    private double at(int file, long ms, java.util.function.IntToLongFunction length) {
        double x = 0;
        for (int f = 0; f < file; f++) x += sizes[f];
        long all = length.applyAsLong(file);
        return x + (all > 0 ? (double) sizes[file] * ms / all : 0);
    }

    // ---------------------------------------------------------------- the map for the screen

    public synchronized void rebuild() {
        weigh();
        int n = 0;
        for (Stretch s : stretches) n += s.places.length;
        int[] files = new int[n], blocks = new int[n], offsets = new int[n], breaks = new int[n];
        long[] times = new long[n];
        int size = 0, parts = 0, place = -1;
        boolean open = false, doubt = false;
        Stretch before = null;
        for (Stretch s : stretches) {
            open |= !joined(before, s);
            before = s;
            for (int i = 0; i < s.places.length; i++) {
                int j = s.places[i];
                if (j <= place || size > 0 && files[size - 1] == s.file && times[size - 1] > s.times[i]) continue;
                // Two quotations: what is between them in the text is not known to be missing in the sound
                if (open || (doubt || !s.tells) && j - place > NEAR_WORDS) breaks[parts++] = size;
                open = false;
                doubt = !s.tells;
                place = j;
                files[size] = s.file;
                times[size] = s.times[i];
                blocks[size] = book.block(j);
                offsets[size++] = book.offset(j);
            }
        }
        snapshot = new SyncMap(title, names, durations.clone(), files, times, blocks, offsets, size, Arrays.copyOf(breaks, parts));
    }

    /** Finds the stretches whose words are in doubt, by all the sound listened to without a gap around them. */
    private void weigh() {
        for (int start = 0, end; start < stretches.size(); start = end) {
            long listened = 0;
            int found = 0;
            for (end = start; end < stretches.size() && (end == start || joined(stretches.get(end - 1), stretches.get(end))); end++) {
                listened += stretches.get(end).to - stretches.get(end).from;
                found += stretches.get(end).places.length;
            }
            boolean doubtful = found < MapRun.ENOUGH_FOR_OTHERS && listened > found * SPARSE_MS;
            for (Stretch s : stretches.subList(start, end)) {
                boolean told = s.tells;
                s.tells = s.places.length > 0 && !doubtful;
                if (told && !s.tells && s.places.length > 0) givenUp++;
            }
        }
    }

    /** Whether there is nothing between the two that has not been listened to. */
    private static boolean joined(Stretch before, Stretch s) {
        return before != null && (before.file == s.file ? s.from - before.to <= JOIN_MS
                : before.file == s.file - 1 && before.toEnd && s.from <= JOIN_MS);
    }

    // ---------------------------------------------------------------- the file

    /** The first line of a map, whatever its text is. */
    public record Head(int words, long fingerprint) {
        private static final String START = "#live\t2\t";

        public static boolean is(String line) { return line.startsWith(START); }

        public static Head parse(String line) {
            String[] fields = line.split("\t", -1);
            if (!is(line) || fields.length != 4) throw new IllegalArgumentException("Not the head of a map");
            Head head = new Head(Integer.parseInt(fields[2]), Long.parseUnsignedLong(fields[3], 16));
            if (head.words < 0) throw new IllegalArgumentException("Negative number of words");
            return head;
        }
    }

    @Override public String head() { return Head.START + book.size() + "\t" + Long.toHexString(book.fingerprint()); }

    public synchronized void write(OutputStream out) throws IOException {
        StringBuilder b = new StringBuilder(head()).append('\n');
        for (int f = 0; f < names.size(); f++) b.append(audioLine(f));
        for (Stretch s : stretches) {
            b.append("#part\t").append(s.file).append('\t').append(s.from).append('\t').append(s.to).append('\t')
                    .append(s.toEnd ? 1 : 0).append('\n');
            for (int i = 0; i < s.places.length; i++) b.append(s.times[i]).append('\t').append(s.places[i]).append('\n');
            out.write(b.toString().getBytes(StandardCharsets.UTF_8));
            b.setLength(0);
        }
        b.append("#end\n");
        out.write(b.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** False, and nothing read, if the file is damaged or was made for another text or other audio. */
    public synchronized boolean read(InputStream in) throws IOException {
        return read(in, head(), book.size(), true);
    }

    /** The structure of a map for another text can be checked without reading it into this book. */
    public boolean validOtherText(InputStream in, String head, int words) throws IOException {
        return read(in, head, words, false);
    }

    private boolean read(InputStream in, String head, int words, boolean publish) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8.newDecoder()));
        List<Stretch> read = new ArrayList<>();
        long[] lengths = new long[durations.length];
        try {
            if (!head.equals(reader.readLine())) return false;
            for (int f = 0; f < names.size(); f++) {
                AudioLine audio = AudioLine.parse(reader.readLine());
                if (!sameAudio(audio, f)) return false;
                lengths[f] = audio.ms();
            }
            HeardWords marks = new HeardWords();
            Stretch s = null;
            for (;;) {
                reader.mark(8);
                String line = reader.readLine();
                if (line == null) return false;
                boolean end = line.equals("#end");
                if (line.startsWith("#part\t") || end) {
                    if (s != null) {
                        s.times = Arrays.copyOf(marks.times, marks.size);
                        s.places = Arrays.copyOf(marks.ids, marks.size);
                    }
                    if (end) {
                        reader.reset();
                        for (int i = 0; i < line.length(); i++) reader.read();
                        int newline = reader.read();
                        if (newline == '\r') newline = reader.read();
                        if (newline != '\n' || reader.read() != -1) return false;
                        if (publish) {
                            System.arraycopy(lengths, 0, durations, 0, lengths.length);
                            stretches.clear();
                            stretches.addAll(read);
                            rebuild();
                        }
                        return true;
                    }
                    String[] p = line.split("\t", -1);
                    if (p.length != 5) return false;
                    Stretch next = new Stretch(Integer.parseInt(p[1]), Long.parseLong(p[2]));
                    next.to = Long.parseLong(p[3]);
                    if (next.file < 0 || next.file >= names.size() || next.from < 0 || next.to < next.from
                            || !p[4].equals("0") && !p[4].equals("1")
                            || s != null && !before(s, next.file, next.from)) return false;
                    next.toEnd = p[4].equals("1");
                    read.add(s = next);
                    marks.size = 0;
                } else {
                    int tab = line.indexOf('\t'), place = Integer.parseInt(line.substring(tab + 1));
                    if (s == null || place < 0 || place >= words) return false;
                    long time = Long.parseLong(line.substring(0, tab));
                    if (time < 0) return false;
                    marks.add(place, time);
                }
            }
        } catch (RuntimeException | java.nio.charset.CharacterCodingException e) {
            return false;
        }
    }
}
