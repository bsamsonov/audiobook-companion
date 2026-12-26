package io.github.bsamsonov.listenreadsound;

import java.util.Arrays;

/** Cuts mono sound into pieces for the recogniser: up to so many seconds long, in the quietest place of their second half. */
public final class AudioPieces {
    /** Recognisers lose words in longer pieces. */
    static final int SECONDS = 25;
    /** The first piece is short, for its words to be shown sooner. */
    static final int FIRST_SECONDS = 9;
    private static final int STEPS_PER_SECOND = 20;
    /** Steps: a pause of 0.2 s. */
    private static final int WINDOW = 4;

    private final int rate;
    private float[] samples;
    private int size, seconds = FIRST_SECONDS;
    /** Samples before the buffer. */
    private long passed;

    public AudioPieces(int rate) {
        this.rate = rate;
        samples = new float[rate * (SECONDS + 1)];
    }

    public void add(float[] from, int count) {
        if (size + count > samples.length) samples = Arrays.copyOf(samples, Math.max(size + count, samples.length * 2));
        System.arraycopy(from, 0, samples, size, count);
        size += count;
    }

    /** Milliseconds from the start of the sound to the next piece. */
    public long startMs() { return passed * 1000 / rate; }

    /** The next piece; null if more sound is needed for it. end: there is no more, the rest is a piece too. */
    public float[] take(boolean end) {
        int limit = seconds * rate;
        int cut = size > limit ? quietest(limit) : end ? size : 0;
        if (cut == 0) return null;
        float[] piece = Arrays.copyOf(samples, cut);
        size -= cut;
        System.arraycopy(samples, cut, samples, 0, size);
        passed += cut;
        seconds = SECONDS;
        return piece;
    }

    private int quietest(int limit) {
        int step = rate / STEPS_PER_SECOND, half = limit / 2, steps = (limit - half) / step;
        double[] power = new double[steps];
        for (int i = 0; i < steps; i++) {
            for (int k = half + i * step, last = k + step; k < last; k++) power[i] += samples[k] * samples[k];
        }
        int best = 0;
        double least = Double.MAX_VALUE;
        for (int i = 0; i + WINDOW <= steps; i++) {
            double sum = 0;
            for (int k = 0; k < WINDOW; k++) sum += power[i + k];
            if (sum < least) {
                least = sum;
                best = i;
            }
        }
        return half + best * step + WINDOW * step / 2;
    }
}
