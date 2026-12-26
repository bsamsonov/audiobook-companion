package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.Words;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The words of a book tell its language, not what its file says of it. */
final class TextLanguageTest {
    private static final String ENGLISH = "The door of the house was open and the man went to the garden. ";
    private static final String RUSSIAN = "Дверь дома была открыта, и человек вышел в сад, где его давно ждали. ";

    public static void main(String[] args) throws IOException {
        for (String wrong : new String[]{"ru", "ru-RU", "de", "und"}) {
            Book book = read(wrong, ENGLISH);
            eq("en", book.lang);
            eq("Emma", book.title);
            eq("Jane Austen", book.author);
            eq(true, AloudText.english(book));
            // The card opens on its words
            eq(true, Words.canTranslate(book.lang, "house"));
        }
        eq("en", read("en-GB", ENGLISH).lang.substring(0, 2));
        // The words are not English: the book is what the file says, and the voice does not read it
        eq("ru", read("ru", RUSSIAN).lang);
        eq("ru", read("", RUSSIAN).lang);
        eq("de", read("de", "Die Tür des Hauses war offen, und der Mann ging in den Garten. ").lang);
        eq(false, AloudText.english(read("en", RUSSIAN)));
        // "to" is a word there too
        eq(false, AloudText.english(read("pl", "Dom stał na skraju lasu, a za nim był stary ogród. Nikt w okolicy nie wiedział, kto to "
                + "wszystko zbudował ani dokąd potem wyjechał. Mówiono tylko, że wróci na wiosnę. ")));
        // Two languages in turn: the voice has something to read. A few English words in a Russian book are not enough
        eq(true, AloudText.english(read("ru", ENGLISH + RUSSIAN)));
        eq(false, AloudText.english(read("ru", ENGLISH + RUSSIAN.repeat(12))));
        // A short one
        eq(true, AloudText.english(read("ru", "The end.")));

        // An English book that an earlier version has turned down is read once more; the rest of its answers are good
        String line = "12\t34\t%d\tEmma\tJane Austen";
        eq(null, AloudAbout.remembered(String.format(line, 0), 12, 34, false));
        AloudAbout yes = new AloudAbout(12, 34, true, "Emma", "Jane Austen"), no = new AloudAbout(12, 34, false, "Emma", "Jane Austen");
        eq(yes, AloudAbout.remembered(String.format(line, 1), 12, 34, false));
        eq(String.format(line, 1), yes.line());
        eq(no, AloudAbout.remembered(no.line(), 12, 34, false));   // and the new "no" is remembered
        System.out.println("TextLanguageTest: OK");
    }

    private static Book read(String lang, String words) {
        String file = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><FictionBook><description><title-info><author><first-name>Jane</first-name>"
                + "<last-name>Austen</last-name></author><book-title>Emma</book-title><lang>" + lang
                + "</lang></title-info></description><body><section><p>" + words + "</p></section></body></FictionBook>";
        return FolderText.read(() -> new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8)), "Emma.fb2").book();
    }
}
