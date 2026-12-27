package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class PlayWishTest {
    public static void main(String[] args) {
        refusalThenPlay();
        refusalDuringPlay();
        gainResumesOnce();
        pauseDuringTransientLoss();
        transientLossWhileSilent();
        stopDuringTransientLoss();
        voiceEndsDuringTransientLoss();
        repeatedTransientLoss();
        volumeAfterGain();
        volumeAfterAbandoningFocus();
        outsidePauses();
        System.out.println("PlayWishTest: OK");
    }

    private static void refusalThenPlay() {
        PlayWish w = new PlayWish();
        w.focusRequestResult(false);
        eq(false, w.wanted());
        eq(true, w.refused());

        play(w);
        eq(false, w.refused());
        eq(true, w.playing());
    }

    private static void refusalDuringPlay() {
        PlayWish w = playingWish();
        w.focusRequestResult(false);
        eq(true, w.refused());
        eq(true, w.playing());
    }

    private static void gainResumesOnce() {
        PlayWish w = playingWish();
        eq(true, w.focusLostTransiently());
        eq(true, w.wanted());
        eq(false, w.playing());
        eq(true, w.focusGained());
        eq(true, w.playing());
        eq(false, w.focusGained());
    }

    private static void pauseDuringTransientLoss() {
        PlayWish w = playingWish();
        w.focusLostTransiently();
        eq(true, w.pause());
        eq(false, w.focusGained());
        eq(false, w.wanted());
        eq(0, w.pauses());
    }

    private static void transientLossWhileSilent() {
        PlayWish w = new PlayWish();
        eq(false, w.focusLostTransiently());
        eq(false, w.focusGained());
        eq(false, w.playing());
    }

    private static void stopDuringTransientLoss() {
        PlayWish w = playingWish();
        w.focusLostTransiently();
        w.stop();
        eq(false, w.focusGained());
        eq(false, w.pause());
    }

    private static void voiceEndsDuringTransientLoss() {
        PlayWish w = playingWish();
        w.focusLostTransiently();
        w.voiceEnded();
        eq(false, w.focusGained());
        eq(false, w.wanted());
        eq(true, w.pause());   // a Pause still saves the place
        eq(false, w.pause());
    }

    private static void repeatedTransientLoss() {
        PlayWish w = playingWish();
        eq(true, w.focusLostTransiently());
        eq(false, w.focusLostTransiently());
        play(w);
        eq(true, w.playing());
    }

    private static void volumeAfterGain() {
        PlayWish w = playingWish();
        w.askedToBeQuiet();
        eq(0.25f, w.volume());
        eq(false, w.focusGained());
        eq(1f, w.volume());
    }

    private static void volumeAfterAbandoningFocus() {
        PlayWish w = playingWish();
        w.askedToBeQuiet();
        w.pause();
        w.focusAbandoned();
        play(w);
        eq(1f, w.volume());
    }

    private static void outsidePauses() {
        PlayWish w = new PlayWish();
        eq(false, w.pauseFromOutside());
        eq(1, w.pauses());
        w.headphonesUnplugged();
        eq(2, w.pauses());

        play(w);
        w.headphonesUnplugged();   // the service will pause the voice on the route change
        eq(true, w.playing());
        eq(true, w.pauseFromOutside());
        eq(false, w.wanted());
        eq(4, w.pauses());
    }

    private static PlayWish playingWish() {
        PlayWish w = new PlayWish();
        play(w);
        return w;
    }

    private static void play(PlayWish w) {
        w.focusRequestResult(true);
        w.play();
    }
}
