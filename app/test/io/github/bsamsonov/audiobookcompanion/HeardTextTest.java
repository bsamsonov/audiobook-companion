package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.HeardText.Part;
import io.github.bsamsonov.audiobookcompanion.HeardText.Word;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class HeardTextTest {
    public static void main(String[] args) throws Exception {
        words();
        stretches();
        before();
        storage();
        into();
        System.out.println("HeardTextTest: OK");
    }

    private static void before() {
        HeardText t = new HeardText("Book", List.of("1.mp3", "2.mp3"), new long[]{1, 2});
        eq(new Listened.Point(0, 50_000), t.before(0, 60_000, 10_000));
        eq(new Listened.Point(0, 0), t.before(0, 14_000, 10_000));
        t.add(t.begin(0, 0), List.of(), 5000, false);
        t.add(t.begin(0, 80_000), List.of(), 90_000, false);
        eq(new Listened.Point(0, 5000), t.before(0, 14_000, 10_000));
        eq(new Listened.Point(0, 50_000), t.before(0, 60_000, 10_000));
        eq(new Listened.Point(0, 90_000), t.before(0, 90_000, 10_000));
        eq(new Listened.Point(1, 0), t.before(1, 3000, 10_000));
        eq(true, t.endsAt(0, 5000));
        eq(false, t.endsAt(0, 6000));
        eq(false, t.endsAt(1, 5000));
        eq(90_000L, t.heardTo(0, 85_000));
        eq(95_000L, t.heardTo(0, 95_000));
        eq(3000L, t.heardTo(1, 3000));
    }

    private static void words() {
        String[] tokens = {".", "▁\"", " _well", "-", "kn", "own*", ",\"", "▁", "\"didn", "’t", "▁he", "?\""};
        float[] times = new float[tokens.length];
        for (int i = 0; i < times.length; i++) times[i] = i * .25f;
        List<Word> words = HeardText.words(tokens, times, 1000);
        eq(List.of(
                new Word(". \" ", "well", "-", 1500, 1500, 1500),
                new Word("", "known", ",\"", 2000, 2000, 2250),
                new Word(" \"", "didn’t", "", 3000, 3000, 3250),
                new Word(" ", "he", "?\"", 3500, 3500, 3500)), words);
        eq(List.of(), HeardText.words(new String[]{"*_ \"", "...!"}, new float[]{0, 1}, 0));
        eq(List.of(new Word("! ", "hello", ".", 700, 700, 700),
                new Word(" ", "world", "", 700, 700, 700)),
                HeardText.words(new String[]{"! hello.  world"}, new float[]{.2f}, 500));
        eq(List.of(new Word(" ", "don't", "", 0, 0, 400)),
                HeardText.words(new String[]{"▁don", "'", "t"}, new float[]{0, .2f, .4f}, 0));
        eq(List.of(new Word(" ", "next", "", 2000, 2000, 2000)),
                HeardText.words(new String[]{" next"}, new float[]{0}, 2000));
        List<Word> corrected = HeardText.corrected(words, new float[4000], 1000, 1000);
        for (int i = 0; i < words.size(); i++) {
            Word w = words.get(i);
            eq(new Word(w.before(), w.text(), w.after(), w.first() + 300, w.first(), w.last()), corrected.get(i));
        }
        float[] sound = new float[4000];
        Arrays.fill(sound, 1);
        Arrays.fill(sound, 1000, 2000, 0);
        Word paused = word("hello", 2300);
        eq(new Word(" ", "hello", "", 3000, 2300, 2300),
                HeardText.corrected(List.of(paused), sound, 1000, 1000).get(0));
    }

    private static HeardText heard() {
        return new HeardText("Book", List.of("a\t\\\n.mp3", "b\r.mp3", "c.mp3"), new long[]{4, 5, 6});
    }

    private static Word word(String text, long ms) {
        return new Word(" ", text, "", ms, ms, ms);
    }

    private static void stretches() {
        HeardText h = heard();
        HeardText.Stretch late = h.begin(0, 5000);
        h.add(late, List.of(word("late", 5000)), 10000, true);
        HeardText.Stretch next = h.begin(1, 0);
        h.add(next, List.of(word("next", 0)), 1000, false);
        List<Part> old = h.snapshot();
        HeardText.Stretch first = h.begin(0, 0);
        h.add(first, List.of(word("first", 100)), 3000, false);
        List<Part> middle = h.snapshot();
        h.add(first, List.of(word("second", 3100)), 4960, false);
        eq(4, h.wordCount());
        eq(2, old.size());
        eq(1, middle.get(0).words().size());
        eq(true, old.get(0) == h.snapshot().get(1));
        eq(new HeardText.Point(1, 1000), h.missing(0, 0));
        eq(5000L, h.nextFrom(0, 0));
        eq(true, h.covers(0, 4970));
        eq(false, h.covers(1, 1000));
        h.setDuration(0, 10000);
        eq(6000L, h.between(0, 5000, new HeardText.Point(1, 1000)));
        try {
            middle.get(0).words().add(word("bad", 0));
            throw new AssertionError("Mutable words");
        } catch (UnsupportedOperationException expected) {}
        try {
            middle.clear();
            throw new AssertionError("Mutable snapshot");
        } catch (UnsupportedOperationException expected) {}
    }

    private static void storage() throws Exception {
        HeardText h = heard();
        h.setDuration(0, 2000);
        h.setDuration(1, 5000);
        h.add(h.begin(1, 200), List.of(new Word(" \"", "don’t", "!\"", 450, 200, 400)), 500, false);
        h.add(h.begin(0, 0), List.of(word("first", 0), word("word", 500)), 2000, true);
        h.add(h.begin(2, 0), List.of(), 1000, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        h.write(out);
        HeardText copy = heard();
        eq(true, copy.read(new ByteArrayInputStream(out.toByteArray())));
        eq(h.snapshot(), copy.snapshot());
        eq(2000L, copy.duration(0));
        eq(5000L, copy.duration(1));
        eq(3, copy.wordCount());
        String[] lines = out.toString("UTF-8").split("\n");
        for (int i = 0; i < lines.length; i++) {
            String[] broken = lines.clone();
            broken[i] = "broken";
            eq(false, read(copy, String.join("\n", broken) + "\n"));
            eq(false, read(copy, String.join("\n", Arrays.copyOf(lines, i)) + "\n"));
            eq(h.snapshot(), copy.snapshot());
            eq(5000L, copy.duration(1));
        }
        for (int i = 0; i < out.size(); i++) {
            eq(false, copy.read(new ByteArrayInputStream(out.toByteArray(), 0, i)));
            eq(h.snapshot(), copy.snapshot());
        }
        eq(false, read(copy, out.toString("UTF-8") + "extra\n"));
        HeardText other = new HeardText("Book", h.names, new long[]{4, 5, 7});
        eq(false, other.read(new ByteArrayInputStream(out.toByteArray())));
        eq(0, other.wordCount());
        eq(false, copy.read(new ByteArrayInputStream(new byte[]{(byte) 0xff})));
    }

    private static boolean read(HeardText h, String text) throws Exception {
        return h.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static void into() {
        HeardText empty = heard();
        empty.setDuration(0, 1234);
        LiveMap emptyLive = new LiveMap(new BookWords(List.of("word")), "Book", empty.names, new long[]{4, 5, 6});
        empty.into(emptyLive);
        eq(1234L, emptyLive.snapshot().duration(0));
        List<String> texts = new ArrayList<>();
        List<Word> words = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            texts.add("word" + i);
            words.add(word(texts.get(i), i * 500L));
        }
        HeardText h = new HeardText("Book", List.of("a"), new long[]{1});
        h.setDuration(0, 75000);
        h.add(h.begin(0, 35000), words.subList(70, 150), 75000, true);
        h.add(h.begin(0, 0), words.subList(0, 70), 34980, false);
        LiveMap live = new LiveMap(new BookWords(texts), "Book", h.names, new long[]{1});
        h.into(live);
        eq(75000L, live.duration(0));
        eq(null, live.missing(0, 0));
        eq(150, live.snapshot().size());
        for (int i = 0; i < 150; i++) {
            eq(new Position(i, 0), live.snapshot().at(0, i * 500L));
            eq(true, live.snapshot().knows(new Position(i, 0)));
        }
    }
}
