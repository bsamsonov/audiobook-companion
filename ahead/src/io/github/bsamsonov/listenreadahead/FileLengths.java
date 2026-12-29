package io.github.bsamsonov.listenreadahead;

import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.IntToLongFunction;

/** The lengths of the audio files of one book. */
public final class FileLengths {
    private final Listened<?> sound;
    private final int files;
    private final IntToLongFunction measure;
    private final BooleanSupplier mayMeasure;
    private final Runnable unsaved, changed;
    private final Set<Integer> measured = ConcurrentHashMap.newKeySet();

    public FileLengths(Listened<?> sound, int files, IntToLongFunction measure, BooleanSupplier mayMeasure, Runnable unsaved, Runnable changed) {
        this.sound = sound;
        this.files = files;
        this.measure = measure;
        this.mayMeasure = mayMeasure;
        this.unsaved = unsaved;
        this.changed = changed;
    }

    public int unmeasured() { return unmeasured(mayMeasure.getAsBoolean()); }

    int unmeasured(boolean measure) {
        if (!measure) return -1;
        for (int f = 0; f < files; f++) if (unmeasured(f, sound.duration(f))) return f;
        return -1;
    }

    public boolean unmeasured(int file, long ms) { return ms <= 0 && !measured.contains(file); }

    public long length(int file) {
        if (sound.duration(file) <= 0 && measured.add(file)) {
            long ms = measure.applyAsLong(file);
            sound.setDuration(file, ms);
            if (ms > 0 && sound.covered() > 0) unsaved.run();
            rebuild();
        }
        return sound.duration(file);
    }

    /** What the index counted: the file itself may tell something else. */
    public void exact(int file, long ms) {
        length(file);
        if (sound.counted(file, ms)) {
            unsaved.run();
            rebuild();
        }
    }

    private void rebuild() {
        if (sound instanceof LiveMap live && unmeasured() < 0) {   // the times of the chapters are counted from the start of the book
            live.rebuild();
            changed.run();
        }
    }
}
