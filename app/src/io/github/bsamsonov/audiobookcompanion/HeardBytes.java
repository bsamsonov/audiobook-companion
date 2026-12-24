package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.HeardText.Word;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A letter the speech model has no token for, like é, comes from it byte by byte: {@code <0xC3>}, {@code <0xA9>}. Here the bytes
 * become the letter again; those that make none are left out.
 */
final class HeardBytes {
    private static final Pattern BYTES = Pattern.compile("(?:<0x[0-9A-F]{2}>)+");
    /** What {@link BookWords#WORD} has made of such a token in the words kept by the versions which did not know of them. */
    private static final Pattern KEPT = Pattern.compile("0x[0-9A-F]{2}");

    private HeardBytes() {}

    /** The same number of tokens, so their times still fit: the letter is in the place of its first byte, the others are empty. */
    static String[] decoded(String[] tokens) {
        String[] result = tokens;
        for (int i = 0; i < tokens.length; ) {
            int end = i;
            StringBuilder bytes = new StringBuilder();
            while (end < tokens.length && BYTES.matcher(tokens[end]).matches()) bytes.append(tokens[end++]);
            if (end == i) {
                i++;
                continue;
            }
            if (result == tokens) result = tokens.clone();
            result[i++] = text(bytes);
            while (i < end) result[i++] = "";
        }
        return result;
    }

    private static String text(CharSequence bytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < bytes.length(); i += 6) out.write(Integer.parseInt(bytes.subSequence(i + 3, i + 5).toString(), 16));
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString();
        } catch (CharacterCodingException e) {
            return "";
        }
    }

    /** The words as they would be if the letters had been there from the start; the same list if none is missing. */
    static List<Word> repaired(List<Word> words) {
        List<Word> result = null;
        for (int i = 0; i < words.size(); i++) {
            if (!opens(words, i)) {
                if (result != null) result.add(words.get(i));
                continue;
            }
            if (result == null) result = new ArrayList<>(words.subList(0, i));
            // The pieces of a word are around its bytes: "caf<" "0xC3><" "0xA9>" "s"
            int from = i, to = i + 1;
            if (words.get(i).before().equals("") && !result.isEmpty() && result.get(result.size() - 1).after().endsWith("<")) {
                result.remove(result.size() - 1);
                from--;
            }
            while (to < words.size() && (opens(words, to)
                    || KEPT.matcher(words.get(to - 1).text()).matches() && words.get(to - 1).after().endsWith(">")
                    && words.get(to).before().isEmpty())) to++;
            List<Word> joined = joined(words.subList(from, to));
            if (joined.isEmpty() && to < words.size()) {
                // Only a mark, like a dash with a space at both sides: it goes before the next word
                Word next = words.get(to);
                result.add(new Word(marks(words.subList(from, to)) + next.before(), next.text(), next.after(),
                        next.start(), next.first(), next.last()));
                i = to;
            } else {
                result.addAll(joined);
                i = to - 1;
            }
        }
        return result == null ? words : result;
    }

    private static boolean opens(List<Word> words, int i) {
        Word w = words.get(i);
        return KEPT.matcher(w.text()).matches() && w.after().startsWith(">")
                && (w.before().endsWith("<") || w.before().isEmpty() && i > 0 && words.get(i - 1).after().endsWith("<"));
    }

    private static String marks(List<Word> words) {
        StringBuilder all = new StringBuilder();
        for (Word w : words) all.append(w.before()).append(w.text()).append(w.after());
        return BYTES.matcher(all).replaceAll(m -> Matcher.quoteReplacement(text(m.group())));
    }

    private static List<Word> joined(List<Word> words) {
        StringBuilder all = new StringBuilder(), text = new StringBuilder();
        List<Word> of = new ArrayList<>(), owners = new ArrayList<>();   // of each character
        for (Word w : words) {
            all.append(w.before()).append(w.text()).append(w.after());
            while (of.size() < all.length()) of.add(w);
        }
        int at = 0;
        for (Matcher m = BYTES.matcher(all); ; ) {
            boolean found = m.find();
            int end = found ? m.start() : all.length();
            text.append(all, at, end);
            owners.addAll(of.subList(at, end));
            if (!found) break;
            text.append(text(m.group()));
            while (owners.size() < text.length()) owners.add(of.get(m.start() + 1));   // its "<" is of the word before
            at = m.end();
        }
        return HeardText.split(text, (before, word, after, first, last) -> new Word(before, word, after,
                owners.get(first).start(), owners.get(first).first(), owners.get(last).last()));
    }
}
