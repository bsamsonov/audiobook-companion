package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.Position;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;

/**
 * The place in a book that is read aloud, as the phone keeps it and as the file beside the book has it: one place, of the one who
 * read last. Written by the rules of {@link FolderPlace}.
 *
 * @param stamp  the number of the installation and the time of the change, "0123456789abcdef:123": another place is known by it.
 *               Clocks of phones are not to be trusted, the times are never compared.
 * @param place  the place in {@link AloudText#text}
 * @param length of that text
 * @param words  the words from the place on, to find it in another edition of the book
 */
public record AloudPlace(String stamp, int block, int offset, int place, int length, String words) {
    private static final String HEAD = "#aloud\t1\n", END = "#end\n", SUFFIX = ".place.tsv";
    /** The words that are kept, and how many of them are enough when not all are found. */
    private static final int WORDS = 8, ENOUGH = 4;

    public enum Choice { NOTHING, WRITE, TAKE, FORGET }

    /** copy: null if it is damaged; foreign: written by something else or a newer version, not to be touched. */
    public record Found(AloudPlace copy, boolean foreign) {}

    public AloudPlace {
        if (!stamp.matches("[0-9a-f]{16}:[0-9]{1,18}") || block < 0 || offset < 0 || place < 0 || place > length) throw new IllegalArgumentException("Bad place");
    }

    public static AloudPlace of(String phone, long now, AloudText text, Position p) {
        int place = text.place(p);
        return new AloudPlace(phone + ":" + now, p.block, p.offset, place, text.text.length(), words(text.text, place));
    }

    private static String words(String text, int place) {
        List<String> words = new ArrayList<>();
        for (Matcher m = BookWords.WORD.matcher(text).region(place, text.length()); words.size() < WORDS && m.find();) words.add(BookWords.norm(m.group()));
        return String.join(" ", words);
    }

    /** The name of the file for the book: {@code Emma.fb2.zip} has {@code Emma.place.tsv}. */
    public static String fileName(String book) { return baseName(book) + SUFFIX; }

    public static String baseName(String book) { return book.replaceFirst("(?i)(\\.fb2)?\\.[^.]+$", ""); }

    public int percent() { return length == 0 ? 0 : (int) (place * 100L / length); }

    boolean samePlace(AloudPlace other) { return block == other.block && offset == other.offset && length == other.length; }

    /** The place in this text; null if the text is empty. */
    public Position in(AloudText text) {
        if (text.text.isEmpty()) return null;
        if (length == text.text.length() && place == text.place(new Position(block, offset)) && words.equals(words(text.text, place))) return text.position(place);
        int near = length == 0 ? 0 : (int) ((long) place * text.text.length() / length);
        String[] all = words.isEmpty() ? new String[0] : words.split(" ");
        int at = nearest(text.text, all, all.length, near);
        if (at < 0 && all.length > ENOUGH) at = nearest(text.text, all, ENOUGH, near);
        return text.position(at < 0 ? near : at);
    }

    /** Where the text has the first {@code n} of the words; -1 if nowhere. */
    private static int nearest(String text, String[] words, int n, int near) {
        if (n == 0) return -1;
        int best = -1, count = 0;
        String[] last = new String[n];
        int[] starts = new int[n];
        for (Matcher m = BookWords.WORD.matcher(text); m.find();) {
            last[count % n] = BookWords.norm(m.group());
            starts[count++ % n] = m.start();
            boolean same = count >= n;
            for (int i = 0; same && i < n; i++) same = last[(count + i) % n].equals(words[i]);
            if (!same) continue;
            int start = starts[count % n];
            if (best >= 0 && Math.abs(start - near) >= Math.abs(best - near)) break;   // they only go farther from here
            best = start;
        }
        return best;
    }

    public byte[] bytes() { return (HEAD + line() + "\n" + END).getBytes(StandardCharsets.UTF_8); }

    /** Without the head, for the settings of the phone. */
    public String line() { return stamp + "\t" + block + "\t" + offset + "\t" + place + "\t" + length + "\t" + words; }

    /** After the key of the book: its {@link #line} among what is saved. */
    public static final String SAVED = ".place";

    /** Null if the book was not read yet. */
    static AloudPlace saved(Map<String, ?> saved, String key) { return saved.get(key + SAVED) instanceof String line ? ofLine(line) : null; }

    /** Null if it is not one. */
    public static AloudPlace ofLine(String line) {
        String[] f = line == null ? new String[0] : line.split("\t", -1);
        if (f.length != 6 || f[5].indexOf('\n') >= 0) return null;
        try {
            return new AloudPlace(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]), f[5]);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static Found parse(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        // A write that was cut off has left the beginning of the head, or zeros in its place
        if (!text.startsWith(HEAD)) return new Found(null, !HEAD.startsWith(text.replaceAll("\\x00+", "")));
        boolean whole = text.endsWith("\n" + END) && text.length() > HEAD.length() + END.length();
        return new Found(whole ? ofLine(text.substring(HEAD.length(), text.length() - END.length() - 1)) : null, false);
    }

    /**
     * What to do about the file beside the book.
     *
     * @param local  the place of the phone, null if there is none
     * @param met    the stamp of the file as this installation met or wrote it last, null if it never did
     * @param found  null if there is no file
     * @param listed the folder was read and the book is in it: only then a missing file is a deleted one
     * @param read   the book was read here since it was opened
     */
    public static Choice choose(AloudPlace local, String met, Found found, boolean listed, boolean read) {
        boolean moved = local != null && !local.stamp.equals(met);
        if (found == null) {
            if (!listed) return Choice.NOTHING;
            if (met != null && !moved) return Choice.FORGET;
            return local == null ? Choice.NOTHING : Choice.WRITE;
        }
        if (found.foreign) return Choice.NOTHING;
        AloudPlace copy = found.copy;
        if (copy == null) return local == null ? Choice.NOTHING : Choice.WRITE;
        if (copy.stamp.equals(met)) return moved ? Choice.WRITE : Choice.NOTHING;
        // Met for the first time, it is of a phone that has read the book, and here it may have been only looked into
        return moved && (met != null || read || local.after(copy)) ? Choice.WRITE : Choice.TAKE;
    }

    /** Of the same phone and not the same: the app ended before it noted that it had written the copy, and has read on. */
    private boolean after(AloudPlace copy) {
        return !stamp.equals(copy.stamp) && stamp.startsWith(copy.stamp.substring(0, copy.stamp.indexOf(':') + 1));
    }
}
