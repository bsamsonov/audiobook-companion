package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.PendingText.Step;

final class PendingTextTest {
    public static void main(String[] args) {
        // The usual way: the book has been on the screen all the time
        eq(Step.ADD, PendingText.step("a", "a", false, false, true, false));
        // The app was closed: the answer comes before the book, then the book opens
        eq(Step.WAIT, PendingText.step("a", null, true, false, false, false));
        eq(Step.ADD, PendingText.step("a", "a", false, false, true, false));
        // ... or does not open
        eq(Step.LOST, PendingText.step("a", null, false, false, false, false));
        // The app was closed after the text was added: not once more
        eq(Step.DONE, PendingText.step("a", "a", false, false, false, true));
        // Another book is being opened: this one still takes its text, the other one never does
        eq(Step.ADD, PendingText.step("a", "a", true, false, true, false));
        eq(Step.LOST, PendingText.step("a", "b", false, false, true, false));
        // The other one is on the screen, this one is coming
        eq(Step.WAIT, PendingText.step("a", "b", true, false, true, false));
        // To be read again: what is on the screen says nothing
        eq(Step.WAIT, PendingText.step("a", "a", true, true, true, false));
        eq(Step.WAIT, PendingText.step("a", "a", false, true, true, false));
        // A text has come to the folder meanwhile
        eq(Step.LOST, PendingText.step("a", "a", false, false, false, false));
        eq(Step.LOST, PendingText.step(null, "a", false, false, true, false));
        System.out.println("PendingTextTest: OK");
    }

    private static void eq(Step expected, Step actual) {
        if (expected != actual) throw new AssertionError("expected " + expected + ", got " + actual);
    }
}
