package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.List;
import java.util.regex.Matcher;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The sample book that goes into the APK: the text, the sound and the map belong together. */
final class SampleBookTest {
    private static final String NAME = "demo/A Scandal in Bohemia";

    /** The word of the book that is heard at this time of the map. */
    private static void word(Book book, SyncMap map, long ms, String word) {
        Position p = map.at(0, ms);
        eq(p, map.next(0, ms));   // a word starts right at this time
        Matcher m = BookWords.WORD.matcher(book.blocks.get(p.block).text);
        eq(true, m.find(p.offset));
        eq(p.offset, m.start());
        eq(word, m.group());
    }

    public static void main(String[] args) throws IOException {
        Book book = Books.open(new File(NAME + ".epub"));
        eq("A Scandal in Bohemia", book.title);
        eq(643L, SyncMap.wordCount(book));
        SyncMap map;
        try (InputStream in = Files.newInputStream(new File(NAME + ".sync.tsv").toPath())) {
            map = SyncMap.read(in, book);   // another number of words in #book is an error
        }
        eq(619, map.size());   // all but the closing note, which is not read aloud
        eq(List.of("A Scandal in Bohemia.mp3"), map.names);
        eq(282_540L, map.duration(0));
        File mp3 = new File(NAME + ".mp3");
        eq(2_260_739L, mp3.length());
        try (RandomAccessFile file = new RandomAccessFile(mp3, "r")) {
            long length = Mp3Index.build(file.getChannel(), 0).durationMs();
            eq(true, Math.abs(length - 282_540) < 100);
            eq(List.of(0), map.audioOrder(List.of(mp3.getName()), i -> length));
        }

        word(book, map, 600, "A");
        word(book, map, 148_350, "still");
        word(book, map, 281_020, "own");
        eq(new Position(0, 0), map.at(0, 600));
        eq(new Position(2, 566), map.at(0, 148_350));
        eq(new Position(3, 972), map.at(0, 282_540));
        eq(null, map.at(0, 599));
        System.out.println("SampleBookTest: OK");
    }
}
