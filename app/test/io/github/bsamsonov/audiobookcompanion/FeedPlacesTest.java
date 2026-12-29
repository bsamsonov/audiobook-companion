package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FeedPlacesTest {
    public static void main(String[] args) {
        followsOutsideZone();
        forcedBeyondTolerance();
        smoothBelowPaddedHeight();
        keepsMarkedStartVisible();
        savesMarkedTopBeforeCard();
        anchorsOnHeardOrFirstText();
        System.out.println("FeedPlacesTest: OK");
    }

    private static void followsOutsideZone() {
        eq(new FeedPlaces.Scroll(-21, true), place(-1, false));
        eq(null, place(0, false));
        eq(null, place(1, false));
        eq(null, place(39, false));
        eq(null, place(40, false));
        eq(new FeedPlaces.Scroll(21, true), place(41, false));
    }

    private static void forcedBeyondTolerance() {
        eq(new FeedPlaces.Scroll(-5, true), place(15, true));
        eq(new FeedPlaces.Scroll(-4, true), place(16, true));
        eq(null, place(17, true));
        eq(null, place(23, true));
        eq(new FeedPlaces.Scroll(4, true), place(24, true));
        eq(new FeedPlaces.Scroll(5, true), place(25, true));
    }

    private static void smoothBelowPaddedHeight() {
        eq(new FeedPlaces.Scroll(79, true), place(99, false));
        eq(new FeedPlaces.Scroll(80, false), place(100, false));
        eq(new FeedPlaces.Scroll(81, false), place(101, false));
        eq(new FeedPlaces.Scroll(-79, true), place(-59, false));
        eq(new FeedPlaces.Scroll(-80, false), place(-60, false));
        eq(new FeedPlaces.Scroll(-81, false), place(-61, false));
    }

    private static void keepsMarkedStartVisible() {
        eq(-1, FeedPlaces.cardScroll(-1, 99, 100));
        eq(0, FeedPlaces.cardScroll(0, 101, 100));
        eq(0, FeedPlaces.cardScroll(20, 99, 100));
        eq(0, FeedPlaces.cardScroll(20, 100, 100));
        eq(1, FeedPlaces.cardScroll(20, 101, 100));
        eq(20, FeedPlaces.cardScroll(20, 140, 100));
    }

    private static void savesMarkedTopBeforeCard() {
        eq(FeedPlaces.KEEP, FeedPlaces.markedTop(10, 20, 39, 5, 100, -10));
        eq(FeedPlaces.KEEP, FeedPlaces.markedTop(10, 20, 40, 5, 100, -10));
        eq(9, FeedPlaces.markedTop(10, 20, 41, 5, 100, -10));
        eq(-10, FeedPlaces.markedTop(10, 20, 80, 5, 100, -10));
        eq(-9, FeedPlaces.markedTop(-10, -1, 30, 5, 100, -10));
        eq(FeedPlaces.KEEP, FeedPlaces.markedTop(-10, 0, 20, 5, 100, -10));
    }

    private static void anchorsOnHeardOrFirstText() {
        eq(4, FeedPlaces.anchor(4, 0, 3, i -> false));
        eq(4, FeedPlaces.anchor(4, 5, 3, i -> false));
        eq(6, FeedPlaces.anchor(4, 5, 6, i -> false));
        eq(6, FeedPlaces.anchor(4, 5, 3, i -> i < 6));
        eq(4, FeedPlaces.anchor(4, 5, 5, i -> i == 5));
        eq(4, FeedPlaces.anchor(4, 5, 6, i -> true));
        eq(4, FeedPlaces.anchor(4, 5, 9, i -> false));   // the word heard is in the first row below the screen
        eq(4, FeedPlaces.anchor(4, 5, 3, i -> i < 9));   // only gaps on the screen, text right below it
        eq(0, FeedPlaces.anchor(0, 5, -1, i -> false));
    }

    private static FeedPlaces.Scroll place(int top, boolean force) {
        return FeedPlaces.place(top, 100, 8, 12, 4, force);
    }
}
