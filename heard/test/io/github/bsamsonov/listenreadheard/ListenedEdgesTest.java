package io.github.bsamsonov.listenreadheard;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class ListenedEdgesTest {
    public static void main(String[] args) {
        aStretchJustBegunEndsWhereItBegins();
        aSecondOfDifferenceIsUsual();
        System.out.println("ListenedEdgesTest: OK");
    }

    private static void aStretchJustBegunEndsWhereItBegins() {
        HeardText heard = heard();
        heard.begin(0, 5000);
        eq(true, heard.endsAt(0, 5000));
        eq(5000L, heard.heardTo(0, 1000));
        eq(0L, heard.covered());
    }

    private static void aSecondOfDifferenceIsUsual() {
        HeardText heard = heard();
        heard.setDuration(0, 10_000);
        eq(false, heard.counted(0, 11_000));
        eq(10_000L, heard.duration(0));
        eq(true, heard.counted(0, 11_001));
        eq(11_001L, heard.duration(0));
    }

    private static HeardText heard() { return new HeardText("Book", List.of("one.mp3"), new long[] {100}); }
}
