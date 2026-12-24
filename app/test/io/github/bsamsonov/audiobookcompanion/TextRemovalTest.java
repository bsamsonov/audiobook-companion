package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** "Remove the added book": the open book is touched only once the text is gone, and its maps are tidied whatever the screen does. */
final class TextRemovalTest {
    private static final List<FolderCopy.Document> FILES = List.of(new FolderCopy.Document("a", "1.mp3", "audio/mpeg", 1, 10));

    private static final class Book implements TextRemoval.Book {
        final OwnCopy own = new OwnCopy();
        final Queue<Runnable> queue = new ArrayDeque<>(), main = new ArrayDeque<>();
        final List<String> calls = new ArrayList<>();
        boolean removes = true, open = true, shown = true, broken;

        @Override public boolean begin() { return own.removing(); }
        @Override public boolean remove() { calls.add("remove"); return removes; }
        @Override public void outdate() { calls.add("outdate"); }
        @Override public boolean open() { return open; }
        @Override public void stop() { calls.add("stop"); }
        @Override public void forget() {
            calls.add("forget");
            if (broken) throw new IllegalStateException();
        }
        @Override public boolean shown() { return shown; }
        @Override public void reopen() { calls.add("reopen"); }
        @Override public void failed() { calls.add("failed"); }
        @Override public void end() {
            calls.add("end");
            own.removed();
        }

        void start() { TextRemoval.start(this, queue::add, main::add); }

        /** A list of the folder that comes to the screen now is not looked at. */
        boolean held() { return own.listed(FILES, System.nanoTime()) == null; }

        /** The next task of the queue of the book or of the main thread. */
        void run(Queue<Runnable> from, String... expected) {
            calls.clear();
            from.remove().run();
            eq(List.of(expected), calls);
        }

        void over() {
            eq(true, queue.isEmpty() && main.isEmpty());
            eq(false, held());
        }
    }

    public static void main(String[] args) {
        // Not removed: nothing of the book is touched
        Book b = new Book();
        b.removes = false;
        eq(false, b.held());
        b.start();
        eq(true, b.calls.isEmpty() && b.held());
        b.run(b.queue, "remove");
        eq(true, b.held());
        b.run(b.main, "end", "failed");
        b.over();

        // Removed: the search and the recognition stop on the main thread, then the maps, then the book is read again
        b = new Book();
        b.start();
        b.run(b.queue, "remove");
        eq(true, b.held());
        b.run(b.main, "outdate", "stop");
        eq(true, b.held());
        b.run(b.queue, "forget");
        eq(true, b.held());
        b.run(b.main, "reopen", "end");
        b.over();

        // A second press while the first is at work does nothing, after it a new try is possible
        b = new Book();
        b.start();
        b.start();
        eq(1, b.queue.size());
        b.run(b.queue, "remove");
        b.run(b.main, "outdate", "stop");
        b.start();
        eq(1, b.queue.size());
        b.run(b.queue, "forget");
        b.run(b.main, "reopen", "end");
        b.over();
        b.start();
        eq(1, b.queue.size());

        // The screen is closed or has another book by then: the maps are tidied all the same
        b = new Book();
        b.start();
        b.open = b.shown = false;
        b.run(b.queue, "remove");
        b.run(b.main, "outdate");
        b.run(b.queue, "forget");
        b.run(b.main, "end");
        b.over();

        // Another book is being opened: this one is not read over it
        b = new Book();
        b.shown = false;
        b.start();
        b.run(b.queue, "remove");
        b.run(b.main, "outdate", "stop");
        b.run(b.queue, "forget");
        b.run(b.main, "end");
        b.over();

        // A failure on the way does not leave the folder unwatched
        b = new Book();
        b.broken = true;
        b.start();
        b.run(b.queue, "remove");
        b.run(b.main, "outdate", "stop");
        try {
            b.queue.remove().run();
            throw new AssertionError("no failure");
        } catch (IllegalStateException expected) {}
        b.run(b.main, "reopen", "end");
        b.over();
        System.out.println("TextRemovalTest: OK");
    }
}
