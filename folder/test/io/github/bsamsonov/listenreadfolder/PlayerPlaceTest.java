package io.github.bsamsonov.listenreadfolder;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The place that is saved after jumps, failures, the end of the book and another book: never zero, never a place not reached. */
final class PlayerPlaceTest {
    private static final long LENGTH = 600_000;

    public static void main(String[] args) {
        playing();
        jumpIntoFile();
        fileDoesNotOpen();
        jumpsAddUp();
        placeFromFolder();
        anotherBook();
        nextFile();
        endOfBook();
        endOfBookAfterRestart();
        endOfBookKept();
        notTheEnd();
        fileNotAllThere();
        counters();
        nothingLeft();
        System.out.println("PlayerPlaceTest: OK");
    }

    private static PlayerPlace book(int file, long ms) {
        PlayerPlace p = new PlayerPlace();
        p.open(new SavedPlaces.Place(file, ms), 3);
        return p;
    }

    private static SavedPlaces.Place at(int file, long ms) { return new SavedPlaces.Place(file, ms); }

    /** PLACE-02: the place of the player is the one saved, also after the player is gone. */
    private static void playing() {
        PlayerPlace p = book(1, 50_000);
        eq(at(1, 50_000), p.toSave(p.ms()));
        eq(false, p.opened());
        eq(false, p.play(LENGTH));
        eq(at(1, 90_000), p.toSave(90_000));
        p.at(90_000);
        eq(at(1, 90_000), p.toSave(p.ms()));
        // Within the file the place asked for is known at once
        p.seek(1, 20_000, 90_000, false);
        eq(at(1, 20_000), p.toSave(p.ms()));
    }

    /** PLACE-03: a place in another file is saved only when that file has opened. */
    private static void jumpIntoFile() {
        PlayerPlace p = book(0, 50_000);
        p.seek(2, 7_000, 90_000, false);
        eq(2, p.file());
        eq(7_000L, p.ms());
        eq(null, p.toSave(p.ms()));
        eq(true, p.opened());
        eq(at(2, 7_000), p.toSave(p.ms()));
        eq(false, p.opened());
    }

    private static void fileDoesNotOpen() {
        PlayerPlace p = book(0, 50_000);
        p.seek(2, 7_000, 90_000, false);
        p.failed();
        eq(at(0, 90_000), p.toSave(p.ms()));

        // Several jumps before a file opens: back to where the voice was, not to a place on the way
        p.seek(1, 1_000, 90_000, false);
        p.seek(2, 2_000, p.ms(), false);
        p.seek(2, 3_000, p.ms(), false);
        eq(null, p.toSave(p.ms()));
        p.failed();
        eq(at(0, 90_000), p.toSave(p.ms()));

        // The place of a jump whose file has not told its length is not known: nothing of it stays
        p.seek(Relative.of(1, false, 5_000), 90_000);
        p.failed();
        eq(at(0, 90_000), p.toSave(p.ms()));
        eq(null, p.pending());

        // A file that opened and broke later: the book stays where it broke
        p.seek(1, 1_000, 90_000, false);
        p.opened();
        p.at(30_000);
        p.failed();
        eq(at(1, 30_000), p.toSave(p.ms()));
    }

    /** SEEK-03: over the edges of files, also short ones, with the jumps made while a file opens. */
    private static void jumpsAddUp() {
        PlayerPlace p = book(2, 5_000);
        eq(false, p.add(-15_000));
        p.seek(Relative.skip(2, 5_000, LENGTH, -15_000, 3), 5_000);
        eq(1, p.file());
        eq(0L, p.ms());   // not known yet, and not the one of the file before
        eq(null, p.toSave(p.ms()));
        eq(true, p.add(-15_000));
        eq(null, p.toSave(p.ms()));
        eq(false, p.resolve(4_000));   // 25 s before the end of a file of 4 s: the rest is in the one before it
        eq(0, p.file());
        eq(0L, p.ms());
        eq(null, p.toSave(p.ms()));
        eq(true, p.resolve(60_000));
        eq(39_000L, p.ms());
        eq(null, p.toSave(p.ms()));   // found, but not open yet
        eq(true, p.opened());
        eq(at(0, 39_000), p.toSave(p.ms()));
        eq(true, p.resolve(60_000));   // nothing waits: nothing changes
        eq(at(0, 39_000), p.toSave(p.ms()));
    }

