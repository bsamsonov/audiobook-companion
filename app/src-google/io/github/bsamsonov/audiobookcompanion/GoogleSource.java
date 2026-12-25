package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

import io.github.bsamsonov.listenreadkit.core.WordDict;
import io.github.bsamsonov.listenreadkit.ui.TranslationSource.Lookup;
import io.github.bsamsonov.listenreadkit.ui.TranslationSource.Result;

/** The words and phrases the dictionary lacks, by the unofficial address of Google Translate. */
final class GoogleSource {
    private static final String TAG = "AudiobookCompanion";
    /** A few threads, so a request stuck on a weak network does not hold up the next word. */
    private static final ExecutorService ONLINE = Executors.newFixedThreadPool(3);
    /** As long as MyMemory is waited for. */
    private static final int DEADLINE_MS = 5000;
    private static final ExecutorService CANCEL = Executors.newCachedThreadPool();
    private static final OnlineCache CACHE = new OnlineCache();

    private final Activity activity;
    private final Handler main = new Handler(Looper.getMainLooper());

    GoogleSource(Activity activity) { this.activity = activity; }

    /** Call and cancel on the main thread; {@code done} gets null when there is no answer. */
    Lookup lookup(String text, String lang, Consumer<Result> done) {
        OnlineCache.Key key = new OnlineCache.Key(lang, text);
        WordDict.Entry cached = CACHE.get(key);
        if (cached != null) {
            done.accept(result(cached));
            return new Lookup(() -> {}, null);
        }
        GoogleRequest request = new GoogleRequest(text, lang);
        Future<?> task = ONLINE.submit(() -> {
            WordDict.Entry entry = fetch(request, key);
            main.post(() -> {
                if (request.isCancelled()) return;
                main.removeCallbacksAndMessages(request);
                done.accept(result(entry));
            });
        });
        Runnable stop = () -> {
            main.removeCallbacksAndMessages(request);
            request.cancel(CANCEL);
            task.cancel(true);
        };
        main.postDelayed(() -> {
            stop.run();
            done.accept(null);
        }, request, DEADLINE_MS);
        return new Lookup(stop, activity.getString(io.github.bsamsonov.listenreadkit.ui.R.string.kit_mymemory_loading));
    }

    private Result result(WordDict.Entry entry) {
        return entry == null ? null : new Result(entry, activity.getString(R.string.google_label));
    }

    private static WordDict.Entry fetch(GoogleRequest request, OnlineCache.Key key) {
        try {
            WordDict.Entry entry = GoogleTranslate.parse(request.fetch(), key.text());
            if (entry != null) CACHE.put(key, entry);
            return entry;
        } catch (IOException | RuntimeException e) {
            if (!request.isCancelled()) Log.d(TAG, "Google Translate: " + Trace.of(e));
            return null;
        }
    }
}
