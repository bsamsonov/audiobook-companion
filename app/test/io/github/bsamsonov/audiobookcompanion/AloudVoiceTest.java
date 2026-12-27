package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class AloudVoiceTest {
    public static void main(String[] args) {
        eq(PlaybackSpeed.stepOf(1.5f), AloudVoice.SPEED_STEPS);
        eq(1.5f, PlaybackSpeed.speedOf(AloudVoice.SPEED_STEPS));
    }
}
