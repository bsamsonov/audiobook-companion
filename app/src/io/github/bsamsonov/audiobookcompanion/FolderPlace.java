package io.github.bsamsonov.audiobookcompanion;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The listening place kept in the folder of the book, for another phone or a new installation.
 *
 * <p>Clocks of phones are not to be trusted. A place carries the number of writings of every phone its writer knew of instead
 * (a version vector). A place whose writer knew of the last one this phone shared with the folder follows it and is taken, unless
 * the book was listened to here after that. If neither place knows of the other one, only the reader can tell where to go on.
 *
 * <p>The file is also the reader's way to have the place forgotten: a phone that has met it in this folder and finds it deleted
 * starts the book anew, unless the book was listened to here after that.
 */
final class FolderPlace {
    static final String NAME = "readalong.place.tsv";
    private static final String MIME = "application/octet-stream", HEAD = "#place\t1\n", END = "#end\n";
    /** The player comes back to a place with an error of some milliseconds. */
    static final long SAME_MS = 1000;
    /** A step back this short is not listening. The longer one of a word card is told apart by its {@link Return}. */
    private static final long BACK_MS = 15_000;

    /** time: when it was written, only to be shown. */
    record Copy(Map<String, Long> seen, long time, int file, int count, long ms, String name) {
        /** The place among these files; null if they are others, or not all of them have arrived yet. */
        BookPlaces.Place in(List<String> names) {
            if (!names.contains(name) && (count != names.size() || file >= count)) return null;
            return BookPlaces.resolve(file, ms, name, count, names);
        }

        byte[] bytes() {
            return (HEAD + text(seen) + "\t" + time + "\t" + file + "\t" + count + "\t" + ms + "\t" + HeardText.escape(name) + "\n" + END)
                    .getBytes(StandardCharsets.UTF_8);
        }
    }

    /** {@link Local#met}: the file was not met in this folder yet; it was deleted and the place forgotten. */
    static final String NOT_MET = "", FORGOTTEN = "forgotten";

    /**
     * What the phone knows: its place (null while its file is missing), the writings it knows of and the last place it shared with the folder, with what its writer knew.
     * met: the number of the installation that has met the file of the place in this folder, or one of the words above; null if a version before 0.4.1 has left nothing about it.
     */
    record Local(boolean saved, BookPlaces.Place place, Map<String, Long> seen, Map<String, Long> sharedSeen,
                 int sharedFile, int sharedCount, String sharedName, long sharedMs, Return returned, String met) {
        Local(boolean saved, BookPlaces.Place place, Map<String, Long> seen, Map<String, Long> sharedSeen,
              int sharedFile, int sharedCount, String sharedName, long sharedMs, Return returned) {
            this(saved, place, seen, sharedSeen, sharedFile, sharedCount, sharedName, sharedMs, returned, null);
        }

        Local(boolean saved, BookPlaces.Place place, Map<String, Long> seen, Map<String, Long> sharedSeen,
              int sharedFile, int sharedCount, String sharedName, long sharedMs) {
            this(saved, place, seen, sharedSeen, sharedFile, sharedCount, sharedName, sharedMs, null);
        }

        /** Whether there is a place worth writing: a book only opened, or forgotten and not listened to since, must not hide the one of another phone. */
        private boolean here() {
            return saved && (!seen.isEmpty() && !FORGOTTEN.equals(met) || place.file() > 0 || place.ms() >= SAME_MS);
        }

        /** Whether the book was listened to here since the last place shared with the folder. */
        private boolean moved(List<String> names) {
            // Nothing was listened to since a card moved the voice: the place counts as the one the card was opened at
            boolean back = returned != null && returned.holds(place.file(), place.ms());
            long on = (back ? returned.from : place.ms()) - sharedMs;
            return here() && !(!seen.isEmpty() && inSharedFile(names) && on < SAME_MS && on > -BACK_MS);
        }

        /** Whether the place is in the file of the shared one, which may have been renamed since. */
        private boolean inSharedFile(List<String> names) {
            if (sharedName == null) return false;
            if (names.contains(sharedName)) return names.get(place.file()).equals(sharedName);
            return sharedCount == names.size() && place.file() == sharedFile;
        }
    }

    /** A word card closed without listening took the voice from {@code from} back to {@code to}, the start of its sentence. */
    record Return(int file, long from, long to) {
        /** Whether the voice is still where the card has put it. */
        boolean holds(int file, long ms) { return this.file == file && Math.abs(ms - to) < SAME_MS; }
    }

    /** copy: null if there is none or it is damaged; foreign: written by something else or a newer version, not to be touched. */
    record Found(String document, Copy copy, boolean foreign) {}

