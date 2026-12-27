package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderInsides;

import android.content.SharedPreferences;

import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.FolderPlace;
import io.github.bsamsonov.listenreadfolder.Phone;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/**
 * When the place of the open book goes to its folder and when it is taken from there, with a voice, a clock and a folder made up here.
 * Needs android.jar for the interface of the preferences.
 */
final class PlaceKeeperAndroidTest {
    private static final List<String> NAMES = List.of("01.mp3", "02.mp3", "03.mp3");
    private static final long MINUTE = 60_000;

    private static final class Folder implements FolderCopy.Folder {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        boolean silent, readOnly;

        Folder() { for (String name : NAMES) files.put(name, new byte[1]); }

        @Override public List<FolderCopy.Document> list() throws IOException {
            if (silent) throw new IOException("offline");
            List<FolderCopy.Document> all = new ArrayList<>();
            for (String name : files.keySet()) all.add(FolderInsides.document(name, name));
            return all;
        }
        @Override public byte[] read(String id) { return files.get(id); }
        @Override public String create(String name, String mime) throws IOException {
            if (readOnly) throw new IOException("read only");
            files.put(name, new byte[0]);
            return name;
        }
        @Override public void write(String id, byte[] bytes) throws IOException {
            if (readOnly) throw new IOException("read only");
            files.put(id, bytes);
        }
        @Override public String rename(String id, String name) { throw new AssertionError(); }
        @Override public void delete(String id) { files.remove(id); }
        @Override public boolean writable() { return !readOnly; }

        /** "file:ms" in the folder, "none" without the file. */
        String place() throws IOException {
            FolderPlace.Copy copy = FolderInsides.read(this).copy();
            return copy == null ? "none" : copy.file() + ":" + copy.ms();
        }

        /** Another phone that has seen everything written here so far goes on listening. */
        void elsewhere(int file, long ms) throws IOException {
            FolderPlace.Found found = FolderInsides.read(this);
            Map<String, Long> seen = new HashMap<>(found.copy() == null ? Map.of() : found.copy().seen());
            seen.merge("00000000000000ff", 1L, Long::sum);
            FolderPlace.write(this, found, new FolderPlace.Copy(seen, 1, file, NAMES.size(), ms, NAMES.get(file)));
        }
    }

    /** The phone: the voice, the screen and the clock. */
    private static final class World implements PlaceKeeper.Voice, PlaceKeeper.Screen, PlaceKeeper.Outside {
        private record Later(Runnable task, long at) {}
        private record Task(String key, Runnable run) {}

        final Map<String, Object> saved = new HashMap<>();
        final SharedPreferences prefs = prefs(saved);
        final Queue<Task> tasks = new ArrayDeque<>();
        final List<Later> later = new ArrayList<>();
        final List<String> said = new ArrayList<>(), errors = new ArrayList<>();
        final Folder folder = new Folder(), other = new Folder();
        final PlaceKeeper keeper;
        long time;
        Listener listener;
        String key;
        int file, jumps;
        long ms;
        boolean playing, card;

        World() throws IOException {
            File dir = Files.createTempDirectory("place-keeper").toFile();
            dir.deleteOnExit();
            new File(dir, "phone").deleteOnExit();
            keeper = new PlaceKeeper(this, prefs, FolderInsides.phone(dir), this);
        }

        // The voice
        @Override public void addListener(Listener l) { listener = l; }
        @Override public String key() { return key; }
        @Override public int file() { return file; }
        @Override public long ms() { return ms; }
        @Override public boolean playing() { return playing; }
        @Override public boolean wanted() { return playing; }
        @Override public int jumps() { return jumps; }
        @Override public void moveTo(int file, long ms) {
            this.file = file;
            this.ms = ms;
            jumps++;
            said.add("moved " + file + ":" + ms);
        }
        @Override public void save() {
            if (key == null) throw new AssertionError("no book in the player");
            BookPlaces.save(prefs, key, file, ms, NAMES);
        }

        // The screen
        @Override public boolean ready() { return !card; }
        @Override public void taken(BookPlaces.Place place) { said.add("taken " + place.file() + ":" + place.ms()); }
        @Override public void forgotten() { said.add("forgotten"); }
        @Override public void listed(List<FolderCopy.Document> files, long asked) { lists++; }
        int lists;

        // The clock and the worker
        @Override public void queue(String key, Runnable task) { tasks.add(new Task(key, task)); }
        @Override public void later(Runnable task, long ms) { later.add(new Later(task, time + ms)); }
        @Override public void cancel(Runnable task) { later.removeIf(l -> l.task == task); }
        @Override public void note(String what) {}
        @Override public void failed(String what, Exception e) { errors.add(what); }

