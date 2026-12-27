package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadheard.SyncMap;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.util.ArrayList;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** What the screen is told of the voice of its book, with sound and without (ALOUD-05). */
final class ShownVoiceTest {
    private static final class Player implements SoundVoice.Player {
        final List<String> told = new ArrayList<>();
        String key = "a", error = "";
        boolean loaded = true, wanted;
        int file;
        long ms;
        float speed = 1f;

        @Override public void addListener(Listener l) {}
        @Override public String key() { return key; }
        @Override public int file() { return file; }
        @Override public long ms() { return ms; }
        @Override public boolean playing() { return false; }   // the silence of a call: the button shows what is wanted
        @Override public boolean loaded() { return loaded; }
        @Override public boolean wanted() { return wanted; }
        @Override public void play() { told.add("play"); }
        @Override public void pause() { told.add("pause"); }
        @Override public String error() { return error; }
        @Override public float speed() { return speed; }
        @Override public void previewSpeed(float speed) { told.add("preview " + speed); }
        @Override public void setSpeed(float speed) { told.add("set " + speed); }
    }

    private static final class Reader implements AloudVoice, AloudVoice.Download {
        final List<String> told = new ArrayList<>();
        boolean wanted, reads, fetched = true;
        Position word;

        @Override public boolean wanted() { return wanted; }
        @Override public Position word() { return word; }
        @Override public void play(Position from) { told.add("play " + from.block + ":" + from.offset); }
        @Override public void pause() { told.add("pause"); }
        @Override public boolean skip(int direction) { told.add("skip " + direction); return reads; }
        @Override public void move(Position to) { told.add("move"); }
        @Override public String error() { return "no voice"; }
        @Override public float speed() { return 0.9f; }
        @Override public void previewSpeed(float speed) { told.add("preview " + speed); }
        @Override public void setSpeed(float speed) { told.add("set " + speed); }
        @Override public Download download() { return this; }

        @Override public boolean ready() { return fetched; }
        @Override public boolean running() { return false; }
        @Override public String text() { return ""; }
        @Override public void start() {}
        @Override public void cancel() {}
        @Override public void listen(Runnable changed) {}
        @Override public void unlisten(Runnable changed) {}
    }

    private static SyncMap map;
    private static Sentences sentences;
    private static Position place;

    public static void main(String[] args) {
        soundReady();
        soundPlaces();
        soundOrders();
        noBook();
        readReady();
        readPlaces();
        readOrders();
        System.out.println("ShownVoiceTest: ok");
    }

    private static SoundVoice sound(Player p) { return new SoundVoice(p, "a", () -> map, () -> sentences); }

    private static void soundReady() {
        Player p = new Player();
        SoundVoice v = sound(p);
        eq(true, v.ready());
        p.key = "b";   // the player still has the book before
        eq(false, v.ready());
        p.key = null;
        eq(false, v.ready());
        p.key = "a";
        p.loaded = false;
        eq(false, v.ready());
    }

    private static void soundPlaces() {
        Player p = new Player();
        SoundVoice v = sound(p);
        map = null;
        sentences = null;
        eq(false, v.synced());
        eq(false, v.canSeek());
        eq(null, v.word());
        eq(null, v.place());
        // Two paragraphs are heard at 40 s and at 300 s; the map comes after the voice
        map = HeardInsides.syncMap("Book", List.of("x", "y"), new long[]{600_000, 600_000}, new int[]{0, 1}, new long[]{40_000, 300_000}, new int[]{3, 6},
                new int[]{0, 5}, 2, null);
        eq(true, v.synced());
        eq(false, v.canSeek());   // no sentences yet
        sentences = Sentences.of(new Book("", "", "en",
                List.of(new Block(Block.PARAGRAPH, 0, "One. Two.", new int[0])), List.of()));
        eq(true, v.canSeek());
        p.ms = 40_000;
        eq(new Position(3, 0), v.word());
        eq(new Position(3, 0), v.place());
        p.file = 1;
        p.ms = 300_000;
        eq(new Position(6, 5), v.word());
        eq(new Position(6, 5), v.place());
        // Long after the last word: nothing is heard, but the place stays, and the highlight goes away
        p.ms = 500_000;
        eq(null, v.word());
        eq(new Position(6, 5), v.place());
        eq(null, v.marked(null));
        Position word = new Position(3, 0);
        eq(word, v.marked(word));
    }

    private static void soundOrders() {
        Player p = new Player();
        SoundVoice v = sound(p);
        eq(false, v.wanted());
        p.wanted = true;
        eq(true, v.wanted());
        eq(null, v.missing());
        v.play();
        v.pause();
        eq(false, v.skip(1));   // the screen looks for the sentence in the map
        v.previewSpeed(2f);
        v.setSpeed(1.5f);
        eq(List.of("play", "pause", "preview 2.0", "set 1.5"), p.told);
        p.speed = 1.25f;
        eq(1.25f, v.speed());
        eq(2.5f, PlaybackSpeed.speedOf(v.speedSteps()));
        eq("", v.error());
        p.error = "cannot be played";
        eq("cannot be played", v.error());
    }

    /** The screen before its first book: the player may play on. */
    private static void noBook() {
        Player p = new Player();
        SoundVoice v = SoundVoice.ofNoBook(p);
        eq(false, v.ready());
        p.key = null;
        eq(false, v.ready());
        eq(false, v.canSeek());
        eq(false, v.synced());
        eq(null, v.word());
        eq(null, v.place());
        p.wanted = true;
        eq(true, v.wanted());
        v.pause();
        eq(List.of("pause"), p.told);
    }

    private static ReadVoice read(Reader r) { return new ReadVoice(r, () -> place); }

    private static void readReady() {
        ReadVoice v = read(new Reader());
        place = null;   // left, or a book without text
        eq(false, v.ready());
        eq(false, v.canSeek());
        place = new Position(2, 4);
        eq(true, v.ready());
        eq(true, v.canSeek());
        eq(true, v.synced());
    }

    private static void readPlaces() {
        Reader r = new Reader();
        ReadVoice v = read(r);
        place = new Position(2, 4);
        eq(null, v.word());
        eq(place, v.place());
        eq(place, v.marked(v.word()));   // silent: the sentence Play begins with
        r.word = new Position(2, 9);
        eq(r.word, v.word());
        eq(place, v.place());
        eq(r.word, v.marked(v.word()));
        place = new Position(5, 0);
        eq(place, v.place());
    }

    private static void readOrders() {
        Reader r = new Reader();
        ReadVoice v = read(r);
        eq(false, v.wanted());
        r.wanted = true;
        eq(true, v.wanted());
        eq(null, v.missing());
        r.fetched = false;
        eq(true, v.missing() == r);
        place = new Position(7, 1);
        v.play();   // from the place of now, not the one the book was opened at
        v.pause();
        eq(false, v.skip(-1));
        r.reads = true;
        eq(true, v.skip(1));
        v.previewSpeed(1.2f);
        v.setSpeed(1.1f);
        eq(List.of("play 7:1", "pause", "skip -1", "skip 1", "preview 1.2", "set 1.1"), r.told);
        eq(0.9f, v.speed());
        eq(1.5f, PlaybackSpeed.speedOf(v.speedSteps()));
        eq("no voice", v.error());
    }
}
