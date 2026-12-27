package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Intent;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {TestPlayers.Player.class, TestPlayers.Storage.class})
public class LateAnswersTest {
    private TestPlayers phone;
    private ReadAlongPlayer player;
    private TestPlayers.Track first, second, other;
    private TestPlayers.Book book, next;
    private final List<State> changes = new ArrayList<>();

    private record State(String book, boolean playing, int file, long ms, String error) {}

    @Before public void create() throws IOException {
        phone = new TestPlayers();
        player = phone.player;
        first = phone.plain("Oak/1.wav", 60_000);
        second = phone.plain("Oak/2.wav", 60_000);
        other = phone.plain("Elm/1.wav", 60_000);
        book = phone.book("Oak", first, second);
        next = phone.book("Elm", other);
        phone.keep(book, 0, 0);
        phone.keep(next, 0, 9_000);
        player.addListener(() -> changes.add(new State(player.title(), player.playing(), player.file(), player.ms(), player.error())));
    }

    @After public void close() { if (phone != null) phone.close(); }

    @Test public void oldIndexDuringAJump() {
        TestPlayers.Reading old = phone.hold(first);
        phone.load(book);
        old.waiting();
        TestPlayers.Reading target = phone.hold(second);
        player.seek(1, 9_000);
        changes.clear();
        old.release();
        target.waiting();  // the same book's worker posted its old answer before starting this read
        phone.idle();
        assertTrue(phone.state() + ", no obsolete file opened", phone.opened.isEmpty());
        assertTrue(phone.state() + ", no changes from the obsolete index", changes.isEmpty());
        target.release();
        TestPlayers.Player current = phone.ready();
        player.play();
        assertDestination(false, current);
        assertTrue(phone.state(), current.playing());
    }

    @Test public void oldIndexAfterAnotherBook() {
        TestPlayers.Reading old = phone.hold(first);
        phone.load(book);
        old.waiting();
        phone.load(next);
        // The two books' index reads are independent.
        phone.until(() -> phone.opened.size() == 1);
        TestPlayers.Player current = phone.latest();
        current.prepared();
        current.seeked();
        player.play();
        changes.clear();
        old.release();
        phone.app.settle();
        assertDestination(true, current);
        assertTrue(phone.state(), current.playing());
        assertTrue(phone.state() + ", no changes from the obsolete index", changes.isEmpty());
        assertEquals(phone.state(), 1, phone.opened.size());
    }

    @Test public void oldPreparedDuringAJump() { latePrepared(false); }

    @Test public void oldPreparedAfterAnotherBook() { latePrepared(true); }

    private void latePrepared(boolean anotherBook) {
        phone.load(book);
        phone.app.settle();
        TestPlayers.Player old = phone.latest();
        switchTo(anotherBook);
        TestPlayers.Player current = phone.latest();
        player.play();
        changes.clear();
        old.prepared();
        assertTrue(phone.state() + ", no changes from obsolete preparation", changes.isEmpty());
        assertFalse(phone.state() + ", the replacement still prepares", player.settled());
        assertEquals(phone.state(), 0, current.starts);
        current.prepared();
        current.seeked();
        assertDestination(anotherBook, current);
        assertTrue(phone.state(), current.playing());
    }

    @Test public void oldSeekDuringAJump() { lateSeek(false); }

    @Test public void oldSeekAfterAnotherBook() { lateSeek(true); }

    private void lateSeek(boolean anotherBook) {
        phone.load(book);
        TestPlayers.Player old = phone.ready();
        player.seek(0, 3_000);
        assertEquals(phone.state(), 3_000, old.getPendingSeek());
        switchTo(anotherBook);
        TestPlayers.Player current = phone.latest();
        current.prepared();
        old.seeked();
        assertFalse(phone.state() + ", the new seek is still underway", player.settled());
        assertEquals(phone.state(), 9_000, player.ms());
        current.seeked();
        assertDestination(anotherBook, current, 3_000);
    }

    @Test public void oldErrorAndEndDuringAJump() { lateErrorAndEnd(false); }

    @Test public void oldErrorAndEndAfterAnotherBook() { lateErrorAndEnd(true); }

    private void lateErrorAndEnd(boolean anotherBook) {
        phone.load(book);
        TestPlayers.Player old = phone.ready();
        player.play();
        switchTo(anotherBook);
        TestPlayers.Player current = phone.ready();
        if (anotherBook) player.play();
        changes.clear();
        old.error();
        assertDestination(anotherBook, current);
        assertTrue(phone.state(), current.playing());
        old.end();
        assertDestination(anotherBook, current);
        assertTrue(phone.state(), current.playing());
        assertTrue(phone.state() + ", no changes from obsolete error or end", changes.isEmpty());
    }

