package io.github.bsamsonov.listenreadahead;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.ChapterSearch;
import io.github.bsamsonov.listenreadheard.EndTitle;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.function.UnaryOperator;

/** Chooses what to listen to for one book. */
public final class ListenPlan {
    /** With so much left ahead of a playing voice the next round begins, and it ends with so much. */
    private static final long PLAY_LOW_MS = 3 * 60_000, PLAY_GOAL_MS = 15 * 60_000;
    /** The same for a paused book on the screen: enough for the text to be there at once when it plays. */
    private static final long PAUSE_LOW_MS = 30_000, PAUSE_GOAL_MS = 60_000;
    /** Without a text: the screen must be full of it before it is shown, and a long sentence not finished yet does not count. */
    private static final long PAUSE_HEARD_LOW_MS = 2 * 60_000, PAUSE_HEARD_GOAL_MS = 5 * 60_000;
    /** The heading of the next chapter may be so near to the end of a file. */
    private static final long EDGE_MS = 10_000;
    /** At the start of a file the title often comes after a pause, behind the number of the chapter. */
    private static final long TITLE_MS = 15_000;
    /** So many words are enough to tell English, where one in twenty at least is one of these. */
    private static final int ENGLISH_WORDS = 300, ENGLISH_SHARE = 20;
    private static final Set<String> ENGLISH = Set.of("the", "and", "of", "to");
    /** Less than this ahead of the voice: the fast cores too. */
    private static final long URGENT_MS = 20_000;
    /** So much sound without a single word of the text: they do not belong together. */
    private static final long MISMATCH_MS = 3 * 60_000;
    /** The voice may be so far past the place reached; the work, being faster, goes on and overtakes it. */
    private static final long BEHIND_MS = 20_000;
    /** Without a text: listening begins so much before the voice, at the start of a word and with something to read before it. */
    private static final long LEAD_MS = 10_000;

    public record Now(boolean open, Place place, boolean visible, boolean model, int modelFailed) {}
    public record Place(int file, long ms, int moves, boolean playing) {}
    public enum Kind { VOICE, SEARCH, FILE_START, FILE_END, REST, CHAPTER }
    /**
     * by: the place the words must reach back to, when the start may be in the middle of a word; -1: it is not.
     * word: the word looked for in a search or a chapter probe; -1 for other work.
     */
    public record Task(Listened.Point from, Kind kind, long by, int word) {
        Task(Listened.Point from, Kind kind, long by) { this(from, kind, by, -1); }
        Task(Listened.Point from, Kind kind) { this(from, kind, -1); }
    }
    record English(int common, int words) {}

    private final Listened<?> sound;
    private final LiveMap live;
    private final HeardText heard;
    private final int files;
    private final ChapterSearch chapters;
    private final Troubles troubles;
    /** Ends of files listened to: the number of the file * 2, + 1 for its end. */
    private final Set<Integer> edges = new HashSet<>();
    private int words, english;
    /** Moves for which nothing of the text was heard; -1: none. */
    private volatile int mismatch = -1;
    private long unheardMs;
    private int unheardMoves;

    public ListenPlan(Listened<?> sound, int files, int[] chapters, Troubles troubles) {
        this.sound = sound;
        live = sound instanceof LiveMap map ? map : null;
        heard = sound instanceof HeardText text ? text : null;
        this.files = files;
        this.chapters = live == null ? null : new ChapterSearch(live, chapters);
        this.troubles = troubles;
    }

    public boolean mismatch(int moves) { return mismatch == moves; }

    /** What to listen to at the voice, or null. */
    Task atVoice(Now now) {
        Listened.Point p = next(now, false);
        if (p == null || doubt(now)) return null;
        if (heard == null) return new Task(p, Kind.VOICE);
        Listened.Point from = troubles.after(sound.before(p.file(), p.ms(), LEAD_MS), p, now.place.moves);
        return new Task(from, Kind.VOICE, from.ms() == 0 || sound.endsAt(from.file(), from.ms()) ? -1 : p.ms());
    }

    private Listened.Point next(Now now, boolean working) {
        if (!spare(now)) return null;
        Place p = now.place;
        return next(sound, p.file, p.ms, p.playing, now.visible, working, f -> troubles.gaveUp(f, p.moves),
                at -> troubles.past(sound, at, p.moves));
    }

    /** past: {@link Troubles#past}. */
    public static Listened.Point next(Listened<?> sound, int file, long ms, boolean playing, boolean visible, boolean working,
            IntPredicate broken, UnaryOperator<Listened.Point> past) {
        if (!playing && !visible) return null;
        Listened.Point p = past.apply(sound.missing(file, ms));
        if (p == null || broken.test(p.file())) return null;
        boolean text = sound instanceof LiveMap;
        long goal = playing ? working ? PLAY_GOAL_MS : PLAY_LOW_MS
                : text ? working ? PAUSE_GOAL_MS : PAUSE_LOW_MS : working ? PAUSE_HEARD_GOAL_MS : PAUSE_HEARD_LOW_MS;
        return sound.between(file, ms, p) < goal ? p : null;
    }

    /** What to listen to in advance, or null. */
    Task inAdvance(Now now) {
        if (!spare(now)) return null;
        return heard != null ? chore(now) : chapter(now);
    }