        /** The books whose tasks wait for the worker. */
        List<String> waiting() { return tasks.stream().map(Task::key).toList(); }

        /** The worker finishes, but the main thread has not come to what it hands over. */
        World read() {
            while (!tasks.isEmpty()) tasks.remove().run.run();
            return this;
        }

        /** The worker finishes, and what it hands over is done. */
        World work() { return pass(0); }

        World pass(long ms) {
            for (long until = time + ms; ; ) {
                read();
                Later next = null;
                for (Later l : later) if (l.at <= until && (next == null || l.at < next.at)) next = l;
                if (next == null) {
                    time = until;
                    return this;
                }
                time = Math.max(time, next.at);
                later.remove(next);
                next.task.run();
            }
        }

        /** The book comes to the screen and to the voice at its saved place, as ReadAlongActivity does it. */
        World open(String key, Folder folder) throws IOException {
            keeper.open(key, NAMES, folder, FolderPlace.look(folder, BookPlaces.shared(prefs, key)));
            BookPlaces.Place place = BookPlaces.read(prefs, key, NAMES);
            playing = false;
            this.key = key;
            file = place.file();
            ms = place.ms();
            listener.changed();
            return this;
        }

        World screen() {
            keeper.show(this);
            return work();
        }

        World play() {
            playing = true;
            listener.changed();
            return this;
        }

        /** The reader moves the book that stands, without listening to it. */
        World jump(int file, long ms) {
            this.file = file;
            this.ms = ms;
            jumps++;
            listener.changed();
            return this;
        }

        World at(int file, long ms) {
            boolean next = file != this.file;
            this.file = file;
            this.ms = ms;
            if (next) listener.changed();
            return this;
        }

        World pause() {
            playing = false;
            listener.changed();
            return this;
        }

        String said() {
            String all = String.join(", ", said);
            said.clear();
            return all;
        }
    }

    public static void main(String[] args) throws IOException {
        writes();
        otherBook();
        takes();
        takesUnlessListenedHere();
        notWritten();
        waitsForTheCard();
        forgets();
        fails();
        System.out.println("PlaceKeeperAndroidTest: OK");
    }

    /** When the folder gets the place. */
    private static void writes() throws IOException {
        World w = new World();
        Folder folder = w.folder;
        w.open("book", folder).screen();
        eq("none", folder.place());

        // While it plays: every five minutes, and at the next file
        w.play().at(0, 4 * MINUTE).pass(4 * MINUTE);
        eq("none", folder.place());
        w.at(0, 5 * MINUTE).pass(MINUTE);
        eq("0:" + 5 * MINUTE, folder.place());
        w.at(0, 10 * MINUTE).pass(5 * MINUTE);
        eq("0:" + 10 * MINUTE, folder.place());
        w.at(1, 2000).work();
        eq("1:2000", folder.place());

        // A pause with the screen on may be for a word only
        w.at(1, 20_000).pause().pass(4000);
        eq("1:2000", folder.place());
        w.play().pass(4000);
        eq("1:2000", folder.place());
        w.at(1, 30_000).pause().pass(5000);
        eq("1:30000", folder.place());
        // Paused: nothing is written any more
        w.ms = 90_000;
        w.pass(20 * MINUTE);
        eq("1:30000", folder.place());
        eq(0, w.later.size());

        // The voice tells of something else than the next file: nothing to write
        w.play();
        w.listener.changed();
        eq(List.of(), w.waiting());
        w.pause().pass(5000);

        // The screen goes away: at once; and so at a pause without a screen
        w.ms = 30_000;
        w.play().at(1, 50_000);
        w.keeper.hide(w);
        w.work();
        eq("1:50000", folder.place());
        w.at(1, 70_000).pause().work();
        eq("1:70000", folder.place());
        eq("", w.said());

        // A pause, and the screen goes away before its five seconds are over: written once
        w.screen().play().at(1, 80_000).pause();
        w.keeper.hide(w);
        eq(List.of("book"), w.waiting());
        w.work();
        eq("1:80000", folder.place());
        eq(0, w.later.size());

        // Moved while it stands, and not saved yet: found when the folder is looked at
        w.screen().jump(1, 95_000);
        w.keeper.check();
        w.work();
        eq("1:95000", folder.place());
        eq("", w.said());

        // The player has lost the book: its clock stops, and the player has nothing to save
        w.play();
        w.key = null;
        w.listener.changed();
        eq(0, w.later.size());
        w.keeper.hide(w);
        w.work();
        eq("1:95000", folder.place());
        w.key = "book";
        w.pause();

        // The next screen came before this one went away: the keeper stays with it
        w.screen();
        int lists = w.lists;
        PlaceKeeper.Screen gone = new World();
        w.keeper.hide(gone);
        w.keeper.check();
        w.work();
        eq(lists + 1, w.lists);
    }

