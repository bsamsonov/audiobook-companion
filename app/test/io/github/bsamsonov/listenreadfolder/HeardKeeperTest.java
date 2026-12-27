package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.audiobookcompanion.AppInsides;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.TreeMap;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** REC-13, DATA-02, DATA-03: what is heard is written whatever happens to the book, and never after the reader has deleted it. */
final class HeardKeeperTest {
    private static final List<String> NAMES = List.of("a.mp3");
    private static final long[] SIZES = {10};
    private static final BookWords WORDS = new BookWords(List.of("one two three"));
    private static File root;
    private static int sequence;
    private static boolean text;

    /** The folder of a book. */
    private static final class Memory implements FolderCopy.Folder {
        final Map<String, byte[]> documents = new TreeMap<>();
        boolean noList;
        int lists;

        @Override public List<FolderCopy.Document> list() throws IOException {
            lists++;
            if (noList) throw new IOException("list");
            return documents.keySet().stream().map(name -> new FolderCopy.Document(name, name)).toList();
        }
        @Override public byte[] read(String id) { return documents.get(id).clone(); }
        @Override public String create(String name, String mime) {
            documents.put(name, new byte[0]);
            return name;
        }
        @Override public void write(String id, byte[] bytes) { documents.put(id, bytes.clone()); }
        @Override public String rename(String id, String name) {
            documents.put(name, documents.remove(id));
            return name;
        }
        @Override public void delete(String id) { documents.remove(id); }
        @Override public boolean writable() { return true; }
    }

    private static final class Book extends HeardKeeper.Job {
        final Memory memory;
        final File noBackup;

        Book(String key, Listened<?> sound, File file, File noBackup, FolderCopy folder, Memory memory) {
            super(key, sound, file, folder);
            this.memory = memory;
            this.noBackup = noBackup;
        }

        /** The same book opened once more. */
        Book again(Listened<?> sound) { return new Book(key, sound, file, noBackup, folder, memory); }

        /** A piece is heard: the words and the place they reach to. */
        void hear(long to) {
            synchronized (this) {
                part(sound, sound.covered(), to);
                unsaved = true;
            }
        }

        long saved() throws IOException { return file.exists() ? covered(Files.readAllBytes(file.toPath())) : -1; }
        long copied() throws IOException {
            byte[] bytes = memory.documents.get(text ? "readalong.map.tsv" : "readalong.heard.tsv");
            return bytes == null ? -1 : covered(bytes);
        }
    }

    private static final class World implements HeardKeeper.Outside {
        final Object lock = new Object();
        final HeardKeeper<Book> keeper = new HeardKeeper<>(lock, this);
        final Queue<Runnable> tasks = new ArrayDeque<>();
        /** By the time they are for. */
        final TreeMap<Long, Runnable> later = new TreeMap<>();
        final List<String> errors = new ArrayList<>();
        long time = 5_000_000;
        int writes, changes;
        boolean full;
        /** The writing is done for the folder too, holding its lock; the worker must not wait for that. */
        boolean forFolder;
        Runnable duringWrite = () -> {};
        /** The books that were open when the tasks were given. */
        final List<Book> open = new ArrayList<>();

        @Override public long now() { return time; }
        @Override public void write(Listened<?> sound, File file) throws IOException {
            writes++;
            eq(forFolder, Thread.holdsLock(FolderCopy.lock(file)));
            duringWrite.run();
            if (full) throw new IOException("No space left on device");
            AppInsides.write(sound, file, new File(file.getParentFile().getParentFile(), "no-backup"));
        }
        @Override public void queue(String key, Runnable task) {
            eq(false, Thread.holdsLock(lock));
            open.add(keeper.job());
            tasks.add(task);
        }
        @Override public void later(Runnable task, long ms) { later.put(time + ms, task); }
        @Override public void changed() { changes++; }
        @Override public void failed(String what, Exception e) { errors.add(what + ": " + e.getMessage()); }

        void open(Book b) { keeper.open(b, () -> {}); }

        /** The threads of the books do all they have to. */
        void run() {
            forFolder = true;
            for (Runnable task; (task = tasks.poll()) != null;) task.run();
            forFolder = false;
        }

        /** So much time passes for the threads of the books and for the worker, which is to begin with this one. */
        void pass(long ms, Book next) {
            for (long end = time + ms; time < end;) {
                time += 100;
                while (!later.isEmpty() && later.firstKey() <= time) later.pollFirstEntry().getValue().run();
                run();
                if (keeper.leftBehind(next)) {
                    keeper.keep();
                    eq(false, keeper.leftBehind(next));   // the listening goes on
                }
                run();
            }
        }

