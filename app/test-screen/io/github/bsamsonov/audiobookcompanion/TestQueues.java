package io.github.bsamsonov.audiobookcompanion;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * The tasks the app has given to its workers. A worker that has a new task and has not woken up yet looks as idle as one without: the
 * stacks of the threads do not tell, so the queues are asked.
 */
final class TestQueues {
    private static final Map<Class<?>, List<Field>> FIELDS = new HashMap<>();

    private TestQueues() {}

    /** Whether a task is there, in the queues of these objects, of the static fields of the app and of all they hold. */
    static boolean waiting(Object... roots) {
        try {
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            Deque<Object> left = new ArrayDeque<>();
            for (Object root : roots) if (root != null && seen.add(root)) left.add(root);
            for (Field f : TestProcess.statics()) add(f.get(null), seen, left);
            while (!left.isEmpty()) {
                Object one = left.poll();
                if (one instanceof ExecutorService threads) {
                    if (waits(threads)) return true;
                    continue;
                }
                if (one instanceof KeyedSerial && waits((KeyedSerial) one)) return true;
                for (Field f : fields(one.getClass())) add(f.get(one), seen, left);
            }
            return false;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void add(Object value, Set<Object> seen, Deque<Object> to) {
        if (value == null) return;
        String name = value.getClass().getName();
        boolean ours = name.startsWith(TestProcess.OURS) && !name.contains("$$Lambda");
        if ((ours || value instanceof ExecutorService) && seen.add(value)) to.add(value);
    }

    /** A key stays in the map until its last task is done. */
    private static boolean waits(KeyedSerial serial) throws ReflectiveOperationException {
        Map<?, ?> queues = (Map<?, ?>) field(KeyedSerial.class, "queues").get(serial);
        synchronized (queues) { return !queues.isEmpty(); }
    }

    private static boolean waits(ExecutorService threads) throws ReflectiveOperationException {
        // newSingleThreadExecutor() gives the pool in a wrapper
        for (Class<?> c = threads.getClass(); !(threads instanceof ThreadPoolExecutor) && c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() != ExecutorService.class) continue;
                f.setAccessible(true);
                threads = (ExecutorService) f.get(threads);
                break;
            }
        }
        return threads instanceof ThreadPoolExecutor pool && !pool.getQueue().isEmpty();
    }

    private static Field field(Class<?> of, String name) throws NoSuchFieldException {
        Field f = of.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /** The fields of its own that may hold something of the app. */
    private static List<Field> fields(Class<?> type) {
        return FIELDS.computeIfAbsent(type, t -> {
            List<Field> all = new ArrayList<>();
            for (Class<?> c = t; c != null && c.getName().startsWith(TestProcess.OURS); c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || f.getType().isArray() || f.getType() == String.class) continue;
                    f.setAccessible(true);
                    all.add(f);
                }
            }
            return all;
        });
    }
}