    /** A place taken from the folder of the book is the saved one already: it stays when its file does not open. */
    private static void placeFromFolder() {
        PlayerPlace p = book(0, 50_000);
        p.seek(2, 7_000, 50_000, true);
        eq(null, p.toSave(p.ms()));
        p.failed();
        eq(at(2, 7_000), p.toSave(p.ms()));

        // Such a place at the end of the book is still the end
        p = book(0, 50_000);
        p.seek(2, LENGTH, 50_000, true);
        p.failed();
        eq(true, p.play(LENGTH));

        // Also on top of a jump into the same file still on its way
        p = book(0, 50_000);
        p.seek(2, 1_000, 50_000, false);
        p.seek(2, 7_000, p.ms(), true);
        p.failed();
        eq(at(2, 7_000), p.toSave(p.ms()));
    }

    /** PLACE-01: nothing of the book before is left, whatever was on its way. */
    private static void anotherBook() {
        PlayerPlace p = book(0, 50_000);
        p.seek(Relative.of(1, false, 5_000), 90_000);
        p.open(at(1, 3_000), 2);
        eq(null, p.pending());
        eq(at(1, 3_000), p.toSave(p.ms()));
        p.failed();
        eq(at(1, 3_000), p.toSave(p.ms()));

        p.finished(LENGTH);
        eq(true, p.ended(0));
        p.open(at(0, 3_000), 2);
        eq(false, p.ended(0));
        eq(false, p.play(LENGTH));

        p.close();
        eq(null, p.toSave(p.ms()));
    }

    /** PLAY-01 */
    private static void nextFile() {
        PlayerPlace p = book(0, 50_000);
        p.play(LENGTH);
        eq(true, p.finished(LENGTH));
        eq(at(1, 0), p.toSave(p.ms()));
        eq(false, p.ended(0));
    }

    /** PLAY-03: the place stays at the end, Play starts from the beginning. */
    private static void endOfBook() {
        PlayerPlace p = book(2, 50_000);
        p.play(LENGTH);
        eq(false, p.finished(LENGTH));
        eq(true, p.ended(0));
        eq(at(2, LENGTH), p.toSave(p.ms()));
        eq(true, p.play(0));
        eq(false, p.ended(0));
        startsOver(p);

        // A jump from the end goes on from there
        p = book(2, 50_000);
        p.finished(LENGTH);
        p.seek(2, LENGTH - 15_000, p.ms(), false);
        eq(false, p.ended(0));
        eq(false, p.play(LENGTH));
        eq(at(2, LENGTH - 15_000), p.toSave(p.ms()));
    }

    /** PLAY-03, problem 4: the same after the app has been started again, when only the place tells of the end. */
    private static void endOfBookAfterRestart() {
        PlayerPlace p = book(2, LENGTH);
        eq(at(2, LENGTH), p.toSave(p.ms()));
        eq(false, p.ended(0));
        eq(true, p.ended(LENGTH));   // the card of a word does not take the voice back from here
        // Another phone measures the file a tenth of a second longer or shorter
        eq(true, p.ended(LENGTH + 100));
        eq(true, p.ended(LENGTH - 100));
        eq(false, p.ended(LENGTH + 101));
        eq(false, p.ended(LENGTH - 101));
        eq(true, p.play(LENGTH));
        startsOver(p);
        eq(false, p.ended(LENGTH));
        eq(false, p.startOver(LENGTH));

        // Play before the length is known
        p = book(2, LENGTH);
        eq(false, p.play(0));
        eq(true, p.startOver(LENGTH));
        startsOver(p);

        // The end of the book taken from the folder: listened to on another phone
        p = book(0, 50_000);
        p.seek(2, LENGTH, 50_000, true);
        p.opened();
        eq(true, p.play(LENGTH));
        startsOver(p);
    }

