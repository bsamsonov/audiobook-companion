package io.github.bsamsonov.listenreadheard;

import java.util.ArrayList;
import java.util.List;

/**
 * What is found in one stretch of the sound: places in the text, or the words themselves; and how far the stretch counts as
 * listened to, however the listening ends. {@code MapMaker} reads the sound and asks the model.
 */
public final class HeardRun {
    /** Less sound than this is too little for a decoder to open. */
    public static final long LITTLE_MS = 200;
    /** A silence at which the sound may be cut without cutting a word. */
    private static final long CUT_MS = 600;
    /** So long no word is said: a silence that the model has put inside of it. */
    private static final long INSIDE_MS = 1000;
    /** From the start of a word to its last letters, at most, where the model tells only the time of these. */
    private static final long WORD_MS = 300;

    private final Listened<?> sound;
    /** One of the two is the sound, the other null. */
    private final LiveMap live;
    private final HeardText heard;
    private final int file;
    private final long from;
    private final MapRun run;
    private LiveMap.Stretch places;
    private HeardText.Stretch words;
    private List<HeardText.Word> latest = List.of();
    private int count;
    private long known = Long.MAX_VALUE;
    /** Begun in the middle of a word: the words of the stretch start after the first silence, or so that they reach {@link #by}. */
    private final long by;
    /** Heard before such a start is found; null: found, or not needed. */
    private List<HeardText.Word> cut;

    /** by: the place the words must reach back to, when the start may be in the middle of a word; -1: it is not. */
    public HeardRun(Listened<?> sound, int file, long from, long by) {
        this.sound = sound;
        live = sound instanceof LiveMap map ? map : null;
        heard = sound instanceof HeardText text ? text : null;
        this.file = file;
        this.from = from;
        run = live == null ? null : live.run(file, from);
        this.by = by;
        if (by >= 0 && heard != null) cut = new ArrayList<>();
    }

    /**
     * The same where listening began past a damaged place, at {@code start} instead of {@code from}: what was passed over is
     * not marked as listened to, and the words do not reach back into it. A frame before the place is not passing over.
     */
    public HeardRun(Listened<?> sound, int file, long from, long start, long by) {
        this(sound, file, start - from > Listened.JOIN_MS ? start : from,
                by >= 0 && start - from > Listened.JOIN_MS ? Math.max(by, start) : by);
    }

    /**
     * Where the sound already known begins, if passing over a damaged place reaches it: the next stretch listened to, or
     * {@code skip}, where sound passed over before begins. All up to there is to be passed over; -1: it is not reached.
     */
    public static long passedOver(Listened<?> sound, int file, long from, long start, long skip) {
        long known = Math.min(sound.nextFrom(file, from), skip);
        return known != Long.MAX_VALUE && start >= known && known - from > Listened.JOIN_MS && start > from ? known : -1;
    }

    /**
     * Whether no sound is left once a damaged place is passed over: what was not heard is not to be marked as heard then.
     * start: where listening begins instead of the place asked for; length: of the file, 0 if it is not known.
     */
    public static boolean nothingAfter(Listened<?> sound, int file, long from, long start, long length) {
        return start > from && start >= Math.min(length > 0 ? length - LITTLE_MS : Long.MAX_VALUE, sound.nextFrom(file, from));
    }

    public int size() { return run != null ? run.size() : count; }
    public int lastPlace() { return run == null || run.size() == 0 ? -1 : run.place(run.size() - 1); }
    /** The words of the last piece; none for a book with a text. */
    public List<HeardText.Word> latest() { return latest; }

    /** The words from here on are known: those heard again a little past this place are left out. */
    public void upTo(long known) { this.known = known; }

    /** The next piece, at this time of the file. start: of the sound read for the stretch. False if none of the words are in the text. */
    public boolean hear(long start, String[] tokens, float[] seconds, float[] piece, int rate, long at) {
        begin(Math.min(start, from));
        boolean known = add(tokens, seconds, piece, rate, at);
        reach(at + piece.length * 1000L / rate, false);
        return known;
    }

    /** The sound could not be read any further than the last piece. */
    public void broken(long to) {
        end(to);
        begin(from);
        reach(to, false);
    }

    /** All is listened to up to the next stretch, which begins here. */
    public void joined(long next) {
        if (by == Long.MAX_VALUE) end(next);   // no better start is to come
        begin(from);
        reach(next, false);
    }

    /** The file ends here; length: what is known of it. */
    public void fileEnded(long to, long length) {
        end(to);
        begin(from);
        sound.setDuration(file, length);
        reach(to, true);
    }

    /** Listened to this place: if the words must reach back to a place before it, they start without a silence. */
    public void settle(long to) {
        if (cut == null || to < by) return;
        // The first word may be cut in two
        start(cut.size() > 1 && cut.get(1).first() <= by ? 1 : 0, to);
    }

    private void begin(long ms) {
        if (run != null) {
            if (places == null) places = live.begin(file, ms);
        } else if (words == null && cut == null) {
            words = heard.begin(file, ms);
        }
    }

    private boolean add(String[] tokens, float[] seconds, float[] piece, int rate, long at) {
        if (run != null) {
            HeardWords found = HeardWords.of(tokens, seconds, 0, live.book());
            WordTimes.correct(found, piece, rate, at);
            return run.add(found);
        }
        latest = HeardText.corrected(HeardText.words(tokens, seconds, at), piece, rate, at);
        if (known != Long.MAX_VALUE) {
            latest = new ArrayList<>(latest);
            latest.removeIf(w -> w.first() >= known - EndTitle.OVER_MS);
        }
        count += latest.size();
        if (cut == null) {
            heard.add(words, latest, at, false);
            return true;
        }
        boolean first = cut.isEmpty();
        cut.addAll(latest);
        if (first && !cut.isEmpty() && by == Long.MAX_VALUE && afterSilence()) {
            start(0, at);
            return true;
        }
        for (int i = 1; i < cut.size(); i++) {
            if (cut.get(i).first() > by) break;
            if (cut.get(i).first() - cut.get(i - 1).last() < CUT_MS) continue;
            start(i, at);
            return true;
        }
        settle(at + piece.length * 1000L / rate);
        return true;
    }

    /** The end of a file is listened to from the middle of a silence: the first word is whole, the title of the next chapter may be. */
    private boolean afterSilence() {
        HeardText.Word w = cut.get(0);
        if (w.last() - w.first() >= INSIDE_MS) {
            long ms = w.last() - WORD_MS;
            cut.set(0, new HeardText.Word(w.before(), w.text(), w.after(), Math.max(w.start(), ms), ms, w.last()));
            return true;
        }
        return w.first() - from >= CUT_MS;
    }

    /** The end of the sound is here and no silence was found: all but the first word, which may be cut in two. */
    private void end(long to) {
        if (cut == null) return;
        if (cut.size() > 1) {
            start(1, to);
            return;
        }
        long ms = cut.isEmpty() ? from : Math.min(to, cut.get(0).last() + CUT_MS);
        cut = null;
        words = heard.begin(file, ms);
    }

    private void start(int i, long to) {
        List<HeardText.Word> rest = List.copyOf(cut.subList(i, cut.size()));
        cut = null;
        words = heard.begin(file, rest.isEmpty() ? by : Math.min(by, rest.get(0).first()));
        heard.add(words, rest, to, false);
    }

    private void reach(long to, boolean toEnd) {
        if (run != null) live.update(places, run, to, toEnd);
        else if (words != null) heard.add(words, List.of(), to, toEnd);
    }
}
