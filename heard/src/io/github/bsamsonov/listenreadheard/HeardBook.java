package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.TocEntry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import io.github.bsamsonov.listenreadheard.HeardText.Part;
import io.github.bsamsonov.listenreadheard.HeardText.Word;

/** A book laid out from the recognised words, with the holes in its audio left visible. */
public final class HeardBook {
    public interface Labels {
        String file(int number);
        String gap(long ms);
    }

    public record Gap(int block, int file, long from, long to) {}

    public final Book book;
    public final SyncMap map;
    final List<Gap> gaps;
    private final Map<TocEntry, long[]> times;

    private HeardBook(Book book, SyncMap map, List<Gap> gaps, Map<TocEntry, long[]> times) {
        this.book = book;
        this.map = map;
        this.gaps = List.copyOf(gaps);
        this.times = times;
    }

    public long[] timeOf(TocEntry entry) {
        long[] time = times.get(entry);
        return time == null ? null : time.clone();
    }

    /** The number of the last entry of the contents that starts not later than this {file, ms}. */
    public int entryAt(long[] at) {
        int found = 0;
        if (at != null) for (int i = 0; i < book.toc.size(); i++) {
            long[] time = times.get(book.toc.get(i));
            if (time[0] < at[0] || time[0] == at[0] && time[1] <= at[1]) found = i;
        }
        return found;
    }

    // ---------------------------------------------------------------- places by their time

    /** The place not recognised yet that this block stands for; null if the block is text. */
    public Gap gapOf(int block) {
        for (Gap g : gaps) if (g.block == block) return g;
        return null;
    }

    public Gap gapAt(int file, long ms) {
        for (Gap g : gaps) if (g.file == file && g.from <= ms && (g.to < 0 || ms < g.to)) return g;
        return null;
    }

    /** Whether a gap began after the last word before this moment: the text does not show what the voice said last. */
    public boolean unmade(int file, long ms) {
        Position word = map.at(file, ms);
        for (Gap g : gaps) {
            if (g.file > file || g.file == file && g.from > ms) break;
            if (word == null || g.block > word.block) return true;
        }
        return false;
    }

    /** So much text there is from this moment on without a gap; a file with text up to its end has enough. */
    public long ahead(int file, long ms) {
        for (Gap g : gaps) if (g.file == file && (g.to < 0 || g.to > ms)) return Math.max(0, g.from - ms);
        return Long.MAX_VALUE;
    }

    /** {file, ms} of the first word at or after the position in its block, or of the start of the gap. */
    public long[] timeOf(Position p) {
        Gap gap = gapOf(p.block);
        return gap != null ? new long[]{gap.file, gap.from} : map.timeInBlock(p);
    }

    /** The word that starts at this moment, or what comes next: a word or a gap; after the last, the end of the book. */
    public Position place(int file, long ms) {
        Position word = map.at(file, ms);
        long[] at = word == null ? null : map.timeInBlock(word);
        if (at != null && at[0] == file && at[1] == ms) return word;
        Position next = map.next(file, ms);
        for (Gap g : gaps) {
            if (g.file < file || g.file == file && g.to >= 0 && g.to <= ms) continue;
            if (next == null || g.block < next.block) next = new Position(g.block, 0);
            break;
        }
        return next != null ? next : new Position(Math.max(0, book.blocks.size() - 1), 0);
    }

    /** The same place in this book, which has grown out of the other one. */
    public Position move(HeardBook from, Position p) {
        long[] at = from.timeOf(p);
        return at == null ? p : place((int) at[0], at[1]);
    }

    public static HeardBook of(String title, List<String> names, long[] durations, List<Part> parts, Labels labels) {
        List<Part> ordered = new ArrayList<>(parts);
        ordered.sort(Comparator.comparingInt(Part::file).thenComparingLong(Part::from));
        return new Assembly(ordered, labels).build(title, names, durations, ordered);
    }

    private static final long[] PAUSE = {Long.MAX_VALUE, 1400, 0, 800, 1000};

    private static boolean sentenceEnd(String mark) {
        return mark.indexOf('.') >= 0 || mark.indexOf('!') >= 0 || mark.indexOf('?') >= 0;
    }

