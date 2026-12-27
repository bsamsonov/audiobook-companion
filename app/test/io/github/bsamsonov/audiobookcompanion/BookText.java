package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

final class BookText {
    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("Usage: BookText <book.epub|fb2|fb2.zip>");
            System.exit(1);
        }

        Book book = Books.open(new File(args[0]));
        PrintWriter out = new PrintWriter(System.out, false, StandardCharsets.UTF_8);
        io.github.bsamsonov.listenreadkit.text.BookText.write(book, out);
        out.println("#sentences");
        Sentences sentences = Sentences.of(book);
        for (int i = 0; i < sentences.size(); i++) {
            Position start = sentences.start(i);
            out.println(i + "\t" + start.block + "\t" + start.offset + "\t" + sentences.end(i).offset);
        }
        if (out.checkError()) throw new IOException("Could not write book TSV");
    }
}
