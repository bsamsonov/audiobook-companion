package io.github.bsamsonov.audiobookcompanion;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class HeardMarkdownTest {
    public static void main(String[] args) {
        HeardText h = new HeardText("Novel", List.of("Prologue.mp3", "End.mp3"), new long[]{1, 2});
        h.setDuration(0, 10_000);
        h.setDuration(1, 10_000);
        h.add(h.begin(0, 0), List.of(word("# ", "hello", ".", 100), word(" ", "world", ".", 500)), 1000, false);
        h.add(h.begin(0, 3000), List.of(word("- ", "next", "", 3000)), 4000, false);
        h.add(h.begin(1, 2000), List.of(word("", "1", ".", 2000), word(" ", "last", ".", 2100)), 10_000, true);
        String md = new String(HeardMarkdown.of(h, new HeardBook.Labels() {
            @Override public String file(int number) { return "File " + number; }
            @Override public String gap(long ms) { return "Gap " + ms; }
        }), StandardCharsets.UTF_8);
        eq("# Novel\n\n## Prologue\n\n\\# hello. world.\n\n…\n\n\\- next\n\n…\n\n## End\n\n…\n\n1\\. last.\n\n", md);
        System.out.println("HeardMarkdownTest: OK");
    }

    private static HeardText.Word word(String before, String text, String after, long ms) {
        return new HeardText.Word(before, text, after, ms, ms, ms);
    }
}
