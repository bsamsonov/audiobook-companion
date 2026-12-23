package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tasks of one book run one after another, those of different books do not wait for each other: a storage provider may never answer. */
final class KeyedSerial {
    private final Map<String, Queue<Runnable>> queues = new HashMap<>();
    private final ExecutorService threads;

    KeyedSerial(String name) {
        threads = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    void execute(String key, Runnable task) {
        synchronized (queues) {
            Queue<Runnable> queue = queues.get(key);
            if (queue != null) {
                queue.add(task);
                return;
            }
            queues.put(key, queue = new ArrayDeque<>());
            queue.add(task);
        }
        threads.execute(() -> run(key));
    }

    private void run(String key) {
        while (true) {
            Runnable task;
            synchronized (queues) {
                task = queues.get(key).poll();
                if (task == null) {
                    queues.remove(key);
                    return;
                }
            }
            boolean finished = false;
            try {
                task.run();
                finished = true;
            } finally {
                if (!finished) threads.execute(() -> run(key));   // the failure goes the usual way, the rest is still to be done
            }
        }
    }
}
