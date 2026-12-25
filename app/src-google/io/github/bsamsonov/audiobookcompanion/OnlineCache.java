package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.WordDict;

import java.util.LinkedHashMap;
import java.util.Map;

/** A process-wide cache of successful lookups, shared by the main thread and the request workers. */
final class OnlineCache {
    private static final int SIZE = 200;

    record Key(String lang, String text) {}

    private final Map<Key, WordDict.Entry> entries = new LinkedHashMap<>(SIZE, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, WordDict.Entry> eldest) {
            return size() > SIZE;
        }
    };

    synchronized WordDict.Entry get(Key key) { return entries.get(key); }

    synchronized void put(Key key, WordDict.Entry entry) { entries.put(key, entry); }
}