    private Task chore(Now now) {
        Place p = now.place;
        List<HeardText.Part> parts = heard.snapshot();
        for (int f = 0; f < files; f++) {
            if (troubles.gaveUp(f, p.moves)) continue;
            Listened.Point start = edges.contains(f * 2) ? null : troubles.missing(sound, f, 0, p.moves);
            if (start != null && start.file() == f && start.ms() < TITLE_MS) return new Task(start, Kind.FILE_START);
            long end = sound.duration(f);
            if (end <= 2 * EDGE_MS || edges.contains(f * 2 + 1)) continue;
            long title = f + 1 < files ? EndTitle.again(parts, f, end - EDGE_MS) : -1;
            if (title >= 0 || !troubles.covers(sound, f, end - 1000, p.moves)) {
                long from = title >= 0 ? title : sound.heardTo(f, end - EDGE_MS);
                Listened.Point round = troubles.past(sound, new Listened.Point(f, from), p.moves);
                if (round == null || round.file() != f) continue;
                from = round.ms();
                return new Task(new Listened.Point(f, from), Kind.FILE_END, EndTitle.by(sound, f, from, end - EDGE_MS));
            }
        }
        Listened.Point rest = missing(now, p.file, p.ms);
        if (rest == null) rest = missing(now, 0, 0);
        return rest == null ? null : new Task(rest, Kind.REST);
    }

    /**
     * The next probe for the chapters of a book with a text; first for any word of the text, if the voice is in something
     * that is not in it.
     */
    private Task chapter(Now now) {
        if (chapters == null) return null;
        Place p = now.place;
        IntPredicate broken = f -> troubles.gaveUp(f, p.moves);
        UnaryOperator<Listened.Point> past = at -> troubles.past(sound, at, p.moves);
        ChapterSearch.Target t = chapters.first(p.moves, broken, past);
        if (t == null) t = chapters.next(p.file, p.ms, broken, past);
        return t == null ? null : new Task(t.from(), Kind.CHAPTER, -1, t.word());
    }

    private boolean spare(Now now) {
        Place p = now.place;
        return now.open && p != null && (p.playing || now.visible) && now.model && now.modelFailed != p.moves && !mismatch(p.moves);
    }

    private Listened.Point missing(Now now, int file, long ms) {
        int moves = now.place.moves;
        Listened.Point p = troubles.missing(sound, file, ms, moves);
        while (p != null && troubles.gaveUp(p.file(), moves)) p = troubles.missing(sound, p.file() + 1, 0, moves);
        return p;
    }

    /** The start or end is being tried; do not choose it again unless asked to. */
    void tried(Kind kind, int file) {
        if (kind == Kind.FILE_START || kind == Kind.FILE_END) edges.add(file * 2 + (kind == Kind.FILE_END ? 1 : 0));
    }

    public void tryAgain(Kind kind, int file) {
        edges.remove(file * 2 + (kind == Kind.FILE_END ? 1 : 0));
    }

    /** Whether the sound after this place is still what is needed most. */
    boolean goOn(Now now, Kind kind, int file, long ms) {
        if (kind == Kind.FILE_END) return true;
        if (kind == Kind.FILE_START) {
            if (next(now, false) == null) return ms < TITLE_MS;
            if (ms < TITLE_MS) tryAgain(kind, file);   // the voice first, then the rest of the title
            return false;
        }
        if (kind == Kind.REST || kind == Kind.CHAPTER) {
            Place p = now.place;
            return now.open && p != null && (p.playing || now.visible) && (next(now, false) == null || doubt(now));
        }
        LiveMap.Point p = next(now, true);
        return p != null && p.file() == file && p.ms() >= ms - 100 && p.ms() <= ms + BEHIND_MS;
    }

    boolean urgent(Now now) {
        Place p = now.place;
        if (p == null) return false;
        LiveMap.Point m = troubles.missing(sound, p.file, p.ms, p.moves);
        return m != null && sound.between(p.file, p.ms, m) < URGENT_MS;
    }

    /** The words heard in one piece. */
    void heard(List<HeardText.Word> piece) {
        for (HeardText.Word w : piece) if (ENGLISH.contains(BookWords.norm(w.text()))) english++;
        words += piece.size();
    }

    English notEnglish(Now now) {
        Place p = now.place;
        if (p == null || heard == null || words < ENGLISH_WORDS || english * ENGLISH_SHARE >= words) return null;
        English result = new English(english, words);
        words = english = 0;   // a place chosen by the reader is a new try
        mismatch = p.moves;
        return result;
    }

    /** Whether to stop at the voice and try the rest of the book for any word of the text. */
    boolean nothingHeard(Now now, long ms) {
        Place p = now.place;
        if (p == null || heard != null || live.snapshot().size() > 0) return false;
        if (p.moves != unheardMoves) unheardMs = 0;
        unheardMoves = p.moves;
        unheardMs += ms;
        return unheardMs >= MISMATCH_MS;
    }

    private boolean doubt(Now now) {
        Place p = now.place;
        return live != null && p != null && p.moves == unheardMoves && unheardMs >= MISMATCH_MS && live.snapshot().size() == 0;
    }

    /** After the voice and the rest of the book were tried, how much was heard at the voice without a word of the text. */
    long noTextHeard(Now now) {
        if (!spare(now) || !doubt(now)) return -1;
        mismatch = unheardMoves;
        return unheardMs;
    }
}
