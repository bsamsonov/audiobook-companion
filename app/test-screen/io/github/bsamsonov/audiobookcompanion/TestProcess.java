package io.github.bsamsonov.audiobookcompanion;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * What the process of the app keeps in static fields: the player, the keepers of the places, the book on the screen. All tests run in one
 * process, so it is put back by hand: for every test, and in a test when the process of the app is to die.
 *
 * <p>A static object made with arguments stays as it is; so far those are only the queues of the workers.
 */
final class TestProcess {
    static final String OURS = "io.github.bsamsonov.";

    private record Kept(Field field, Object first) {}

    /** The fields that change, with what they hold at first. */
    private static List<Kept> kept;
    /** The collections and the objects that stay and are filled. */
    private static final List<Object> FILLED = new ArrayList<>();
    /** All that may hold an object. */
    private static final List<Field> STATICS = new ArrayList<>();

    private TestProcess() {}

    /** Before anything of the app is used. */
    static void begin() {
        if (kept != null) {
            startAnew();
            return;
        }
        kept = new ArrayList<>();
        try {
            for (Class<?> c : classes()) {
                for (Field f : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) continue;
                    boolean stays = Modifier.isFinal(f.getModifiers());
                    f.setAccessible(true);
                    if (!f.getType().isPrimitive() && !f.getType().isArray() && f.getType() != String.class) STATICS.add(f);
                    if (stays && !fills(f.getType())) continue;
                    Object first = f.get(null);
                    if (!stays) kept.add(new Kept(f, first));
                    else if (first instanceof Collection<?> all && all.isEmpty() || first instanceof Map<?, ?> map && map.isEmpty()
                            || first != null && first.getClass().getName().startsWith(OURS)) FILLED.add(first);
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static List<Field> statics() { return STATICS; }

    static void startAnew() {
        try {
            for (Kept k : kept) k.field.set(null, k.first);
            for (Object o : FILLED) {
                if (o instanceof Collection<?> all) clear(all::clear);
                else if (o instanceof Map<?, ?> map) clear(map::clear);
                else copy(maker(o.getClass()).newInstance(), o);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void clear(Runnable clear) {
        try { clear.run(); }
        catch (UnsupportedOperationException e) { /* never filled */ }
    }

    private static void copy(Object from, Object to) throws IllegalAccessException {
        for (Field f : from.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            f.set(to, f.get(from));
        }
    }

    private static boolean fills(Class<?> type) {
        return Collection.class.isAssignableFrom(type) || Map.class.isAssignableFrom(type)
                || type.getName().startsWith(OURS) && !type.isEnum() && !type.isRecord() && !type.isInterface() && maker(type) != null;
    }

    /** Null if it is not made without arguments. */
    private static Constructor<?> maker(Class<?> type) {
        for (Constructor<?> c : type.getDeclaredConstructors()) {
            if (c.getParameterCount() > 0) continue;
            c.setAccessible(true);
            return c;
        }
        return null;
    }

    private static List<Class<?>> classes() throws ClassNotFoundException {
        Path classes = Path.of(System.getProperty("app.classes"));
        List<Class<?>> all = new ArrayList<>();
        try (Stream<Path> files = Files.walk(classes)) {
            for (Path f : (Iterable<Path>) files.sorted()::iterator) {
                String name = classes.relativize(f).toString().replace('/', '.');
                if (name.endsWith(".class")) all.add(Class.forName(name.substring(0, name.length() - 6), false, TestProcess.class.getClassLoader()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return all;
    }
}
