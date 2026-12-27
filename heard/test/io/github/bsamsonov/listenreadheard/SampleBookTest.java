package io.github.bsamsonov.listenreadheard;

import io.github.bsamsonov.listenreadfolder.AddedFile;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;
import io.github.bsamsonov.listenreadsound.Mp3Index;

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
        BookWords words = AddedFile.words(book);
        eq(643, words.size());
        File mp3 = new File(NAME + ".mp3");
        eq(2_260_739L, mp3.length());
        LiveMap live = new LiveMap(words, book.title, List.of(mp3.getName()), new long[]{mp3.length()});
        try (InputStream in = Files.newInputStream(new File("demo/readalong.map.tsv").toPath())) {
            eq(true, live.read(in));   // the map of these words and of this sound
        }
        try (RandomAccessFile file = new RandomAccessFile(mp3, "r")) {
            long length = Mp3Index.build(file.getChannel(), 0).durationMs();
            eq(true, Math.abs(length - 282_540) < 100);
            eq(true, Math.abs(length - live.duration(0)) < 100);
            eq(true, live.covered() > length - 1000);   // nothing is left to recognize: the sample works without the model
        }
        SyncMap map = live.snapshot();

        word(book, map, 1300, "in");
        word(book, map, 147_878, "still");
        word(book, map, 281_068, "own");
        eq(new Position(0, 2), map.at(0, 500));   // the two first words have one time
        eq(new Position(2, 566), map.at(0, 147_878));
        eq(new Position(3, 972), map.at(0, 282_540));
        eq(null, map.at(0, 499));
        System.out.println("SampleBookTest: OK");
    }
}
