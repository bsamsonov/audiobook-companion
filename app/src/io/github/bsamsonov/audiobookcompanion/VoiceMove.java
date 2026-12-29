package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.HeardBook;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadheard.SyncMap;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Where the voice goes when a reader skips or plays from the text on the screen. */
final class VoiceMove {
    private VoiceMove() {}

    enum What { SEEK, SEEK_HEARD, JUMP, FIND, OFFER_MODEL, STAY }

    /** at: {file, ms} for a seek. */
    record Move(What what, long[] at) {}

    static Move skip(Sentences sentences, SyncMap map, Function<Position, long[]> times, Listened<?> sound,
                     HeardBook heard, int file, long ms, int direction) {
        // Behind a dark screen the text of the sound is not made anew: it ends before the voice
        boolean unmade = heard != null && heard.unmade(file, ms);
        long[] at = unmade ? null : sentences.skip(map, times, sound, file, ms, direction);
        if (at != null) return new Move(What.SEEK, at);
        // Not listened to yet, or after the last sentence that is read aloud
        return new Move(unmade || direction > 0 || !map.complete() ? What.JUMP : What.STAY, null);
    }

    static Move fromHere(Position start, SyncMap map, HeardBook heard,
                         BooleanSupplier installed, BooleanSupplier offered, BooleanSupplier missing) {
        if (heard != null) {
            long[] at = heard.timeOf(start);
            return new Move(at == null ? What.STAY : What.SEEK_HEARD, at);
        }
        long[] at = map.timeOf(start);
        if (at != null) return new Move(What.SEEK, at);
        if (installed.getAsBoolean() && !map.knows(start)) return new Move(What.FIND, null);
        // The model was deleted; with all of the sound listened to it would find nothing more
        if (offered.getAsBoolean() && !map.knows(start) && missing.getAsBoolean()) return new Move(What.OFFER_MODEL, null);
        return new Move(What.STAY, null);
    }
}