    /**
     * listed: the names of all the files; writable: only asked if there is no file of the place; shared: {@link Local#sharedSeen} from before the folder
     * was read, null if not noted.
     */
    record Look(Found found, Set<String> listed, boolean writable, Map<String, Long> shared) {
        Look(Found found, Set<String> listed, boolean writable) { this(found, listed, writable, null); }

        /** Whether the file was there for this phone and is deleted: all the audio is still there, so the folder was read as a whole. */
        boolean deleted(Local local, String phone, List<String> names) {
            if (phone == null || found.document != null || !listed.containsAll(names)) return false;
            // The files may still be on their way, and the names are only those that have arrived
            if (names.size() < local.sharedCount) return false;
            // The file was written after the folder was read
            if (shared != null && !shared.equals(local.sharedSeen)) return false;
            // Before 0.4.1 nobody noted it, but the last shared place has a writing of this phone, and it can write here
            return local.met == null ? writable && local.sharedSeen.containsKey(phone) : local.met.equals(phone);
        }
    }

    enum Choice { NOTHING, WRITE, TAKE, ASK, FORGET }

    private FolderPlace() {}

    /** {@code phone}: the number of this installation, null if it cannot be read. */
    static Choice choose(Local local, Look look, String phone, List<String> names) {
        if (local.place != null && look.deleted(local, phone, names) && local.here() && !local.moved(names)) return Choice.FORGET;
        return choose(local, look.found.copy, names);
    }

    /** The same if the file is there or was never met. */
    static Choice choose(Local local, Copy copy, List<String> names) {
        if (local.place == null) return Choice.NOTHING;
        boolean here = local.here(), moved = local.moved(names);
        if (copy == null) return here ? Choice.WRITE : Choice.NOTHING;
        // After the place was forgotten any file is taken: it was brought back or written elsewhere
        if (knows(local.seen, copy.seen) && (here || !FORGOTTEN.equals(local.met))) {
            // An earlier copy of the file came back, or one the reader has given up
            boolean older = here && !knows(copy.seen, local.sharedSeen);
            return moved || older ? Choice.WRITE : Choice.NOTHING;
        }
        BookPlaces.Place there = copy.in(names);
        if (there == null) return Choice.NOTHING;
        // The writer need not know of a place of this phone that the reader has already given up for the shared one
        boolean follows = !moved && knows(copy.seen, local.sharedSeen);
        return follows || !here || same(local.place, there) ? Choice.TAKE : Choice.ASK;
    }

    /** Whether the one with {@code seen} knows of all the writings in {@code other}. */
    private static boolean knows(Map<String, Long> seen, Map<String, Long> other) {
        for (var phone : other.entrySet()) if (seen.getOrDefault(phone.getKey(), 0L) < phone.getValue()) return false;
        return true;
    }

    static Map<String, Long> together(Map<String, Long> a, Map<String, Long> b) {
        Map<String, Long> all = new TreeMap<>(a);
        b.forEach((phone, count) -> all.merge(phone, count, Math::max));
        return all;
    }

    /** The next writing of this phone. */
    static Map<String, Long> next(Map<String, Long> seen, String phone) {
        Map<String, Long> next = new TreeMap<>(seen);
        next.merge(phone, 1L, Long::sum);
        return next;
    }

    static String text(Map<String, Long> seen) {
        StringBuilder text = new StringBuilder();
        new TreeMap<>(seen).forEach((phone, count) -> text.append(text.length() == 0 ? "" : ",").append(phone).append(':').append(count));
        return text.toString();
    }

    static Map<String, Long> seen(String text) {
        Map<String, Long> seen = new TreeMap<>();
        if (!text.isEmpty()) for (String phone : text.split(",", -1)) {
            if (!phone.matches("[0-9a-f]{16}:[0-9]{1,18}")) throw new IllegalArgumentException("Bad list of phones");
            seen.put(phone.substring(0, 16), Long.parseLong(phone.substring(17)));
        }
        return seen;
    }

    static boolean same(BookPlaces.Place a, BookPlaces.Place b) {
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

    static Found read(FolderCopy.Folder folder) throws IOException { return look(folder).found; }

    static Look look(FolderCopy.Folder folder) throws IOException { return look(folder, null); }

    /** {@code shared}: see {@link Look}. */
    static Look look(FolderCopy.Folder folder, Map<String, Long> shared) throws IOException {
        List<FolderCopy.Document> files = folder.list();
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
    static void write(FolderCopy.Folder folder, Found found, Copy copy) throws IOException {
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
