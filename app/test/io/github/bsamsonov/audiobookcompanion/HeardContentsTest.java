package io.github.bsamsonov.audiobookcompanion;

import java.util.Arrays;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class HeardContentsTest {
    public static void main(String[] args) {
        inOrder();
        rows();
        parts();
        levels();
        System.out.println("HeardContentsTest: OK");
    }

    private static void order(String expected, int... heard) {
        eq(expected, Arrays.toString(HeardContents.inOrder(heard)));
    }

    private static void inOrder() {
        order("[]");
        order("[7]", 7);
        order("[1, 2, 3]", 1, 7, 3);
        // Two in a row: "XXX" is heard as "XX", "XXXI" as "XXI"
        order("[28, 29, 30, 31, 32, 33]", 28, 29, 20, 21, 32, 33);
        order("[28, 29, 30, 31, 32, 33, 34, 35]", 28, 29, 20, 31, 32, 33, 24, 35);
        order("[1, 2, 3, 4]", 1, 2, 14, 4);
        order("[4, 5, 6, 7]", 4, 2, 6, 7);
        // Chapters that were not heard at all; how many of the wrong ones there are is not known then
        order("[1, 2, 5, 6]", 1, 2, 5, 6);
        order("[1, 2, 9, 5, 6]", 1, 2, 9, 5, 6);
        order("[1, 2, 9]", 1, 2, 9);
        order("[9, 2, 3]", 9, 2, 3);
        // A chapter without a number has a place among the others
        order("[40, -1, 42, 42]", 40, -1, 42, 42);
        order("[40, -1, 42, 43]", 40, -1, 47, 43);
        order("[-1, 2, 3]", -1, 2, 3);
        // Every part or story counts from one
        order("[1, 2, 3, 1, 2, 3, 4]", 1, 2, 3, 1, 2, 3, 4);
        order("[1, 2, 3, 4, 1, 2, 3]", 1, 2, 8, 4, 1, 7, 3);
        order("[1, 2, 3, 4, 5, 1, 2, 8]", 1, 2, 3, 4, 5, 1, 2, 8);
        order("[1, 2, 3, 1, 5, 6]", 1, 2, 3, 1, 5, 6);   // the second part, three of its chapters not heard
        order("[2147483647, 1, 2]", Integer.MAX_VALUE, 1, 2);
    }

    private static String row(String type, int number, String title, String name) {
        return new HeardContents.Entry(title, 0, 0, 0, type, number, name, false, true).row(number);
    }

    private static void rows() {
        eq("12. Avasarala", row("chapter", 12, "Chapter XII. Avasarala", "Avasarala"));
        eq("Chapter 7", row("chapter", 7, "Chapter VII", ""));
        eq("Part 2. The River", row("part", 2, "Part Two The River", "The River"));
        eq("Book 5", row("book", 5, "BOOK V", ""));
        eq("Chapter 0 Before", row("chapter", 0, "Chapter 0 Before", "Before"));
        eq("Epilogue. Holden", row("epilogue", -1, "Epilogue. Holden", ""));
        eq("The Finder", row("title", -1, "The Finder", ""));
    }

    /** The chapters of every part have numbers of their own. */
    private static void parts() {
        List<HeardContents.Entry> heard = List.of(entry(0, "part", 1, "The Sea"), entry(1, "chapter", 1, "Nets"), entry(2, "chapter", 2, "Boats"),
                entry(3, "part", 2, ""), entry(4, "chapter", 1, "Snow"), entry(5, "chapter", 8, ""), entry(6, "chapter", 3, "Ice"));
        List<String> rows = HeardContents.of("Novel", List.of("a.mp3"), new int[1], new String[1], heard, n -> "File " + n)
                .stream().map(HeardContents.Row::title).toList();
        eq(List.of("Part 1. The Sea", "1. Nets", "2. Boats", "Part 2", "1. Snow", "Chapter 2", "3. Ice"), rows);
    }

    /** A story is the title that chapter one comes right after; its chapters are inside it. */
    private static void levels() {
        HeardContents.Entry finder = entry(1, "title", -1, "Finder"), dragonfly = entry(8, "title", -1, "Dragonfly");
        List<HeardContents.Entry> stories = List.of(entry(0, "title", -1, "Foreword"), finder, entry(2, "chapter", 1, "Dark"), entry(3, "chapter", 2, "Otter"),
                entry(4, "title", -1, "Not a number"), entry(5, "chapter", 4, "Medra"), entry(6, "title", -1, "Rose"), entry(7, "title", -1, "Marsh"),
                dragonfly, entry(9, "chapter", 1, ""), entry(10, "chapter", 2, "Ivory"), entry(11, "title", -1, "Afterword"));
        eq("112222111221", levels(stories));
        // Chapter one that has no title before it is in no story
        eq("12111221", levels(List.of(entry(0, "title", -1, "A"), entry(1, "chapter", 1, ""), entry(2, "epilogue", -1, ""), entry(3, "chapter", 1, ""),
                entry(4, "title", -1, "B"), entry(5, "chapter", 1, ""), entry(6, "chapter", 2, ""), entry(7, "title", -1, "C"))));
        // One such title is that of the whole book, also when its parts count from one
        eq("1111", levels(List.of(entry(0, "title", -1, "Novel"), entry(1, "chapter", 1, ""), entry(2, "chapter", 2, ""), entry(3, "chapter", 3, ""))));
        eq("111111", levels(List.of(entry(0, "title", -1, "Novel"), entry(1, "chapter", 1, ""), entry(2, "chapter", 2, ""),
                entry(3, "part", 2, ""), entry(4, "chapter", 1, ""), entry(5, "chapter", 2, ""))));
    }

    private static String levels(List<HeardContents.Entry> heard) {
        StringBuilder levels = new StringBuilder();
        for (HeardContents.Row row : HeardContents.of("Novel", List.of("a.mp3"), new int[1], new String[1], heard, n -> "File " + n)) levels.append(row.level());
        return levels.toString();
    }

    private static HeardContents.Entry entry(int block, String type, int number, String name) {
        return new HeardContents.Entry("as heard", block, 0, block * 1000L, type, number, name, false, true);
    }
}
