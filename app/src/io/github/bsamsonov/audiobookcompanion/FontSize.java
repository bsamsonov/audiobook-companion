package io.github.bsamsonov.audiobookcompanion;

import java.util.function.Function;

/** The size of the text of a book when none has been saved in sp yet. */
final class FontSize {
    private static final float NEW_SP = 22;

    private FontSize() {}

    /** @param oldPx the size in pixels saved by an earlier version; null if there is none */
    static float first(Integer oldPx, Function<Integer, Float> pixelsToSp) {
        return oldPx == null ? NEW_SP : pixelsToSp.apply(Math.max(40, Math.min(120, oldPx)));
    }
}
