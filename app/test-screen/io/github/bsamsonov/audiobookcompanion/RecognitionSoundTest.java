package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Listened;

import org.junit.Test;

import java.util.List;

public class RecognitionSoundTest extends TestRecognition {
    @Test public void passesGarbageBetweenMp3Runs() throws Exception {
        Track audio = mp3("split.mp3", 200, 100).say(500, 200, "the first").say(3100, 200, "the second");
        var disk = kept("split");
        open("split", heard("split", audio), disk, audio);
        move("split", 0, 0, true);
        finish();

        equal(List.of(new Piece("split.mp3", 0, 2612), new Piece("split.mp3", 2612, 5224)), pieces);
        var saved = saved(disk, heard("split", audio));
        equal(List.of("the", "first", "the", "second"), words(saved));
        equal(null, saved.missing(0, 0));
    }

    /** The lead before the voice does not reach over garbage: listening would end there, short of the voice. */
    @Test public void theLeadBeforeTheVoiceBeginsAfterGarbage() throws Exception {
        Track audio = mp3("lead.mp3", 1200, 600);   // the garbage is at 15673 ms
        open("lead", heard("lead", audio), kept("lead"), audio);
        move("lead", 0, 17_000, true);

        equal(15_673L, piece().from());
    }

    @Test public void retriesFromThePieceItReached() throws Exception {
        Track audio = track("retry.wav", 36_000).say(1000, 200, "the first words").say(24_000, 200, "the rest");
        audio.damage = new Damage(22_000, 36_000);
        var disk = kept("retry");
        open("retry", heard("retry", audio), disk, audio);
        move("retry", 0, 0, true);
        finish();

        var before = saved(disk, heard("retry", audio));
        equal(List.of("the", "first", "words"), words(before));
        equal(new Listened.Point(0, 22_000), before.missing(0, 0));
        audio.damage = null;
        pass(1000);
        equal(22_000L, piece().from());
        finish();
        equal(List.of("the", "first", "words", "the", "rest"), words(saved(disk, heard("retry", audio))));
    }

    @Test public void stopsAtTheNextKnownStretch() throws Exception {
        Track audio = track("known.wav", 42_000);
        var disk = kept("known");
        var sound = seed(disk, map("known", text(0, 100), audio), "#part\t0\t20000\t30000\t0\n");
        open("known", sound, disk, audio);
        move("known", 0, 0, true);
        finish();

        check(true, pieces.stream().allMatch(p -> p.to() <= 20_000 || p.from() >= 30_000), "no piece inside 20000..30000");
        check(true, pieces.stream().anyMatch(p -> p.to() == 20_000), "a piece ending at the known stretch");
        check(true, pieces.stream().anyMatch(p -> p.from() == 30_000), "a piece starting after the known stretch");
    }

    @Test public void soundPassedOverIsStillMissingOnDisk() throws Exception {
        Track audio = track("damaged.wav", 36_000).say(1000, 200, "the first").say(24_000, 200, "the rest");
        audio.damage = new Damage(22_000, 22_500);
        var disk = kept("damaged");
        open("damaged", heard("damaged", audio), disk, audio);
        move("damaged", 0, 0, true);
        finish();
        pass(1000);
        quiet();
        pass(1000);
        equal(22_500L, piece().from());
        finish();

        var onDisk = saved(disk, heard("damaged", audio));
        equal(new Listened.Point(0, 22_000), onDisk.missing(0, 0));
        check(false, onDisk.covers(0, 22_250), "the damage still unlistened");
        check(true, onDisk.covers(0, 24_000), "the rest of the file listened to");
        check(false, maker.unreadable(0), "this file recovered after the damage");
    }

    @Test public void aFileThatDoesNotOpenCanBeTriedByPlayAgain() throws Exception {
        Track audio = track("closed.wav", 8000).say(500, 200, "the words");
        audio.refuses = true;
        var disk = kept("closed");
        open("closed", heard("closed", audio), disk, audio);
        move("closed", 0, 0, true);
        quiet();
        for (int i = 0; i < 6; i++) {
            pass(1000);
            quiet();
        }
        check(true, maker.unreadable(0), "the file given up for this Play");
        equal(List.of(), pieces);
        audio.refuses = false;
        move("closed", 0, 0, true);
        finish();
        check(false, maker.unreadable(0), "the next Play read the file");
        equal(List.of("the", "words"), words(saved(disk, heard("closed", audio))));
    }
}
