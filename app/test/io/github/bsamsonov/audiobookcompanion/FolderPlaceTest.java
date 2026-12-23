package io.github.bsamsonov.audiobookcompanion;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.audiobookcompanion.FolderPlace.Choice.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FolderPlaceTest {
    private static final List<String> NAMES = List.of("a.mp3", "b.mp3", "c.mp3");
    private static final String A = "00000000000000a1", B = "00000000000000b2";
    /** The place of this phone, and one written elsewhere after it. */
    private static final Map<String, Long> MINE = Map.of(A, 2L), OTHER = Map.of(A, 2L, B, 1L), APART = Map.of(A, 1L, B, 1L);

    private static FolderPlace.Copy copy(Map<String, Long> seen, int file, long ms) {
        return new FolderPlace.Copy(seen, 5, file, 3, ms, NAMES.get(file));
    }

    private static FolderPlace.Local local(int file, long ms, Map<String, Long> seen, String sharedName, long sharedMs) {
        return new FolderPlace.Local(true, new BookPlaces.Place(file, ms), seen, seen,
                sharedName == null ? 0 : NAMES.indexOf(sharedName), NAMES.size(), sharedName, sharedMs);
    }

    /** The second file of a book shared at {@code sharedMs}, with what a card has done to the place. */
    private static FolderPlace.Local returned(long ms, long sharedMs, FolderPlace.Return card) {
        return new FolderPlace.Local(true, new BookPlaces.Place(1, ms), MINE, MINE, 1, 3, "b.mp3", sharedMs, card);
    }

    private static FolderPlace.Copy parsed(String text) {
        return FolderPlace.parse("id", text.getBytes(StandardCharsets.UTF_8)).copy();
    }

    private static final class Folder implements FolderCopy.Folder {
        final Map<String, byte[]> files = new LinkedHashMap<>(Map.of("a.mp3", new byte[1]));
        boolean otherName, cut;

        @Override public List<FolderCopy.Document> list() {
            List<FolderCopy.Document> all = new ArrayList<>();
            for (String name : files.keySet()) all.add(new FolderCopy.Document(name, name));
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
            FolderPlace.write(folder, FolderPlace.read(folder), copy);
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    private static void choices() {
        FolderPlace.Local none = new FolderPlace.Local(false, new BookPlaces.Place(0, 0), Map.of(), Map.of(), 0, 0, null, 0);
        eq(NOTHING, FolderPlace.choose(none, null, NAMES));
        eq(TAKE, FolderPlace.choose(none, copy(OTHER, 1, 50_000), NAMES));
        // Only opened here, by this version or an earlier one
        eq(NOTHING, FolderPlace.choose(local(0, 0, Map.of(), null, 0), null, NAMES));
        eq(TAKE, FolderPlace.choose(local(0, 500, Map.of(), null, 0), copy(OTHER, 1, 50_000), NAMES));
        // The place of an earlier version
        eq(WRITE, FolderPlace.choose(local(1, 0, Map.of(), null, 0), null, NAMES));
        eq(ASK, FolderPlace.choose(local(1, 70_000, Map.of(), null, 0), copy(OTHER, 1, 50_000), NAMES));
        eq(TAKE, FolderPlace.choose(local(1, 50_300, Map.of(), null, 0), copy(OTHER, 1, 50_000), NAMES));

        FolderPlace.Local still = local(1, 50_300, MINE, "b.mp3", 50_000);
        eq(NOTHING, FolderPlace.choose(still, copy(MINE, 1, 50_000), NAMES));
        eq(TAKE, FolderPlace.choose(still, copy(OTHER, 2, 1), NAMES));
        eq(WRITE, FolderPlace.choose(still, null, NAMES));   // the file was deleted
        FolderPlace.Local moved = local(1, 60_000, MINE, "b.mp3", 50_000);
        eq(WRITE, FolderPlace.choose(moved, copy(MINE, 1, 50_000), NAMES));
        eq(ASK, FolderPlace.choose(moved, copy(OTHER, 2, 1), NAMES));
        // Written on both phones, neither has seen the other: also if this one has not gone on since
        eq(ASK, FolderPlace.choose(still, copy(APART, 2, 1), NAMES));
        eq(ASK, FolderPlace.choose(moved, copy(APART, 2, 1), NAMES));
        eq(TAKE, FolderPlace.choose(still, copy(APART, 1, 50_000), NAMES));
        // An earlier copy came back
        eq(WRITE, FolderPlace.choose(still, copy(Map.of(A, 1L), 1, 7), NAMES));
        eq(WRITE, FolderPlace.choose(moved, copy(Map.of(A, 1L), 1, 7), NAMES));
        // The reader kept the place of this phone, however near: it is written
        eq(WRITE, FolderPlace.choose(new FolderPlace.Local(true, new BookPlaces.Place(1, 45_000), FolderPlace.together(MINE, APART), Map.of(), 0, 0, null, 0),
                copy(APART, 1, 50_000), NAMES));
        // It follows both
        Map<String, Long> kept = FolderPlace.next(FolderPlace.together(MINE, APART), A);
        eq(Map.of(A, 3L, B, 1L), kept);
        eq(TAKE, FolderPlace.choose(local(2, 1, APART, "c.mp3", 1), copy(kept, 1, 50_000), NAMES));
        // The reader took a place that knew nothing of this phone: the next one from there follows it
        FolderPlace.Local taken = new FolderPlace.Local(true, new BookPlaces.Place(2, 1), FolderPlace.together(MINE, Map.of(B, 1L)), Map.of(B, 1L), 2, 3, "c.mp3", 1);
        eq(NOTHING, FolderPlace.choose(taken, copy(Map.of(B, 1L), 2, 1), NAMES));
        eq(TAKE, FolderPlace.choose(taken, copy(Map.of(B, 2L), 1, 7), NAMES));
        eq(WRITE, FolderPlace.choose(taken, copy(MINE, 1, 7), NAMES));   // the one given up came back
        eq(ASK, FolderPlace.choose(taken, copy(Map.of("00000000000000c3", 1L), 1, 7), NAMES));
        // Back to the start of the sentence after a word card: not listened to
        FolderPlace.Local back = local(1, 45_000, MINE, "b.mp3", 50_000);
        eq(NOTHING, FolderPlace.choose(back, copy(MINE, 1, 50_000), NAMES));
        eq(TAKE, FolderPlace.choose(back, copy(OTHER, 2, 1), NAMES));
        // A card may take the voice further back than that: the place is still where it was before the card
        FolderPlace.Return card = new FolderPlace.Return(1, 50_000, 5_000);
        FolderPlace.Local returned = returned(5_200, 50_000, card);
        eq(NOTHING, FolderPlace.choose(returned, copy(MINE, 1, 50_000), NAMES));
        eq(TAKE, FolderPlace.choose(returned, copy(OTHER, 2, 1), NAMES));
        // Listened to before the card was opened, and the folder has not heard of it yet
        eq(WRITE, FolderPlace.choose(returned(5_000, 30_000, card), copy(MINE, 1, 30_000), NAMES));
        eq(ASK, FolderPlace.choose(returned(5_000, 30_000, card), copy(OTHER, 2, 1), NAMES));
        // The same way back made by the listener, or one more step after the card: not to be lost
        eq(WRITE, FolderPlace.choose(returned(5_000, 50_000, null), copy(MINE, 1, 50_000), NAMES));
        eq(ASK, FolderPlace.choose(returned(5_000, 50_000, null), copy(OTHER, 2, 1), NAMES));
        eq(WRITE, FolderPlace.choose(returned(20_000, 50_000, card), copy(MINE, 1, 50_000), NAMES));
        eq(WRITE, FolderPlace.choose(returned(3_000, 50_000, card), copy(MINE, 1, 50_000), NAMES));
        // The same time in another file
        eq(WRITE, FolderPlace.choose(returned(5_000, 50_000, new FolderPlace.Return(2, 50_000, 5_000)), copy(MINE, 1, 50_000), NAMES));

        // Back to the beginning on purpose
        eq(WRITE, FolderPlace.choose(local(0, 0, MINE, "b.mp3", 50_000), copy(MINE, 1, 50_000), NAMES));
        // The same time in another file is another place
        eq(WRITE, FolderPlace.choose(local(2, 50_000, MINE, "b.mp3", 50_000), copy(MINE, 1, 50_000), NAMES));

        // The files were renamed after the phones had shared the place, and the other one went on
        FolderPlace.Local renamed = new FolderPlace.Local(true, new BookPlaces.Place(1, 50_300), MINE, MINE, 1, 3, "old.mp3", 50_000);
        eq(TAKE, FolderPlace.choose(renamed, copy(OTHER, 2, 1), NAMES));
        eq(NOTHING, FolderPlace.choose(renamed, new FolderPlace.Copy(MINE, 5, 1, 3, 50_000, "old.mp3"), NAMES));
        // Listened to here as well: in that file or in another one
        for (BookPlaces.Place on : List.of(new BookPlaces.Place(1, 60_000), new BookPlaces.Place(2, 50_000)))
            eq(ASK, FolderPlace.choose(new FolderPlace.Local(true, on, MINE, MINE, 1, 3, "old.mp3", 50_000), copy(OTHER, 2, 1), NAMES));
        // The number tells nothing if there are more files now, or if the file only has another number
        eq(ASK, FolderPlace.choose(new FolderPlace.Local(true, new BookPlaces.Place(1, 50_300), MINE, MINE, 1, 2, "old.mp3", 50_000), copy(OTHER, 2, 1), NAMES));
        eq(ASK, FolderPlace.choose(new FolderPlace.Local(true, new BookPlaces.Place(1, 50_300), MINE, MINE, 1, 3, "c.mp3", 50_000), copy(OTHER, 2, 1), NAMES));

        // The file of the place has not arrived: where the book is opened meanwhile is not a place
        FolderPlace.Local away = new FolderPlace.Local(true, null, MINE, MINE, 1, 3, "b.mp3", 50_000);
        for (FolderPlace.Copy c : new FolderPlace.Copy[]{null, copy(MINE, 1, 50_000), copy(OTHER, 2, 1), copy(APART, 2, 1)})
            eq(NOTHING, FolderPlace.choose(away, c, NAMES));
        eq(true, BookPlaces.missing("b.mp3", 3, List.of("a.mp3", "c.mp3")));
        eq(false, BookPlaces.missing("b.mp3", 3, NAMES));
        eq(false, BookPlaces.missing("old.mp3", 3, NAMES));   // renamed
        eq(false, BookPlaces.missing(null, 0, NAMES));   // of an earlier version

        // Renamed files, and a folder that has not arrived as a whole
        eq(new BookPlaces.Place(1, 7), new FolderPlace.Copy(OTHER, 5, 1, 3, 7, "old.mp3").in(NAMES));
        eq(new BookPlaces.Place(1, 7), new FolderPlace.Copy(OTHER, 5, 8, 9, 7, "b.mp3").in(NAMES));
        FolderPlace.Copy partial = new FolderPlace.Copy(OTHER, 5, 1, 9, 7, "missing.mp3");
        eq(null, partial.in(NAMES));
        eq(NOTHING, FolderPlace.choose(none, partial, NAMES));
        eq(NOTHING, FolderPlace.choose(moved, partial, NAMES));
    }

    private static void format() throws IOException {
        FolderPlace.Copy copy = new FolderPlace.Copy(MINE, 1_790_000_000_000L, 1, 3, 4_000_000, "tab\there\nand \\ там.mp3");
        eq(copy, FolderPlace.parse("id", copy.bytes()).copy());
        String text = new String(copy(MINE, 1, 50_000).bytes(), StandardCharsets.UTF_8);
        eq("#place\t1\n00000000000000a1:2\t5\t1\t3\t50000\tb.mp3\n#end\n", text);
        for (int length = 0; length < text.length(); length++) {
            FolderPlace.Found cut = FolderPlace.parse("id", text.substring(0, length).getBytes(StandardCharsets.UTF_8));
            eq(null, cut.copy());
            eq(false, cut.foreign());
        }
        eq(null, parsed(text.replace("\t50000", "\t-1")));
        eq(null, parsed(text.replace("\t1\t3\t", "\t3\t3\t")));
        eq(null, parsed(text + "more"));
        eq(true, FolderPlace.parse("id", "#place\t2\nnew\n".getBytes(StandardCharsets.UTF_8)).foreign());
        eq(true, FolderCopy.ownName(FolderPlace.NAME));
    }

    private static void folder() throws IOException {
        Folder folder = new Folder();
        eq(new FolderPlace.Found(null, null, false), FolderPlace.read(folder));
        eq(false, fails(folder, copy(MINE, 1, 1)));
        eq(false, fails(folder, copy(OTHER, 2, 2)));
        eq(copy(OTHER, 2, 2), FolderPlace.read(folder).copy());
        eq(2, folder.files.size());
        folder.cut = true;
        eq(true, fails(folder, copy(MINE, 1, 1)));
        folder.cut = false;
        eq(new FolderPlace.Found(FolderPlace.NAME, null, false), FolderPlace.read(folder));
        eq(false, fails(folder, copy(MINE, 1, 1)));
        Folder renames = new Folder();
        renames.otherName = true;
        eq(true, fails(renames, copy(MINE, 1, 1)));
        eq(1, renames.files.size());

        eq("00000000000000a1:2,00000000000000b2:1", FolderPlace.text(OTHER));
        eq(OTHER, FolderPlace.seen(FolderPlace.text(OTHER)));
        eq(Map.of(), FolderPlace.seen(""));
    }

    public static void main(String[] args) throws IOException {
        choices();
        format();
        folder();
        System.out.println("FolderPlaceTest: OK");
    }
}
