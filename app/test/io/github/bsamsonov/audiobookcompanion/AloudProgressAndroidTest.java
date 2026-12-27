package io.github.bsamsonov.audiobookcompanion;

import android.content.SharedPreferences;

import io.github.bsamsonov.listenreadfolder.AloudPlace;
import io.github.bsamsonov.listenreadfolder.AloudText;
import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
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

        eq(first, one.place());   // a new book is at its beginning
        eq(AloudPlace.Choice.NOTHING, one.look(null, true));   // nothing to write yet
        eq(true, one.move(last, 1));   // moved
        eq(false, one.move(last, 2));   // there already
        eq(last, new AloudProgress(prefs(a), KEY, text, A).place());   // the place outlives the app
        eq(AloudPlace.Choice.WRITE, one.look(null, true));   // to be written

        AloudPlace file = one.local();
        one.written(file);
        eq(AloudPlace.Choice.NOTHING, one.look(new AloudPlace.Found(file, false), true));   // written
        eq(AloudPlace.Choice.TAKE, two.look(new AloudPlace.Found(file, false), true));   // the other phone takes it
        eq(last, two.place());   // and is there
        eq(AloudPlace.Choice.NOTHING, two.look(new AloudPlace.Found(file, false), true));   // once

        two.move(first, 3);
        AloudPlace back = two.local();
        two.move(new Position(last.block, 0), 4);
        two.written(back);
        eq(AloudPlace.Choice.WRITE, two.look(new AloudPlace.Found(back, false), true));   // moved on while it was written
        eq(AloudPlace.Choice.TAKE, one.look(new AloudPlace.Found(back, false), true));   // a file written elsewhere is taken
        eq(first, one.place());   // its place

        one.move(last, 5);
        one.written(one.local());
        eq(AloudPlace.Choice.NOTHING, one.look(null, false));   // the folder was not read
        eq(AloudPlace.Choice.FORGET, one.look(null, true));   // a deleted file
        eq(first, one.place());   // starts the book anew
        eq(true, a.isEmpty());   // and leaves nothing behind

        one.move(last, 6);
        one.written(one.local());
        AloudProgress restored = new AloudProgress(prefs(a), KEY, text, B);   // from the backup of the phone, the file of the place was not copied
        eq(null, AloudProgress.met(prefs(a), KEY, B));   // the same for a book that is being opened
        eq(restored.met(), AloudProgress.met(prefs(a), KEY, B));
        eq(AloudPlace.Choice.WRITE, restored.look(null, true));   // it was not deleted
        eq(last, restored.place());
        restored.written(restored.local());
        eq(AloudPlace.Choice.FORGET, restored.look(null, true));   // now it is

        eq("file", AloudShelf.last(true, "file", "folder"));   // the last book was a file
        eq("folder", AloudShelf.last(false, "file", "folder"));   // a build without the voice opens the folder
        eq("folder", AloudShelf.last(true, null, "folder"));   // no file

        Sentences sentences = Sentences.of(book);
        eq(1, sentences.step(0, 1));   // the next sentence
        eq(0, sentences.step(1, -1));   // the one before
        eq(-1, sentences.step(0, -1));   // before the first
        eq(-1, sentences.step(sentences.size() - 1, 1));   // after the last

        eq(20, AloudProgress.heard(20, 30, 12));   // the voice came to the next sentence
        eq(-1, AloudProgress.heard(20, 30, 24));   // it was sent into the middle of its sentence
        eq(-1, AloudProgress.heard(20, 30, 20));
        eq(20, AloudProgress.heard(20, 30, 30));   // a sentence back
        readHere(text);
        System.out.println("AloudProgressAndroidTest: OK");
    }

    /** Whether the place was changed here since the file was met or written last. */
    private static void readHere(AloudText text) {
        Position last = text.position(text.text.length() - 5), first = text.position(0);
        AloudProgress one = new AloudProgress(prefs(new HashMap<>()), KEY, text, A);
        eq(false, one.read());   // only opened
        one.move(first, 1);
        eq(false, one.read());   // there already
        one.move(last, 2);
        eq(true, one.read());
        AloudPlace written = one.local();
        one.move(first, 3);
        one.written(written);
        eq(true, one.read());   // moved on while it was written
        one.written(one.local());
        eq(false, one.read());

        // Two changes in one millisecond have one stamp, and the second one looks written: the file still wins over it
        AloudProgress two = new AloudProgress(prefs(new HashMap<>()), KEY, text, B);
        two.move(last, 4);
        AloudPlace others = two.local();
        one.move(last, 5);
        one.written(one.local());
        one.move(first, 5);
        eq(true, one.read());
        eq(AloudPlace.Choice.TAKE, one.look(new AloudPlace.Found(others, false), true));
        eq(false, one.read());   // the place is that of the file
        one.move(first, 6);
        one.written(one.local());
        one.move(last, 6);
        eq(true, one.read());
        eq(AloudPlace.Choice.FORGET, one.look(null, true));
        eq(false, one.read());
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
