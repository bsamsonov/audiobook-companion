package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.HeardText;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The listening place kept in the folder of the book, for another phone or a new installation: one place, of the one who listened last.
 *
 * <p>A phone remembers the file as it met it last. If it is another one now, its place is taken. If not, the place of the phone holds:
 * the file is not written every second. Clocks of phones are not to be trusted and are never compared.
 *
 * <p>The file is also the reader's way to have the place forgotten: a phone that has met it in this folder and finds it deleted
 * starts the book anew, unless the book was listened to here after that.
 */
public final class FolderPlace {
    static final String NAME = "readalong.place.tsv";
    private static final String MIME = "application/octet-stream", HEAD = "#place\t1\n", END = "#end\n";
    /** The player comes back to a place with an error of some milliseconds. */
    public static final long SAME_MS = 1000;
    /** A step back this short is not listening: a word card takes the voice back to the start of its sentence. */
    private static final long BACK_MS = 60_000;

    /**
     * seen: the number of the phone that has written it, with the time: another writing is known by it. Versions before 0.5.0 listed there
     * how many times each phone had written, and still read it so. time: when it was written.
     */
    public record Copy(Map<String, Long> seen, long time, int file, int count, long ms, String name) {
        public static Copy of(String phone, long now, SavedPlaces.Place place, List<String> names) {
            return new Copy(Map.of(phone, now), now, place.file(), names.size(), place.ms(), names.get(place.file()));
        }

        private boolean by(String phone) { return phone != null && seen.keySet().equals(Set.of(phone)); }

        /** The place among these files; null if they are others, or not all of them have arrived yet. */
        public SavedPlaces.Place in(List<String> names) {
            if (!names.contains(name) && (count != names.size() || file >= count)) return null;
            return SavedPlaces.resolve(file, ms, name, count, names);
        }

        byte[] bytes() {
            return (HEAD + text(seen) + "\t" + time + "\t" + file + "\t" + count + "\t" + ms + "\t" + HeardText.escape(name) + "\n" + END)
                    .getBytes(StandardCharsets.UTF_8);
        }
    }

    /** {@link Local#met}: the file was not met in this folder yet. */
    public static final String NOT_MET = "";

    /** The file as this phone met it last, its place named and numbered as here. */
    public record Shared(Map<String, Long> seen, int file, int count, String name, long ms) {}

    /**
     * What the phone knows: its place (null while its file is missing) and the last file of it (null if there was none, or it was deleted).
     * met: the number of the installation that has met the file in this folder, or {@link #NOT_MET}; null if a version before 0.4.1 has left nothing about it.
     */
    public record Local(boolean saved, SavedPlaces.Place place, Shared shared, String met) {
        /** Whether there is a place worth writing: a book only opened, or forgotten and not listened to since, must not hide the one of another phone. */
        private boolean here() { return saved && (shared != null || place.file() > 0 || place.ms() >= SAME_MS); }

        /** Whether the book was listened to here since the file was met. */
        private boolean moved(boolean heard, List<String> names) {
            // The file of the audio may have been renamed since
            boolean inIt = names.contains(shared.name) ? names.get(place.file()).equals(shared.name)
                    : shared.count == names.size() && place.file() == shared.file;
            long on = place.ms() - shared.ms;
            return !inIt || on >= SAME_MS || on <= -(heard ? SAME_MS : BACK_MS);
        }
    }

    /** copy: null if there is none or it is damaged; foreign: written by something else or a newer version, not to be touched. */
    public record Found(String document, Copy copy, boolean foreign) {}

    /**
     * listed: the names of all the files; writable: only asked if there is no file of the place; shared: {@code BookPlaces.shared} from before the folder
     * was read, null if not noted.
     */
    public record Look(Found found, Set<String> listed, boolean writable, Map<String, Long> shared) {
        /** Whether the file was there for this phone and is deleted: all the audio is still there, so the folder was read as a whole. */
        private boolean deleted(Local local, String phone, List<String> names) {
            if (phone == null || local.shared == null || !listed.containsAll(names)) return false;
            // The files may still be on their way, and the names are only those that have arrived
            if (names.size() < local.shared.count) return false;
            // Before 0.4.1 nobody noted it, but the last shared place has a writing of this phone, and it can write here
            return local.met == null ? writable && local.shared.seen.containsKey(phone) : local.met.equals(phone);
        }
    }

    public enum Choice { NOTHING, WRITE, TAKE, FORGET }

