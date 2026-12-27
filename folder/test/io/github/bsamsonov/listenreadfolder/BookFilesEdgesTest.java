package io.github.bsamsonov.listenreadfolder;

import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class BookFilesEdgesTest {
    public static void main(String[] args) {
        firstTextOfEqualRank();
        shorterTrackNameFirst();
        zeroAtEndOfName();
        differentDigitCounts();
        sameDigitCount();
        tracksInChapterOrder();
        foldersAndSidecarsAreNotTracks();
        playlistsAreNotTracks();
        audioIsNotText();
        System.out.println("BookFilesEdgesTest: OK");
    }

    private static void firstTextOfEqualRank() {
        var first = document("first.epub", null);
        eq(first, BookFiles.folder(List.of(first, document("second.epub", null))).text());
        eq(null, BookFiles.folder(List.of(document("cover.jpg", "image/jpeg"))).text());
    }

    private static void tracksInChapterOrder() {
        eq(List.of("part1.mp3", "part2.mp3", "part10.mp3"), tracks("part10.mp3", "part2.mp3", "part1.mp3"));
    }

    private static void shorterTrackNameFirst() {
        eq(-1, order("part", "part-extra"));
        eq(1, order("part-extra", "part"));
    }

    private static void zeroAtEndOfName() {
        eq(-1, order("part0", "part1"));
    }

    private static void differentDigitCounts() {
        eq(-1, order("a2", "a111"));
        eq(1, order("a111", "a2"));
        eq(1, order("a11", "a2"));
    }

    private static void sameDigitCount() {
        eq(-1, order("part2", "part9"));
    }

    private static void foldersAndSidecarsAreNotTracks() {
        var directory = document("old.mp3", "vnd.android.document/directory");
        var map = document("readalong.heard.tsv", "audio/mpeg");
        eq(List.of(), BookFiles.folder(List.of(directory, map)).names());
    }

    private static void playlistsAreNotTracks() {
        var pls = document("playlist", "audio/x-scpls");
        var m3u = document("station", "audio/mpegurl");
        var named = document("mix.m3u", "audio/mpeg");
        eq(List.of(), BookFiles.folder(List.of(pls, m3u, named)).names());
    }

    private static void audioIsNotText() {
        eq(List.of(), AloudBooks.of(List.of(document("recording.epub", "audio/mpeg")), true));
    }

    private static int order(String a, String b) { return Integer.signum(BookFiles.naturalOrder(a, b)); }

    private static List<String> tracks(String... names) {
        return BookFiles.folder(Arrays.stream(names).map(n -> document(n, "audio/mpeg")).toList()).names();
    }

    private static BookFiles.Document document(String name, String mime) {
        return new BookFiles.Document(name, name, mime, 0, -1);
    }
}
