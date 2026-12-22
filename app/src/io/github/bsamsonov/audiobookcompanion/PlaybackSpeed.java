package io.github.bsamsonov.audiobookcompanion;

import java.util.Locale;

/** The speed slider's 0.05x grid, from 0.5x to 2.5x. */
final class PlaybackSpeed {
    static final int STEPS = 40;

    private PlaybackSpeed() {}

    static float speedOf(int step) {
        return (50 + 5 * Math.max(0, Math.min(STEPS, step))) / 100f;
    }

    static int stepOf(float speed) {
        return Math.max(0, Math.min(STEPS, Math.round((speed * 100f - 50) / 5)));
    }

    static String text(float speed) {
        return String.format(Locale.ROOT, "%.2f", speed).replaceAll("0+$", "").replaceAll("\\.$", ".0");
    }
}