    private static int kind(String mark) {
        boolean close = mark.contains(".\"") || mark.contains("!\"") || mark.contains("?\"") || mark.contains(",\"");
        String end = mark.trim();
        int quote = mark.lastIndexOf('"');
        boolean open = end.endsWith("\"") && quote > 0 && Character.isWhitespace(mark.charAt(quote - 1));
        if (close && open) return 2;
        if (!sentenceEnd(mark)) return 0;
        return open ? 3 : close ? 4 : 1;
    }

    private static long pause(List<Word> words, int next) {
        return words.get(next).first() - words.get(next - 1).last();
    }

    private static String mark(List<Word> words, int next) {
        return words.get(next - 1).after() + words.get(next).before();
    }

    private static final List<String> UNITS = List.of("one", "two", "three", "four", "five", "six", "seven", "eight",
            "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen");
    private static final List<String> TENS = List.of("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety");
    private static final Pattern ROMAN = Pattern.compile("M{0,3}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})");

    private record Number(int value, int count) {}
    private record Heading(String type, int end, int number, int numberAt, int numberCount) {}

    private static boolean roman(String word) { return !word.isEmpty() && ROMAN.matcher(word).matches(); }

    private static int romanDigit(char c) {
        return switch (c) {
            case 'I' -> 1;
            case 'V' -> 5;
            case 'X' -> 10;
            case 'L' -> 50;
            case 'C' -> 100;
            case 'D' -> 500;
            default -> 1000;
        };
    }

    private static Number number(List<Word> words, int i) {
        if (i >= words.size()) return new Number(-1, 0);
        String text = words.get(i).text(), lower = text.toLowerCase(Locale.ROOT);
        int unit = UNITS.indexOf(lower), ten = TENS.indexOf(lower);
        if (unit >= 0) return new Number(unit + 1, 1);
        if (ten >= 0) {
            int value = 20 + ten * 10;
            int next = i + 1 < words.size() ? UNITS.indexOf(words.get(i + 1).text().toLowerCase(Locale.ROOT)) : -1;
            if (next >= 0 && next < 9 && !sentenceEnd(mark(words, i + 1)) && pause(words, i + 1) < 700)
                return new Number(value + next + 1, 2);
            return new Number(value, 1);
        }
        if (Character.isDigit(text.charAt(0))) {
            try {
                int value = Integer.parseInt(text);
                if (value >= 0) return new Number(value, 1);
            } catch (NumberFormatException ignored) {}
        }
        if (roman(text)) {
            int value = 0;
            for (int k = 0; k < text.length(); k++) {
                int digit = romanDigit(text.charAt(k));
                value += k + 1 < text.length() && digit < romanDigit(text.charAt(k + 1)) ? -digit : digit;
            }
            return new Number(value, 1);
        }
        return new Number(-1, 0);
    }

    /** The model writes in capitals what it takes for a title. So many words may be one. */
    private static final int TITLE_WORDS = 20;

    private static boolean capitals(String word) {
        return word.length() > 1 && Character.isLetter(word.charAt(0)) && word.equals(word.toUpperCase(Locale.ROOT));
    }

    /** Where the words in capitals end that begin here, at a pause at the latest; the same place if there are none. */
    private static int capitalsEnd(List<Word> words, int from) {
        int end = from;
        while (end < words.size() && end - from < TITLE_WORDS && (end == from || pause(words, end) < 700)) {
            String word = words.get(end).text();
            // "I" and "A" may as well begin the first sentence after the title
            boolean title = word.length() > 1 ? capitals(word) || end > from && Character.isDigit(word.charAt(0))
                    : end + 1 < words.size() && capitals(words.get(end + 1).text()) && pause(words, end + 1) < 700;
            if (!title || end > from && HeardContents.numbered(word) && number(words, end + 1).value >= 0) break;
            end++;
        }
        return end;
    }

    private static boolean named(String word) {
        return switch (word.toLowerCase(Locale.ROOT)) {
            case "prologue", "epilogue", "introduction", "foreword", "afterword", "interlude" -> true;
            default -> false;
        };
    }

