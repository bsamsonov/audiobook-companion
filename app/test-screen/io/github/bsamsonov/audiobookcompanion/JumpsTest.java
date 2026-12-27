package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {TestPlayers.Player.class, TestPlayers.Storage.class})
public class JumpsTest {
    private TestPlayers phone;
    private ReadAlongPlayer player;

    @Before public void create() throws IOException {
        phone = new TestPlayers();
        player = phone.player;
    }

    @After public void close() { if (phone != null) phone.close(); }

    /** PLACE-03. */
    @Test public void aJumpToAFileThatCannotOpenKeepsTheOldPlace() throws IOException {
        var first = phone.plain("1.wav", 60_000);
        var missing = phone.plain("2.wav", 60_000);
        var book = phone.book("Oak", first, missing);
        phone.keep(book, 0, 12_000);
        phone.load(book);
        phone.ready();
        phone.refuse(missing);

        player.seek(1, 3_000);
        phone.app.settle();
        place(0, 12_000);
        phone.saved(book, 0, 12_000);
        assertEquals(phone.state(), "Cannot open the file 2.wav", player.error());
        assertFalse(phone.state(), player.playing());
    }

    /** SEEK-03. */
    @Test public void quickPressesAddUpWhileTheFileIsPreparing() throws IOException {
        var track = phone.plain("1.wav", 90_000);
        var book = phone.book("Oak", track);
        phone.load(book);
        phone.app.settle();

        player.skip(1);
        player.skip(1);
        player.skip(1);
        player.skip(-1);
        phone.ready();

        place(0, 30_000);
        phone.saved(book, 0, 30_000);
    }

    /** PLACE-15. */
    @Test public void aShortFileKeepsTheUnreachedPlace() throws IOException {
        var track = phone.plain("1.wav", 10_000);
        var book = phone.book("Oak", track);
        phone.keep(book, 0, 20_000);
        phone.load(book);
        phone.ready();

        place(0, 10_000);
        assertTrue(phone.state(), player.unreached());
        assertFalse(phone.state(), player.ended());
        player.skip(1);
        player.save();
        phone.saved(book, 0, 20_000);
    }

    /** PLAY-03. */
    @Test public void playAfterTheLastFileStartsTheFirst() throws IOException {
        var first = phone.plain("1.wav", 50_000);
        var last = phone.plain("2.wav", 40_000);
        var book = phone.book("Oak", first, last);
        phone.keep(book, 1, 5_000);
        phone.load(book);
        var media = phone.ready();
        player.play();
        media.end();

        place(1, 40_000);
        phone.saved(book, 1, 40_000);
        assertTrue(phone.state(), player.ended());
        assertFalse(phone.state(), player.playing());
        assertFalse(phone.state(), media.playing());

        player.play();
        var restarted = phone.ready();
        assertEquals(phone.state(), first.uri(), restarted.file());
        assertTrue(phone.state(), restarted.playing());
        place(0, 0);
    }

    @Test public void aPreparationErrorRetriesTheWholeMp3Once() throws IOException {
        var track = phone.mp3("1.mp3", 800, 0);
        var book = phone.book("Oak", track);
        phone.keep(book, 0, 8_000);
        phone.load(book);
        phone.app.settle();
        var indexed = phone.latest();
        assertEquals(phone.state(), track.uri(), indexed.file());
        assertEquals(phone.state(), 8_000, indexed.fromMs(), 27);
        assertFalse(phone.state(), indexed.whole());

        player.play();
        indexed.error();
        var whole = phone.latest();
        assertNotSame(phone.state(), indexed, whole);
        assertTrue(phone.state(), whole.whole());
        assertEquals(phone.state(), track.uri(), whole.file());
        assertEquals(phone.state(), 0, whole.fromMs());
        whole.prepared();
        whole.seeked();
        assertTrue(phone.state(), whole.playing());
        place(0, 8_000);

        whole.error();
        assertEquals(phone.state(), 2, phone.opened.size());
        assertFalse(phone.state(), player.playing());
        assertEquals(phone.state(), "Cannot play the file 1.mp3", player.error());
    }

    /** PLAY-12. */
    @Test public void soundGoesOnAfterGarbageInAnMp3() throws IOException {
        var track = phone.mp3("1.mp3", 800, 400);
        phone.load(phone.book("Oak", track));
        var first = phone.ready();
        player.play();
        first.end();

        var second = phone.ready();
        assertNotSame(phone.state(), first, second);
        assertEquals(phone.state(), track.uri(), second.file());
        assertEquals(phone.state(), 10_448, second.fromMs());
        assertEquals(phone.state(), 400L * TestPlayers.FRAME + TestPlayers.GAP, second.offset());
        assertTrue(phone.state(), second.playing());
        place(0, 10_448);
    }

    @Test public void playReadsTheIndexAgainAfterTheFileGrowsInPlace() throws IOException {
        var track = phone.mp3("1.mp3", 800, 0);
        byte[] complete = Files.readAllBytes(track.path());
        byte[] copying = complete.clone();
        // The provider reports its final size even though only the first 400 frames are present.
        Arrays.fill(copying, 400 * TestPlayers.FRAME, copying.length, (byte) 0);
        Files.write(track.path(), copying);

        var book = phone.book("Oak", track);
        phone.keep(book, 0, 16_000);
        phone.load(book);
        phone.ready();
        assertTrue(phone.state(), player.unreached());
        phone.saved(book, 0, 16_000);

        Files.write(track.path(), complete);
        player.play();
        var media = phone.ready();
        assertTrue(phone.state(), media.playing());
        assertFalse(phone.state(), player.unreached());
        place(0, 16_000);
    }

    private void place(int file, long ms) {
        assertEquals(phone.state(), file, player.file());
        assertEquals(phone.state(), ms, player.ms());
    }
}
