package io.github.bsamsonov.audiobookcompanion;

/** What the voice was told and has not done yet. */
public class AloudOrdersTest {
    public static void main(String[] args) {
        asked();
        moved();
        end();
        System.out.println("AloudOrdersTest: OK");
    }

    private static void asked() {
        AloudOrders o = new AloudOrders();
        check(!o.asked(), "nothing at first");
        o.play();
        check(o.asked(), "until the service answers");
        o.changed(false, false, false, false);
        check(o.asked(), "the book before is still read");
        o.changed(false, true, false, false);
        check(!o.asked(), "it reads this one");
        o.play();
        o.changed(true, false, false, true);
        check(!o.asked(), "refused");
        o.play();
        o.stop(true);
        check(!o.asked(), "stopped before it began");
        next();
        pauses();
    }

    /** From a book that is read to another one, and Play at once. */
    private static void next() {
        AloudOrders o = new AloudOrders();
        o.changed(false, true, false, false);
        o.stop(false);
        o.play();
        o.move(30);
        o.changed(true, false, false, false);
        check(o.asked() && o.moving(), "the end of the book before");
        o.changed(false, true, false, false);
        check(!o.asked() && !o.told(0) && o.told(30), "it goes where it was moved before it began");
        o.stop(false);
        o.changed(true, false, false, false);
        o.play();
        o.changed(true, false, false, true);
        check(!o.asked(), "refused after a quiet end");

        o = new AloudOrders();
        o.changed(false, true, false, false);
        o.stop(false);
        o.play();
        o.changed(false, false, false, false);   // the book before still sounds
        o.changed(true, false, false, false);
        o.changed(true, false, false, false);
        check(o.from(9, 10) == 9, "the sound of the book before is not the end of this one");
    }

    /** The word card opened and closed before the service has paused. */
    private static void pauses() {
        AloudOrders o = new AloudOrders();
        o.changed(false, true, false, false);
        check(o.sounds(false) && !o.sounds(true), "as the service tells");
        o.wish(false);
        check(!o.sounds(false), "a pause on its way");
        o.wish(true);
        o.changed(false, true, true, false);
        check(o.sounds(true), "and Continue after it");
        o.changed(false, true, false, false);
        check(o.sounds(false) && !o.sounds(true), "obeyed");
        o.wish(true);
        o.changed(false, true, true, true);
        check(!o.sounds(true), "refused: another app has the sound");

        o = new AloudOrders();
        check(!o.sounds(true, false, false), "nothing is read");
        o.play();
        check(o.sounds(true, false, false) && !o.sounds(false, false, false), "it will in a moment, and only this book");
        o.wish(false);
        check(!o.sounds(true, false, false), "paused before it began");
        o.changed(false, true, false, false);
        check(!o.sounds(true, true, false), "it began, the pause is still on its way");
        o.changed(false, true, true, false);
        check(!o.sounds(true, true, true) && o.sounds(true, true, false), "obeyed, then resumed from the notification");
        o.play();
        o.wish(false);
        o.play();
        check(o.sounds(true, false, false), "Continue before it began");
        o.play();
        o.wish(false);
        o.changed(false, false, true, false);
        check(!o.sounds(true, false, true), "the pause of the book before is not the one sent to this");
    }

    private static void moved() {
        AloudOrders o = new AloudOrders();
        o.changed(false, true, false, false);
        check(o.told(4) && !o.moving(), "a sentence after another");
        o.move(40);
        check(o.moving(), "on its way");
        check(!o.told(4) && !o.told(5) && o.moving(), "the old place is not told as a new one");
        check(o.told(40) && !o.moving(), "there");
        check(o.told(41) && o.told(3), "and on, or back by the headset");
        o.move(7);
        o.changed(true, false, false, false);
        check(!o.moving(), "nothing is read any more");
    }

    private static void end() {
        AloudOrders o = new AloudOrders();
        o.changed(false, true, false, false);
        o.changed(true, false, false, false);
        o.changed(true, false, false, false);
        check(o.from(9, 10) == 0, "read to the end: anew");
        check(o.from(5, 10) == 5, "but the reader has gone elsewhere");
        o.play();
        check(o.from(9, 10) == 9, "once");
        o.changed(false, true, false, false);
        o.changed(false, true, true, false);
        o.changed(true, false, false, false);
        check(o.from(9, 10) == 9, "a long pause in the last sentence is not the end");
        o.changed(false, true, false, false);
        o.changed(true, false, false, true);
        check(o.from(9, 10) == 9, "nor is a failure");
        o.changed(false, true, false, false);
        o.stop(false);
        o.changed(true, false, false, false);
        check(o.from(9, 10) == 9, "nor is another book");
    }

    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