    private static void startsOver(PlayerPlace p) {
        eq(0, p.file());
        eq(0L, p.ms());
        eq(null, p.toSave(p.ms()));   // PLACE-03: not before the first file has opened
        eq(true, p.opened());
        eq(at(0, 0), p.toSave(p.ms()));
    }

    /** The end of the book is not lost by a file that does not open, and is still the end afterwards. */
    private static void endOfBookKept() {
        PlayerPlace p = book(2, LENGTH);
        for (int i = 0; i < 2; i++) {
            eq(true, p.play(LENGTH));
            p.failed();
            eq(at(2, LENGTH), p.toSave(p.ms()));
            eq(true, p.ended(0));   // also before the length is known again
        }
        p = book(2, LENGTH);
        p.seek(0, 7_000, LENGTH, false);
        p.failed();
        eq(true, p.play(LENGTH));

        p = book(2, 50_000);
        p.play(LENGTH);
        p.finished(LENGTH);
        p.play(0);
        p.failed();
        eq(true, p.ended(0));
        eq(at(2, LENGTH), p.toSave(p.ms()));
        p.seek(Relative.of(1, true, 5_000), LENGTH);
        eq(false, p.ended(0));
        p.failed();
        eq(true, p.ended(0));

        // A book of one file is no different
        p = new PlayerPlace();
        p.open(at(0, LENGTH), 1);
        eq(true, p.play(LENGTH));
        p.failed();
        eq(at(0, LENGTH), p.toSave(p.ms()));
    }

    private static void notTheEnd() {
        eq(false, book(2, LENGTH - 5_000).play(LENGTH));   // the last words
        eq(false, book(2, LENGTH - 500).play(LENGTH));
        eq(true, book(2, LENGTH - 20).play(LENGTH));   // measured a little differently
        eq(false, book(1, LENGTH).play(LENGTH));   // the end of a file in the middle
        eq(false, book(2, 0).play(500));
        eq(false, book(2, 0).play(50));
        // The player knows only the first part of the file: starting over would lose the place
        PlayerPlace p = book(2, LENGTH);
        eq(false, p.play(60_000));
        eq(at(2, LENGTH), p.toSave(p.ms()));
        // The length is not known: nothing is the end
        eq(false, book(2, 50).play(0));
        p = book(2, 50_000);
        p.seek(2, 20, 50_000, false);
        eq(false, p.play(0));
        // The same if the length comes later and the player has been put at the end of what there is
        p = book(2, LENGTH);
        eq(false, p.play(0));
        p.at(60_000);
        eq(false, p.startOver(60_000));

        // Paused near the end after playing: Play goes on
        p = book(2, 50_000);
        p.play(LENGTH);
        eq(false, p.play(LENGTH));
        // The same after a file whose length the player never told
        p = book(1, 50_000);
        p.play(0);
        p.finished(0);
        eq(false, p.play(LENGTH));
        p = book(1, LENGTH);
        eq(false, p.play(LENGTH));
        p.finished(LENGTH);
        eq(false, p.play(LENGTH));
        // Back from the end by a jump
        p = book(2, LENGTH);
        p.seek(Relative.of(2, false, LENGTH - 15_000), LENGTH);
        p.resolve(LENGTH);
        p.opened();
        eq(false, p.play(LENGTH));
        // The reader has gone to the end: it is played, not the beginning
        p = book(2, 50_000);
        p.seek(2, LENGTH, 50_000, false);
        eq(false, p.play(LENGTH));
        p = book(2, 50_000);
        p.seek(Relative.of(2, false, LENGTH), 50_000);
        p.resolve(LENGTH);
        p.opened();
        eq(false, p.play(LENGTH));
    }

