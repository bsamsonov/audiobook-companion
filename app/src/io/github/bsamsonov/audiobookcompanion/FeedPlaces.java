package io.github.bsamsonov.audiobookcompanion;

import java.util.function.IntPredicate;

/** Places in the text and distances in the list. */
final class FeedPlaces {
    static final int KEEP = Integer.MIN_VALUE;

    record Scroll(int by, boolean smooth) {}

    static int goal(int height) { return height / 5; }

    static Scroll place(int top, int height, int paddingTop, int paddingBottom, int tolerance, boolean force) {
        boolean inZone = top >= 0 && top <= height * 0.4;
        int by = top - goal(height);
        if (force ? Math.abs(by) < tolerance : inZone) return null;
        // A smooth scroll moves less than a screen per frame and drops the rest: with a slow frame a longer one ends short
        return new Scroll(by, Math.abs(by) < height - paddingTop - paddingBottom);
    }

    static int cardScroll(int top, int bottom, int height) {
        // Keep the start in sight if the selection is taller than the text area.
        return top < 0 ? top : Math.min(Math.max(0, bottom - height), top);
    }

    static int markedTop(int rowTop, int top, int bottom, int lineHeight, int height, int otherHeight) {
        int need = bottom + lineHeight - (height + otherHeight) / 2;
        return top < 0 || need > 0 ? rowTop - Math.min(Math.max(0, need), top) : KEEP;
    }

    static int anchor(int first, int visible, int heard, IntPredicate gap) {
        int anchor = -1;
        for (int i = first; i < first + visible; i++) {
            if (gap.test(i)) continue;
            if (anchor < 0 || i == heard) anchor = i;
        }
        return anchor < 0 ? first : anchor;
    }
}
