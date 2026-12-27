package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadheard.SyncMap;

import java.util.function.Supplier;

/** The sound of a book as the voice of the screen. The map and the sentences are asked for every time: they grow while the book is listened to. */
final class SoundVoice implements ShownVoice {
    interface Player extends BookVoice {
        /** It has files to play. */
        boolean loaded();
        boolean wanted();
        void play();
        void pause();
        String error();
        float speed();
        void previewSpeed(float speed);
        void setSpeed(float speed);
    }

    private final Player player;
    private final String key;
    private final Supplier<SyncMap> map;
    private final Supplier<Sentences> sentences;

    SoundVoice(Player player, String key, Supplier<SyncMap> map, Supplier<Sentences> sentences) {
        this.player = player;
        this.key = key;
        this.map = map;
        this.sentences = sentences;
    }

    /** No book is on the screen; the player may still play one. */
    static SoundVoice ofNoBook(Player player) { return new SoundVoice(player, null, () -> null, () -> null); }

    /** False also while the player has another book. */
    @Override public boolean ready() { return key != null && player.loaded() && key.equals(player.key()); }
    @Override public boolean canSeek() { return Sentences.canSeek(map.get(), sentences.get()); }
    @Override public boolean wanted() { return player.wanted(); }
    @Override public AloudVoice.Download missing() { return null; }
    @Override public void play() { player.play(); }
    @Override public void pause() { player.pause(); }
    @Override public boolean skip(int direction) { return false; }

    @Override public boolean synced() { return map.get() != null; }

    @Override public Position word() {
        SyncMap now = map.get();
        return now == null ? null : now.heardAt(player.file(), player.ms());
    }

    @Override public Position place() {
        SyncMap now = map.get();
        return now == null ? null : now.at(player.file(), player.ms());
    }

    /** In a gap of the map something else is heard, not the text. */
    @Override public Position marked(Position word) { return word; }

    @Override public String error() { return player.error(); }
    @Override public float speed() { return player.speed(); }
    @Override public int speedSteps() { return PlaybackSpeed.STEPS; }
    @Override public void previewSpeed(float speed) { player.previewSpeed(speed); }
    @Override public void setSpeed(float speed) { player.setSpeed(speed); }
}
