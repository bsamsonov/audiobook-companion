package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static io.github.bsamsonov.listenreadfolder.FolderCopy.Result.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FolderCopyTest {
    private static final List<String> NAMES = List.of("a.mp3", "b.mp3");
    private static final long[] SIZES = {10, 20};
    private static final BookWords WORDS = new BookWords(List.of("one two three"));
    private static File root;
    private static int sequence;

    private record Data(String name, byte[] bytes) {}

    /** A provider that changes the ID on rename, with an error on either side of any call. */
    private static final class Memory implements FolderCopy.Folder {
        final Map<String, Data> documents = new LinkedHashMap<>();
        final List<String> calls = new ArrayList<>();
        int serial, failure, silentAt;
        final CountDownLatch reached = new CountDownLatch(1), answer = new CountDownLatch(1);
        boolean after, readOnly, badRename, badCreate, badWrite, noList, noRead, noRename, noDelete;

        private void before(String call) throws IOException {
            calls.add(call);
            if (calls.size() == silentAt) {
                reached.countDown();
                try { answer.await(); } catch (InterruptedException e) { throw new IOException(e); }
            }
            if (!after && calls.size() == failure) throw new IOException(call);
        }
        private void after() throws IOException {
            if (after && calls.size() == failure) throw new IOException(calls.get(calls.size() - 1));
        }
        String put(String name, byte[] bytes) {
            String id = "id" + ++serial;
            documents.put(id, new Data(name, bytes.clone()));
            return id;
        }
        String id(String name) {
            for (var item : documents.entrySet()) if (item.getValue().name.equals(name)) return item.getKey();
            return null;
        }
        byte[] bytes(String name) {
            Data d = documents.get(id(name));
            return d == null ? null : d.bytes;
        }
        @Override public List<FolderCopy.Document> list() throws IOException {
            before("list");
            if (noList) throw new IOException("list");
            List<FolderCopy.Document> result = new ArrayList<>();
            documents.forEach((id, d) -> result.add(new FolderCopy.Document(id, d.name)));
            after();
            return result;
        }
        @Override public byte[] read(String id) throws IOException {
            before("read");
            if (noRead || !documents.containsKey(id)) throw new IOException("read");
            byte[] bytes = documents.get(id).bytes.clone();
            after();
            return bytes;
        }
        @Override public String create(String name, String mime) throws IOException {
            before("create");
            eq("application/octet-stream", mime);
            if (readOnly) throw new IOException("create");
            String id = put(badCreate || id(name) != null ? name + " (1)" : name, new byte[0]);
            after();
            return id;
        }
        @Override public void write(String id, byte[] bytes) throws IOException {
            before("write");
            if (readOnly || !documents.containsKey(id)) throw new IOException("write");
            documents.put(id, new Data(documents.get(id).name, badWrite ? Arrays.copyOf(bytes, bytes.length - 1) : bytes.clone()));
            after();
        }
        @Override public String rename(String id, String name) throws IOException {
            before("rename");
            if (readOnly || noRename || !documents.containsKey(id)) throw new IOException("rename");
            String newId = put(badRename ? name + " (1)" : name, documents.remove(id).bytes);
            after();
            return newId;
        }
        @Override public void delete(String id) throws IOException {
            before("delete");
            if (readOnly || noDelete || documents.remove(id) == null) throw new IOException("delete");
            after();
        }
        @Override public boolean writable() throws IOException {
            before("writable");
            after();
            return !readOnly;
        }
    }

    private record Book(boolean heard, Memory folder, File file) {
        String name() { return heard ? "readalong.heard.tsv" : "readalong.map.tsv"; }
        String temp() { return name().replace(".tsv", ".tmp.tsv"); }
        File noBackup() { return new File(file.getParentFile(), "no-backup"); }
        File mark() { return FolderCopy.privateFile(noBackup(), file, ".mark"); }
        Supplier<Listened<?>> factory() { return () -> empty(heard, NAMES, SIZES, WORDS); }
        FolderCopy copy() { return new FolderCopy(folder, file, noBackup(), factory()); }
        Listened<?> restore() throws IOException {
            Listened<?> sound = factory().get();
            copy().restore(sound);
            return sound;
        }
        void internal(byte[] bytes) throws IOException { Files.write(file.toPath(), bytes); }
        void mark(String value) throws IOException {
            mark().getParentFile().mkdirs();
            Files.writeString(mark().toPath(), value);
        }
        String marked() throws IOException { return mark().exists() ? Files.readString(mark().toPath()) : ""; }
        void remote(byte[] bytes) { folder.put(name(), bytes); }
        void check(long amount) throws IOException { eq(amount, restore().covered()); }
        void checkLocal(byte[] bytes) throws IOException { eq(true, Arrays.equals(bytes, Files.readAllBytes(file.toPath()))); }
        void checkRemote(byte[] bytes) { eq(true, Arrays.equals(bytes, folder.bytes(name()))); }
        Book moved() { return new Book(heard, folder, new File(file.getParentFile(), "moved.tsv")); }
        Book phone() throws IOException { return book(heard, folder); }
    }

    private static Book book(boolean heard, Memory folder) throws IOException {
        File dir = new File(root, "phone" + sequence++);
        if (!dir.mkdir()) throw new IOException("mkdir");
        return new Book(heard, folder, new File(dir, "book.tsv"));
    }

    private static Book book(boolean heard) throws IOException { return book(heard, new Memory()); }

    private static Listened<?> empty(boolean heard, List<String> names, long[] sizes, BookWords words) {
        return heard ? new HeardText("Book", names, sizes) : new LiveMap(words, "Book", names, sizes);
    }

    private static byte[] bytes(Listened<?> sound) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        sound.write(out);
        return out.toByteArray();
    }

    private static void part(Listened<?> sound, int file, long from, long to, boolean end) {
        if (sound instanceof HeardText h) HeardInsides.add(h, HeardInsides.begin(h, file, from), List.of(new HeardText.Word("", "one", ".", from, from, from)), to, end);
        else if (sound instanceof LiveMap map) HeardInsides.hear(map, file, from, to, end);
    }

    private static byte[] progress(boolean heard, long amount) throws IOException {
        Listened<?> sound = empty(heard, NAMES, SIZES, WORDS);
        if (amount > 0) part(sound, 0, 0, amount, false);
        return bytes(sound);
    }

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("folder-copy").toFile();
        try {
            for (boolean heard : new boolean[]{true, false}) {
                covered(heard);
                restoreAndSave(heard);
                classes(heard);
                oldCopies(heard);
                recovery(heard);
                phones(heard);
                failures(heard, false, false);
                failures(heard, true, false);
                failures(heard, true, true);
                failuresWithExtraTemp(heard);
                badProvider(heard);
                silentFolder(heard);
            }
            for (String name : List.of("readalong.heard.tsv", "readalong.map.tsv", "readalong.heard.tmp.tsv", "readalong.map.tmp (1).tsv", "readalong.map.tsv (1)")) eq(true, FolderCopy.ownName(name));
            eq(false, FolderCopy.ownName("book.sync.tsv"));
            System.out.println("FolderCopyTest: OK");
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void covered(boolean heard) throws Exception {
        Listened<?> sound = empty(heard, NAMES, SIZES, WORDS);
        part(sound, 0, 100, 300, false);
        part(sound, 0, 200, 400, false);
        part(sound, 0, 500, 600, true);
        part(sound, 1, 0, 50, true);
        eq(450L, sound.covered());
        sound.setDuration(0, 800);
        sound.setDuration(1, 100);
        eq(700L, sound.covered());
        Listened<?> again = empty(heard, NAMES, SIZES, WORDS);
        eq(true, again.read(new ByteArrayInputStream(bytes(sound))));
        eq(700L, again.covered());
    }

    /** The folder of one book stops answering in the middle of a save, at each call in turn. */
    private static void silentFolder(boolean heard) throws Exception {
        byte[] small = progress(heard, 100), big = progress(heard, 200);
        for (int call = 1; ; call++) {
            Book a = book(heard);
            a.remote(small);
            a.mark("saved");
            a.internal(big);
            a.folder.silentAt = call;
            FutureTask<FolderCopy.Result> save = start(() -> a.copy().save());
            while (a.folder.reached.getCount() > 0 && !save.isDone()) Thread.sleep(1);
            if (a.folder.reached.getCount() > 0) {
                eq(true, call > 5);
                return;
            }
            // Another book, whose map is next to it inside the app, is read and saved
            Book b = new Book(heard, new Memory(), new File(a.file.getParentFile(), "other.tsv"));
            b.internal(small);
            eq(100L, start(() -> b.restore().covered()).get(10, TimeUnit.SECONDS));
            eq(SAVED, start(() -> b.copy().save()).get(10, TimeUnit.SECONDS));
            // The same book waits: between delete and rename its copy would pass for deleted
            FutureTask<Long> restore = start(() -> a.restore().covered());
            Thread.sleep(5);
            eq(false, restore.isDone());
            a.folder.answer.countDown();
            eq(SAVED, save.get(10, TimeUnit.SECONDS));
            eq(200L, restore.get(10, TimeUnit.SECONDS));
            a.checkLocal(big);
            a.checkRemote(big);
        }
    }

    private static <T> FutureTask<T> start(Callable<T> call) {
        FutureTask<T> task = new FutureTask<>(call);
        Thread t = new Thread(task);
        t.setDaemon(true);
        t.start();
        return task;
    }

    private static void restoreAndSave(boolean heard) throws Exception {
        byte[] small = progress(heard, 100), big = progress(heard, 200);
        Book b = book(heard);
        b.check(0);
        eq(NOTHING, b.copy().save());
        b.internal(progress(heard, 0));
        eq(NOTHING, b.copy().save());
        b.internal(small);
        b.check(100);
        eq("", b.marked());
        b.folder.readOnly = true;
        eq(NOTHING, b.copy().save());
        b.folder.readOnly = false;
        eq(SAVED, b.copy().save());
        b.checkRemote(small);
        eq("saved", b.marked());
        eq(NOTHING, b.copy().save());
        b.internal(big);
        b.check(200);
        eq(SAVED, b.copy().save());
        b.checkRemote(big);
        b.internal(small);
        b.check(200);
        b.checkLocal(big);
        // Equal coverage, different bytes: the internal copy wins.
        Listened<?> equal = b.factory().get();
        part(equal, 1, 0, 200, false);
        byte[] alternate = bytes(equal);
        b.internal(alternate);
        b.check(200);
        b.checkLocal(alternate);
        eq(NOTHING, b.copy().save());
        b.checkRemote(big);
        // Listing errors never become deletions, and no write follows a failed listing.
        b.folder.documents.clear();
        b.folder.noList = true;
        b.check(200);
        eq("saved", b.marked());
        expectFailure(b.copy());
        eq(0, b.folder.documents.size());
        b.folder.noList = false;
        eq(GONE, b.copy().save());
        b.check(0);
        eq(false, b.file.exists());
        eq("fresh", b.marked());
        b.internal(small);
        eq(SAVED, b.copy().save());
        Book blocked = book(heard);
        blocked.mark("saved");
        eq(true, blocked.file.mkdir());
        Files.write(new File(blocked.file, "child").toPath(), small);
        blocked.check(0);
        eq("fresh", blocked.marked());
    }

    private static void classes(boolean heard) throws Exception {
        byte[] small = progress(heard, 100), big = progress(heard, 200);
        List<byte[]> foreign = new ArrayList<>();
        foreign.add("other\n".getBytes(StandardCharsets.UTF_8));
        foreign.add(progress(!heard, 100));
        for (List<String> names : List.of(List.of("x.mp3", "b.mp3"), List.of("b.mp3", "a.mp3"), List.of("a.mp3"), List.of("a.mp3", "b.mp3", "c.mp3"))) {
            long[] sizes = Arrays.copyOf(SIZES, names.size());
            Listened<?> other = empty(heard, names, sizes, WORDS);
            part(other, 0, 0, 100, false);
            foreign.add(bytes(other));
        }
        foreign.add(bytes(empty(heard, NAMES, new long[]{10, 21}, WORDS)));
        for (byte[] data : foreign) {
            Book b = book(heard);
            b.internal(big);
            b.remote(data);
            b.check(200);
            eq(NOTHING, b.copy().save());
            b.checkRemote(data);
            eq("", b.marked());
        }
        List<byte[]> damaged = List.of(new byte[0], Arrays.copyOf(small, small.length - 1), Arrays.copyOf(small, small.length - 5),
                (new String(small, StandardCharsets.UTF_8) + "extra\n").getBytes(StandardCharsets.UTF_8),
                new String(small, StandardCharsets.UTF_8).replace("#part\t0\t0\t100\t0", "#part\t0\t0\t-100\t2").getBytes(StandardCharsets.UTF_8));
        for (byte[] data : damaged) {
            Book b = book(heard);
            b.internal(big);
            b.remote(data);
            b.check(200);
            eq("", b.marked());
            eq(SAVED, b.copy().save());
            b.checkRemote(big);
            Book badInternal = book(heard);
            badInternal.internal(data);
            badInternal.check(0);
            eq(NOTHING, badInternal.copy().save());
            badInternal.remote(small);
            badInternal.check(100);
            badInternal.checkLocal(small);
        }
        Book b = book(heard);
        b.internal(big);
        b.remote(small);
        b.folder.noRead = true;
        b.check(200);
        eq(NOTHING, b.copy().save());
        b.checkRemote(small);
        eq("", b.marked());
        if (!heard) {
            Listened<?> other = empty(false, NAMES, SIZES, new BookWords(List.of("other words")));
            part(other, 0, 0, 300, false);
            b = book(false);
            b.remote(bytes(other));
            b.internal(big);
            b.check(200);
            eq("saved", b.marked());
            eq(SAVED, b.copy().save());
            b.checkRemote(big);
            b = book(false);
            b.remote(bytes(other));
            b.check(0);
            eq("saved", b.marked());
            eq(NOTHING, b.copy().save());
            b = book(false);
            byte[] cut = bytes(other);
            b.remote(Arrays.copyOf(cut, cut.length - 1));
            b.check(0);
            eq("", b.marked());
        }
    }

    private static void oldCopies(boolean heard) throws Exception {
        Book b = book(heard);
        byte[] foreign = progress(!heard, 100), valid = progress(heard, 200);
        b.internal(foreign);
        b.remote(valid);
        b.check(200);
        b.checkLocal(valid);
        File old = new File(b.file.getPath() + ".old");
        eq(true, Arrays.equals(foreign, Files.readAllBytes(old.toPath())));

        // The missing file came back: the earlier map is of the whole book, the other one takes its place in .old
        b = book(heard);
        b.internal(foreign);
        old = new File(b.file.getPath() + ".old");
        Files.write(old.toPath(), valid);
        b.check(200);
        b.checkLocal(valid);
        eq(true, Arrays.equals(foreign, Files.readAllBytes(old.toPath())));

        // The two were changing places when the app was killed: before and after the earlier one got its name.
        for (boolean named : new boolean[]{false, true}) {
            b = book(heard);
            b.internal(foreign);
            old = new File(b.file.getPath() + ".old");
            File swap = FolderCopy.privateFile(b.noBackup(), b.file, ".swap");
            swap.getParentFile().mkdirs();
            eq(true, b.file.renameTo(swap));
            Files.write((named ? b.file : old).toPath(), valid);
            b.check(200);
            b.checkLocal(valid);
            eq(true, Arrays.equals(foreign, Files.readAllBytes(old.toPath())));
            eq(false, swap.exists());
        }

        // Even a compatible .old is never adopted after a folder move.
        Files.write(old.toPath(), valid);
        Book moved = b.moved();
        eq(true, b.file.delete());
        b.folder.documents.clear();
        moved.check(0);
        eq(false, moved.file.exists());

        // An exchange was interrupted, and the book moved before it was opened again.
        for (boolean named : new boolean[]{false, true}) {
            b = book(heard);
            b.internal(foreign);
            File left = new File(b.file.getPath() + ".old");
            File swap = FolderCopy.privateFile(b.noBackup(), b.file, ".swap");
            swap.getParentFile().mkdirs();
            eq(true, b.file.renameTo(swap));
            Files.write((named ? b.file : left).toPath(), valid);
            Book there = b.moved();
            there.check(200);
            there.checkLocal(valid);
            b.checkLocal(valid);
            eq(true, Arrays.equals(foreign, Files.readAllBytes(left.toPath())));
            eq(false, swap.exists());
        }

        // An old installation's mark still records a deletion until it is migrated.
        b = book(heard);
        b.internal(valid);
        File legacy = new File(b.file.getPath() + ".mark");
        Files.writeString(legacy.toPath(), "saved");
        b.check(0);
        eq(false, b.file.exists());
        eq(false, legacy.exists());
        eq("fresh", b.marked());
    }

    private static void recovery(boolean heard) throws Exception {
        byte[] small = progress(heard, 100), big = progress(heard, 200);
        Book b = book(heard);
        String old = b.folder.put(b.temp(), big);
        b.mark("saved");
        b.check(200);
        eq("saved", b.marked());
        b.checkRemote(big);
        eq(null, b.folder.id(b.temp()));
        eq(false, old.equals(b.folder.id(b.name())));
        // The interrupted copy of other audio stays, and is not a deletion of ours
        Listened<?> foreign = empty(heard, NAMES, new long[]{10, 21}, WORDS);
        part(foreign, 0, 0, 300, false);
        b = book(heard);
        b.folder.put(b.temp(), bytes(foreign));
        b.internal(big);
        b.mark("saved");
        b.check(200);
        eq(NOTHING, b.copy().save());
        b.checkLocal(big);
        eq(true, Arrays.equals(bytes(foreign), b.folder.bytes(b.temp())));
        eq(null, b.folder.id(b.name()));
        // The same beside a main copy, whatever that is
        for (byte[] main : List.of(small, bytes(foreign), new byte[0])) {
            b = book(heard);
            b.remote(main);
            b.folder.put(b.temp(), bytes(foreign));
            b.internal(big);
            b.mark("saved");
            b.check(200);
            eq(NOTHING, b.copy().save());
            b.checkRemote(main);
            eq(true, Arrays.equals(bytes(foreign), b.folder.bytes(b.temp())));
        }
        // A complete temporary copy replaces a damaged main one
        b = book(heard);
        b.remote(new byte[0]);
        b.folder.put(b.temp(), big);
        b.folder.noDelete = true;
        b.check(200);
        b.folder.noDelete = false;
        eq(NOTHING, b.copy().save());
        b.checkRemote(big);
        eq(null, b.folder.id(b.temp()));
        // The provider loses both names of the only copy: not a deletion
        b = book(heard);
        b.folder.put(b.temp(), small);
        b.internal(big);
        b.mark("saved");
        b.folder.badRename = true;
        eq(NOTHING, b.copy().save());
        eq("fresh", b.marked());
        b.folder.badRename = false;
        b.check(200);
        eq(SAVED, b.copy().save());
        b.checkRemote(big);
        if (!heard) {   // another phone with another text was interrupted
            Listened<?> other = empty(false, NAMES, SIZES, new BookWords(List.of("other words")));
            part(other, 0, 0, 300, false);
            b = book(false);
            b.folder.put(b.temp(), bytes(other));
            b.internal(big);
            b.mark("saved");
            b.check(200);
            b.checkRemote(bytes(other));
            eq("saved", b.marked());
            eq(SAVED, b.copy().save());
            b.checkRemote(big);
            b = book(false);
            b.folder.put(b.temp(), bytes(other));
            b.internal(big);
            b.mark("saved");
            eq(SAVED, b.copy().save());   // without opening the book again
            b.checkRemote(big);
        }
        b = book(heard);
        b.folder.put(b.temp(), big);
        b.folder.noRename = true;
        b.check(200);
        eq("saved", b.marked());
        eq(NOTHING, b.copy().save());
        b.folder.noRead = true;
        b.check(200);
        eq(NOTHING, b.copy().save());
        eq(true, b.folder.id(b.temp()) != null);
        b.folder.noRead = false;
        b.folder.noRename = false;
        b.check(200);
        b.checkRemote(big);
        b = book(heard);
        b.remote(small);
        b.folder.put(b.temp(), big);
        b.check(100);
        eq(null, b.folder.id(b.temp()));
        b = book(heard);
        b.folder.put(b.temp(), new byte[0]);
        b.internal(small);
        b.check(100);
        eq(null, b.folder.id(b.temp()));
        b.folder.put(b.temp(), new byte[0]);
        b.folder.noDelete = true;
        b.check(100);
        b.folder.noDelete = false;
        eq(SAVED, b.copy().save());
        b.checkRemote(small);
        b = book(heard);
        b.folder.put(b.temp(), big);
        b.internal(small);
        eq(NOTHING, b.copy().save());
        b.checkRemote(big);
    }

    private static void phones(boolean heard) throws Exception {
        byte[] small = progress(heard, 100), big = progress(heard, 200);
        Book a = book(heard), b = a.phone();
        a.internal(small);
        eq(SAVED, a.copy().save());
        b.check(100);
        b.internal(big);
        eq(SAVED, b.copy().save());
        a.check(200);
        a.checkLocal(big);
        // Folder moved to a new key: the amount, not the file date, picks the adopted copy.
        Files.write(new File(a.file.getParentFile(), "smaller.tsv").toPath(), small);
        Files.write(new File(a.file.getParentFile(), "invalid.tsv").toPath(), progress(!heard, 900));
        a.folder.documents.clear();
        Book moved = a.moved();
        moved.check(200);
        moved.checkLocal(big);
        a.checkLocal(big);
        eq(SAVED, moved.copy().save());
        // Deletion while the book is open, with further words in its internal file.
        moved.internal(progress(heard, 300));
        moved.folder.documents.clear();
        eq(GONE, moved.copy().save());
        eq(0, moved.folder.documents.size());
        moved.check(0);
        eq("fresh", moved.marked());
        moved.check(0);
        eq(false, moved.file.exists());
        eq(NOTHING, moved.copy().save());
        b.check(0);   // the other phone has also previously seen the folder copy
    }

    private static void expectFailure(FolderCopy copy) throws Exception {
        try { copy.save(); throw new AssertionError("save should have failed"); }
        catch (IOException expected) {}
    }

    private static Book prepared(boolean heard, boolean old, boolean temporary) throws Exception {
        Book b = book(heard);
        b.internal(progress(heard, 200));
        if (old) {
            b.folder.put(temporary ? b.temp() : b.name(), progress(heard, 100));
            b.mark("saved");
        }
        return b;
    }

    private static void failures(boolean heard, boolean old, boolean temporary) throws Exception {
        Book baseline = prepared(heard, old, temporary);
        eq(SAVED, baseline.copy().save());
        List<String> calls = List.copyOf(baseline.folder.calls);
        for (int call = 1; call <= calls.size(); call++) for (boolean after : new boolean[]{false, true}) {
            Book b = prepared(heard, old, temporary);
            b.folder.failure = call;
            b.folder.after = after;
            try { b.copy().save(); } catch (IOException expected) {}
            b.folder.failure = 0;
            try { b.check(200); b.checkLocal(progress(heard, 200)); }
            catch (AssertionError e) { throw new AssertionError(calls + " at " + call + " after=" + after, e); }
            // A second phone must still see at least the original complete folder copy.
            if (old && b.phone().restore().covered() < 100) throw new AssertionError(calls + " at " + call + " after=" + after);
        }
    }

    private static void failuresWithExtraTemp(boolean heard) throws Exception {
        Book baseline = prepared(heard, true, false);
        baseline.folder.put(baseline.temp(), progress(heard, 50));
        eq(SAVED, baseline.copy().save());
        List<String> calls = List.copyOf(baseline.folder.calls);
        for (int call = 1; call <= calls.size(); call++) for (boolean after : new boolean[]{false, true}) {
            Book b = prepared(heard, true, false);
            b.folder.put(b.temp(), progress(heard, 50));
            b.folder.failure = call;
            b.folder.after = after;
            try { b.copy().save(); } catch (IOException expected) {}
            b.folder.failure = 0;
            b.check(200);
            if (b.phone().restore().covered() < 100) throw new AssertionError(calls + " at " + call + " after=" + after);
        }
    }

    private static void badProvider(boolean heard) throws Exception {
        byte[] small = progress(heard, 100), big = progress(heard, 200);
        Book b = book(heard);
        b.remote(small);
        b.internal(big);
        b.mark("saved");
        b.folder.badWrite = true;
        expectFailure(b.copy());
        b.checkRemote(small);
        eq(null, b.folder.id(b.temp()));
        b.folder.badWrite = false;
        b.folder.badCreate = true;
        expectFailure(b.copy());
        b.checkRemote(small);
        eq(1, b.folder.documents.size());
        b.folder.badCreate = false;
        b.folder.badRename = true;
        expectFailure(b.copy());
        eq(0, b.folder.documents.size());
        b.check(200);
        b.folder.badRename = false;
        eq(SAVED, b.copy().save());
        b.checkRemote(big);
        b.internal(progress(heard, 300));
        eq(NOTHING, b.copy().save(() -> true));
        b.checkRemote(big);
    }
}