    private void switchTo(boolean anotherBook) {
        if (anotherBook) phone.load(next);
        else player.seek(1, 9_000);
        phone.app.settle();
    }

    private void assertDestination(boolean anotherBook, TestPlayers.Player current) {
        assertDestination(anotherBook, current, 0);
    }

    private void assertDestination(boolean anotherBook, TestPlayers.Player current, long oldMs) {
        assertSame(phone.state(), current, phone.latest());
        assertEquals(phone.state(), anotherBook ? other.uri() : second.uri(), current.file());
        assertEquals(phone.state(), anotherBook ? next.key() : book.key(), player.key());
        assertEquals(phone.state(), anotherBook ? 0 : 1, player.file());
        assertEquals(phone.state(), 9_000, player.ms());
        assertEquals(phone.state(), "", player.error());
        phone.saved(book, anotherBook ? 0 : 1, anotherBook ? oldMs : 9_000);
        phone.saved(next, 0, 9_000);
    }

    @Test public void playDuringPreparationStartsOnceAndPublishesConsistentStates() {
        phone.keep(book, 0, 3_000);
        phone.load(book);
        everyChangeIs(new State("Oak", false, 0, 3_000, ""));
        phone.app.settle();
        everyChangeIs(new State("Oak", false, 0, 3_000, ""));
        TestPlayers.Player media = phone.latest();
        player.setSpeed(1.25f);
        everyChangeIs(new State("Oak", false, 0, 3_000, ""));
        player.play();
        everyChangeIs(new State("Oak", true, 0, 3_000, ""));
        assertFalse(phone.state(), media.playing());
        assertEquals(phone.state(), 0, media.starts);

        media.prepared();
        everyChangeIs(new State("Oak", true, 0, 3_000, ""));
        media.seeked();
        assertTrue(phone.state(), media.playing());
        assertEquals(phone.state(), 1, media.starts);
        assertEquals(phone.state(), 1.25f, media.speed(), 0f);

        player.pause();
        everyChangeIs(new State("Oak", false, 0, 3_000, ""));
        media.error();
        everyChangeIs(new State("Oak", false, 0, 3_000, "Cannot play the file 1.wav"));
    }

    private void everyChangeIs(State expected) {
        assertFalse(phone.state() + ", expected a listener update", changes.isEmpty());
        for (State actual : changes) assertEquals(phone.state(), expected, actual);
        changes.clear();
    }

    @Test public void aLateErrorDoesNotReachTheScreen() throws IOException {
        TestApp app = phone.app;
        var folder = app.folder("Screen", TestApp.SOUND).toPath();
        Files.move(folder.resolve(TestApp.SOUND), folder.resolve("1.mp3"));
        Files.copy(folder.resolve("1.mp3"), folder.resolve("2.mp3"));
        app.lastBook("Screen");
        app.start();
        TestPlayers.Player old = phone.ready();
        player.seek(1, 0);
        TestPlayers.Player current = phone.ready();
        app.press("Play");
        assertTrue(phone.state(), current.playing());
        old.error();
        app.pass(100);
        assertTrue(phone.state(), current.playing());
        assertEquals(phone.state(), "2.mp3", player.fileName());
        assertFalse("screen: " + app.shown(), app.reads("Cannot play the file"));
        assertTrue("screen: " + app.shown(), app.shows("Pause"));

        current.error();
        app.pass(100);
        assertTrue("screen: " + app.shown(), app.reads("Cannot play the file 2.mp3"));
    }

    @Test public void anErrorFromThePreviousBookDoesNotReachTheScreen() throws IOException {
        TestApp app = phone.app;
        app.folder("Library/Oak", TestApp.SOUND, TestApp.TEXT);
        var elm = app.folder("Library/Elm", TestApp.SOUND).toPath();
        Files.move(elm.resolve(TestApp.SOUND), elm.resolve("Elm.mp3"));
        TestBooks.epub(elm.resolve(TestApp.TEXT).toFile(), (name, text) -> text.replace(TestApp.BOOK, "Elm Notes"));
        app.context.getContentResolver().takePersistableUriPermission(TestFolders.tree("Library"),
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        app.settings().edit().putString(LibraryScanner.PREF_ROOT, TestFolders.tree("Library").toString()).commit();
        app.lastBook("Library/Oak");
        app.start();
        TestPlayers.Player old = phone.ready();

        app.press("Books");
        app.choose("Elm Notes");
        TestPlayers.Player current = phone.ready();
        app.press("Play");
        old.error();
        app.pass(100);

        assertTrue(phone.state(), current.playing());
        assertEquals(phone.state(), "Elm.mp3", player.fileName());
        assertFalse("screen: " + app.shown(), app.reads("Cannot play the file"));
        assertTrue("screen: " + app.shown(), app.shows("Pause"));
    }
}