    private FolderPlace() {}

    /** {@code phone}: the number of this installation, null if it cannot be read; {@code heard}: played here since the last writing. */
    public static Choice choose(Local local, Look look, String phone, boolean heard, List<String> names) {
        if (local.place == null) return Choice.NOTHING;
        boolean here = local.here();
        Map<String, Long> known = local.shared == null ? Map.of() : local.shared.seen;
        // The file was written or taken after the folder was read: what was found there tells nothing any more
        boolean late = look.shared != null && !look.shared.equals(known);
        if (look.found.document == null && here && !late && look.deleted(local, phone, names) && !local.moved(heard, names)) return Choice.FORGET;
        Copy copy = look.found.copy;
        if (late && copy != null) return Choice.NOTHING;
        if (copy == null) return here ? Choice.WRITE : Choice.NOTHING;
        SavedPlaces.Place there = copy.in(names);
        if (there != null && same(local.place, there)) return Choice.TAKE;
        // The end of the app may have come before this phone noted its own writing
        if (here && (copy.seen.equals(known) || copy.by(phone))) return Choice.WRITE;
        if (there == null) return Choice.NOTHING;
        return here && heard ? Choice.WRITE : Choice.TAKE;
    }

    public static String text(Map<String, Long> seen) {
        StringBuilder text = new StringBuilder();
        new TreeMap<>(seen).forEach((phone, count) -> text.append(text.length() == 0 ? "" : ",").append(phone).append(':').append(count));
        return text.toString();
    }

    public static Map<String, Long> seen(String text) {
        Map<String, Long> seen = new TreeMap<>();
        if (!text.isEmpty()) for (String phone : text.split(",", -1)) {
            if (!phone.matches("[0-9a-f]{16}:[0-9]{1,18}")) throw new IllegalArgumentException("Bad list of phones");
            seen.put(phone.substring(0, 16), Long.parseLong(phone.substring(17)));
        }
        return seen;
    }

    public static boolean same(SavedPlaces.Place a, SavedPlaces.Place b) {
        return a.file() == b.file() && Math.abs(a.ms() - b.ms()) < SAME_MS;
    }

    static Found parse(String document, byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (!text.startsWith(HEAD)) return new Found(document, null, text.indexOf('\n') >= 0);
        try {
            String[] f = text.substring(HEAD.length()).split("\t", -1);
            if (f.length == 6 && f[5].endsWith("\n" + END) && !f[0].isEmpty()) {
                String name = f[5].substring(0, f[5].length() - END.length() - 1);
                Copy copy = new Copy(seen(f[0]), Long.parseLong(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]),
                        Long.parseLong(f[4]), HeardText.unescape(name));
                if (name.indexOf('\n') < 0 && copy.file >= 0 && copy.file < copy.count && copy.ms >= 0) return new Found(document, copy, false);
            }
        } catch (IllegalArgumentException ignored) {}
        return new Found(document, null, false);
    }

    static Found read(FolderCopy.Folder folder) throws IOException { return look(folder, null).found; }

    /** {@code shared}: see {@link Look}. */
    public static Look look(FolderCopy.Folder folder, Map<String, Long> shared) throws IOException {
        return look(folder, folder.list(), shared);
    }

    /** files: the folder as it was listed just now. */
    public static Look look(FolderCopy.Folder folder, List<FolderCopy.Document> files, Map<String, Long> shared) throws IOException {
        String document = document(files);
        Set<String> listed = new HashSet<>();
        for (FolderCopy.Document d : files) listed.add(d.name());
        return document == null ? new Look(new Found(null, null, false), listed, folder.writable(), shared)
                : new Look(parse(document, folder.read(document)), listed, false, shared);
    }

    private static String document(List<FolderCopy.Document> files) {
        for (FolderCopy.Document d : files) if (d.name().equals(NAME)) return d.id();
        return null;
    }

    /** In place: it is short, an unfinished one is not taken for a place, and the phone still has its own. */
    public static void write(FolderCopy.Folder folder, Found found, Copy copy) throws IOException {
        String document = found.document;
        if (document == null) {
            document = folder.create(NAME, MIME);
            if (!document.equals(document(folder.list()))) {
                folder.delete(document);
                throw new IOException("Unexpected name of the place");
            }
        }
        folder.write(document, copy.bytes());
        if (!Arrays.equals(copy.bytes(), folder.read(document))) throw new IOException("Incomplete place");
    }
}
