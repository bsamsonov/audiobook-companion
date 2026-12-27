package io.github.bsamsonov.listenreadheard;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Stretches of audio listened to, in playing order. */
public abstract class Listened<S extends Listened.Stretch> {
    public record Point(int file, long ms) {}

    /** A run starts at the MP3 frame before the place it is asked for. */
    public static final long JOIN_MS = 60;

    /** Only its name is public, for {@code Listened<?>}: what it holds is for this module. */
    public static class Stretch {
        final int file;
        final long from;
        long to;
        boolean toEnd;

        Stretch(int file, long from) {
            this.file = file;
            this.from = from;
            to = from;
        }
    }

    private static final long LENGTH_DIFFERS_MS = 1000;

    public final List<String> names;
    public final long[] sizes;
    final long[] durations;
    final List<S> stretches = new ArrayList<>();

    Listened(List<String> names, long[] sizes) {
        this.names = List.copyOf(names);
        this.sizes = sizes.clone();
        durations = new long[sizes.length];
    }

    /** The line of an audio file at the top of a saved file. A name may have tabs in it: the numbers are found from the end. */
    public record AudioLine(String name, String size, String duration) {
        private static final String START = "#audio\t";

        public static boolean is(String line) { return line.startsWith(START); }

        public static AudioLine parse(String line) {
            int durationAt = line.lastIndexOf('\t'), sizeAt = line.lastIndexOf('\t', durationAt - 1);
            if (!is(line) || sizeAt < START.length()) throw new IllegalArgumentException("Not an audio line");
            return new AudioLine(line.substring(START.length(), sizeAt), line.substring(sizeAt + 1, durationAt), line.substring(durationAt + 1));
        }

        /** The length of the file, 0 if it is not known. */
        public long ms() {
            long ms = Long.parseLong(duration);
            if (ms < 0) throw new IllegalArgumentException("Negative duration");
            return ms;
        }
    }

    final String audioLine(int f) {
        return AudioLine.START + savedName(f) + "\t" + sizes[f] + "\t" + durations[f] + "\n";
    }

    public final boolean sameAudio(AudioLine line, int f) {
        return line.name.equals(savedName(f)) && Long.parseLong(line.size) == sizes[f];
    }

    /** The name of an audio file as it is written in the saved file. */
    String savedName(int f) { return names.get(f); }

    /** The first line of the saved file. */
    public abstract String head();

    public abstract void write(OutputStream out) throws IOException;

    /** False, and nothing changes, if what is saved is damaged or belongs to something else. */
    public abstract boolean read(InputStream in) throws IOException;

    public int files() { return names.size(); }

    public synchronized long duration(int file) { return durations[file]; }

    public synchronized void setDuration(int file, long ms) { durations[file] = ms; }

    /**
     * The length counted by the sound itself. An MP3 joined from several tells only the length of its first part, and all the rest
     * of the book was looked for there. A little difference is usual and changes nothing: false.
     */
    public synchronized boolean counted(int file, long ms) {
        if (Math.abs(durations[file] - ms) <= LENGTH_DIFFERS_MS) return false;
        durations[file] = ms;
        return true;
    }

    final S insert(S s) {
        int i = 0;
        while (i < stretches.size() && before(stretches.get(i), s.file, s.from)) i++;
        stretches.add(i, s);
        return s;
    }

    static boolean before(Stretch s, int file, long ms) {
        return s.file < file || s.file == file && s.from <= ms;
    }

    /** Total audio covered, counting overlapping stretches just once. */
    public synchronized long covered() {
        long sum = 0, end = 0;
        int file = -1;
        for (Stretch s : stretches) {
            if (s.file != file) { file = s.file; end = 0; }
            long to = s.toEnd && durations[file] > 0 ? Math.max(s.from, durations[file]) : s.to;
            sum += Math.max(0, to - Math.max(end, s.from));
            end = Math.max(end, to);
        }
        return sum;
    }

    /** The first place from here on that has not been listened to; null if all has been listened to. */
    public synchronized Point missing(int file, long ms) {
        for (Stretch s : stretches) {
            if (s.file < file || s.file == file && !s.toEnd && s.to <= ms) continue;
            if (s.file > file || s.from > ms + JOIN_MS) break;
            ms = Math.max(ms, s.to);
            if (s.toEnd) {
                file++;
                ms = 0;
            }
        }
        return file < files() ? new Point(file, ms) : null;
    }

    /** A place so much earlier, but not in what has been listened to: a word is not cut in two, and the text begins before the voice. */
    public synchronized Point before(int file, long ms, long lead) {
        long start = ms - lead;
        if (start < lead / 2) start = 0;
        for (Stretch s : stretches) if (s.file == file && s.from <= ms) start = Math.max(start, s.to);
        return new Point(file, Math.min(start, ms));
    }

    /** Where the last stretch of this file ends, if that is after this place; or the place itself. */
    public synchronized long heardTo(int file, long ms) {
        for (Stretch s : stretches) if (s.file == file) ms = Math.max(ms, s.to);
        return ms;
    }

    /** Whether a stretch ends here. */
    public synchronized boolean endsAt(int file, long ms) {
        for (Stretch s : stretches) if (s.file == file && s.to == ms) return true;
        return false;
    }

    /** Where the next stretch of this file begins. */
    public synchronized long nextFrom(int file, long ms) {
        for (Stretch s : stretches) if (s.file == file && s.from > ms) return s.from;
        return Long.MAX_VALUE;
    }

    public boolean covers(int file, long ms) {
        Point p = missing(file, ms);
        return p == null || p.file > file || p.ms > ms;
    }

    /** Whether everything from the word heard before this place up to the place has been listened to. */
    public boolean follows(long[] word, int file, long ms) {
        if (word == null || word[0] > file || word[0] == file && word[1] > ms) return false;
        Point p = missing((int) word[0], word[1]);
        return p == null || p.file > file || p.file == file && p.ms > ms;
    }

    /** Milliseconds from one place to a later one; a file of unknown length counts as nothing. */
    public synchronized long between(int file, long ms, Point to) {
        long sum = to.ms - ms;
        for (int f = file; f < to.file; f++) sum += durations[f];
        return sum;
    }
}
