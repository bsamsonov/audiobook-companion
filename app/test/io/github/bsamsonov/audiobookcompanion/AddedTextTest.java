package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Which file is taken for the text of a book with audio only, and which is refused. */
final class AddedTextTest {
    public static void main(String[] args) throws IOException {
        names();
        Book book = Books.open(new File("demo/A Scandal in Bohemia.epub"));
        BookWords words = AddedText.words(book);
        eq(true, words.english());
        List<String> read = new ArrayList<>();
        for (Block block : book.blocks) {
            Matcher m = BookWords.WORD.matcher(block.text);
            while (m.find()) read.add(m.group());
        }
        eq(643, read.size());

        // The text that is read aloud, from its beginning or from a place inside
        check(words, read, 0, 643, true);
        check(words, read.subList(200, 600), 0, 400, true);
        // Another book: seen only when enough has been heard
        check(words, List.of(), 0, 0, true);
        check(words, List.of(), 300, 0, true);
        check(words, List.of(), 301, 0, false);
        // One word in five is enough: a long introduction, or a recording of several books
        List<String> part = read.subList(200, 300);
        check(words, part, 400, 100, true);
        check(words, part, 401, 100, false);
        System.out.println("AddedTextTest: OK");
    }

    /** First the words of the book, then so many that are not in it. */
    private static void check(BookWords book, List<String> read, int others, int found, boolean belongs) {
        HeardText heard = new HeardText("Book", List.of("1.mp3"), new long[]{1});
        List<HeardText.Word> words = new ArrayList<>();
        for (String word : read) add(words, word);
        for (int i = 0; i < others; i++) add(words, "zz" + (char) ('a' + i / 26) + (char) ('a' + i % 26));
        HeardInsides.add(heard, HeardInsides.begin(heard, 0, 0), words, words.size() * 400L, false);
        LiveMap live = new LiveMap(book, heard.title, heard.names, heard.sizes);
        heard.into(live);
        eq(read.size() + others, heard.wordCount());
        eq(found, live.snapshot().size());
        eq(belongs, AddedText.belongs(heard, live));
    }

    private static void add(List<HeardText.Word> words, String text) {
        long at = words.size() * 400L;
        words.add(new HeardText.Word(" ", text, "", at, at, at));
    }

    private static void names() {
        for (String name : List.of("Dune.epub", "Dune.FB2", "Dune.fb2.zip", "Dune.zip")) eq(false, refused(name));
        for (String name : List.of("", "Dune", "Dune.pdf", "Dune.txt", "Dune.mp3", "Dune.epub.part", "A Scandal in Bohemia.sync.tsv", "readalong.heard.tsv")) {
            eq(true, refused(name));
        }
    }

    private static boolean refused(String name) { return !AddedText.isBook(name); }
}
