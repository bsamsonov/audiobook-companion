package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.content.Context;

import java.util.List;

/** The build without reading aloud; the one with it is in src-aloud. */
final class Aloud {
    private Aloud() {}

    static boolean possible() { return false; }

    static boolean available(Context c) { return false; }

    static void settings(Activity a) {}

    static AloudVoice voice(Context c, String key, String title, AloudBook book) { return null; }

    static void only(Context c, AloudVoice voice) {}

    static List<String> notices() { return List.of(); }
}