    /**
     * Where the publisher's words before the book end: "This is Audible. Recorded Books presents...", up to the first long silence or chapter.
     * 0: the book begins without them.
     */
    private static int introEnd(List<Word> words) {
        for (int i = 0; i < INTRO.size(); i++)
            if (i >= words.size() || !words.get(i).text().equalsIgnoreCase(INTRO.get(i))) return 0;
        for (int i = INTRO.size(); i < words.size() && words.get(i).first() <= INTRO_MS; i++)
            if (pause(words, i) >= PAUSE[1] || numberedHeading(words, i, false, false, false, false) != null) return i;
        return INTRO.size();
    }

    private static final List<String> INTRO = List.of("this", "is", "audible");
    private static final long INTRO_MS = 60_000;

    /** A title without a number, at the start of a file. */
    private static Heading title(List<Word> words) {
        int end = capitalsEnd(words, 0);
        if (end == 0) end = apartEnd(words);
        else if (end < words.size() && !capitalTitle(words, end)) return null;
        if (end == 0 || end == words.size() || words.get(0).before().indexOf('"') >= 0) return null;
        return new Heading("title", end, -1, 0, 0);
    }

    private static boolean capitalTitle(List<Word> words, int end) {
        // The first words of a chapter may be in capitals too, they go on into the sentence
        boolean apart = pause(words, end) >= 500 || sentenceEnd(mark(words, end));
        if (HeardContents.numbered(words.get(end).text()) && capitals(words.get(end).text()) && number(words, end + 1).value >= 0) return true;
        return end == 1 ? pause(words, end) >= 700 && words.get(0).text().length() >= 4 : end >= 4 || apart;
    }

    /** Where a title ends that is known by the pause after it: "Orm Embar.", "Selidor", "They went on." 0: it is not one. */
    private static int apartEnd(List<Word> words) {
        boolean name = true;   // written as a name is, not as a sentence
        for (int i = 0; i < 6 && i + 1 < words.size(); i++) {
            String word = words.get(i).text();
            boolean upper = Character.isUpperCase(word.charAt(0));
            if (i == 0 && !upper) return 0;
            if (!upper && word.length() > 3) name = false;
            if (word.indexOf('\'') >= 0 && !word.endsWith("s'") && !word.endsWith("'s")) return 0;   // "We're on Luna."
            String mark = mark(words, i + 1);
            long pause = pause(words, i + 1);
            if (pause >= 900) {
                if (mark.indexOf('?') >= 0) return 0;
                if (i == 0) return pause >= ALONE_MS && word.length() >= 4
                        && (sentenceEnd(mark) || mark.isBlank() && Character.isUpperCase(words.get(1).text().charAt(0))) ? 1 : 0;
                return sentenceEnd(mark) && (name && upper || pause >= ALONE_MS) ? i + 1 : 0;
            }
            if (sentenceEnd(mark)) return 0;
        }
        return 0;
    }

    /** After such a pause even a plain sentence at the start of a file stands alone, as a paragraph does. */
    private static final long ALONE_MS = PAUSE[1];

    /** The model may tell the voice so much earlier than it is, and the end of a word as well. */
    private static final long EARLY_MS = 500;

    /**
     * Where to play from to hear this word whole: its own time is good for the highlighting, but may be inside of it, and half
     * of a short "The" is gone then. time, before: of this word and of the one before it on the map, -1 if there is none; the
     * model may give both words in the silence before the first of them.
     */
    private static long silenceBefore(List<Word> words, int i, long time, long before) {
        long free = i == 0 ? 0 : words.get(i - 1).last() + EARLY_MS;
        if (before >= 0) free = Math.max(free, before + 200);
        if (i > 0) free = Math.max(free, time - 600);   // not all of a long silence
        // The next words may have the time of this one: a moment earlier the place is still here
        return Math.min(before < time - 1 ? time - 1 : time, Math.max(free, words.get(i).first() - 200));
    }

    /** beforeNext: another file comes after these words, and its title may be among them; follows: they come right after another heading. */
    private static Heading heading(List<Word> words, int i, boolean atStart, boolean toEnd, boolean beforeNext, boolean follows) {
        if (i == 0 && !atStart && !(beforeNext && wholeEnd(words))) return null;
        Heading h = numberedHeading(words, i, atStart, toEnd, beforeNext, follows);
        if (h != null) return h;
        return i == 0 && atStart ? title(words) : beforeNext ? endTitle(words, i) : null;
    }

