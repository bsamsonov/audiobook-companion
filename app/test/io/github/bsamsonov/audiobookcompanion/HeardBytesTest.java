package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.HeardText.Word;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class HeardBytesTest {
    public static void main(String[] args) throws Exception {
        decoded();
        repaired();
        kept();
        System.out.println("HeardBytesTest: OK");
    }

    private static void decoded() {
        String[] plain = {"▁a", "<", "0xC3", ">"};
        eq(true, plain == HeardBytes.decoded(plain));
        eq(List.of("▁caf", "é", "", "▁10", "°", "", "—", "", "", "▁x"), decoded("▁caf", "<0xC3>", "<0xA9>", "▁10", "<0xC2>", "<0xB0>",
                "<0xE2>", "<0x80>", "<0x94>", "▁x"));
        eq(List.of("é", "", "ô", ""), decoded("<0xC3>", "<0xA9>", "<0xC3>", "<0xB4>"));
        // Cut in the middle of a letter
        eq(List.of("▁caf", "", "▁x"), decoded("▁caf", "<0xC3>", "▁x"));
        eq(List.of("", "s"), decoded("<0xA9>", "s"));
        eq(List.of("▁caf", "é", "", "", "s"), decoded("▁caf", "<0xC3>", "<0xA9>", "<0xE2>", "s"));
    }

    private static List<String> decoded(String... tokens) { return Arrays.asList(HeardBytes.decoded(tokens)); }

    /** What was kept without the letters becomes what is kept with them. */
    private static void repaired() {
        same("▁the", "▁caf", "<0xC3>", "<0xA9>", ".", "▁There");
        same("▁K", "<0xC3>", "<0xB4>", "l", "ade", "'s", "▁of");
        same("▁", "<0xC3>", "<0x89>", "l", "an", "▁went");
        same("▁caf", "<0xC3>", "<0xA9>");
        same("▁n", "<0xC3>", "<0xA9>", "v", "<0xC3>", "<0xA9>", ",", "▁and", "▁caf", "<0xC3>", "<0xA9>", "▁too");
        same("▁30", "<0xC2>", "<0xB0>", ".", "▁It");
        same("▁go", "<0xE2>", "<0x80>", "<0x94>", "and", "▁see");
        same("▁go", "▁", "<0xE2>", "<0x80>", "<0x94>", "▁and", "▁see");
        same("▁caf", "<0xC3>", "▁and");
        same("▁caf", "<0xC3>", "<0xA9>", "<0xE2>");
        // The second word has the time of its own first letter, not of the dash
        same("▁go", "<0xE2>", "<0x80>", "<0x94>", "<0xC3>", "<0x89>", "lan", "▁went");
        eq(4000L, HeardText.words(HeardBytes.decoded(new String[]{"▁go", "<0xE2>", "<0x80>", "<0x94>", "<0xC3>", "<0x89>", "lan"}),
                new float[]{0, 1, 2, 3, 4, 5, 6}, 0).get(1).first());
        same("▁the", "▁caf", "<0xC3>", "<0xA9>", "’", "s", "▁owner");
        same("▁the", "▁caf", "<0xC3>", "<0xA9>", "'s", "▁owner");
        same("▁go", "▁", "<0xE2>", "<0x80>", "<0x94>", "▁caf", "<0xC3>", "<0xA9>", "▁and");
        same("▁go", "▁", "<0xE2>", "<0x80>", "<0x94>", "▁", "<0xC3>", "<0x89>", "lan", "▁and");
        List<Word> plain = List.of(new Word(" ", "0xC3", ">", 0, 0, 0), new Word("<", "a", "", 1, 1, 1));
        eq(true, plain == HeardBytes.repaired(plain));
    }

    private static void same(String... tokens) {
        float[] times = new float[tokens.length];
        for (int i = 0; i < times.length; i++) times[i] = i;
        List<Word> right = HeardText.words(HeardBytes.decoded(tokens), times, 0);
        List<Word> repaired = HeardBytes.repaired(HeardText.words(tokens, times, 0));
        eq(line(right), line(repaired));
        eq(right.stream().map(Word::first).toList(), repaired.stream().map(Word::first).toList());
    }

    private static String line(List<Word> words) {
        StringBuilder all = new StringBuilder();
        for (Word w : words) all.append(w.before()).append('[').append(w.text()).append(']').append(w.after());
        return all.toString();
    }

    private static void kept() throws Exception {
        String[] tokens = {"▁caf", "<0xC3>", "<0xA9>", "▁was"};
        HeardText old = new HeardText("Book", List.of("1.mp3"), new long[]{1});
        old.add(old.begin(0, 0), HeardText.words(tokens, new float[]{0, 1, 2, 3}, 0), 5000, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        old.write(out);
        eq(true, out.toString(StandardCharsets.UTF_8).contains("0xC3"));
        HeardText read = new HeardText("Book", List.of("1.mp3"), new long[]{1});
        eq(true, read.read(new ByteArrayInputStream(out.toByteArray())));
        eq(List.of("café", "was"), read.snapshot().get(0).words().stream().map(Word::text).toList());
    }
}
