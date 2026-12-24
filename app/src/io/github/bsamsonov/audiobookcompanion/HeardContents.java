package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The contents of a book without a text: from the titles heard in it, the names of its files and their first words. */
final class HeardContents {
    record Row(String title, int block, int file, long ms) {}

    /** A title heard. */
    record Entry(String title, int block, int file, long ms, String type, int number,
                 int numberFrom, int numberTo, boolean carry, boolean early) {
        boolean chapter() { return type.equals("chapter"); }
        /** The file that begins with this entry, or -1. */
        int startsFile() { return carry ? file + 1 : early || type.isEmpty() ? file : -1; }
        boolean sameHeading(Entry other) {
            return type.equals(other.type) && number == other.number
                    && (number >= 0 || title.equalsIgnoreCase(other.title));
        }

        String numbered(int value) {
            return title.substring(0, numberFrom) + value + title.substring(numberTo);
        }
    }

    /** starts: the first block of every file; firstWords: how the files begin, null where that is not heard. */
    static List<Row> of(String title, List<String> names, int[] starts, String[] firstWords, List<Entry> headings, IntFunction<String> label) {
        boolean[] have = new boolean[names.size()];
        boolean[] titled = new boolean[names.size()];
        for (Entry e : headings) titled[e.file] |= e.early && !e.carry;
        Entry carry = null;
        List<Entry> entries = new ArrayList<>();
        List<Entry> chapters = new ArrayList<>();
        for (Entry e : headings) {
            if (e.carry && e.type.equals("title") && titled[e.file + 1]) continue;   // the last words of the text
            if (carry != null && e.file == carry.file + 1 && e.early && e.sameHeading(carry)) continue;
            if (e.carry) {
                carry = e;
                have[e.file + 1] = true;
            } else if (e.early) {
                have[e.file] = true;
            }
            entries.add(e);
            if (e.chapter()) chapters.add(e);
        }
        String[] cleaned = new String[names.size()];
        for (int f = 0; f < names.size(); f++) cleaned[f] = cleanName(names.get(f));
        Map<Entry, Integer> corrections = new HashMap<>();
        for (int i = 1; i + 1 < chapters.size(); i++) {
            int prev = chapters.get(i - 1).number, next = chapters.get(i + 1).number;
            Entry e = chapters.get(i);
            boolean unnumbered = false;   // a chapter whose number was not heard is between them
            for (int k = entries.indexOf(chapters.get(i - 1)); k < entries.indexOf(chapters.get(i + 1)); k++)
                unnumbered |= entries.get(k).carry && entries.get(k).type.equals("title");
            if (!unnumbered && next - (long) prev == 2 && e.number != prev + 1) corrections.put(e, prev + 1);
        }
        int[] numbers = fileNumbers(names);
        for (Entry e : chapters) {
            int f = e.startsFile();
            if (f >= 0 && numbers[f] >= 0 && numbers[f] != corrections.getOrDefault(e, e.number)) {
                Arrays.fill(numbers, -1);
                break;
            }
        }
        boolean allNumbered = Arrays.stream(numbers).allMatch(n -> n >= 0);
        boolean allSame = cleaned.length > 1;
        for (int f = 1; f < cleaned.length; f++) allSame &= cleaned[f].equalsIgnoreCase(cleaned[0]);
        boolean[] nameless = new boolean[names.size()];
        boolean counted = false, moved = false;   // a file is called by its place; a number in a name is not the place
        for (int f = 0; f < names.size(); f++) {
            nameless[f] = allSame || cleaned[f].equalsIgnoreCase(title) || cleaned[f].chars().noneMatch(Character::isLetter);
            counted |= nameless[f];
            moved |= numbers[f] >= 0 && numbers[f] != f + 1;
        }
        if (!allNumbered && counted && moved) Arrays.fill(numbers, -1);   // "2. The Forest" and "File 2" are two files
        for (int f = 0; f < names.size(); f++) {
            if (have[f]) continue;
            String name = nameless[f] ? null : cleaned[f];
            boolean labelled = false;
            // Such a name does not tell what is in the file: how it begins does
            String first = name == null || shared(cleaned, f) ? firstWords[f] : null;
            if (name == null && first != null && numbers[f] >= 0) {
                name = first.endsWith(".") ? first.substring(0, first.length() - 1) : first;
            } else {
                labelled = name == null;
                if (labelled) name = label.apply(allNumbered ? numbers[f] : f + 1);
                if (labelled || CHAPTER_NAME.matcher(name).matches()) numbers[f] = -1;   // the number is there already
                if (first != null) name += ": " + first;
            }
            entries.add(new Entry(name, starts[f], f, 0, "", -1, 0, 0, false, false));
        }
        // A name with a title of its own is spelled better than what is heard at the start of the file.
        Map<Integer, Entry> starting = new HashMap<>();
        for (Entry e : entries) {
            int f = e.startsFile();
            if (f >= 0 && ownName(cleaned, f, title)) starting.put(f, e);
        }
        // The number of the file goes to the entry the file begins with, unless a number is said there and shown.
        Map<Integer, Entry> first = new HashMap<>(starting);
        for (Entry e : entries) {
            int f = e.startsFile();
            if (f < 0 || numbers[f] < 0) continue;
            first.putIfAbsent(f, e);
            boolean shown = starting.get(f) != e || e.chapter() && corrections.getOrDefault(e, e.number) > 0;
            if (e.number >= 0 && shown) numbers[f] = -1;
        }
        Map<Entry, Integer> fileNumber = new HashMap<>();
        first.forEach((f, e) -> { if (numbers[f] >= 0) fileNumber.put(e, numbers[f]); });
        Map<Entry, String> named = new HashMap<>();
        starting.forEach((f, e) -> named.put(e, cleaned[f]));
        entries.sort(Comparator.comparingInt(Entry::block).thenComparingLong(Entry::ms));
        List<Row> rows = new ArrayList<>();
        for (Entry e : entries) {
            Integer corrected = corrections.get(e);
            String name = named.get(e);
            int number = corrected == null ? e.number : corrected;
            String text = name != null ? e.chapter() && number > 0 ? number + ". " + name : name
                    : corrected == null ? e.title : e.numbered(corrected);
            if (fileNumber.containsKey(e)) text = fileNumber.get(e) + ". " + text;
            rows.add(new Row(text, e.block, e.file, e.ms));
        }
        return rows;
    }

