package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class LoadGenerationTest {
    public static void main(String[] args) {
        LoadGeneration first = new LoadGeneration("book-a");
        LoadGeneration second = new LoadGeneration("book-b");
        LoadGeneration reopened = new LoadGeneration("book-a");

        eq(true, first.isCurrent(first, "book-a"));
        eq(false, first.isCurrent(second, "book-b"));
        eq(false, first.isCurrent(first, "book-b"));   // the selected folder has changed
        eq(false, first.isCurrent(reopened, "book-a"));  // A -> B -> A
        eq(false, second.isCurrent(reopened, "book-a"));
        eq(false, second.isCurrent(null, "book-b"));
        eq(true, reopened.isCurrent(reopened, "book-a"));
        System.out.println("LoadGenerationTest: ok");
    }
}
