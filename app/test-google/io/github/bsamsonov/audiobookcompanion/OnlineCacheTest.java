package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.WordDict;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

public final class OnlineCacheTest {
    public static void main(String[] args) {
        OnlineCache cache = new OnlineCache();
        OnlineCache.Key russian = new OnlineCache.Key("ru", "word");
        OnlineCache.Key ukrainian = new OnlineCache.Key("uk", "word");
        WordDict.Entry ru = WordDict.translated("word", "слово");
        WordDict.Entry uk = WordDict.translated("word", "слово українською");
        eq(null, cache.get(russian));
        cache.put(russian, ru);
        cache.put(ukrainian, uk);
        eq(ru, cache.get(russian));
        eq(uk, cache.get(ukrainian));
        eq(null, cache.get(new OnlineCache.Key("ru", "Word")));

        for (int i = 0; i < 198; i++) cache.put(new OnlineCache.Key("ru", "word " + i), ru);
        eq(ru, cache.get(russian));   // keep this entry by accessing it last
        cache.put(new OnlineCache.Key("ru", "new"), ru);
        eq(null, cache.get(ukrainian));
        eq(ru, cache.get(russian));
        eq(ru, cache.get(new OnlineCache.Key("ru", "word 0")));

        cache.put(russian, uk);   // replacement does not evict another entry
        eq(uk, cache.get(russian));
        eq(ru, cache.get(new OnlineCache.Key("ru", "word 1")));
        System.out.println("OnlineCacheTest: OK");
    }
}
