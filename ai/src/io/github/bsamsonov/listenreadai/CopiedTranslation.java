package io.github.bsamsonov.listenreadai;

import java.util.regex.Pattern;

/**
 * The short translation the reader has copied in ChatGPT for the open card. Android does not tell which app a text on the
 * clipboard comes from. Only short text that looks like a translation is accepted.
 */
final class CopiedTranslation {
    private static final int LONGEST = 80;
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");
    private static final Pattern SPACE = Pattern.compile("\\R|[\\t\\p{Zs}]");
    private static final Pattern ADDRESS = Pattern.compile("://|@|^www\\.", Pattern.CASE_INSENSITIVE);

    private CopiedTranslation() {}

    /** What the clipboard tells before its text is read; the times are in milliseconds, {@code asked} is 0 if ChatGPT was not asked. */
    static boolean mayBe(long asked, long copied, boolean isText, boolean sensitive) {
        return asked != 0 && copied > asked && isText && !sensitive;
    }

    /** One line for the translation field; empty if the text is something else. */
    static String of(CharSequence copied, String word, String sentence) {
        if (copied == null) return "";
        String stripped = strip(copied.toString());   // the button of ChatGPT adds a line break at the end
        String text = line(stripped);
        boolean fits = !LINE_BREAK.matcher(stripped).find() && text.length() <= LONGEST
                && text.codePoints().anyMatch(Character::isLetter) && !ADDRESS.matcher(text).find()
                && !text.equals(line(word)) && !text.equals(line(sentence));
        return fits ? text : "";
    }

    private static String line(String text) { return strip(SPACE.matcher(text).replaceAll(" ")); }

    private static String strip(String text) {
        int start = 0, end = text.length();
        while (start < end && space(text.charAt(start))) start++;
        while (end > start && space(text.charAt(end - 1))) end--;
        return text.substring(start, end);
    }

    private static boolean space(char c) { return Character.isWhitespace(c) || Character.isSpaceChar(c); }
}