    /** The place of the book that goes away is written, and its clock stops. */
    private static void otherBook() throws IOException {
        for (boolean aloud : new boolean[]{false, true}) {
            World w = new World();
            BookPlaces.save(w.prefs, "other", 1, 20_000, NAMES);
            w.open("book", w.folder).screen().play().at(1, 2000).work();
            w.ms = 40_000;
            leave(w, aloud);
            eq(List.of("book"), w.waiting());
            w.work();
            eq("1:40000", w.folder.place());
            eq(0, w.later.size());
            // The voice still tells of it
            w.at(2, 50_000);
            eq(0, w.later.size());
            w.pause().pass(20 * MINUTE);
            eq("1:40000", w.folder.place());
            eq("none", w.other.place());

            // Its pause is not one of the next book
            w = new World();
            w.open("book", w.folder).screen().play().at(1, 40_000).pause();
            leave(w, aloud);
            w.work();
            eq(0, w.later.size());

            // The voice goes from one to the other without a stop between them
            w = new World();
            w.open("book", w.folder).screen().play().at(1, 40_000);
            leave(w, aloud);
            if (aloud) w.keeper.open("other", NAMES, w.other, null);
            w.key = "other";
            w.at(0, 1000).at(0, 6 * MINUTE).pass(5 * MINUTE);
            eq("0:" + 6 * MINUTE, w.other.place());

            // What was heard of it does not count for the next one: that was listened to elsewhere, and the place is taken
            w = new World();
            BookPlaces.save(w.prefs, "other", 1, 20_000, NAMES);
            w.other.elsewhere(2, 5000);
            w.open("book", w.folder).screen().play().at(1, 40_000);
            if (aloud) w.keeper.leave();
            w.keeper.open("other", NAMES, w.other, FolderPlace.look(w.other, BookPlaces.shared(w.prefs, "other")));
            eq(new BookPlaces.Place(2, 5000), BookPlaces.read(w.prefs, "other", NAMES));
            eq("taken 2:5000", w.said());   // and the voice, still with the first book, is not moved
        }
        // Nothing is open: nobody asks
        World w = new World();
        w.open("book", w.folder).screen();
        w.keeper.leave();
        w.work();
        w.keeper.check();
        eq(List.of(), w.waiting());
    }

    private static void leave(World w, boolean aloud) {
        if (aloud) w.keeper.leave();
        else w.keeper.open("other", NAMES, w.other, null);
    }

    /** The book was listened to on another phone. */
    private static void takes() throws IOException {
        // Before it opens: the voice starts there, nobody is told
        World w = new World();
        w.folder.elsewhere(1, 60_000);
        w.open("book", w.folder);
        eq("1:60000", w.file + ":" + w.ms);
        eq("", w.said());

        // Between that and the screen
        w.folder.elsewhere(1, 90_000);
        w.screen();
        eq("moved 1:90000, taken 1:90000", w.said());

        // While it is open here
        w.folder.elsewhere(2, 5000);
        w.keeper.check();
        w.work();
        eq("moved 2:5000, taken 2:5000", w.said());
        eq(new BookPlaces.Place(2, 5000), BookPlaces.read(w.prefs, "book", NAMES));
        w.keeper.check();
        w.work();
        eq("", w.said());

        // Opened again while the voice has it: only as above, when the voice stands
        w.folder.elsewhere(1, 8000);
        w.keeper.open("book", NAMES, w.folder, FolderPlace.look(w.folder, BookPlaces.shared(w.prefs, "book")));
        eq("", w.said());
        eq(new BookPlaces.Place(2, 5000), BookPlaces.read(w.prefs, "book", NAMES));
        w.keeper.check();
        int lists = w.lists;
        // What was asked for before is of the earlier opening
        w.keeper.open("book", NAMES, w.folder, null);
        w.work();
        eq("", w.said());
        eq(lists, w.lists);
        w.keeper.check();
        w.work();
        eq("moved 1:8000, taken 1:8000", w.said());

        // Not from under a playing voice, nor after a jump of the reader
        w.folder.elsewhere(0, 7000);
        w.play();
        w.keeper.check();
        w.work();
        eq("", w.said());
        w = new World();
        w.open("book", w.folder).screen();
        w.folder.elsewhere(2, 5000);
        w.keeper.check();
        w.jumps++;
        w.work();
        eq("", w.said());
        w.keeper.check();
        w.read().jumps++;   // the folder is read, but the answer has not come
        w.work();
        eq("", w.said());
        // Nor for a book that is not open any more
        w.keeper.check();
        lists = w.lists;
        w.key = "other";
        w.work();
        eq("", w.said());
        eq(lists, w.lists);
        // Without a screen nobody asks
        w = new World();
        w.open("book", w.folder);
        w.keeper.check();
        eq(0, w.tasks.size());

        // Played here since: the place of this phone is newer, and it is written
        w.screen().play().at(1, 30_000);
        w.folder.elsewhere(2, 5000);
        w.pause().pass(5000);
        eq("1:30000", w.folder.place());
        eq("", w.said());
    }