    /** Words in capitals alone at the end of a file: a title of the next one, whose number was not heard. */
    private static Heading endTitle(List<Word> words, int i) {
        if (words.size() - i > END_TITLE_WORDS || i > 0 && pause(words, i) < ALONE_MS) return null;
        boolean name = false;
        int end = i;
        for (; end < words.size(); end++) {
            String word = words.get(end).text();
            if (end > i && HeardContents.numbered(word) && number(words, end + 1).value >= 0) break;   // the first chapter of a story
            if (!word.equals(word.toUpperCase(Locale.ROOT)) || !Character.isLetter(word.charAt(0))) return null;
            name |= word.length() >= 4;
        }
        return name ? new Heading("title", end, -1, 0, 0) : null;
    }

    static final int END_TITLE_WORDS = 4;

    /** Whether these last words of a file may be a title that lacks its number. */
    static boolean nameOnly(List<Word> words) {
        if (words.isEmpty() || words.size() > END_TITLE_WORDS || capitalsEnd(words, 0) == 0) return false;
        String first = words.get(0).text();
        return !HeardContents.numbered(first) && !named(first) && number(words, 0).value < 0;
    }

    /** What was said before these last words of a file is not known: they are the whole of a title, or they are none. */
    private static boolean wholeEnd(List<Word> words) {
        if (words.size() > 6 || !Character.isUpperCase(words.get(0).text().charAt(0))) return false;
        Number n = number(words, 0);
        return n.value < 0 || n.count < words.size() && capitalsEnd(words, n.count) == words.size();
    }

    private static Heading numberedHeading(List<Word> words, int i, boolean atStart, boolean toEnd, boolean beforeNext, boolean follows) {
        if (i > 0 && !follows && pause(words, i) < 900) return null;
        String word = words.get(i).text();
        String type = word.toLowerCase(Locale.ROOT);
        boolean numbered = HeardContents.numbered(type);
        boolean named = named(type);
        boolean bare = !numbered && !named;
        if (bare && (!(i == 0 && atStart || beforeNext && words.size() - i <= 5) || word.equalsIgnoreCase("I"))) return null;
        int numberAt = bare ? i : i + 1;
        Number n = named ? new Number(-1, 0) : number(words, numberAt);
        if (!named && n.value < 0) return null;
        int prefix = numberAt + n.count;
        // "Part one of the plan was": with no pause and no sign of a break after the number it is the sentence going on
        boolean runsOn = numbered && !(i == 0 && atStart) && prefix < words.size() && mark(words, prefix).isBlank()
                && !Character.isUpperCase(words.get(prefix).text().charAt(0)) && pause(words, prefix) < 700;
        if (runsOn && words.get(prefix).text().equals("of")) return null;   // however short it is
        int end = prefix, capitals = capitalsEnd(words, prefix), loud = 0;
        // The reader often pauses between the chapter number and its title.
        while (end < words.size() && end - prefix < (loud > 1 ? TITLE_WORDS : 8)) {
            if (capitals(words.get(end++).text())) loud++;
            if (end < words.size() && pause(words, end) >= 700) break;
        }
        if (capitals > prefix && capitals < end && capitals < words.size()
                && !(end < words.size() && sentenceEnd(mark(words, end)) && !sentenceEnd(mark(words, capitals)) && pause(words, capitals) < 400)) {
            // The first word of the chapter is said right after its title
            return new Heading(bare ? "chapter" : type, capitals, n.value, numberAt, n.count);
        }
        boolean stopped = end == words.size() ? toEnd : pause(words, end) >= 700;
        if (!stopped) {
            if (bare && (prefix == words.size() || pause(words, prefix) < 700)) return null;
            if (runsOn) return null;
            end = prefix;
        }
        return new Heading(bare ? "chapter" : type, end, n.value, numberAt, n.count);
    }

    private static String headingWord(String word) {
        if (roman(word) || !word.equals(word.toUpperCase(Locale.ROOT))) return word;
        String lower = word.toLowerCase(Locale.ROOT);
        return lower.substring(0, 1).toUpperCase(Locale.ROOT) + lower.substring(1);
    }

    /** A shorter gap is not worth a line of its own. */
    private static final long SHOWN_GAP_MS = 1000;

