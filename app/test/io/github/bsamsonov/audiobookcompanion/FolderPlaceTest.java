package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.FolderInsides;
import io.github.bsamsonov.listenreadfolder.FolderPlace;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.bsamsonov.listenreadfolder.FolderPlace.Choice.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FolderPlaceTest {
    private static final List<String> NAMES = List.of("a.mp3", "b.mp3", "c.mp3");
    private static final String A = "00000000000000a1", B = "00000000000000b2";
    /** Written by this phone, by another one, and by versions before 0.5.0, which counted the writings of every phone. */
    private static final Map<String, Long> MINE = Map.of(A, 2000L), OTHER = Map.of(B, 1000L), LATER = Map.of(B, 1500L), COUNTED = Map.of(A, 2L, B, 1L);

    private static FolderPlace.Copy copy(Map<String, Long> seen, int file, long ms) {
        return new FolderPlace.Copy(seen, 5, file, 3, ms, NAMES.get(file));
    }

    /** At this place; the file was {@code seen} last, at {@code sharedMs} of the second file. */
    private static FolderPlace.Local local(int file, long ms, Map<String, Long> seen, long sharedMs) {
        return new FolderPlace.Local(true, new BookPlaces.Place(file, ms), new FolderPlace.Shared(seen, 1, 3, "b.mp3", sharedMs), A);
    }

    /** At this place, without any file of it met. */
    private static FolderPlace.Local alone(int file, long ms) {
        return new FolderPlace.Local(true, new BookPlaces.Place(file, ms), null, null);
    }

    private static FolderPlace.Choice opened(FolderPlace.Local local, FolderPlace.Copy copy) {
        return FolderPlace.choose(local, look(copy, NAMES), A, false, NAMES);
    }

    /** Played here since the last writing. */
    private static FolderPlace.Choice heard(FolderPlace.Local local, FolderPlace.Copy copy) {
        return FolderPlace.choose(local, look(copy, NAMES), A, true, NAMES);
    }

    private static FolderPlace.Choice gone(FolderPlace.Local local, FolderPlace.Look look, String phone, List<String> names) {
        return FolderPlace.choose(local, look, phone, false, names);
    }

    private static FolderPlace.Copy parsed(String text) {
        return FolderInsides.parse("id", text.getBytes(StandardCharsets.UTF_8)).copy();
    }

    /** The folder with these files; copy: null if the place is not among them. */
    private static FolderPlace.Look look(FolderPlace.Copy copy, List<String> listed) {
        return new FolderPlace.Look(new FolderPlace.Found(copy == null ? null : "id", copy, false), Set.copyOf(listed), copy == null, null);
    }

    private static final class Folder implements FolderCopy.Folder {
        final Map<String, byte[]> files = new LinkedHashMap<>(Map.of("a.mp3", new byte[1]));
        boolean otherName, cut;

        @Override public List<FolderCopy.Document> list() {
            List<FolderCopy.Document> all = new ArrayList<>();
            for (String name : files.keySet()) all.add(FolderInsides.document(name, name));
            return all;
        }
        @Override public byte[] read(String id) { return files.get(id); }
        @Override public String create(String name, String mime) {
            if (otherName) name += ".bin";
            files.put(name, new byte[0]);
            return name;
        }
        @Override public void write(String id, byte[] bytes) {
            files.put(id, cut ? java.util.Arrays.copyOf(bytes, bytes.length - 3) : bytes);
        }
        @Override public String rename(String id, String name) { throw new AssertionError(); }
        @Override public void delete(String id) { files.remove(id); }
        @Override public boolean writable() { return true; }
    }

    private static boolean fails(Folder folder, FolderPlace.Copy copy) {
        try {
            FolderPlace.write(folder, FolderInsides.read(folder), copy);
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    private static void choices() {
        FolderPlace.Local none = new FolderPlace.Local(false, new BookPlaces.Place(0, 0), null, null);
        eq(NOTHING, opened(none, null));
        eq(TAKE, opened(none, copy(OTHER, 1, 50_000)));
        // Only opened here
        eq(NOTHING, opened(alone(0, 0), null));
        eq(TAKE, opened(alone(0, 500), copy(OTHER, 1, 50_000)));
        // Listened to here before the folder had a place: written; another phone has written since: its place is taken
        eq(WRITE, opened(alone(1, 0), null));
        eq(TAKE, opened(alone(1, 70_000), copy(OTHER, 1, 50_000)));

        // The file is as it was met: the place of the phone holds and is written, wherever it is
        for (Map<String, Long> seen : List.of(MINE, OTHER, COUNTED)) {
            eq(TAKE, opened(local(1, 50_300, seen, 50_000), copy(seen, 1, 50_000)));   // the same place: only noted
            for (BookPlaces.Place on : List.of(new BookPlaces.Place(1, 60_000), new BookPlaces.Place(1, 45_000),
                    new BookPlaces.Place(0, 0), new BookPlaces.Place(2, 50_000)))
                eq(WRITE, opened(local(on.file(), on.ms(), seen, 50_000), copy(seen, 1, 50_000)));
        }
        // It has changed: taken, also when the book was listened to here before that and the folder has not heard of it
        for (long ms : new long[]{50_300, 60_000, 45_000}) {
            eq(TAKE, opened(local(1, ms, MINE, 50_000), copy(OTHER, 2, 1)));
            eq(TAKE, opened(local(1, ms, OTHER, 50_000), copy(LATER, 2, 1)));
            eq(TAKE, opened(local(1, ms, LATER, 50_000), copy(OTHER, 2, 1)));   // the clock does not matter
            eq(TAKE, opened(local(1, ms, MINE, 50_000), copy(COUNTED, 2, 1)));
        }
        // Played here meanwhile: the last one who listened writes
        eq(WRITE, heard(local(1, 60_000, MINE, 50_000), copy(OTHER, 2, 1)));
        eq(WRITE, heard(alone(1, 60_000), copy(OTHER, 2, 1)));
        eq(TAKE, heard(local(2, 300, MINE, 50_000), copy(OTHER, 2, 1)));
        eq(TAKE, heard(alone(0, 300), copy(OTHER, 2, 1)));
        // Written by this phone, but the note of it was lost
        eq(WRITE, opened(local(1, 60_000, OTHER, 50_000), copy(MINE, 1, 55_000)));
        eq(WRITE, opened(local(1, 60_000, OTHER, 50_000), copy(Map.of(A, 3L), 1, 55_000)));
        // The number of the phone cannot be read: it is one of another phone
        eq(TAKE, FolderPlace.choose(local(1, 60_000, OTHER, 50_000), look(copy(MINE, 1, 55_000), NAMES), null, false, NAMES));

        // The files were renamed after the phones had shared the place
        FolderPlace.Local renamed = new FolderPlace.Local(true, new BookPlaces.Place(1, 50_300), new FolderPlace.Shared(MINE, 1, 3, "old.mp3", 50_000), A);
        eq(TAKE, opened(renamed, copy(OTHER, 2, 1)));
        eq(TAKE, opened(renamed, new FolderPlace.Copy(MINE, 5, 1, 3, 50_000, "old.mp3")));

        // The file of the place has not arrived: where the book is opened meanwhile is not a place
        FolderPlace.Local away = new FolderPlace.Local(true, null, new FolderPlace.Shared(MINE, 1, 3, "b.mp3", 50_000), A);
        for (FolderPlace.Copy c : new FolderPlace.Copy[]{null, copy(MINE, 1, 50_000), copy(OTHER, 2, 1)}) {
            eq(NOTHING, opened(away, c));
            eq(NOTHING, heard(away, c));
        }
        eq(true, BookPlaces.missing("b.mp3", 3, List.of("a.mp3", "c.mp3")));
        eq(false, BookPlaces.missing("b.mp3", 3, NAMES));
        eq(false, BookPlaces.missing("old.mp3", 3, NAMES));   // renamed
        eq(false, BookPlaces.missing(null, 0, NAMES));   // of an earlier version

        // Renamed files, and a folder that has not arrived as a whole
        eq(new BookPlaces.Place(1, 7), new FolderPlace.Copy(OTHER, 5, 1, 3, 7, "old.mp3").in(NAMES));
        eq(new BookPlaces.Place(1, 7), new FolderPlace.Copy(OTHER, 5, 8, 9, 7, "b.mp3").in(NAMES));
        FolderPlace.Copy partial = new FolderPlace.Copy(OTHER, 5, 1, 9, 7, "missing.mp3");
        eq(null, partial.in(NAMES));
        eq(NOTHING, opened(none, partial));
        eq(NOTHING, opened(local(1, 60_000, MINE, 50_000), partial));
        eq(NOTHING, heard(local(1, 60_000, MINE, 50_000), partial));
        // The file it is in was taken away since this phone wrote it, and the book was listened to in another one
        eq(WRITE, opened(local(1, 60_000, MINE, 50_000), new FolderPlace.Copy(MINE, 5, 1, 9, 7, "missing.mp3")));
    }

    /** The second file at {@code ms}, shared at 50 s. */
    private static FolderPlace.Local met(long ms, String met, Map<String, Long> seen) {
        return new FolderPlace.Local(true, new BookPlaces.Place(1, ms), new FolderPlace.Shared(seen, 1, 3, "b.mp3", 50_000), met);
    }

    private static void deleted() throws IOException {
        FolderPlace.Look none = look(null, NAMES);
        eq(FORGET, gone(met(50_300, A, MINE), none, A, NAMES));
        eq(FORGET, gone(met(50_300, A, OTHER), none, A, NAMES));
        eq(FORGET, gone(met(45_000, A, MINE), none, A, NAMES));   // back to the start of the sentence
        eq(FORGET, gone(new FolderPlace.Local(true, new BookPlaces.Place(1, 50_300), new FolderPlace.Shared(MINE, 1, 3, "old.mp3", 50_000), A), none, A, NAMES));
        eq(WRITE, heard(met(45_000, A, MINE), null));   // gone back and played from there
        eq(FORGET, heard(met(50_300, A, MINE), null));
        // Listened to since, or gone elsewhere: the place is newer than the deleted one
        eq(WRITE, gone(met(60_000, A, MINE), none, A, NAMES));
        eq(WRITE, gone(local(2, 50_000, MINE, 50_000), none, A, NAMES));
        eq(WRITE, gone(new FolderPlace.Local(true, new BookPlaces.Place(1, 500_000), new FolderPlace.Shared(MINE, 1, 3, "b.mp3", 600_000), A), none, A, NAMES));
        // Not there for another reason: the folder was not read as a whole, the settings came from the backup of another phone, the book has moved
        eq(WRITE, gone(met(50_000, A, MINE), look(null, List.of("a.mp3", "b.mp3")), A, NAMES));
        eq(WRITE, gone(met(50_000, B, MINE), none, A, NAMES));
        eq(WRITE, gone(met(50_000, FolderPlace.NOT_MET, MINE), none, A, NAMES));
        eq(WRITE, gone(met(50_000, A, MINE), none, null, NAMES));
        // Damaged, not deleted
        eq(WRITE, gone(met(50_000, A, MINE), new FolderPlace.Look(new FolderPlace.Found("id", null, false), Set.copyOf(NAMES), false, null), A, NAMES));
        // An earlier version left no note: a phone that can write here has written; one that cannot may never have had the file
        eq(FORGET, gone(met(50_000, null, COUNTED), none, A, NAMES));
        eq(WRITE, gone(met(50_000, null, COUNTED), new FolderPlace.Look(none.found(), none.listed(), false, null), A, NAMES));
        eq(WRITE, gone(met(50_000, null, MINE), none, B, NAMES));
        // The first writing was cut before the file: nothing was shared yet
        eq(WRITE, gone(alone(1, 50_000), none, A, NAMES));
        // The first writing here after the update was cut before the file: only the place of another phone was shared
        eq(WRITE, gone(met(50_000, null, OTHER), none, A, NAMES));
        // The file of the place has not arrived
        eq(NOTHING, gone(new FolderPlace.Local(true, null, new FolderPlace.Shared(MINE, 1, 3, "b.mp3", 50_000), A), none, A, NAMES));

        // Only a part of the audio has arrived, and the names are those of it
        eq(WRITE, gone(met(50_000, A, MINE), look(null, List.of("a.mp3", "b.mp3")), A, List.of("a.mp3", "b.mp3")));
        eq(WRITE, gone(met(50_000, null, COUNTED), look(null, List.of("a.mp3", "b.mp3")), A, List.of("a.mp3", "b.mp3")));
        // One more file was added
        List<String> more = List.of("0.mp3", "a.mp3", "b.mp3", "c.mp3");
        eq(FORGET, gone(local(2, 50_000, MINE, 50_000), look(null, more), A, more));
        // Read before the file was written: it is not deleted
        eq(WRITE, gone(met(50_000, A, MINE), new FolderPlace.Look(none.found(), none.listed(), true, Map.of()), A, NAMES));
        eq(FORGET, gone(met(50_000, A, MINE), new FolderPlace.Look(none.found(), none.listed(), true, MINE), A, NAMES));
        // Nor is the file from before that writing one of another phone
        eq(NOTHING, gone(met(60_000, A, MINE), new FolderPlace.Look(new FolderPlace.Found("id", copy(OTHER, 2, 1), false), Set.copyOf(NAMES), false, OTHER), A, NAMES));

        // Forgotten: the beginning is not written; any file that comes is taken, also the deleted one
        eq(NOTHING, opened(alone(0, 0), null));
        eq(TAKE, opened(alone(0, 0), copy(MINE, 1, 50_000)));
        eq(TAKE, opened(alone(0, 0), copy(OTHER, 1, 50_000)));
        // Listened to again
        eq(WRITE, heard(alone(0, 9000), null));
        eq(WRITE, heard(alone(0, 9000), copy(OTHER, 1, 50_000)));

        Folder folder = new Folder();
        eq(new FolderPlace.Look(new FolderPlace.Found(null, null, false), Set.of("a.mp3"), true, null), FolderPlace.look(folder, null));
    }

    private static void format() throws IOException {
        FolderPlace.Copy copy = new FolderPlace.Copy(MINE, 1_790_000_000_000L, 1, 3, 4_000_000, "tab\there\nand \\ там.mp3");
        eq(copy, FolderInsides.parse("id", FolderInsides.bytes(copy)).copy());
        String text = new String(FolderInsides.bytes(copy(MINE, 1, 50_000)), StandardCharsets.UTF_8);
        eq("#place\t1\n00000000000000a1:2000\t5\t1\t3\t50000\tb.mp3\n#end\n", text);
        for (int length = 0; length < text.length(); length++) {
            FolderPlace.Found cut = FolderInsides.parse("id", text.substring(0, length).getBytes(StandardCharsets.UTF_8));
            eq(null, cut.copy());
            eq(false, cut.foreign());
        }
        // What this phone writes: only its own number, with the time, as versions before 0.5.0 can read it
        eq("#place\t1\n00000000000000a1:77\t77\t1\t3\t50000\tb.mp3\n#end\n",
                new String(FolderInsides.bytes(FolderPlace.Copy.of(A, 77, new BookPlaces.Place(1, 50_000), NAMES)), StandardCharsets.UTF_8));
        eq(null, parsed(text.replace("\t50000", "\t-1")));
        eq(null, parsed(text.replace("\t1\t3\t", "\t3\t3\t")));
        eq(null, parsed(text + "more"));
        eq(true, FolderInsides.parse("id", "#place\t2\nnew\n".getBytes(StandardCharsets.UTF_8)).foreign());
        eq(true, FolderCopy.ownName(FolderInsides.PLACE_NAME));
    }

    private static void folder() throws IOException {
        Folder folder = new Folder();
        eq(new FolderPlace.Found(null, null, false), FolderInsides.read(folder));
        eq(false, fails(folder, copy(MINE, 1, 1)));
        eq(false, fails(folder, copy(OTHER, 2, 2)));
        eq(copy(OTHER, 2, 2), FolderInsides.read(folder).copy());
        eq(2, folder.files.size());
        folder.cut = true;
        eq(true, fails(folder, copy(MINE, 1, 1)));
        folder.cut = false;
        eq(new FolderPlace.Found(FolderInsides.PLACE_NAME, null, false), FolderInsides.read(folder));
        eq(false, fails(folder, copy(MINE, 1, 1)));
        Folder renames = new Folder();
        renames.otherName = true;
        eq(true, fails(renames, copy(MINE, 1, 1)));
        eq(1, renames.files.size());

        eq("00000000000000a1:2,00000000000000b2:1", FolderPlace.text(COUNTED));
        eq(COUNTED, FolderPlace.seen(FolderPlace.text(COUNTED)));
        eq(Map.of(), FolderPlace.seen(""));
    }

    public static void main(String[] args) throws IOException {
        choices();
        deleted();
        format();
        folder();
        System.out.println("FolderPlaceTest: OK");
    }
}