    private static boolean shared(String[] cleaned, int file) {
        for (int f = 0; f < cleaned.length; f++) if (f != file && cleaned[f].equalsIgnoreCase(cleaned[file])) return true;
        return false;
    }

    /** The name of the file says more than a number or the title of the book, and says it of this file only. */
    private static boolean ownName(String[] cleaned, int file, String title) {
        String name = cleaned[file];
        if (name.equalsIgnoreCase(title) || CHAPTER_NAME.matcher(name).matches() || !TITLE.matcher(name).find()) return false;
        return !shared(cleaned, file);
    }

    private static final String NUMBERED_NAME = "(?:(?:track|chapter|part|disc|cd|file)[\\s.\\-]*\\d+|\\d+)";
    private static final Pattern LEADING = Pattern.compile("(?i)^" + NUMBERED_NAME + "[\\s.\\-]*");
    private static final Pattern TRAILING = Pattern.compile("(?i)(?:[\\s.\\-]+" + NUMBERED_NAME + "|\\d+)$");
    /** "Title.Part 1Ch3.2" */
    private static final Pattern PART_CHAPTER = Pattern.compile("(?i)[\\s.\\-]*(?:(?<!\\p{L})part[\\s.\\-]*\\d+)?[\\s.\\-]*(?<!\\p{L})ch(?:apter)?[\\s.\\-]*\\d+(?:\\.\\d+)*$");
    private static final Pattern TITLE = Pattern.compile("\\p{L}{3}");
    private static final Pattern CHAPTER_NAME = Pattern.compile("(?i)chapter[ .-]*\\d+");

    private static final Pattern FILE_NUMBER = Pattern.compile("^\\s*(\\d{1,3})(?!\\d)");
    /** "04 - 1. Title", "02.Title.Part1.Ch1" */
    private static final Pattern CHAPTER_NUMBER = Pattern.compile("(?i)^[\\s.\\-]+(\\d{1,3})(?=[\\s.\\-])|(?<!\\p{L})ch(?:apter)?[\\s.\\-]*(\\d{1,3})(?!\\d)");

    /** The numbers the names of the files begin with; -1 for all if they do not tell the files apart or the chapters have others. */
    private static int[] fileNumbers(List<String> names) {
        int[] numbers = new int[names.size()];
        int others = 0, same = 0;
        Set<Integer> seen = new HashSet<>();
        for (int f = 0; f < numbers.length; f++) {
            String name = names.get(f).replace('_', ' ');
            Matcher m = FILE_NUMBER.matcher(name);
            numbers[f] = m.find() ? Integer.parseInt(m.group(1)) : -1;
            if (numbers[f] < 0) continue;
            if (!seen.add(numbers[f])) others = names.size();
            Matcher chapter = CHAPTER_NUMBER.matcher(name.substring(m.end()));
            if (!chapter.find()) continue;
            if (Integer.parseInt(chapter.group(chapter.group(1) != null ? 1 : 2)) == numbers[f]) same++;
            else others++;
        }
        if (others > 1 || others > same) Arrays.fill(numbers, -1);
        return numbers;
    }

    private static String cleanName(String name) {
        int dot = name.lastIndexOf('.');
        String clean = (dot < 0 ? name : name.substring(0, dot)).replace('_', ' ').trim();
        clean = clean.replaceAll("\\s+", " ");
        for (;;) {
            if (CHAPTER_NAME.matcher(clean).matches()) return clean;
            String shorter = LEADING.matcher(clean).replaceFirst("");
            if (shorter.equals(clean)) shorter = PART_CHAPTER.matcher(clean).replaceFirst("");
            if (shorter.equals(clean)) shorter = TRAILING.matcher(clean).replaceFirst("");
            shorter = shorter.replaceAll("^[ .-]+|[ .-]+$", "").trim();
            if (shorter.equals(clean)) return clean;
            clean = shorter;
        }
    }
}
