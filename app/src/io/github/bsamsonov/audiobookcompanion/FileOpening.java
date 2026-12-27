package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadsound.SoundFile;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.util.Log;

import java.io.IOException;
import java.util.function.Consumer;

/** Finds what a file is in the worker and gives the answer on the main thread. */
final class FileOpening {
    private static final String TAG = "AudiobookCompanion";

    private final Context app;
    private final Handler main;
    private final KeyedSerial worker = new KeyedSerial("mp3-index");
    /** What is known of the file opened last, null if it is to be looked at anew. */
    private SoundFile sound;
    private int openGen;
    private Uri indexingUri;
    private boolean indexAnew;

    FileOpening(Context app, Handler main) {
        this.app = app;
        this.main = main;
    }

    private SoundFile known(Uri uri) { return sound != null && sound.uri().equals(uri) ? sound : null; }

    /** The file if it is known and has a frame index, else null. */
    SoundFile indexed(Uri uri) {
        SoundFile known = known(uri);
        return known != null && known.indexed() ? known : null;
    }

    /** Also the one kept on the disk: a file still being copied may have its whole size from the start. */
    void forget() {
        indexAnew = true;
        sound = null;
    }

    void whole() { sound = sound.whole(); }

    void cancel() {
        openGen++;
        indexingUri = null;
    }

    void request(String key, Uri uri, Consumer<SoundFile> ready) {
        // The index of this very file is on its way: it opens at the place of its arrival
        if (uri.equals(indexingUri)) return;
        cancel();
        SoundFile known = known(uri);
        if (known != null && !known.pieced()) {
            ready.accept(known);
            return;
        }
        int gen = openGen;
        indexingUri = uri;
        boolean anew = indexAnew;
        indexAnew = false;
        worker.execute(key, () -> {
            SoundFile file;
            try {
                file = SoundFile.read(app, uri, anew);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "index: " + Trace.of(e));
                file = SoundFile.withoutIndex(app, uri);
            }
            SoundFile result = file;
            main.post(() -> {
                if (gen != openGen) return;
                indexingUri = null;
                sound = result;
                ready.accept(result);
            });
        });
    }
}
