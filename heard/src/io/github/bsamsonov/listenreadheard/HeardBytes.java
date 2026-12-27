package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.listenreadheard.HeardText.Word;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A letter the speech model has no token for, like é, comes from it byte by byte: {@code <0xC3>}, {@code <0xA9>}. Here the bytes
 * become the letter again; those that make none are left out.
 */
public final class HeardBytes {
    private static final Pattern BYTE = Pattern.compile("<0x[0-9A-F]{2}>"), BYTES = Pattern.compile("(?:" + BYTE + ")+");
    private static final int TOKEN = 6;   // characters
    /** What {@link BookWords#WORD} has made of such a token in the words kept by the versions which did not know of them. */
    private static final Pattern KEPT = Pattern.compile("0x[0-9A-F]{2}");

    private HeardBytes() {}

    /** The same number of tokens, so their times still fit: a letter is in the place of its first byte, the others are empty. */
    public static String[] decoded(String[] tokens) {
        String[] result = tokens;
        for (int i = 0; i < tokens.length; ) {
            int end = i;
            StringBuilder bytes = new StringBuilder();
            while (end < tokens.length && BYTE.matcher(tokens[end]).matches()) bytes.append(tokens[end++]);
            if (end == i) {
                i++;
                continue;
            }
            if (result == tokens) result = tokens.clone();
            String[] letters = letters(bytes);
            System.arraycopy(letters, 0, result, i, letters.length);
            i = end;
        }
        return result;
    }

    /** For each byte the letter it begins; empty for the other bytes and for those which make no letter. */
    private static String[] letters(CharSequence run) {
        byte[] bytes = new byte[run.length() / TOKEN];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(run.subSequence(i * TOKEN + 3, i * TOKEN + 5).toString(), 16);
        }
        String[] letters = new String[bytes.length];
        Arrays.fill(letters, "");
        for (int i = 0; i < bytes.length; ) {
            int first = bytes[i] & 0xFF, length = first < 0x80 ? 1 : first < 0xE0 ? 2 : first < 0xF0 ? 3 : 4;
            String letter = i + length <= bytes.length ? letter(bytes, i, length) : null;
            if (letter == null) {
                i++;
                continue;
            }
            letters[i] = letter;
            i += length;
        }
        return letters;
    }

    private static String letter(byte[] bytes, int from, int length) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, from, length)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    /** The words as they would be if the letters had been there from the start; the same list if none is missing. */
    static List<Word> repaired(List<Word> words) {
        List<Word> result = null;
        String marks = "";   // with no word of their own, like a dash with a space at both sides: they go before the next word
        for (int i = 0; i < words.size(); ) {
            // The pieces of a word are around its bytes: "caf<" "0xC3><" "0xA9>" "s"
            int to = i;
            boolean broken = opens(words, i) || i + 1 < words.size() && words.get(i + 1).before().isEmpty() && opens(words, i + 1);
            if (broken) for (to = i + 1; to < words.size() && (opens(words, to) || goesOn(words, to)); ) to++;
            if (!broken) {
                Word w = words.get(i++);
                if (result != null) result.add(marks.isEmpty() ? w : after(marks, w));
                marks = "";
                continue;
            }
            if (result == null) result = new ArrayList<>(words.subList(0, i));
            Text text = new Text(words.subList(i, to));
            List<Word> joined = text.words();
            if (joined.isEmpty()) marks += text.text;
            for (int k = 0; k < joined.size(); k++) result.add(k == 0 && !marks.isEmpty() ? after(marks, joined.get(0)) : joined.get(k));
            if (!joined.isEmpty()) marks = "";
            i = to;
        }
        return result == null ? words : result;
    }

    private static Word after(String marks, Word w) {
        return new Word(marks + w.before(), w.text(), w.after(), w.start(), w.first(), w.last());
    }

    /** Whether the word is a byte. */
    private static boolean opens(List<Word> words, int i) {
        Word w = words.get(i);
        return w.after().startsWith(">") && KEPT.matcher(w.text()).matches()   // in this order: hardly any word needs the pattern
                && (w.before().endsWith("<") || w.before().isEmpty() && i > 0 && words.get(i - 1).after().endsWith("<"));
    }

    /** Whether nothing but the end of a byte, and maybe an apostrophe, is between the word and the one before it. */
    private static boolean goesOn(List<Word> words, int i) {
        Word last = words.get(i - 1);
        return words.get(i).before().isEmpty() && KEPT.matcher(last.text()).matches() && last.after().matches(">['\u2019]?")
                || words.get(i).before().isEmpty() && i + 1 < words.size() && last.after().startsWith(">")
                && words.get(i + 1).before().isEmpty() && opens(words, i + 1);
    }

    /** Adjoining words as one text with its letters, and the word each character comes from. */
    private static final class Text {
        final StringBuilder text = new StringBuilder();
        private final List<Word> owners = new ArrayList<>();

        Text(List<Word> words) {
            StringBuilder all = new StringBuilder();
            List<Word> of = new ArrayList<>();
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
                String[] letters = letters(m.group());
                for (int i = 0; i < letters.length; i++) {
                    text.append(letters[i]);
                    // The "<" of a byte is of the word before it
                    while (owners.size() < text.length()) owners.add(of.get(m.start() + i * TOKEN + 1));
                }
                at = m.end();
            }
        }

        List<Word> words() {
            return HeardText.split(text, (before, word, after, first, last) -> new Word(before, word, after,
                    owners.get(first).start(), owners.get(first).first(), owners.get(last).last()));
        }
    }
}
