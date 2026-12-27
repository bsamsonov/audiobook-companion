package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.SameBook;

public final class SameBookTest {
    private static void eq(boolean want, boolean is) {
        if (want != is) throw new AssertionError("want " + want + ", is " + is);
    }

    public static void main(String[] args) {
        // Chosen in the library
        eq(true, new SameBook(true, false, false, false).stays(true, true, false));
        eq(false, new SameBook(true, false, false, false).stays(false, true, false));   // its text was not read: another try
        eq(true, new SameBook(true, false, false, true).stays(false, true, false));
        eq(false, new SameBook(false, true, false, false).stays(true, true, false));   // another grant: read again, unless it plays
        eq(true, new SameBook(false, true, false, true).stays(true, true, false));
        eq(false, new SameBook(false, false, false, true).stays(true, true, false));

        // Chosen as a folder: the voice is not interrupted, on a pause the folder is read again
        eq(true, new SameBook(false, true, false, true).stays(true, true, true));
        eq(true, new SameBook(true, true, false, true).stays(false, true, true));
        eq(false, new SameBook(true, true, false, false).stays(true, true, true));
        eq(false, new SameBook(false, false, false, true).stays(true, true, true));

        // Chosen again so that the app may write there; from the library the voice comes first
        eq(false, new SameBook(false, true, true, true).stays(true, true, true));
        eq(true, new SameBook(false, true, true, true).stays(true, true, false));

        // Not open, or to be read again
        for (boolean chosen : new boolean[] {false, true}) eq(false, new SameBook(true, true, false, true).stays(true, false, chosen));
        System.out.println("SameBookTest: OK");
    }
}
