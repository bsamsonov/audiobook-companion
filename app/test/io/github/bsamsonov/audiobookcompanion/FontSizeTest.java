package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FontSizeTest {
    public static void main(String[] args) {
        // A new installation: the same size on a phone and on a tablet, whatever their pixels
        for (float density : new float[]{2, 3}) eq(22f, FontSize.first(null, px -> px / density));
        // A size saved in pixels stays as large as it was on this screen
        eq(30f, FontSize.first(90, px -> px / 3f));
        eq(20f, FontSize.first(10, px -> px / 2f));
        eq(60f, FontSize.first(500, px -> px / 2f));
        System.out.println("FontSizeTest: OK");
    }
}
