package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class PositionTest {
    public static void main(String[] args) {
        Position a = new Position(1, 2), same = new Position(1, 2);
        eq(true, a.equals(same));
        eq(a.hashCode(), same.hashCode());
        eq(0, a.compareTo(same));
        eq(true, a.compareTo(new Position(1, 3)) < 0);
        eq(true, a.compareTo(new Position(0, 100)) > 0);
        eq("1:2", a.toString());
        System.out.println("PositionTest: OK");
    }
}
