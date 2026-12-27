package io.github.bsamsonov.listenreadheard;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class HeardPersistenceTest {
    private static final List<String> NAMES = List.of("first.mp3", "second.mp3");
    private static final long[] SIZES = {10, 20};
    private static final String TEXT = "The woman opened the door and looked at the old garden.";
    private static final String AUDIO = "#audio\tfirst.mp3\t10\t20000\n#audio\tsecond.mp3\t20\t30000\n";
    private static final String HEADER = "#heard\t1\n" + AUDIO;
    private static final String PART = "#part\t0\t1000\t2000\t0\n";
    private static final String WORD = "\tDoor\t.\t1100\t1100\t1200\n";

    public static void main(String[] args) throws IOException {
        badSavesLeaveTheOpenTextAlone();
        escapesAndHeaders();
        fillsOnlyMissingSound();
        olderOverlappingStretchesCannotReverseTime();
        doubtfulWordsDoNotConnectDistantPlaces();
        chapterProbesStayBeforeTheNextKnownWords();
        System.out.println("HeardPersistenceTest: OK");
    }

    private static void badSavesLeaveTheOpenTextAlone() throws IOException {
        var sound = heard();
        eq(true, sound.read(bytes((HEADER + PART + WORD + "#end\n").replace("\n", "\r\n"))));
        eq(20_000L, sound.duration(0));
        eq("Door", sound.snapshot().get(0).words().get(0).text());
        var previous = sound.snapshot();

        for (String invalid : List.of(
                "#part\t-1\t1000\t2000\t0\n",
                "#part\t2\t1000\t2000\t0\n",
                "#part\t0\t2000\t1000\t0\n",
                "#part\t0\t1000\t2000\t2\n",
                PART + "#part\t0\t500\t1000\t0\n",
                PART + "\tDoor\t.\t1100\t1200\t1100\n",
                PART + "Front\tDoor\t.\t1100\t1100\t1200\n",
                PART + "\tDoor\topens\t1100\t1100\t1200\n",
                PART + "\t.\t\t1100\t1100\t1200\n")) {
            eq(false, sound.read(bytes(HEADER.replace("20000", "15000") + invalid + "#end\n")));
            eq(previous, sound.snapshot());
            eq(20_000L, sound.duration(0));
        }
    }

    private static void escapesAndHeaders() {
        eq("a\tb\r\nc\\d", HeardText.unescape("a\\tb\\r\\nc\\\\d"));
        rejects(() -> HeardText.unescape("a\\q"));
        rejects(() -> HeardText.unescape("a\\"));
        rejects(() -> Listened.AudioLine.parse("#audio\tfirst.mp3\t10\t-1").ms());
        rejects(() -> LiveMap.Head.parse("#live\t2\t-1\t1"));
        rejects(() -> LiveMap.Head.parse("#live\t2\t1\t1\textra"));
        rejects(() -> LiveMap.Head.parse("#live\t3\t1\t1"));
    }

    private static void fillsOnlyMissingSound() throws IOException {
        var live = live();
        eq(true, live.read(bytes(live.head() + "\n" + AUDIO
                + "#part\t0\t2000\t4000\t0\n2000\t4\n"
                + "#part\t1\t0\t30000\t1\n#end\n")));
        var sound = heard();
        add(sound, 0, 0, 5000, true, words("The woman opened the door and looked at the old garden", 0, 500));
        add(sound, 1, 0, 4000, false, words("The woman opened the door", 0, 500));

        eq(7, sound.fill(live));
        eq(null, live.missing(0, 0));
        eq(-1, sound.fill(live));

        live = live();
        new HeardRun(live, 0, 0, -1).fileEnded(4000, 4000);
        sound = heard();
        add(sound, 0, 0, 4000, false, words("The woman opened the door", 0, 500));
        eq(-1, sound.fill(live));
        eq(new Listened.Point(1, 0), live.missing(0, 0));
    }

    private static void olderOverlappingStretchesCannotReverseTime() throws IOException {
        var live = live();
        eq(true, live.read(bytes(live.head() + "\n" + AUDIO
                + "#part\t0\t0\t2000\t0\n1000\t0\n1700\t1\n"
                + "#part\t0\t1500\t2500\t0\n1600\t2\n2000\t3\n#end\n")));
        eq(3, live.snapshot().size());
        eq(new Position(0, TEXT.indexOf("woman")), live.snapshot().at(0, 1750));
    }

    private static void doubtfulWordsDoNotConnectDistantPlaces() throws IOException {
        var live = new LiveMap(new BookWords(List.of(TEXT.repeat(6))), "Book", NAMES, SIZES);
        eq(true, live.read(bytes(live.head() + "\n" + AUDIO
                + "#part\t0\t0\t18000\t0\n1000\t0\n15000\t45\n#end\n")));
        var between = new Position(0, TEXT.indexOf("door"));
        eq(false, live.snapshot().knows(between));
        eq(null, live.snapshot().timeOf(between));
    }

    private static void chapterProbesStayBeforeTheNextKnownWords() throws IOException {
        var live = live();
        eq(true, live.read(bytes(live.head() + "\n" + AUDIO
                + "#part\t0\t7000\t8000\t0\n7000\t5\n7300\t7\n#end\n")));
        eq(null, live.guess(6, live::duration, point -> point));
        var longBook = new LiveMap(new BookWords(List.of(TEXT.repeat(10))), "Book", NAMES, SIZES);
        eq(true, longBook.read(bytes(longBook.head() + "\n" + AUDIO
                + "#part\t0\t15000\t16000\t0\n15000\t60\n15500\t62\n#end\n")));
        eq(new Listened.Point(0, 0), longBook.guess(40, longBook::duration,
                point -> point.ms() == 0 ? point : new Listened.Point(1, 0)));
        eq(new Listened.Point(0, 0), longBook.guess(40, longBook::duration, point -> point.ms() == 0 ? point : null));
        eq(null, live.guess(4, live::duration, point -> new Listened.Point(0, 7000)));
        eq(null, live.guess(4, live::duration, point -> new Listened.Point(1, 0)));
        eq(null, live.guess(4, live::duration, point -> null));

        var search = new ChapterSearch(live(), new int[]{0, 5});
        eq(null, search.first(0, file -> false, point -> new Listened.Point(point.file() + 1, 0)));
        eq(null, search.first(0, file -> false, point -> new Listened.Point(point.file(), point.ms() + 15_000)));
    }

    private static void add(HeardText sound, int file, long from, long to, boolean end, List<HeardText.Word> words) {
        sound.add(sound.begin(file, from), words, to, end);
    }

    private static List<HeardText.Word> words(String words, long from, long step) {
        var result = new ArrayList<HeardText.Word>();
        for (String word : words.split(" ")) {
            result.add(new HeardText.Word(" ", word, "", from, from, from));
            from += step;
        }
        return result;
    }

    private static void rejects(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Bad input was accepted");
        } catch (IllegalArgumentException expected) {}
    }

    private static HeardText heard() { return new HeardText("Book", NAMES, SIZES); }

    private static LiveMap live() { return new LiveMap(new BookWords(List.of(TEXT)), "Book", NAMES, SIZES); }

    private static ByteArrayInputStream bytes(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
