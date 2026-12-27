package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.TextCover.Says;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The word in place of the text that is not made of the sound yet (TEXT-01). */
final class TextCoverTest {
    public static void main(String[] args) {
        afterJump();
        lingers();
        nothingMoreComes();
        otherSound();
        says();
        System.out.println("TextCoverTest: ok");
    }

    private static void afterJump() {
        TextCover c = new TextCover();
        FakeRecognition r = new FakeRecognition();
        eq(true, c.covers(r, false, 44_999, 0, 1));   // the first look: less than a screen
        eq(true, c.covers(r, true, 44_999, 0, 2));
        eq(false, c.covers(r, true, 45_000, 0, 3));
        eq(false, c.covers(r, false, 10, 0, 4));   // the voice goes on in the text shown
        eq(true, c.covers(r, false, 10, 1, 5));   // a jump
        eq(false, c.covers(r, false, 10, 1, 6));
        c.forget();   // another book
        eq(true, c.covers(r, false, 10, 1, 7));
    }

    private static void lingers() {
        TextCover c = new TextCover();
        FakeRecognition r = new FakeRecognition();
        eq(false, c.covers(r, false, 50_000, 0, 1000));
        eq(false, c.covers(r, false, 0, 0, 2000));
        eq(false, c.covers(r, false, 0, 0, 5000));
        eq(true, c.covers(r, false, 0, 0, 5001));
        // Text came meanwhile: counted anew
        eq(false, c.covers(r, false, 1, 0, 6000));
        eq(false, c.covers(r, false, 0, 0, 7000));
        eq(false, c.covers(r, false, 0, 0, 10_000));
        eq(true, c.covers(r, false, 0, 0, 10_001));
    }

    /** With no model at work there will be no more text: the little there is is shown. */
    private static void nothingMoreComes() {
        FakeRecognition without = new FakeRecognition(), failed = new FakeRecognition(), unreadable = new FakeRecognition();
        without.installed = false;
        failed.failed = true;
        unreadable.unreadable = true;
        for (FakeRecognition r : new FakeRecognition[]{without, failed, unreadable}) {
            TextCover c = new TextCover();
            eq(false, c.covers(r, false, 1, 0, 1));
            eq(false, c.covers(r, true, 1, 0, 2));
            eq(true, c.covers(r, true, 0, 0, 3));
            eq(true, c.covers(r, false, 0, 1, 4));
        }
    }

    private static void otherSound() {
        FakeRecognition r = new FakeRecognition();
        r.mismatch = true;
        TextCover c = new TextCover();
        eq(true, c.covers(r, false, Long.MAX_VALUE, 0, 1));
        eq(true, c.covers(r, true, Long.MAX_VALUE, 0, 2));
        r.installed = false;   // it was found by a model that is no more: the text is shown
        eq(false, c.covers(r, true, Long.MAX_VALUE, 0, 3));
    }

    private static void says() {
        FakeRecognition r = new FakeRecognition();
        eq(Says.PREPARING, TextCover.says(r));
        r.unreadable = true;
        eq(Says.UNREADABLE, TextCover.says(r));
        r.mismatch = true;
        eq(Says.MISMATCH, TextCover.says(r));
        r.failed = true;
        eq(Says.FAILED, TextCover.says(r));
        r.installed = false;
        eq(Says.OFFER, TextCover.says(r));
        r.downloading = true;
        eq(Says.LOADING, TextCover.says(r));
    }
}
