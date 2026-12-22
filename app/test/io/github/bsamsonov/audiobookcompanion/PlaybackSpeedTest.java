package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class PlaybackSpeedTest {
    public static void main(String[] args) {
        eq(0.5f, PlaybackSpeed.speedOf(0));
        eq(2.5f, PlaybackSpeed.speedOf(PlaybackSpeed.STEPS));
        for (int step = 0; step <= PlaybackSpeed.STEPS; step++) {
            eq(50 + 5 * step, Math.round(PlaybackSpeed.speedOf(step) * 100));
            eq(step, PlaybackSpeed.stepOf(PlaybackSpeed.speedOf(step)));
        }
        int one = PlaybackSpeed.stepOf(1f);
        eq(0.95f, PlaybackSpeed.speedOf(one - 1));
        eq(1.05f, PlaybackSpeed.speedOf(one + 1));
        eq(1.15f, PlaybackSpeed.speedOf(PlaybackSpeed.stepOf(1.16f)));
        eq(0.5f, PlaybackSpeed.speedOf(-1));
        eq(2.5f, PlaybackSpeed.speedOf(PlaybackSpeed.STEPS + 1));
        eq(0, PlaybackSpeed.stepOf(0.4f));
        eq(PlaybackSpeed.STEPS, PlaybackSpeed.stepOf(3f));
        eq("1.0", PlaybackSpeed.text(1f));
        eq("1.15", PlaybackSpeed.text(1.15f));
        System.out.println("PlaybackSpeedTest: OK");
    }
}
