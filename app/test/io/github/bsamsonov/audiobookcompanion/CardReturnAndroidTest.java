package io.github.bsamsonov.audiobookcompanion;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.*;

/**
 * How the way back of a word card is kept with the place (see {@link FolderPlace.Return}). Needs android.jar for the interface of
 * the preferences.
 */
final class CardReturnAndroidTest {
    static SharedPreferences prefs(Map<String, Object> m) {
        ClassLoader l = CardReturnAndroidTest.class.getClassLoader();
        return (SharedPreferences) Proxy.newProxyInstance(l, new Class[]{SharedPreferences.class}, (p, method, a) -> {
            switch (method.getName()) {
                case "getAll": return m;
                case "contains": return m.containsKey(a[0]);
                case "edit": return Proxy.newProxyInstance(l, new Class[]{SharedPreferences.Editor.class}, (e, em, b) -> {
                    if (em.getName().startsWith("put")) m.put((String) b[0], b[1]);
                    if (em.getName().equals("remove")) m.remove(b[0]);
                    return em.getName().equals("commit") ? true : em.getReturnType() == void.class ? null : e;
                });
                default: return m.getOrDefault(a[0], a[1]);
            }
        });
    }

    static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError(a + " != " + b); }

    public static void main(String[] args) {
        Map<String, Object> m = new HashMap<>();
        SharedPreferences p = prefs(m);
        List<String> names = List.of("a.mp3", "b.mp3");
        var copy = new FolderPlace.Copy(Map.of("00000000000000a1", 1L), 1, 1, 2, 50_000, "b.mp3");
        BookPlaces.save(p, "k", 1, 50_000, names);
        BookPlaces.share(p, "k", copy, names);
        BookPlaces.save(p, "k", 1, 5_000, names);   // seek
        BookPlaces.returned(p, "k", 1, 50_000, 5_000);
        eq(FolderPlace.Choice.NOTHING, FolderPlace.choose(BookPlaces.local(p, "k", names), copy, names));
        BookPlaces.save(p, "k", 1, 5_300, names);   // the same place saved again
        eq(FolderPlace.Choice.NOTHING, FolderPlace.choose(BookPlaces.local(p, "k", names), copy, names));
        BookPlaces.returned(p, "k", 1, 5_300, 4_000);   // one more card
        eq(new FolderPlace.Return(1, 50_000, 4_000), BookPlaces.local(p, "k", names).returned());
        BookPlaces.save(p, "k", 1, 10_000, names);   // played on
        eq(null, BookPlaces.local(p, "k", names).returned());
        // The folder was still being written when the card was closed: the written place is the one the way back began at
        BookPlaces.save(p, "k", 1, 5_000, names);
        BookPlaces.returned(p, "k", 1, 50_000, 5_000);
        BookPlaces.share(p, "k", copy, names);
        eq(FolderPlace.Choice.NOTHING, FolderPlace.choose(BookPlaces.local(p, "k", names), copy, names));
        BookPlaces.returned(p, "k", 1, 10_000, 5_000);
        BookPlaces.share(p, "k", copy, names);
        eq(null, BookPlaces.local(p, "k", names).returned());
        BookPlaces.returned(p, "k", 1, 10_000, 5_000);
        BookPlaces.keep(p, "k", copy);
        eq(null, BookPlaces.local(p, "k", names).returned());
        System.out.println("CardReturnAndroidTest: OK");
    }
}