    /** PLACE-15, problem 112: the file is still being copied and ends before the place. */
    private static void fileNotAllThere() {
        long there = 60_000;
        PlayerPlace p = book(2, LENGTH - 5_000);
        eq(there, p.start(there));
        p.opened();
        eq(at(2, LENGTH - 5_000), p.toSave(there));   // the player tells its own place, the end of what there is
        p.at(there);   // the book is closed
        eq(at(2, LENGTH - 5_000), p.toSave(there));
        eq(at(2, LENGTH - 5_000), p.toSave(p.ms()));

        // Play from there: nothing to hear, but not the end of the book either
        eq(false, p.play(there));
        eq(true, p.unreached(there + 30));
        eq(true, p.unreached(PlayerPlace.ON_THE_WAY));   // the sound may end before the player has told that it is there
        eq(true, p.unreached(there + 999));
        eq(false, p.unreached(there + 1_000));   // the voice has gone on: there is more than the player told of
        eq(false, p.ended(there));
        p.failed();
        eq(at(2, LENGTH - 5_000), p.toSave(p.ms()));
        eq(false, p.play(0));
        eq(LENGTH - 5_000, p.start(LENGTH));   // copied in the meantime
        eq(false, p.unreached(LENGTH - 5_000));
        eq(at(2, LENGTH - 4_000), p.toSave(LENGTH - 4_000));

        // The place taken from the folder of the book
        p = book(0, 50_000);
        p.seek(2, 90_000, 50_000, true);
        eq(there, p.start(there));
        p.opened();
        eq(at(2, 90_000), p.toSave(there));

        // The voice went on past the length the file told, then a jump failed: the place is reached, and skips are counted from it
        p = book(2, 90_000);
        p.start(there);
        p.opened();
        p.seek(1, 1_000, 65_000, false);
        p.failed();
        eq(65_000L, p.ms());
        eq(false, p.unreached(65_000));
        eq(false, p.unreached(PlayerPlace.ON_THE_WAY));

        // A jump into another file that does not open: back to the place, not to the end of what there is
        p = book(2, 90_000);
        p.start(there);
        p.seek(1, 1_000, there, false);
        p.failed();
        eq(at(2, 90_000), p.toSave(p.ms()));

        // The reader moves the book, or the voice goes on (the player did not know the whole length): a new place
        p = book(2, 90_000);
        p.start(there);
        p.seek(2, 45_000, there, false);
        eq(45_000L, p.start(there));
        eq(at(2, 45_000), p.toSave(45_000));
        p = book(2, 90_000);
        p.start(there);
        eq(at(2, there + 5_000), p.toSave(there + 5_000));
        eq(false, p.unreached(there + 5_000));
        p.at(there + 5_000);
        eq(at(2, there + 5_000), p.toSave(p.ms()));
        eq(false, p.unreached(PlayerPlace.ON_THE_WAY));
        // Also when it comes to the very place at the true end
        p = book(2, 90_000);
        p.start(there);
        eq(false, p.unreached(90_000));

        // The buttons: nothing is there to go forward to, and back is to be heard
        p = book(2, 90_000);
        p.start(there);
        eq(null, p.skip(there, there, 15_000, true));
        eq(45_000L, p.skip(there, there, -15_000, true).ms());
        eq(45_000L, p.skip(p.ms(), 0, -15_000, true).ms());   // after Play has failed: the player is gone
        eq(at(2, 90_000), p.toSave(p.ms()));
        eq(75_000L, p.skip(there, LENGTH, 15_000, false).ms());
        // The same pressed before the length is known: forward changes nothing, back is from the end of what there is
        eq(at(2, 90_000), skipped(15_000, there));
        eq(at(2, 45_000), skipped(-15_000, there));
        eq(at(2, 30_000), skipped(-60_000, there));
        eq(at(2, 105_000), skipped(15_000, LENGTH));
        eq(at(2, 75_000), skipped(-15_000, LENGTH));
        // After a jump into another file that did not open the place is still beyond the end
        p = book(2, 90_000);
        p.start(there);
        p.seek(1, 1_000, there, false);
        p.failed();
        eq(true, p.unreached(PlayerPlace.ON_THE_WAY));

        // Only measured differently: the end of the book is reached
        p = book(2, there + 500);
        eq(there, p.start(there));
        eq(false, p.unreached(there));
        eq(at(2, there), p.toSave(there));
        // A file in the middle: the ones after it are there, the voice goes on with them
        p = book(1, 90_000);
        p.start(there);
        eq(at(1, 90_000), p.toSave(there));
        eq(false, p.unreached(there));
        eq(true, p.finished(there));
        eq(at(2, 0), p.toSave(p.ms()));
        // The length is not known: the place as it is
        p = book(2, 90_000);
        eq(90_000L, p.start(0));
        eq(at(2, 91_000), p.toSave(91_000));
        // Another book
        p.start(there);
        p.open(at(2, 50_000), 3);
        eq(at(2, there), p.toSave(there));
    }