    private static final class Assembly {
        final Labels labels;
        final List<Block> blocks = new ArrayList<>();
        final List<Gap> gaps = new ArrayList<>();
        final List<HeardContents.Entry> headings = new ArrayList<>();
        final List<Integer> breaks = new ArrayList<>();
        final int[] files, blockNumbers, offsets;
        final long[] times;
        /** How the files begin; null where that is not heard. */
        String[] firstWords;
        int size;

        Assembly(List<Part> parts, Labels labels) {
            this.labels = labels;
            int count = 0;
            for (Part p : parts) count += p.words().size();
            files = new int[count];
            blockNumbers = new int[count];
            offsets = new int[count];
            times = new long[count];
        }

        HeardBook build(String title, List<String> names, long[] durations, List<Part> parts) {
            int[] starts = new int[names.size()];
            firstWords = new String[names.size()];
            int part = 0;
            boundary();
            for (int file = 0; file < names.size(); file++) {
                starts[file] = blocks.size();
                int firstPart = part;
                long to = 0;
                boolean toEnd = false;
                while (part < parts.size() && parts.get(part).file() == file) {
                    Part first = parts.get(part++);
                    if (first.from() - to > Listened.JOIN_MS) {
                        gap(file, to, first.from(), false);
                        boundary();
                    }
                    List<Word> words = new ArrayList<>(first.words());
                    to = first.to();
                    toEnd = first.toEnd();
                    while (part < parts.size() && parts.get(part).file() == file
                            && parts.get(part).from() - to <= Listened.JOIN_MS) {
                        Part last = parts.get(part++);
                        words.addAll(last.words());
                        to = Math.max(to, last.to());
                        toEnd |= last.toEnd();
                    }
                    long next = part < parts.size() && parts.get(part).file() == file ? parts.get(part).from()
                            : durations[file] > 0 ? durations[file] : Long.MAX_VALUE;
                    long hidden = text(file, words, first.from() <= Listened.JOIN_MS, toEnd, file + 1 < names.size(),
                            !toEnd && next - to >= SHOWN_GAP_MS);
                    if (hidden >= 0) to = hidden;   // every moment belongs to a word or to a gap
                }
                if (!toEnd) {
                    gap(file, to, durations[file] > 0 ? durations[file] : -1, part == firstPart);
                    if (durations[file] <= 0 || durations[file] - to > Listened.JOIN_MS) boundary();
                }
                if (blocks.size() == starts[file]) blocks.add(new Block(Block.PARAGRAPH, 0, "", null));
            }
            boundary();
            List<TocEntry> toc = new ArrayList<>();
            Map<TocEntry, long[]> tocTimes = new HashMap<>();
            for (HeardContents.Row row : HeardContents.of(title, names, starts, firstWords, headings, labels::file)) {
                TocEntry entry = new TocEntry(row.title(), row.level(), row.block());
                toc.add(entry);
                tocTimes.put(entry, new long[]{row.file(), row.ms()});
            }
            SyncMap map = new SyncMap(title, List.copyOf(names), durations.clone(), files, times, blockNumbers, offsets, size,
                    breaks.stream().mapToInt(Integer::intValue).toArray());
            return new HeardBook(new Book(title, "", "en", blocks, toc), map, gaps, tocTimes);
        }

        private void boundary() {
            if (breaks.isEmpty() || breaks.get(breaks.size() - 1) != size) breaks.add(size);
        }

        private void gap(int file, long from, long to, boolean whole) {
            if (!whole && to >= 0 && to - from < SHOWN_GAP_MS) return;
            boundary();
            gaps.add(new Gap(blocks.size(), file, from, to));
            blocks.add(new Block(Block.PARAGRAPH, 0, labels.gap(to < 0 ? -1 : Math.max(0, to - from)), null));
        }

