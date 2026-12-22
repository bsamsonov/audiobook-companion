package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.List;

final class ReportInfoTest {
    private static final String W = "12-22 10:11:12.345 W/AudiobookCompanion( 123): ";
    private static final String E = "12-22 10:11:12.346 E/AndroidRuntime( 123): ";

    public static void main(String[] args) {
        exceptions();
        paths();
        lastLines();
        System.out.println("ReportInfoTest: OK");
    }

    private static void exceptions() {
        check(List.of("java.io.FileNotFoundException: Secret.epub"), List.of("java.io.FileNotFoundException"));
        check(List.of(E + "java.lang.RuntimeException: Unable to open Secret: java.io.IOException: Secret",
                        E + "\tat a.b.Main.open(Main.java:10)",
                        E + "Caused by: java.util.zip.ZipException: Secret.epub",
                        E + "\tat a.b.Zip$1.read(Native Method)",
                        E + "\t... 5 more"),
                List.of(E + "java.lang.RuntimeException",
                        E + "\tat a.b.Main.open(Main.java:10)",
                        E + "Caused by: java.util.zip.ZipException",
                        E + "\tat a.b.Zip$1.read(Native Method)",
                        E + "\t... 5 more"));
        check(List.of(W + "cannot keep: a.b.Outer$BadError: first", W + "Secret second line", W + "Secret a.b.XError: third", W + "\tat a.b.C.d(C.java:1)",
                        "12-22 10:11:13.000 W/AudiobookCompanion( 123): not in the text"),
                List.of(W + "cannot keep: a.b.Outer$BadError", W + "\tat a.b.C.d(C.java:1)",
                        "12-22 10:11:13.000 W/AudiobookCompanion( 123): not in the text"));
        check(List.of(W + "dictionary de: a.b.DictException$Network: failed to connect to /10.0.0.5"),
                List.of(W + "dictionary de: a.b.DictException$Network"));
        // The output of Trace has no messages to lose.
        List<String> trace = List.of(W + "load: java.lang.IllegalStateException", W + "    at a.b.C.d(C.java:1)",
                W + "  caused by java.io.IOException", E + "FATAL EXCEPTION: main");
        check(trace, trace);
    }

    private static void paths() {
        for (String address : List.of("content://docs/tree/My%20Secret", "file:///x/Secret", "/storage/emulated/0/My Secret book",
                "/sdcard/Secret", "/data/user/0/app/Secret")) {
            check(List.of(W + "open " + address + " and Secret"), List.of(W + "open <path>"));
        }
    }

    private static void lastLines() {
        List<String> log = new ArrayList<>();
        for (int i = 0; i < 250; i++) log.add(W + i);
        check(log, log.subList(50, 250));
    }

    private static void check(List<String> log, List<String> expected) {
        List<String> clean = ReportInfo.clean(log);
        if (!clean.equals(expected)) throw new AssertionError(clean);
    }
}