    /** The place saved after a jump from 90 s of the last file, made before the file has told its length. */
    private static SavedPlaces.Place skipped(long delta, long length) {
        PlayerPlace p = book(2, 90_000);
        p.seek(p.skip(90_000, 0, delta, false), 90_000);
        eq(true, p.resolve(length));
        long here = p.start(length);
        p.opened();
        return p.toSave(here);
    }

    /** Nothing of the place or of the jump before is left after a new one. */
    private static void nothingLeft() {
        long there = 60_000;
        // Start over after the player was put at the end of a short file
        PlayerPlace p = book(2, LENGTH);
        p.start(there);
        eq(true, p.play(LENGTH));
        p.opened();
        eq(at(0, 30_000), p.toSave(30_000));

        // A jump within a file that does not wait for a length, after one that does
        p = book(0, 50_000);
        p.seek(Relative.of(1, false, 5_000), 50_000);
        p.seek(2, 7_000, 50_000, false);
        eq(null, p.pending());
        eq(false, p.add(15_000));

        // A jump by distance from the end of a short file
        p = book(2, 90_000);
        p.start(there);
        p.seek(Relative.of(1, false, 5_000), there);
        p.resolve(LENGTH);
        p.opened();
        eq(at(1, 30_000), p.toSave(30_000));

        // Forward from the end of the book while the file is not all there: the place, and it is still the end when the rest arrives
        p = book(2, LENGTH);
        p.seek(p.skip(LENGTH, 0, 15_000, false), LENGTH);
        eq(true, p.resolve(there));
        p.opened();
        eq(LENGTH, p.ms());
        eq(true, p.ended(LENGTH));

        // A jump within the short file, and back in it from there
        p = book(2, 90_000);
        p.start(there);
        p.seek(2, 45_000, there, false);
        eq(at(2, 50_000), p.toSave(50_000));

        // The next file after a short one
        p = book(1, 90_000);
        p.start(there);
        p.finished(there);
        eq(at(2, 30_000), p.toSave(30_000));

        // A book of one file started over is not at its end any more
        p = new PlayerPlace();
        p.open(at(0, LENGTH), 1);
        eq(true, p.play(LENGTH));
        p.opened();
        eq(false, p.ended(LENGTH));

        // The file has ended while a jump waited for its length
        p = book(0, 50_000);
        p.seek(Relative.of(1, false, 5_000), 50_000);
        p.finished(LENGTH);
        eq(null, p.pending());
        eq(false, p.add(15_000));
    }

    /** The card and the screen tell by the counters whether the voice has been moved. */
    private static void counters() {
        PlayerPlace p = book(0, 50_000);
        p.play(LENGTH);
        eq(1, p.moves());
        eq(0, p.jumps());
        p.seek(2, 7_000, 50_000, false);
        eq(2, p.moves());
        eq(1, p.jumps());
        p.failed();   // back: the place has changed, but nobody asked for it
        eq(2, p.moves());
        eq(2, p.jumps());
        p.failed();
        eq(2, p.jumps());
        p.seek(Relative.of(1, false, 5_000), 50_000);
        p.add(15_000);
        eq(4, p.moves());
        eq(4, p.jumps());
        p.open(at(0, 0), 1);   // another book does not set them back
        eq(4, p.moves());
        p.finished(LENGTH);
        p.play(0);
        eq(5, p.moves());
        eq(5, p.jumps());
    }
}