        /** With a gap after them the words of a sentence not finished yet are left out: the time of the first of these, or -1. */
        private long text(int file, List<Word> words, boolean atStart, boolean toEnd, boolean hasNextFile, boolean open) {
            int intro = file == 0 && atStart ? introEnd(words) : 0;
            if (intro > 0) {
                block(file, words, 0, intro, false);
                words = words.subList(intro, words.size());   // the book begins here
            }
            int start = 0, headed = -1;
            for (int i = 0; i < words.size();) {
                Heading h = heading(words, i, atStart, toEnd, toEnd && hasNextFile, i == headed);
                if (h != null) {
                    block(file, words, start, i, false);
                    int first = size;
                    int block = block(file, words, i, h.end, true);
                    String title = blocks.get(block).text;
                    if (title.endsWith("\"") && title.indexOf('"') == title.length() - 1) title = title.substring(0, title.length() - 1);
                    if (title.endsWith(".") || title.endsWith("!") && h.type.equals("title")) title = title.substring(0, title.length() - 1);
                    String name = "";
                    if (h.numberCount > 0) {
                        int last = h.numberAt + h.numberCount - 1;
                        int from = offsets[first + last - i] + headingWord(words.get(last).text()).length();
                        if (from < title.length()) name = title.substring(from).replaceFirst("^[\\s.,:]+", "");
                    }
                    long ms = silenceBefore(words, i, times[first], first > 0 && files[first - 1] == file ? times[first - 1] : -1);
                    // A short file may have a title and a few words of its own
                    boolean own = atStart && i == 0 && h.end < words.size();
                    headings.add(new HeardContents.Entry(title, block, file, ms, h.type, h.number, name,
                            hasNextFile && toEnd && words.size() - i <= 6 && !own, words.get(i).first() <= 60_000));
                    start = i = headed = h.end;
                    continue;
                }
                i++;
                if (i < words.size()) {
                    int kind = kind(mark(words, i));
                    long pause = pause(words, i);
                    int length = i - start;
                    if (kind != 0 && (pause >= PAUSE[kind] || length >= 200 || length >= 120 && pause >= 600)) {
                        block(file, words, start, i, false);
                        start = i;
                    }
                }
            }
            int end = words.size();
            if (open && start < end && !sentenceEnd(words.get(end - 1).after())) {
                for (int i = end - 1; i > start; i--) {
                    if (sentenceEnd(mark(words, i))) {
                        end = i;
                        break;
                    }
                }
            }
            block(file, words, start, end, false);
            if (atStart) firstWords[file] = firstWords(words);
            return end == words.size() ? -1 : words.get(end).start();
        }

        private int block(int file, List<Word> words, int start, int end, boolean heading) {
            if (start == end) return -1;
            int block = blocks.size();
            StringBuilder text = new StringBuilder();
            for (int i = start; i < end; i++) {
                Word w = words.get(i);
                String before = w.before();
                if (i == start) {
                    int at = 0;
                    while (at < before.length() && Character.isWhitespace(before.charAt(at))) at++;
                    before = before.substring(at);
                } else if (before.isEmpty() && words.get(i - 1).after().isEmpty()) {
                    before = " ";
                }
                text.append(before);
                files[size] = file;
                times[size] = size > 0 && files[size - 1] == file ? Math.max(times[size - 1], w.start()) : w.start();
                blockNumbers[size] = block;
                offsets[size++] = text.length();
                text.append(heading ? headingWord(w.text()) : w.text()).append(w.after());
            }
            blocks.add(new Block(heading ? Block.HEADING : Block.PARAGRAPH, heading ? 1 : 0, text.toString(), null));
            return block;
        }
    }

    /** The first sentence if it is short, or the first words of it. */
    private static String firstWords(List<Word> words) {
        if (words.size() < 2) return null;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < words.size() && i < FIRST_WORDS; i++) {
            Word w = words.get(i);
            boolean sentence = i + 1 < words.size() ? sentenceEnd(mark(words, i + 1)) : sentenceEnd(w.after());
            text.append(i == 0 ? w.before().trim() : w.before().isEmpty() && words.get(i - 1).after().isEmpty() ? " " : w.before())
                    .append(headingWord(w.text()));
            if (i > 0 && sentence && !SHORTENED.contains(w.text())) return text.append(w.after()).toString().replace("\"", "").trim();
            if (i + 1 < words.size() && i + 1 < FIRST_WORDS) text.append(w.after());
        }
        return text.append('\u2026').toString().replace("\"", "").trim();
    }

    private static final int FIRST_WORDS = 8;
    private static final List<String> SHORTENED = List.of("Mr", "Mrs", "Ms", "Dr", "St");
}
