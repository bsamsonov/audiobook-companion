package io.github.bsamsonov.listenreadfolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/** The files in a folder and what they are to a book: its audio, its text, a book or a folder of books. By their names and types only. */
public class BookFiles {
    /** The type Android gives to a folder. */
    private static final String DIRECTORY = "vnd.android.document/directory";

    public BookFiles() {}

    public record Document(String id, String name, String mime, long modified, long size) {
        public boolean directory() { return DIRECTORY.equals(mime); }
    }

    public static final class FolderLoadingException extends IOException {
        public FolderLoadingException() { super("The folder is still loading"); }
    }

    public static final class MissingFolderException extends IOException {
        public MissingFolderException(Throwable cause) { super("Cannot read the folder name", cause); }
    }

    public static final class NoAudioException extends IOException {
        /** Its name, if the reader has just chosen it. */
        public final String folder;

        NoAudioException() { this(null); }
        public NoAudioException(String folder) {
            super("No audio in the folder");
            this.folder = folder;
        }
    }

    public enum FolderKind { BOOK, LIBRARY, EMPTY }

    static FolderKind folderKind(List<Document> files, Function<Document, List<Document>> children) {
        return folderKind(files, children, false);
    }

    /** @param texts whether books without audio count: they make a library of a folder that has no audio itself */
    public static FolderKind folderKind(List<Document> files, Function<Document, List<Document>> children, boolean texts) {
        if (files.stream().anyMatch(BookFiles::audio)) return FolderKind.BOOK;
        if (texts && !AloudBooks.of(files, true).isEmpty()) return FolderKind.LIBRARY;
        for (Document d : files) {
            if (!d.directory()) continue;
            List<Document> inside = children.apply(d);
            if (inside.stream().anyMatch(BookFiles::audio) || texts && !AloudBooks.of(inside, false).isEmpty()) return FolderKind.LIBRARY;
        }
        return FolderKind.EMPTY;
    }

    /** What of a book is in its folder: the audio in the order of the names and the best text, null if there is none. */
    public record Folder(List<Document> audio, Document text) {
        public List<String> names() {
            List<String> names = new ArrayList<>();
            for (Document d : audio) names.add(d.name);
            return names;
        }

        public long[] sizes() { return audio.stream().mapToLong(Document::size).toArray(); }
    }

    public static Folder folder(List<Document> files) {
        List<Document> audio = new ArrayList<>();
        Document text = null;
        for (Document d : files) {
            if (audio(d)) audio.add(d);
            else if (textRank(d) < (text == null ? 99 : textRank(text))) text = d;
        }
        audio.sort(Comparator.comparing(Document::name, BookFiles::naturalOrder));
        return new Folder(audio, text);
    }

    /** "ch2" before "ch10". */
    public static int naturalOrder(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char x = a.charAt(i), y = b.charAt(j);
            if (Character.isDigit(x) && Character.isDigit(y)) {
                int si = i, sj = j;
                while (si < a.length() && a.charAt(si) == '0') si++;
                while (sj < b.length() && b.charAt(sj) == '0') sj++;
                int ei = si, ej = sj;
                while (ei < a.length() && Character.isDigit(a.charAt(ei))) ei++;
                while (ej < b.length() && Character.isDigit(b.charAt(ej))) ej++;
                if (ei - si != ej - sj) return Integer.compare(ei - si, ej - sj);
                int d = a.substring(si, ei).compareTo(b.substring(sj, ej));
                if (d != 0) return d;
                i = ei;
                j = ej;
            } else {
                int d = Character.compare(Character.toLowerCase(x), Character.toLowerCase(y));
                if (d != 0) return d;
                i++;
                j++;
            }
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }

    /** A map made on a computer for an earlier version. It is not read, and it is neither audio nor a text. */
    private static boolean computerMap(Document document) {
        return !document.directory() && !FolderCopy.ownName(document.name) && document.name.toLowerCase(Locale.ROOT).endsWith(".sync.tsv");
    }

    public static boolean audio(Document document) {
        if (document.directory() || FolderCopy.ownName(document.name) || computerMap(document)) return false;
        String lower = document.name.toLowerCase(Locale.ROOT);
        String mime = document.mime;
        if (lower.matches(".*\\.(m3u|m3u8|pls|md)") || "audio/x-mpegurl".equals(mime)
                || "audio/x-scpls".equals(mime) || "audio/mpegurl".equals(mime)) return false;
        return mime != null && mime.startsWith("audio/") || lower.matches(".*\\.(mp3|m4a|m4b|ogg|opus|aac|flac|wav)");
    }

    public static int textRank(Document document) {
        if (document.directory() || FolderCopy.ownName(document.name) || audio(document) || computerMap(document)) return 99;
        String lower = document.name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".epub") ? 0 : lower.endsWith(".fb2") ? 1 : lower.endsWith(".fb2.zip") ? 2
                : lower.endsWith(".zip") ? 3 : 99;
    }
}
