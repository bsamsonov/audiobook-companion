package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Position;

import java.util.function.Supplier;

/** The reading aloud of a book without audio as the voice of the screen. The place is kept outside: it is there also while nothing is read. */
final class ReadVoice implements ShownVoice {
    private final AloudVoice voice;
    private final Supplier<Position> place;

    /** @param place null when the book is not open, or has no text */
    ReadVoice(AloudVoice voice, Supplier<Position> place) {
        this.voice = voice;
        this.place = place;
    }

    @Override public boolean ready() { return place.get() != null; }
    @Override public boolean canSeek() { return ready(); }
    @Override public boolean wanted() { return voice.wanted(); }
    @Override public AloudVoice.Download missing() { return voice.download().ready() ? null : voice.download(); }
    @Override public void play() { voice.play(place.get()); }
    @Override public void pause() { voice.pause(); }
    @Override public boolean skip(int direction) { return voice.skip(direction); }

    @Override public boolean synced() { return true; }
    @Override public Position word() { return voice.word(); }
    @Override public Position place() { return place.get(); }
    /** The sentence that Play begins with is shown while all is silent. */
    @Override public Position marked(Position word) { return word != null ? word : place.get(); }

    @Override public String error() { return voice.error(); }
    @Override public float speed() { return voice.speed(); }
    @Override public int speedSteps() { return AloudVoice.SPEED_STEPS; }
    @Override public void previewSpeed(float speed) { voice.previewSpeed(speed); }
    @Override public void setSpeed(float speed) { voice.setSpeed(speed); }
}