    /** The place of another phone is written over only after listening here, and a jump is not that. */
    private static void takesUnlessListenedHere() throws IOException {
        // Written since: what was heard before does not count any more
        World w = new World();
        w.open("book", w.folder).screen().play().at(1, 40_000).pause().pass(5000);
        eq("1:40000", w.folder.place());
        w.folder.elsewhere(2, 5000);
        w.keeper.check();
        w.work();
        eq("moved 2:5000, taken 2:5000", w.said());

        // Play and a pause at the same place, then a jump
        w.play().pause().pass(5000);
        w.jump(1, 9000);
        w.folder.elsewhere(0, 7000);
        w.keeper.check();
        w.work();
        eq("moved 0:7000, taken 0:7000", w.said());

        // The screen goes away: the place of the other phone stays in the folder for the next look
        w.jump(1, 9000);
        w.folder.elsewhere(2, 8000);
        w.keeper.hide(w);
        w.work();
        eq("2:8000", w.folder.place());
        w.screen();
        eq("moved 2:8000, taken 2:8000", w.said());

        // Listened to, but back at the beginning, which is no place to keep: once the other one is taken, that listening is over
        w = new World();
        w.open("book", w.folder).screen().play().at(0, 5000).pause().jump(0, 0);
        w.folder.elsewhere(2, 5000);
        w.keeper.check();
        w.work();
        eq("moved 2:5000, taken 2:5000", w.said());
        w.jump(1, 9000);
        w.folder.elsewhere(0, 7000);
        w.keeper.check();
        w.work();
        eq("moved 0:7000, taken 0:7000", w.said());

        // The beginning is taken too: a file that comes before it later does not become the place
        w = new World();
        w.folder.elsewhere(0, 0);
        w.open("book", w.folder);
        eq(new BookPlaces.Place(1, 0), BookPlaces.read(w.prefs, "book", List.of("00.mp3", "01.mp3", "02.mp3", "03.mp3")));
    }

    /** A folder that cannot be written to, and a file of a newer version. */
    private static void notWritten() throws IOException {
        World w = new World();
        w.folder.readOnly = true;
        w.open("book", w.folder).screen().play().at(1, 40_000).pause().pass(5000);
        eq("none", w.folder.place());
        eq(List.of(), w.errors);
        eq(new BookPlaces.Place(1, 40_000), BookPlaces.read(w.prefs, "book", NAMES));

        w = new World();
        byte[] newer = "#place\t2\nsomething\n".getBytes(StandardCharsets.UTF_8);
        w.folder.files.put(FolderInsides.PLACE_NAME, newer);
        w.open("book", w.folder).screen().play().at(1, 40_000).pause().pass(5000);
        eq(true, w.folder.files.get(FolderInsides.PLACE_NAME) == newer);
        int lists = w.lists;
        w.keeper.check();
        w.work();
        eq(true, w.folder.files.get(FolderInsides.PLACE_NAME) == newer);
        eq(lists + 1, w.lists);   // looked at once: there is nothing to write
        eq("", w.said());
    }

    /** A place found while a word card is open waits until it is closed. */
    private static void waitsForTheCard() throws IOException {
        World w = new World();
        w.open("book", w.folder).screen();
        int lists = w.lists;
        w.folder.elsewhere(2, 5000);
        w.card = true;
        w.keeper.check();
        w.work();
        eq("", w.said());
        eq(lists, w.lists);
        w.card = false;
        w.keeper.ready();
        eq("moved 2:5000, taken 2:5000", w.said());
        eq(lists + 1, w.lists);
        w.keeper.ready();
        eq("", w.said());
        eq(lists + 1, w.lists);
        // The folder is asked again, and the card is closed before it answers: the earlier answer is old
        w.folder.elsewhere(1, 5000);
        w.card = true;
        w.keeper.check();
        w.work();
        w.folder.elsewhere(0, 9000);
        w.keeper.check();
        w.card = false;
        w.keeper.ready();
        eq("", w.said());
        w.work();
        eq("moved 0:9000, taken 0:9000", w.said());
        // A pause for a word: the place is written, the screen is left alone
        w.play().at(0, 20_000).pause();
        w.card = true;
        lists = w.lists;
        w.pass(5000);
        eq("0:20000", w.folder.place());
        eq(lists, w.lists);
        w.card = false;
        w.play().at(0, 30_000).pause().pass(5000);
        eq("0:30000", w.folder.place());
        eq(lists + 1, w.lists);
        // Another book came meanwhile
        w.folder.elsewhere(1, 5000);
        w.card = true;
        w.keeper.check();
        w.work();
        w.keeper.leave();
        w.card = false;
        w.keeper.ready();
        eq("", w.said());
    }

