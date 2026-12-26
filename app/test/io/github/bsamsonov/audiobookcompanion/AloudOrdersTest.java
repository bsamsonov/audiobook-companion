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
        o.stop();
        check(!o.asked(), "stopped before it began");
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
        o.stop();
        o.changed(true, false, false, false);
        check(o.from(9, 10) == 9, "nor is another book");
    }

    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
