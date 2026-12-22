package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.TocEntry;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** The recognised book as Markdown, including the places where the words are still missing. */
final class HeardMarkdown {
    static byte[] of(HeardText heard, HeardBook.Labels labels) {
        long[] durations;
        List<HeardText.Part> parts;
        synchronized (heard) {
            durations = heard.durations.clone();
            parts = heard.snapshot();
        }
        return format(HeardBook.of(heard.title, heard.names, durations, parts, labels, true)).getBytes(StandardCharsets.UTF_8);
    }

    static String format(HeardBook heard) {
        StringBuilder text = new StringBuilder("# ").append(line(heard.book.title)).append("\n\n");
        List<TocEntry> toc = heard.book.toc;
        int chapter = 0, gap = 0;
        for (int i = 0; i < heard.book.blocks.size(); i++) {
            Block block = heard.book.blocks.get(i);
            boolean heading = false;
            while (chapter < toc.size() && toc.get(chapter).block == i) {
                String title = toc.get(chapter++).title;
                text.append("## ").append(line(title)).append("\n\n");
                heading |= block.kind == Block.HEADING && (block.text.equals(title) || block.text.equals(title + "."));
            }
            if (gap < heard.gaps.size() && heard.gaps.get(gap).block() == i) {
                text.append("…\n\n");
                gap++;
            } else if (!heading && !block.text.isBlank()) {
                text.append(escape(block.text)).append("\n\n");
            }
        }
        return text.toString();
    }

    private static String line(String text) { return text.replace('\n', ' ').replace('\r', ' '); }

    private static String escape(String text) {
        text = line(text);
        // Ordered lists have their marker after the number.
        text = text.replaceFirst("^([0-9]{1,9})([.)])(?=\\s|$)", "$1\\\\$2");
        StringBuilder escaped = new StringBuilder();
        int at = 0;
        while (at < text.length() && "#>+*_=~`\\[!<|-".indexOf(text.charAt(at)) >= 0) {
            escaped.append('\\').append(text.charAt(at++));
        }
        return escaped.append(text.substring(at)).toString();
    }
}
