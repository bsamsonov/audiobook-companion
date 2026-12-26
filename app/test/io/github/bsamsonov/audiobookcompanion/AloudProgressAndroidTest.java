package io.github.bsamsonov.audiobookcompanion;

import android.content.SharedPreferences;

import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The place of a book without audio on two phones with one file beside the book. */
final class AloudProgressAndroidTest {
    private static final String KEY = "book", A = "00000000000000a1", B = "00000000000000b2";

    public static void main(String[] args) throws Exception {
        Book book = Books.open(new ByteArrayInputStream(("<FictionBook><description><title-info><book-title>T</book-title><lang>en</lang></title-info></description><body><section>"
                + "<title><p>One</p></title><empty-line/><p>The rain had stopped before the morning came.</p><p>Nobody was in the street at that early hour.</p>"
                + "</section></body></FictionBook>").getBytes(StandardCharsets.UTF_8)), "t.fb2");
        AloudText text = new AloudText(book);
        Position last = text.position(text.text.length() - 5), first = text.position(0);
        Map<String, Object> a = new HashMap<>(), b = new HashMap<>();
        AloudProgress one = new AloudProgress(prefs(a), KEY, text, A), two = new AloudProgress(prefs(b), KEY, text, B);

        eq("a new book is at its beginning", first, one.place());
        eq("nothing to write yet", AloudPlace.Choice.NOTHING, one.look(null, true));
        eq("moved", true, one.move(last, 1));
        eq("there already", false, one.move(last, 2));
        eq("the place outlives the app", last, new AloudProgress(prefs(a), KEY, text, A).place());
        eq("to be written", AloudPlace.Choice.WRITE, one.look(null, true));

        AloudPlace file = one.local();
        one.written(file);
        eq("written", AloudPlace.Choice.NOTHING, one.look(new AloudPlace.Found(file, false), true));
        eq("the other phone takes it", AloudPlace.Choice.TAKE, two.look(new AloudPlace.Found(file, false), true));
        eq("and is there", last, two.place());
        eq("once", AloudPlace.Choice.NOTHING, two.look(new AloudPlace.Found(file, false), true));

        two.move(first, 3);
        AloudPlace back = two.local();
        two.move(new Position(last.block, 0), 4);
        two.written(back);
        eq("moved on while it was written", AloudPlace.Choice.WRITE, two.look(new AloudPlace.Found(back, false), true));
        eq("a file written elsewhere is taken", AloudPlace.Choice.TAKE, one.look(new AloudPlace.Found(back, false), true));
        eq("its place", first, one.place());

        one.move(last, 5);
        one.written(one.local());
        eq("the folder was not read", AloudPlace.Choice.NOTHING, one.look(null, false));
        eq("a deleted file", AloudPlace.Choice.FORGET, one.look(null, true));
        eq("starts the book anew", first, one.place());
        eq("and leaves nothing behind", true, a.isEmpty());

        eq("the last book was a file", "file", AloudShelf.last(true, "file", "folder"));
        eq("a build without the voice opens the folder", "folder", AloudShelf.last(false, "file", "folder"));
        eq("no file", "folder", AloudShelf.last(true, null, "folder"));

        Sentences sentences = Sentences.of(book);
        eq("the next sentence", 1, sentences.step(0, 1));
        eq("the one before", 0, sentences.step(1, -1));
        eq("before the first", -1, sentences.step(0, -1));
        eq("after the last", -1, sentences.step(sentences.size() - 1, 1));
        System.out.println("AloudProgressAndroidTest: OK");
    }

    /** Only what the progress asks for; an editor changes at once. */
    private static SharedPreferences prefs(Map<String, Object> values) {
        ClassLoader loader = AloudProgressAndroidTest.class.getClassLoader();
        Object[] editor = {null};
        editor[0] = Proxy.newProxyInstance(loader, new Class<?>[]{SharedPreferences.Editor.class}, (p, m, x) -> {
            switch (m.getName()) {
                case "putString" -> values.put((String) x[0], x[1]);
                case "remove" -> values.remove((String) x[0]);
                case "apply" -> { return null; }
                default -> throw new AssertionError(m.getName());
            }
            return editor[0];
        });
        return (SharedPreferences) Proxy.newProxyInstance(loader, new Class<?>[]{SharedPreferences.class}, (p, m, x) -> switch (m.getName()) {
            case "edit" -> editor[0];
            case "getString" -> values.getOrDefault((String) x[0], x[1]);
            default -> throw new AssertionError(m.getName());
        });
    }
}
