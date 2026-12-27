package io.github.bsamsonov.listenreadheard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The words of the book by number, with an index of the 4-word sequences that occur in it once. */
public final class BookWords {
    /** Length of the sequences that tie the heard words to the book. */
    static final int N = 4;
    public static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]+(?:['’][\\p{L}\\p{N}_]+)*");

    /** The same as WORD.matcher(s).matches(). A saved book has a hundred thousand words, and a matcher for each takes seconds on a phone. */
    static boolean isWord(String s) {
        boolean open = true;   // a letter must come next
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            if (letter(c)) open = false;
            else if (!open && (c == '\'' || c == '’')) open = true;
            else return false;
            i += Character.charCount(c);
        }
        return !open;
    }

    /** The same as WORD.matcher(s).find(). */
    static boolean hasWord(String s) {
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            if (letter(c)) return true;
            i += Character.charCount(c);
        }
        return false;
    }

    private static boolean letter(int c) {
        if (c < 128) return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_';
        if (Character.isLetterOrDigit(c)) return true;
        int type = Character.getType(c);
        return type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER;
    }

    /** Recognisers write titles in full and numbers in digits, novels do the opposite. */
    private static final Map<String, String> SPELLING = new HashMap<>();
    static {
        String[] pairs = {"mister", "mr", "missus", "mrs", "saint", "st", "doctor", "dr"};
        for (int i = 0; i < pairs.length; i += 2) SPELLING.put(pairs[i], pairs[i + 1]);
        String[] numbers = ("one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen "
                + "seventeen eighteen nineteen twenty").split(" ");
        for (int i = 0; i < numbers.length; i++) SPELLING.put(String.valueOf(i + 1), numbers[i]);
    }

    private final Map<String, Integer> ids = new HashMap<>();
    private int[] counts;
    /** Of all the words in their order. */
    private long fingerprint;
    private final int[] words, blocks, offsets;
    /** Open addressing: the place of a sequence, -1 for none, -2 - place for one that occurs again. */
    private final int[] table;

    /** Texts of the blocks in book order; null for a block without text. */
    public BookWords(List<String> texts) {
        List<int[]> found = new ArrayList<>();
        for (int block = 0; block < texts.size(); block++) {
            String text = texts.get(block);
            if (text == null) continue;
            for (Matcher m = WORD.matcher(text); m.find();) {
                String word = norm(m.group());
                fingerprint = fingerprint * 1_000_003 + word.hashCode();
                Integer id = ids.get(word);
                if (id == null) ids.put(word, id = ids.size());
                found.add(new int[]{id, block, m.start()});
            }
        }
        int n = found.size();
        words = new int[n];
        blocks = new int[n];
        offsets = new int[n];
        counts = new int[ids.size()];
        for (int i = 0; i < n; i++) {
            int[] w = found.get(i);
            words[i] = w[0];
            blocks[i] = w[1];
            offsets[i] = w[2];
            counts[w[0]]++;
        }
        table = new int[Integer.highestOneBit(Math.max(n, 8)) * 4];
        java.util.Arrays.fill(table, -1);
        for (int j = 0; j + N <= n; j++) {
            int slot = slot(words, j);
            if (table[slot] == -1) table[slot] = j;
            else if (table[slot] >= 0) table[slot] = -2 - table[slot];
        }
    }

    long fingerprint() { return fingerprint; }

    public static String norm(String word) {
        return word.toLowerCase(Locale.ROOT).replace('’', '\'');
    }

    /**
     * Whether the text is English: one word in seven is one of these there, and next to none in other languages. One of them alone
     * may be a word of another language, as "to" is in Polish; "the" is not.
     */
    public boolean english() {
        long n = 0;
        int different = 0;
        for (String word : new String[]{"the", "and", "of", "to"}) {
            Integer id = ids.get(word);
            if (id == null) continue;
            n += counts[id];
            different++;
        }
        return n * 20 > words.length && (different > 1 || ids.containsKey("the"));
    }

    /** The same as new BookWords(texts).english(), many times faster: a scan of the library asks it of every book. */
    public static boolean english(List<String> texts) { return english(texts, false); }

    private static Boolean english(List<String> texts, boolean sure) {
        String[] common = {"the", "and", "of", "to"};
        long[] times = new long[common.length];
        long all = 0;
        for (String text : texts) {
            for (int i = 0, n = text == null ? 0 : text.length(); i < n; ) {
                int from = i;
                while (i < n && letter(text.codePointAt(i))) {
                    i += Character.charCount(text.codePointAt(i));
                    if (i + 1 < n && (text.charAt(i) == '\'' || text.charAt(i) == '’') && letter(text.codePointAt(i + 1))) i++;
                }
                if (i == from) {
                    i += Character.charCount(text.codePointAt(i));
                    continue;
                }
                all++;
                if (i - from > 3) continue;
                for (int k = 0; k < common.length; k++) {
                    if (common[k].length() == i - from && text.regionMatches(true, from, common[k], 0, i - from)) times[k]++;
                }
            }
        }
        long n = 0;
        int different = 0;
        for (long t : times) {
            n += t;
            if (t > 0) different++;
        }
        if (sure && (all < 500 || n * 10 <= all && n * 100 >= all)) return null;
        return n * 20 > all && (different > 1 || times[0] > 0);
    }

    /** The same of a book by the beginning of its text; null if that does not tell: too short, or near the limit. */
    public static Boolean surelyEnglish(List<String> beginning) { return english(beginning, true); }

    int size() { return words.length; }
    int word(int j) { return words[j]; }
    int block(int j) { return blocks[j]; }
    int offset(int j) { return offsets[j]; }

    /** The number of the first word at or after the position; size() after the last. */
    public int indexFrom(int block, int offset) {
        int low = 0, high = words.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (blocks[mid] < block || blocks[mid] == block && offsets[mid] < offset) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    /** The number of a heard word, in the spelling the book has more often; -1 for a word that is not in the book. */
    int id(String heard) {
        String word = norm(heard);
        Integer id = ids.get(word);
        String other = SPELLING.get(word);
        Integer otherId = other == null ? null : ids.get(other);
        if (otherId != null && (id == null || counts[otherId] > counts[id])) return otherId;
        return id == null ? -1 : id;
    }

    /** Where the book has the N words that start at i; -1 if nowhere or more than once. */
    int only(int[] heard, int i) {
        for (int k = 0; k < N; k++) if (heard[i + k] < 0) return -1;
        int at = table[slot(heard, i)];
        return at >= 0 ? at : -1;
    }

    static boolean same(int[] a, int i, int[] b, int j) {
        for (int k = 0; k < N; k++) if (a[i + k] != b[j + k]) return false;
        return true;
    }

    private int slot(int[] from, int i) {
        long hash = 0;
        for (int k = 0; k < N; k++) hash = (hash ^ from[i + k]) * 0x9E3779B97F4A7C15L + (hash >>> 29);
        int slot = (int) (hash >>> 32) & table.length - 1;
        while (table[slot] != -1) {
            int at = table[slot] >= 0 ? table[slot] : -2 - table[slot];
            if (same(from, i, words, at)) break;
            slot = slot + 1 & table.length - 1;
        }
        return slot;
    }
}
