package io.github.bsamsonov.audiobookcompanion;

import java.io.IOException;

final class TraceTest {
    public static void main(String[] args) {
        String s = Trace.of(new IllegalStateException("content://books/Secret", new IOException("Secret.mp3")));
        check(s.startsWith("java.lang.IllegalStateException\n    at "), s);
        check(s.contains("TraceTest.main"), s);
        check(s.contains("caused by java.io.IOException"), s);
        check(!s.contains("Secret"), s);
        System.out.println("TraceTest: OK");
    }

    private static void check(boolean ok, String s) {
        if (!ok) throw new AssertionError(s);
    }
}
