package io.github.bsamsonov.audiobookcompanion;

import android.content.SharedPreferences;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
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
        boolean silent;

        Folder() { for (String name : NAMES) files.put(name, new byte[1]); }

        @Override public List<FolderCopy.Document> list() throws IOException {
            if (silent) throw new IOException("offline");
            List<FolderCopy.Document> all = new ArrayList<>();
            for (String name : files.keySet()) all.add(new FolderCopy.Document(name, name));
            return all;
        }
        @Override public byte[] read(String id) { return files.get(id); }
        @Override public String create(String name, String mime) {
            files.put(name, new byte[0]);
            return name;
        }
        @Override public void write(String id, byte[] bytes) { files.put(id, bytes); }
        @Override public String rename(String id, String name) { throw new AssertionError(); }
        @Override public void delete(String id) { files.remove(id); }
        @Override public boolean writable() { return true; }

        /** "file:ms" in the folder, "none" without the file. */
        String place() throws IOException {
            FolderPlace.Copy copy = FolderPlace.read(this).copy();
            return copy == null ? "none" : copy.file() + ":" + copy.ms();
        }

        /** Another phone that has seen everything written here so far goes on listening. */
        void elsewhere(int file, long ms) throws IOException {
            FolderPlace.Found found = FolderPlace.read(this);
            Map<String, Long> seen = new HashMap<>(found.copy() == null ? Map.of() : found.copy().seen());
            seen.merge("00000000000000ff", 1L, Long::sum);
            FolderPlace.write(this, found, new FolderPlace.Copy(seen, 1, file, NAMES.size(), ms, NAMES.get(file)));
        }
    }

    /** The phone: the voice, the screen and the clock. */
    private static final class World implements PlaceKeeper.Voice, PlaceKeeper.Screen, PlaceKeeper.Outside {
        private record Later(Runnable task, long at) {}

        final Map<String, Object> saved = new HashMap<>();
        final SharedPreferences prefs = prefs(saved);
        final Queue<Runnable> tasks = new ArrayDeque<>();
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
            keeper = new PlaceKeeper(this, prefs, new Phone(dir), this);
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
            said.add("moved " + file + ":" + ms);
        }
        @Override public void save() { BookPlaces.save(prefs, key, file, ms, NAMES); }

        // The screen
        @Override public boolean ready() { return !card; }
        @Override public void taken(BookPlaces.Place place) { said.add("taken " + place.file() + ":" + place.ms()); }
        @Override public void forgotten() { said.add("forgotten"); }
        @Override public void listed(List<FolderCopy.Document> files, long asked) { lists++; }
        int lists;

        // The clock and the worker
        @Override public void queue(String key, Runnable task) { tasks.add(task); }
        @Override public void later(Runnable task, long ms) { later.add(new Later(task, time + ms)); }
        @Override public void cancel(Runnable task) { later.removeIf(l -> l.task == task); }
        @Override public void note(String what) {}
        @Override public void failed(String what, Exception e) { errors.add(what); }

        /** The worker finishes, and what it hands over is done. */
        World work() { return pass(0); }

        World pass(long ms) {
            for (long until = time + ms; ; ) {
                while (!tasks.isEmpty()) tasks.remove().run();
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

        // The screen goes away: at once; and so at a pause without a screen
        w.ms = 30_000;
        w.play().at(1, 50_000);
        w.keeper.hide(w);
        w.work();
        eq("1:50000", folder.place());
        w.at(1, 70_000).pause().work();
        eq("1:70000", folder.place());
        eq("", w.said());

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
            w.open("book", w.folder).screen().play().at(1, 40_000);
            if (aloud) {
                w.keeper.leave();
                w.work();
            } else {
                w.keeper.open("other", NAMES, w.other, null);
                w.work();
            }
            eq("1:40000", w.folder.place());
            eq(0, w.later.size());
            w.at(1, 50_000).pause().pass(20 * MINUTE);   // the voice still tells of it
            eq("1:40000", w.folder.place());
            eq("none", w.other.place());
        }
    }

    /** The book was listened to on another phone. */
    private static void takes() throws IOException {
        // Before it opens: the voice starts there, nobody is told
        World w = new World();
        w.folder.elsewhere(1, 60_000);
        w.open("book", w.folder);
        eq("1:60000", w.file + ":" + w.ms);
        eq("", w.said());

        // While it is open here
        w.screen();
        w.folder.elsewhere(2, 5000);
        w.keeper.check();
        w.work();
        eq("moved 2:5000, taken 2:5000", w.said());
        eq(new BookPlaces.Place(2, 5000), BookPlaces.read(w.prefs, "book", NAMES));
        w.keeper.check();
        w.work();
        eq("", w.said());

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
        // Nor for a book that is not open any more
        w.keeper.check();
        w.key = "other";
        w.work();
        eq("", w.said());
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
        w.folder.delete(FolderPlace.NAME);
        w.keeper.check();
        w.work();
        eq("moved 0:0, forgotten", w.said());
        eq(new BookPlaces.Place(0, 0), BookPlaces.read(w.prefs, "book", NAMES));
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
