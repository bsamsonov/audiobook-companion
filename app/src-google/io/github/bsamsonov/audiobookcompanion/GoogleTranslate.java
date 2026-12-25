package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.TargetLang;
import io.github.bsamsonov.listenreadkit.core.WordDict;
import io.github.bsamsonov.listenreadkit.core.Words;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Unofficial Google Translate fallback for words and phrases absent from the offline dictionary. */
final class GoogleTranslate {
    private static final String ENDPOINT =
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=";
    private static final int MAX_TRANSLATIONS = 4;

    private GoogleTranslate() {}

    public static String url(String word) {
        return url(word, TargetLang.BUILT_IN);
    }

    public static String url(String word, String lang) {
        try {
            return ENDPOINT + URLEncoder.encode(lang, StandardCharsets.UTF_8.name()) + "&dt=t&dt=bd&q="
                    + URLEncoder.encode(word, StandardCharsets.UTF_8.name()).replace("+", "%20");
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /**
     * Parses a response from {@link #url(String)} into a dictionary entry, or {@code null} when the JSON is malformed
     * or Google did not translate the selected text.
     */
    public static WordDict.Entry parse(String json, String word) {
        if (json == null || word == null) return null;
        String trimmedWord = word.trim();
        if (trimmedWord.isEmpty()) return null;

        Object parsed;
        try {
            parsed = Json.parse(json);
        } catch (FormatException e) {
            return null;
        }
        if (!(parsed instanceof List<?> root) || root.isEmpty()) return null;

        WordDict.Entry fromDict = parseDictionary(root.size() > 1 ? root.get(1) : null, trimmedWord);
        if (fromDict != null) return fromDict;

        String primary = primaryTranslation(root.get(0));
        if (primary.isEmpty() || primary.equalsIgnoreCase(trimmedWord)) return null;
        return new WordDict.Entry(trimmedWord, List.of(new WordDict.Sense("", "", primary)));
    }

    private static WordDict.Entry parseDictionary(Object value, String fallbackWord) {
        if (!(value instanceof List<?> groups) || groups.isEmpty()) return null;
        List<WordDict.Sense> senses = new ArrayList<>();
        String base = null;
        boolean sameBase = true;
        for (Object item : groups) {
            if (!(item instanceof List<?> group) || group.size() < 2) continue;
            if (!(group.get(1) instanceof List<?> rawTranslations)) continue;
            List<String> translations = new ArrayList<>(MAX_TRANSLATIONS);
            for (Object entry : rawTranslations) {
                if (!(entry instanceof String s)) continue;
                String clean = s.trim();
                if (!clean.isEmpty() && !translations.contains(clean)) {
                    translations.add(clean);
                    if (translations.size() == MAX_TRANSLATIONS) break;
                }
            }
            if (translations.isEmpty()) continue;

            String pos = group.get(0) instanceof String s ? normalizePos(s) : "";
            String form = group.size() > 3 && group.get(3) instanceof String s ? s.trim() : "";
            if (form.isEmpty()) {
                sameBase = false;
            } else if (base == null) {
                base = form;
            } else if (!base.equals(form)) {
                sameBase = false;
            }
            senses.add(new WordDict.Sense(pos, "", String.join(", ", translations)));
        }
        if (senses.isEmpty()) return null;
        // Keep the selected phrase even if the dictionary supplies a base form.
        Words first = Words.next(fallbackWord, 0);
        boolean phrase = first != null && Words.next(fallbackWord, first.end) != null;
        String headword = !phrase && sameBase && base != null ? base : fallbackWord;
        return new WordDict.Entry(headword, senses);
    }

    /** The translation of a sentence or phrase in a response from {@link #url(String)}, or {@code null} if there is none. */
    public static String translation(String json, String text) {
        if (json == null || text == null) return null;
        try {
            if (!(Json.parse(json) instanceof List<?> root) || root.isEmpty()) return null;
            String out = primaryTranslation(root.get(0));
            return out.isEmpty() || out.equalsIgnoreCase(text.trim()) ? null : out;
        } catch (FormatException e) {
            return null;
        }
    }

    private static String primaryTranslation(Object value) {
        if (!(value instanceof List<?> chunks)) return "";
        StringBuilder out = new StringBuilder();
        for (Object chunk : chunks) {
            if (chunk instanceof List<?> parts && !parts.isEmpty() && parts.get(0) instanceof String text) {
                out.append(text);
            }
        }
        return out.toString().trim();
    }

    /** Matches WikDict part-of-speech names: lowercase English with underscores (e.g. auxiliary_verb). */
    private static String normalizePos(String raw) {
        String pos = raw.trim().toLowerCase(Locale.ROOT);
        if (pos.isEmpty()) return "";
        return pos.replaceAll("\\s+", "_");
    }

    private static final class FormatException extends RuntimeException {}

    /** Minimal RFC 8259 JSON parser: returns Lists for arrays, Strings, Booleans, null, or opaque markers for numbers/objects. */
    private static final class Json {
        private static final int MAX_DEPTH = 64;
        private static final Object NUMBER = new Object();
        private static final Object OBJECT = new Object();

        private final String input;
        private int pos;

        private Json(String input) { this.input = input; }

        static Object parse(String input) {
            Json parser = new Json(input);
            Object value = parser.value(0);
            parser.skipWhitespace();
            if (parser.pos != input.length()) throw new FormatException();
            return value;
        }

        private Object value(int depth) {
            if (depth > MAX_DEPTH) throw new FormatException();
            skipWhitespace();
            if (pos >= input.length()) throw new FormatException();
            char c = input.charAt(pos);
            return switch (c) {
                case '[' -> array(depth + 1);
                case '{' -> object(depth + 1);
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) yield number();
                    throw new FormatException();
                }
            };
        }

        private List<Object> array(int depth) {
            pos++;
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (pos < input.length() && input.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(value(depth));
                skipWhitespace();
                if (pos >= input.length()) throw new FormatException();
                char c = input.charAt(pos++);
                if (c == ']') return list;
                if (c != ',') throw new FormatException();
            }
        }

        private Object object(int depth) {
            pos++;
            skipWhitespace();
            if (pos < input.length() && input.charAt(pos) == '}') {
                pos++;
                return OBJECT;
            }
            while (true) {
                skipWhitespace();
                if (pos >= input.length() || input.charAt(pos) != '"') throw new FormatException();
                string();
                skipWhitespace();
                if (pos >= input.length() || input.charAt(pos++) != ':') throw new FormatException();
                value(depth);
                skipWhitespace();
                if (pos >= input.length()) throw new FormatException();
                char c = input.charAt(pos++);
                if (c == '}') return OBJECT;
                if (c != ',') throw new FormatException();
            }
        }

        private String string() {
            pos++;
            StringBuilder out = new StringBuilder();
            while (pos < input.length()) {
                char c = input.charAt(pos++);
                if (c == '"') return out.toString();
                if (c < 0x20) throw new FormatException();
                if (c != '\\') {
                    out.append(c);
                    continue;
                }
                if (pos >= input.length()) throw new FormatException();
                char escaped = input.charAt(pos++);
                switch (escaped) {
                    case '"', '\\', '/' -> out.append(escaped);
                    case 'b' -> out.append('\b');
                    case 'f' -> out.append('\f');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> out.append(unicode());
                    default -> throw new FormatException();
                }
            }
            throw new FormatException();
        }

        private char unicode() {
            if (pos + 4 > input.length()) throw new FormatException();
            int code = 0;
            for (int i = 0; i < 4; i++) {
                int digit = hexDigit(input.charAt(pos++));
                if (digit < 0) throw new FormatException();
                code = (code << 4) | digit;
            }
            return (char) code;
        }

        private static int hexDigit(char c) {
            if (c >= '0' && c <= '9') return c - '0';
            if (c >= 'a' && c <= 'f') return c - 'a' + 10;
            if (c >= 'A' && c <= 'F') return c - 'A' + 10;
            return -1;
        }

        private Object literal(String expected, Object value) {
            if (!input.startsWith(expected, pos)) throw new FormatException();
            pos += expected.length();
            return value;
        }

        private Object number() {
            if (input.charAt(pos) == '-') pos++;
            if (pos >= input.length()) throw new FormatException();
            if (input.charAt(pos) == '0') {
                pos++;
            } else if (input.charAt(pos) >= '1' && input.charAt(pos) <= '9') {
                while (pos < input.length() && input.charAt(pos) >= '0' && input.charAt(pos) <= '9') pos++;
            } else {
                throw new FormatException();
            }
            if (pos < input.length() && input.charAt(pos) == '.') {
                pos++;
                int digits = pos;
                while (pos < input.length() && input.charAt(pos) >= '0' && input.charAt(pos) <= '9') pos++;
                if (pos == digits) throw new FormatException();
            }
            if (pos < input.length() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                pos++;
                if (pos < input.length() && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) pos++;
                int digits = pos;
                while (pos < input.length() && input.charAt(pos) >= '0' && input.charAt(pos) <= '9') pos++;
                if (pos == digits) throw new FormatException();
            }
            return NUMBER;
        }

        private void skipWhitespace() {
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (c != ' ' && c != '\t' && c != '\r' && c != '\n') break;
                pos++;
            }
        }
    }
}
