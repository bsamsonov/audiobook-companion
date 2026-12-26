package io.github.bsamsonov.audiobookcompanion;

import java.util.List;

/** The build without reading aloud; the one with it is in src-aloud. */
final class Aloud {
    private Aloud() {}

    static boolean available() { return false; }

    static List<String> notices() { return List.of(); }
}
