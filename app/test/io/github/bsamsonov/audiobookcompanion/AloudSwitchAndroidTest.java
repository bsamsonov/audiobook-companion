package io.github.bsamsonov.audiobookcompanion;

import android.content.SharedPreferences;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Reading aloud is off until the reader turns it on. */
final class AloudSwitchAndroidTest {
    public static void main(String[] args) {
        Map<String, Object> values = new HashMap<>();
        SharedPreferences prefs = prefs(values);
        eq(false, AloudShelf.on(prefs));   // a new phone
        values.put(AloudShelf.OPEN, "file");
        eq(false, AloudShelf.on(prefs));   // a book read before there was a switch does not turn it on
        AloudShelf.turn(prefs, true);
        eq(true, AloudShelf.on(prefs));
        AloudShelf.turn(prefs, false);
        eq(false, AloudShelf.on(prefs));
        eq("file", values.get(AloudShelf.OPEN));   // what was read stays
        eq(false, AloudShelf.showsVoices(prefs));
        AloudShelf.turn(prefs, true);
        eq(true, AloudShelf.showsVoices(prefs));
        AloudShelf.turn(prefs, false);
        eq(false, AloudShelf.showsVoices(prefs));
        System.out.println("AloudSwitchAndroidTest: OK");
    }

    private static SharedPreferences prefs(Map<String, Object> values) {
        ClassLoader loader = AloudSwitchAndroidTest.class.getClassLoader();
        Object[] editor = {null};
        editor[0] = Proxy.newProxyInstance(loader, new Class<?>[]{SharedPreferences.Editor.class}, (p, m, x) -> {
            switch (m.getName()) {
                case "putBoolean" -> values.put((String) x[0], x[1]);
                case "apply" -> { return null; }
                default -> throw new AssertionError(m.getName());
            }
            return editor[0];
        });
        return (SharedPreferences) Proxy.newProxyInstance(loader, new Class<?>[]{SharedPreferences.class}, (p, m, x) -> switch (m.getName()) {
            case "edit" -> editor[0];
            case "getBoolean" -> values.getOrDefault((String) x[0], x[1]);
            default -> throw new AssertionError(m.getName());
        });
    }
}