    /** The reader has deleted the file of the place. */
    private static void forgets() throws IOException {
        World w = new World();
        w.open("book", w.folder).screen().play().at(1, 40_000).pause().pass(5000);
        eq("1:40000", w.folder.place());
        w.folder.delete(FolderInsides.PLACE_NAME);
        w.keeper.check();
        w.work();
        eq("moved 0:0, forgotten", w.said());
        eq(new BookPlaces.Place(0, 0), BookPlaces.read(w.prefs, "book", NAMES));

        // The same for a place that was taken from another phone
        w = new World();
        w.folder.elsewhere(1, 60_000);
        w.open("book", w.folder).screen();
        w.folder.delete(FolderInsides.PLACE_NAME);
        w.keeper.check();
        w.work();
        eq("moved 0:0, forgotten", w.said());

        // While another book was open: the voice, still with that one, is not moved
        w = new World();
        w.open("book", w.folder).screen().play().at(1, 40_000).pause().pass(5000);
        w.open("other", w.other).work();
        w.folder.delete(FolderInsides.PLACE_NAME);
        w.open("book", w.folder);
        eq("forgotten", w.said());
        eq("0:0", w.file + ":" + w.ms);

        // At the beginning already: nothing to tell
        w = new World();
        w.open("book", w.folder).screen().play().at(1, 40_000).work().at(0, 0).pause().pass(5000);
        eq("0:0", w.folder.place());
        w.folder.delete(FolderInsides.PLACE_NAME);
        w.keeper.check();
        w.work();
        eq("", w.said());

        // What was heard before it was deleted is over: after a jump the place of another phone is taken
        w = new World();
        w.open("book", w.folder).screen().play().at(1, 40_000).pause().pass(5000);
        w.play().at(1, 50_000).pause().jump(1, 40_000);
        w.folder.delete(FolderInsides.PLACE_NAME);
        w.keeper.check();
        w.work();
        eq("moved 0:0, forgotten", w.said());
        w.jump(1, 9000);
        w.folder.elsewhere(2, 5000);
        w.keeper.check();
        w.work();
        eq("moved 2:5000, taken 2:5000", w.said());
    }

    /** The folder does not answer: the place stays on the phone and is written the next time. */
    private static void fails() throws IOException {
        World w = new World();
        w.open("book", w.folder).screen().play();
        w.folder.silent = true;
        w.at(1, 40_000).pause().pass(5000);
        w.keeper.check();
        w.work();
        eq(true, w.errors.contains("cannot keep the place in the folder"));
        eq(true, w.errors.contains("place in the folder"));
        eq(new BookPlaces.Place(1, 40_000), BookPlaces.read(w.prefs, "book", NAMES));
        w.folder.silent = false;
        eq("none", w.folder.place());
        w.keeper.hide(w);
        w.work();
        eq("1:40000", w.folder.place());
    }

    private static SharedPreferences prefs(Map<String, Object> values) {
        ClassLoader loader = PlaceKeeperAndroidTest.class.getClassLoader();
        Object[] editor = new Object[1];
        editor[0] = Proxy.newProxyInstance(loader, new Class<?>[]{SharedPreferences.Editor.class}, (p, m, x) -> {
            if (m.getName().startsWith("put")) values.put((String) x[0], x[1]);
            else if (m.getName().equals("remove")) values.remove(x[0]);
            else if (m.getName().equals("apply")) return null;
            else throw new AssertionError(m);
            return p;
        });
        return (SharedPreferences) Proxy.newProxyInstance(loader, new Class<?>[]{SharedPreferences.class}, (p, m, x) -> switch (m.getName()) {
            case "edit" -> editor[0];
            case "getAll" -> new HashMap<>(values);
            case "getInt", "getLong", "getString" -> values.getOrDefault(x[0], x[1]);
            default -> throw new AssertionError(m);
        });
    }
}