        void restore(Book b, Listened<?> sound) throws IOException {
            forFolder = true;
            keeper.restore(b.folder, sound);
            forFolder = false;
        }
    }

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("heard-keeper").toFile();
        try {
            for (boolean map : new boolean[]{false, true}) {
                text = map;
                anotherBook();
                pieceAfterTheChange();
                wordsDuringTheWriting();
                openedAgain();
                time();
                fullDisk();
                fullDiskAtTheChange();
                retriesStop();
                openedAgainBeforeTheRetry();
                savedBeforeTheRetry();
                failsWhileTheFolderWaits();
                closedMeanwhile();
                listedDuringTheChange();
                deletedFromFolder();
                discarded();
                folderNotRead();
                noFolder();
            }
            text = true;
            textTakenAway();
            System.out.println("HeardKeeperTest: OK");
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static Listened<?> empty() {
        return text ? new LiveMap(WORDS, "Book", NAMES, SIZES) : new HeardText("Book", NAMES, SIZES);
    }

    private static void part(Listened<?> sound, long from, long to) {
        if (sound instanceof HeardText h) HeardInsides.add(h, HeardInsides.begin(h, 0, from), List.of(new HeardText.Word("", "one", ".", from, from, from)), to, false);
        else if (sound instanceof LiveMap map) HeardInsides.hear(map, 0, from, to, false);
    }

    private static long covered(byte[] bytes) throws IOException {
        Listened<?> sound = empty();
        eq(true, sound.read(new ByteArrayInputStream(bytes)));
        return sound.covered();
    }

    private static Book book() {
        String key = "book" + sequence++;
        File dir = new File(root, key), noBackup = new File(dir, "no-backup"), file = new File(new File(dir, "heard"), "book.tsv");
        Memory memory = new Memory();
        return new Book(key, empty(), file, noBackup, new FolderCopy(memory, file, noBackup, HeardKeeperTest::empty), memory);
    }

    /** A book the worker listens to. */
    private static Book opened(World w) {
        Book b = book();
        w.open(b);
        w.keeper.working(b);
        w.run();
        return b;
    }

    private static void anotherBook() throws IOException {
        World w = new World();
        Book a = opened(w), b = book();
        eq(a, w.keeper.job());
        a.hear(5_000);
        w.open.clear();
        boolean[] told = {false};
        w.keeper.open(b, () -> {
            told[0] = Thread.holdsLock(w.lock);
            eq(b, w.keeper.job());
        });
        eq(true, told[0]);
        // The worker must not take the old book up again after its last writing
        eq(List.of(b, b), w.open);
        eq(2, w.tasks.size());
        eq(-1L, a.saved());
        w.run();
        eq(5_000L, a.saved());
        eq(5_000L, a.copied());
        eq(false, a.unsaved);
        eq(-1L, b.saved());

        // The same for a book that is closed
        w.keeper.working(b);
        b.hear(3_000);
        w.open(null);
        eq(null, w.keeper.job());
        w.run();
        eq(3_000L, b.saved());
        eq(3_000L, b.copied());

        // A book that is written is let go
        w.keeper.discard(a.file);
        eq(false, a.discarded);
    }

    /** The model was at work on it when the reader chose another book. */
    private static void pieceAfterTheChange() throws IOException {
        World w = new World();
        Book a = opened(w), b = book();
        w.open(b);
        w.run();
        a.hear(5_000);
        w.keeper.publish(a);
        w.run();
        eq(5_000L, a.saved());
        eq(5_000L, a.copied());

        // The worker looks after it before it begins with the new one
        a.hear(7_000);
        w.time += 1_000;
        eq(true, w.keeper.owing());
        eq(true, w.keeper.leftBehind(b));
        eq(false, w.keeper.leftBehind(a));
        w.keeper.keep();
        eq(7_000L, a.saved());
        eq(false, w.keeper.owing());
        eq(false, w.keeper.leftBehind(b));
        w.run();
        eq(7_000L, a.copied());

        // The open book is only written: its folder is for later
        w.keeper.working(b);
        b.hear(2_000);
        w.keeper.keep();
        eq(2_000L, b.saved());
        eq(0, w.tasks.size());
    }

    private static void wordsDuringTheWriting() throws IOException {
        World w = new World();
        Book a = opened(w), b = book();
        a.hear(5_000);
        // One task at a time is enough, but not when it has begun
        w.keeper.publish(a);
        w.keeper.publish(a);
        eq(1, w.tasks.size());
        w.duringWrite = () -> {
            w.duringWrite = () -> {};
            eq(true, Thread.holdsLock(a));
            a.unsaved = true;
            w.keeper.publish(a);
        };
        w.forFolder = true;
        w.tasks.remove().run();
        eq(true, a.unsaved);
        eq(1, w.tasks.size());
        // It is still waited for, though another book is open and listened to
        w.keeper.working(b);
        w.open(b);
        w.keeper.discard(a.file);
        eq(true, a.discarded);
    }

    /** Before the writing: nothing is lost, and the job of the time before does not write over the new one. */
    private static void openedAgain() throws IOException {
        for (boolean closed : new boolean[]{true, false}) {
            World w = new World();
            Book a = opened(w), other = book();
            a.hear(5_000);
            if (closed) {
                w.open(other);
                w.keeper.working(other);   // only the list of those not written knows the book now
            }
            Listened<?> sound = empty();
            w.restore(a, sound);
            eq(5_000L, sound.covered());
            eq(5_000L, a.saved());
            eq(true, a.discarded);
            eq(false, other.discarded);
            eq(!closed, w.keeper.retired(a.sound));
            eq(false, w.keeper.retired(sound));
            eq(1, w.changes);

            Book again = a.again(sound);
            w.open(again);
            w.run();
            eq(1, w.writes);
            again.hear(6_000);
            w.keeper.save(again);
            a.hear(9_000);
            w.keeper.save(a);
            w.keeper.publish(a);
            w.run();
            eq(6_000L, a.saved());
            w.open(null);
            w.run();
            eq(6_000L, a.copied());
        }
    }

    private static void time() {
        World w = new World();
        eq(false, w.keeper.owing());
        eq(false, w.keeper.due());
        Book a = opened(w);
        eq(false, w.keeper.due());
        a.hear(1_000);
        w.keeper.save(a);
        w.time += 60_000;
        eq(false, w.keeper.minutePassed(a));
        w.time++;
        eq(true, w.keeper.minutePassed(a));
        a.hear(2_000);
        w.keeper.save(a);
        eq(false, w.keeper.minutePassed(a));
        // Nothing new: nothing to write
        eq(2, w.writes);
        w.keeper.save(a);
        eq(2, w.writes);
        w.time += 60_000;
        eq(false, w.keeper.due());
    }

    private static void fullDisk() throws IOException {
        World w = new World();
        Book a = opened(w), b = book();
        a.hear(5_000);
        w.full = true;
        w.keeper.save(a);
        eq(List.of("cannot keep the map: No space left on device"), w.errors);
        eq(-1L, a.saved());
        eq(true, w.keeper.owing());
        w.time += 999;
        eq(false, w.keeper.due());
        eq(false, w.keeper.leftBehind(b));   // the worker goes on listening meanwhile
        w.time++;
        eq(true, w.keeper.due());
        eq(true, w.keeper.leftBehind(b));
        w.full = false;
        w.keeper.keep();
        eq(5_000L, a.saved());
        eq(false, w.keeper.due());
        eq(1, w.errors.size());
    }

    /** The last words of a book are kept until there is room for them, and the next book is listened to meanwhile. */
    private static void fullDiskAtTheChange() throws IOException {
        for (boolean begun : new boolean[]{true, false}) {
            World w = new World();
            Book a = opened(w), b = book();
            a.hear(4_000);
            w.keeper.publish(a);
            w.run();
            a.hear(5_000);
            w.full = true;
            w.writes = 0;
            a.memory.lists = 0;
            w.open(b);
            if (begun) w.keeper.working(b);   // or the worker still has the old one as its last
            w.run();
            eq(1, w.writes);
            eq(w.time + 1_000, w.later.firstKey());
            w.pass(900, b);
            eq(1, w.writes);
            // Not more often for all that happens to the books
            w.keeper.publish(a);
            w.keeper.save(a);
            w.run();
            eq(1, w.writes);
            w.pass(100, b);
            eq(2, w.writes);
            w.pass(10_000, b);
            eq(12, w.writes);
            eq(1, w.later.size());
            eq(4_000L, a.saved());
            eq(0, a.memory.lists);   // a folder that does not answer would keep the words from being written

            w.full = false;
            w.pass(1_000, b);
            eq(13, w.writes);
            eq(5_000L, a.saved());
            eq(5_000L, a.copied());
            w.pass(10_000, b);
            eq(13, w.writes);
            eq(0, w.later.size());
            w.keeper.working(b);
            eq(false, w.keeper.jobs().contains(a));
        }
    }

    private static void retriesStop() throws IOException {
        // The reader has deleted the file meanwhile
        World w = new World();
        Book a = opened(w), b = book();
        a.hear(5_000);
        w.full = true;
        w.open(b);
        w.keeper.working(b);
        w.run();
        w.keeper.discard(a.file);
        eq(true, a.discarded);
        w.full = false;
        w.pass(10_000, b);
        eq(1, w.writes);
        eq(0, w.later.size());
        eq(-1L, a.saved());
        eq(false, w.keeper.jobs().contains(a));

        // The same before the first try for the folder
        Book c = book();
        w.open(c);
        w.keeper.working(c);
        w.run();
        c.hear(5_000);
        w.full = true;
        w.keeper.save(c);
        w.open(b);
        w.keeper.working(b);
        w.keeper.discard(c.file);
        w.run();
        w.full = false;
        eq(0, w.later.size());
        eq(false, w.keeper.jobs().contains(c));

        // Once written, the open book goes back to a writing a minute
        b.hear(1_000);
        w.full = true;
        w.keeper.publish(b);
        w.run();
        w.full = false;
        w.pass(1_000, b);
        eq(1_000L, b.saved());
        int writes = w.writes;
        b.hear(2_000);
        w.pass(10_000, b);
        eq(writes, w.writes);
        eq(0, w.later.size());
    }

    /** There is room again, and the time of the next try has not come yet. */
    private static void openedAgainBeforeTheRetry() throws IOException {
        World w = new World();
        Book a = opened(w), b = book();
        a.hear(5_000);
        w.full = true;
        w.open(b);
        w.keeper.working(b);
        w.run();
        w.full = false;
        Listened<?> sound = empty();
        w.restore(a, sound);
        eq(5_000L, sound.covered());
        w.pass(10_000, b);
        eq(2, w.writes);
    }

    /** The worker has written the words before the next try comes: the old job is still known, and writes nothing over the new one. */
    private static void savedBeforeTheRetry() throws IOException {
        World w = new World();
        Book a = opened(w), b = book();
        a.hear(5_000);
        w.full = true;
        w.open(b);
        w.run();
        w.full = false;
        w.time += 1_000;   // the main thread is late with the next try
        w.keeper.keep();
        w.keeper.working(b);
        w.run();
        eq(5_000L, a.saved());
        eq(true, w.keeper.jobs().contains(a));
        w.restore(a, empty());
        eq(true, a.discarded);
        w.pass(2_000, b);
        eq(false, w.keeper.jobs().contains(a));
    }

    /** The worker is writing when the folder is to be copied, and cannot finish: the words are written later. */
    private static void failsWhileTheFolderWaits() throws Exception {
        World w = new World();
        Book a = opened(w), b = book();
        a.hear(5_000);
        w.full = true;
        Thread folder = new Thread(() -> {
            for (Runnable task; (task = w.tasks.poll()) != null;) task.run();
        });
        w.duringWrite = () -> {
            w.duringWrite = () -> {};
            w.open(b);
            folder.start();
            while (folder.getState() != Thread.State.BLOCKED && folder.isAlive()) Thread.onSpinWait();
        };
        w.keeper.save(a);
        folder.join();
        w.keeper.working(b);
        w.full = false;
        w.pass(1_000, b);
        eq(5_000L, a.saved());
        eq(5_000L, a.copied());
    }

    /** Another book is opened before the worker writes what it has learned about this one. */
    private static void closedMeanwhile() throws IOException {
        for (boolean full : new boolean[]{true, false}) {
            World w = new World();
            Book a = opened(w), b = book();
            w.open(b);
            w.run();
            a.hear(5_000);
            w.full = full;
            w.keeper.keep(a);
            w.keeper.working(b);
            w.full = false;
            w.pass(1_500, b);
            eq(5_000L, a.saved());
            eq(5_000L, a.copied());
        }
    }

    /** A book is read again or deleted at the very moment another one is opened: the closed one must be found. */
    private static void listedDuringTheChange() throws Exception {
        World w = new World();
        Book a = book(), b = book();
        w.open(a);
        w.run();   // the worker has not come to this one yet
        List<Book> found = new ArrayList<>();
        Thread reader = new Thread(() -> found.addAll(w.keeper.jobs()));
        w.keeper.open(b, () -> {
            reader.start();
            while (reader.getState() != Thread.State.BLOCKED && reader.isAlive()) Thread.onSpinWait();
        });
        reader.join();
        eq(true, found.contains(a));
    }

    /** DATA-02: the words are forgotten, and what the model still has on its way does not bring them back. */
    private static void deletedFromFolder() throws IOException {
        World w = new World();
        boolean[] check = {false};
        Book[] job = {null};
        Book plain = book();
        // The file is looked at once more before it goes: a writing now would bring it back
        FolderCopy folder = new FolderCopy(plain.memory, plain.file, plain.noBackup, () -> {
            if (check[0]) eq(true, job[0].discarded);
            return empty();
        });
        Book a = job[0] = new Book(plain.key, plain.sound, plain.file, plain.noBackup, folder, plain.memory);
        w.open(a);
        w.keeper.working(a);
        a.hear(5_000);
        w.keeper.publish(a);
        w.run();
        eq(5_000L, a.copied());
        a.memory.documents.clear();
        a.hear(6_000);
        eq(0, w.changes);
        w.keeper.publish(a);
        check[0] = true;
        w.run();
        check[0] = false;
        eq(true, a.discarded);
        eq(true, w.keeper.retired(a.sound));
        eq(-1L, a.saved());
        eq(1, w.changes);

        a.hear(7_000);
        w.time += 60_001;
        eq(false, w.keeper.owing());
        eq(false, w.keeper.due());
        w.keeper.save(a);
        w.keeper.publish(a);
        w.open(null);
        eq(0, w.tasks.size());
        eq(-1L, a.saved());
        eq(-1L, a.copied());
    }

    /** The reader takes the added text away: the words heard in the last minute are in the map that is put by. */
    private static void textTakenAway() throws IOException {
        for (boolean first : new boolean[]{false, true}) {   // the writing of the closed book comes first, or finds nothing to do
            World w = new World();
            Book a = opened(w);
            w.keeper.working(a);
            a.hear(5_000);
            w.keeper.publish(a);
            w.run();
            a.hear(9_000);
            w.open(null);
            if (first) w.run();
            FolderCopy none = new FolderCopy(a.memory, a.file, a.noBackup, () -> new LiveMap(new BookWords(List.of()), "Book", NAMES, SIZES));
            w.forFolder = true;
            w.keeper.leave(none);
            w.forFolder = false;
            w.run();
            eq(9_000L, covered(Files.readAllBytes(new File(a.file.getPath() + ".old").toPath())));
            eq(-1L, a.saved());
            eq(-1L, a.copied());
        }
    }

    private enum State { OPEN, LISTENED_TO, WAITING }

    private static void discarded() throws IOException {
        for (State state : State.values()) {
            World w = new World();
            Book a = opened(w), other = book();
            if (state == State.OPEN) w.keeper.working(other);
            else w.open(other);
            if (state == State.LISTENED_TO) w.run();
            if (state == State.WAITING) w.keeper.working(other);
            a.hear(5_000);
            other.hear(3_000);
            w.keeper.discard(a.file);
            eq(true, a.discarded);
            eq(false, other.discarded);
            w.keeper.save(a);
            w.keeper.publish(a);
            w.keeper.publish(other);
            w.run();
            eq(-1L, a.saved());
            eq(0, a.memory.documents.size());
            eq(3_000L, other.saved());
            eq(3_000L, other.copied());
        }
    }

    /** A folder that gives an error has not lost the file. */
    private static void folderNotRead() throws IOException {
        World w = new World();
        Book a = opened(w);
        a.hear(5_000);
        w.keeper.publish(a);
        w.run();
        a.memory.noList = true;
        a.hear(6_000);
        w.keeper.publish(a);
        w.run();
        eq(List.of("cannot keep the folder copy: list"), w.errors);
        eq(false, a.discarded);
        eq(6_000L, a.saved());
        eq(5_000L, a.copied());
        a.memory.noList = false;
        w.keeper.publish(a);
        w.run();
        eq(6_000L, a.copied());
        eq(0, w.changes);
    }

    private static void noFolder() throws IOException {
        World w = new World();
        Book b = book(), a = new Book(b.key, b.sound, b.file, b.noBackup, null, b.memory);
        w.open(a);
        a.hear(5_000);
        w.open(null);
        w.run();
        eq(5_000L, a.saved());
        eq(List.of(), w.errors);
    }
}
