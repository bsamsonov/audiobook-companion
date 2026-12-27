package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Listened;

import org.junit.Test;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public class RecognitionOrderTest extends TestRecognition {
    @Test public void changingBooksKeepsTheWordsOnlyInTheOldBook() throws Exception {
        Track one = track("one.wav", 30_000).say(500, 200, "the old").say(5200, 200, "old tail");
        Track two = track("two.wav", 11_000).say(500, 200, "the new");
        var oldDisk = kept("old");
        var newDisk = kept("new");
        open("old", heard("old", one), oldDisk, one);
        move("old", 0, 0, true);
        release();
        equal("one.wav", piece().file());

        open("new", heard("new", two), newDisk, two);
        move("new", 0, 0, true);
        release();
        equal("two.wav", piece().file());
        finish();
        equal(List.of("the", "old", "old", "tail"), words(saved(oldDisk, heard("old", one))));
        equal(List.of("the", "new"), words(saved(newDisk, heard("new", two))));
    }

    @Test public void discardWhileHearingDoesNotBringBackTheFile() throws Exception {
        Track audio = track("discard.wav", 30_000).say(500, 200, "the first").say(5200, 200, "the deleted");
        var disk = kept("discard");
        var sound = seed(disk, heard("discard", audio), "#part\t0\t0\t4000\t0\n\tbefore\t\t1000\t1000\t1000\n");
        open("discard", sound, disk, audio);
        move("discard", 0, 0, true);
        piece();

        wake(() -> maker.discard(disk));
        Files.delete(disk.toPath());
        release();
        quiet();
        check(false, disk.exists(), "the file still deleted");
        equal(List.of("before"), words(sound));
    }

    @Test public void cancellationDropsAnAnswerAlreadyOnItsWay() throws Exception {
        Track audio = track("search.wav", 600_000);
        var disk = kept("search");
        open("search", seed(disk, map("search", text(0, 1000), audio), knownWord()), disk, audio);
        List<Listened.Point> answers = new ArrayList<>();
        wake(() -> check(true, maker.find(1, answers::add), "a search accepted"));
        quiet();
        check(true, maker.finding(), "the completed search awaiting delivery");
        equal(List.of(), pieces);

        wake(maker::cancelFind);
        quiet();
        deliver();
        equal(List.of(), answers);
        check(false, maker.finding(), "no search after cancel");
    }

    @Test public void anAnswerOnItsWayCannotEndTheNextSearch() throws Exception {
        Track audio = track("search.wav", 600_000);
        var disk = kept("search");
        open("search", seed(disk, map("search", text(0, 1000), audio), knownWord()), disk, audio);
        List<Listened.Point> old = new ArrayList<>(), next = new ArrayList<>();
        wake(() -> check(true, maker.find(1, old::add), "first search accepted"));
        quiet();
        wake(() -> check(true, maker.find(600, next::add), "second search accepted"));
        piece();

        deliver();
        check(true, maker.finding(), "the second search still running after delivery of the first");
        equal(List.of(), old);
        equal(List.of(), next);
        finish();
        deliver();
        equal(1, next.size());
        check(false, maker.finding(), "the second search ended by its own answer");
    }

    private static String knownWord() {
        return "#part\t0\t0\t6000\t0\n1000\t0\n1500\t1\n2000\t2\n2500\t3\n3000\t4\n";
    }

    /** The model is slow: not even one piece of the place the voice has left. */
    @Test public void aVoiceMovedWhileTheSoundIsDecodedIsFollowedBeforeTheModel() throws Exception {
        Track audio = track("moved.wav", 120_000);
        audio.stop = new Stop(3000);
        open("moved", heard("moved", audio), kept("moved"), audio);
        move("moved", 0, 0, true);
        reached(audio.stop);
        equal(List.of(), pieces);
        move("moved", 0, 80_000, true);
        audio.stop.letGo();

        equal(70_000L, piece().from());   // ten seconds of lead
        equal(1, pieces.size());
    }
}
