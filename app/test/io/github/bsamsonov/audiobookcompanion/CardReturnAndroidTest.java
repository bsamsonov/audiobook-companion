package io.github.bsamsonov.audiobookcompanion;

import android.content.SharedPreferences;
import io.github.bsamsonov.listenreadfolder.FolderPlace;

import java.lang.reflect.Proxy;
import java.util.*;

/**
 * The way back of a word card is not listening. Needs android.jar for the interface of the preferences.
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
        String phone = "00000000000000a1";
        var copy = FolderPlace.Copy.of(phone, 7, new BookPlaces.Place(1, 50_000), names);
        var gone = new FolderPlace.Look(new FolderPlace.Found(null, null, false), Set.copyOf(names), true, null);
        BookPlaces.save(p, "k", 1, 50_000, names);
        BookPlaces.share(p, "k", copy, names, phone);
        // The card took the voice back to the start of a long sentence: it is not listening, a deleted file is still a deleted one
        BookPlaces.save(p, "k", 1, 5_000, names);
        eq(FolderPlace.Choice.FORGET, FolderPlace.choose(BookPlaces.local(p, "k", names), gone, phone, false, names));
        // And another phone that has gone on since is followed
        var other = FolderPlace.Copy.of("00000000000000b2", 5, new BookPlaces.Place(1, 90_000), names);
        var changed = new FolderPlace.Look(new FolderPlace.Found("id", other, false), Set.copyOf(names), false, null);
        eq(FolderPlace.Choice.TAKE, FolderPlace.choose(BookPlaces.local(p, "k", names), changed, phone, false, names));
        // Played on
        BookPlaces.save(p, "k", 1, 60_000, names);
        eq(FolderPlace.Choice.WRITE, FolderPlace.choose(BookPlaces.local(p, "k", names), gone, phone, false, names));
        System.out.println("CardReturnAndroidTest: OK");
    }
}
