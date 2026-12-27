package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.FolderInsides;
import io.github.bsamsonov.listenreadfolder.FolderText;
import io.github.bsamsonov.listenreadfolder.TextChange;
import io.github.bsamsonov.listenreadfolder.TextCopy;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadfolder.TextCopy.Look.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The added text in the folder of the book: when it is put there, which file is ours, and what is never touched. */
final class TextCopyTest {
    private static final List<String> AUDIO = List.of("1.mp3", "2.mp3");
    private static final String NAME = "book.fb2", RENAMED = "book (1).fb2", TEMP = FolderInsides.TEXT_TEMP;
    private static final byte[] TEXT = fb2("It was a dark night."), OTHER = fb2("Another edition of it, somewhat longer."),
            JUNK = "%PDF-1.7".getBytes(StandardCharsets.UTF_8);
    private static File root;
    private static int sequence;

    private static byte[] fb2(String line) {
        return ("<?xml version=\"1.0\" encoding=\"utf-8\"?><FictionBook><description><title-info><book-title>T</book-title></title-info>"
                + "</description><body><section><p>" + line + "</p></section></body></FictionBook>").getBytes(StandardCharsets.UTF_8);
    }

    private record Data(String name, byte[] bytes, long modified) {}

    /** A provider with sizes and dates that changes the ID on rename and keeps a taken name apart. */
    private static final class Memory implements FolderCopy.Folder {
        final Map<String, Data> documents = new LinkedHashMap<>();
        final List<String> calls = new ArrayList<>();
        /** The text the book was read with, as DocumentFolder has it. */
        BookDocuments.Document opened;
        int serial, failure, meanwhileAt;
        long clock = 1000;
        /** dead: after the failed call nothing is answered, as if the app were gone. */
        /** The folder is still being filled: a file of the audio is not there, and the book is opened without it. */
        boolean filling;
        boolean keepsId, after, dead, gone, readOnly, silent, badRename, badWrite, noDelete, partial, noRead;
        Runnable meanwhile = () -> {}, check = () -> {};

        private void before(String call) throws IOException {
            calls.add(call);
            if (calls.size() == meanwhileAt) meanwhile.run();
            if (silent || gone) throw new IOException(call);
            if (!after && calls.size() == failure) fail(call);
        }
        private void after() throws IOException {
            check.run();
            if (after && calls.size() == failure) fail(calls.get(calls.size() - 1));
        }
        private void fail(String call) throws IOException {
            gone = dead;
            throw new IOException(call);
        }
        void heal() {
            failure = meanwhileAt = 0;
            gone = false;
        }
        String put(String name, byte[] bytes) {
            String id = "id" + ++serial;
            documents.put(id, new Data(name, bytes.clone(), clock += 1000));
            return id;
        }
        String id(String name) {
            for (var item : documents.entrySet()) if (item.getValue().name.equals(name)) return item.getKey();
            return null;
        }
        byte[] bytes(String name) {
            return id(name) == null ? null : documents.get(id(name)).bytes;
        }
        List<FolderCopy.Document> files() {
            List<FolderCopy.Document> result = new ArrayList<>();
            for (int i = 0; i < AUDIO.size(); i++) {
                if (!partial && !filling || i > 0) result.add(new FolderCopy.Document(AUDIO.get(i), AUDIO.get(i), "audio/mpeg", 1, 10));
            }
            documents.forEach((id, d) -> result.add(new FolderCopy.Document(id, d.name, null, d.modified, d.bytes.length)));
            return result;
        }
        @Override public List<FolderCopy.Document> list() throws IOException {
            before("list");
            List<FolderCopy.Document> result = files();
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
            String id = put(id(name) != null ? name + " (1)" : name, new byte[0]);
            after();
            return id;
        }
        @Override public void write(String id, byte[] bytes) throws IOException {
            before("write");
            if (!documents.containsKey(id)) throw new IOException("write");
            Data d = documents.get(id);
            // Half of it is there before a failure can happen
            documents.put(id, new Data(d.name, Arrays.copyOf(bytes, bytes.length / 2), d.modified));
            check.run();
            documents.put(id, new Data(d.name, badWrite ? Arrays.copyOf(bytes, bytes.length - 1) : bytes.clone(), clock += 1000));
            after();
        }
        @Override public String rename(String id, String name) throws IOException {
            before("rename");
            if (!documents.containsKey(id)) throw new IOException("rename");
            Data d = documents.remove(id);
            if (keepsId) {
                documents.put(id, new Data(id(name) != null ? name.replace(".fb2", " (1).fb2") : name, d.bytes, d.modified));
                after();
                return id;
            }
            String newId = put(badRename || id(name) != null ? name.replace(".fb2", " (1).fb2") : name, d.bytes);
            after();
            return newId;
        }
        @Override public void delete(String id) throws IOException {
            before("delete");
            if (noDelete || documents.remove(id) == null) throw new IOException("delete");
            after();
        }
        @Override public boolean writable() throws IOException {
            before("writable");
            after();
            return !readOnly;
        }
        @Override public boolean whole(List<FolderCopy.Document> files) { return TextChange.whole(opened, files, filling ? AUDIO.subList(1, 2) : AUDIO); }
        @Override public boolean allAudio(List<FolderCopy.Document> files) { return TextChange.allAudio(files, filling ? AUDIO.subList(1, 2) : AUDIO); }
    }

    /** One book on one phone and its folder. */
    private static final class Phone {
        final File dir, noBackup, mark;
        final Memory folder = new Memory();
        final TextCopy copy;

        Phone() throws IOException {
            File base = new File(root, "p" + ++sequence);
            dir = new File(base, "files/texts/book");
            noBackup = new File(base, "no-backup");
            eq(true, dir.mkdirs());
            mark = FolderInsides.mark(dir, noBackup);
            copy = new TextCopy(folder, dir, noBackup);
        }

        /** The same book under another key on the same phone, its folder empty so far. */
        Phone moved() throws IOException { return new Phone(this); }

        private Phone(Phone old) throws IOException {
            dir = new File(old.dir.getParentFile(), "moved" + ++sequence);
            noBackup = old.noBackup;
            eq(true, dir.mkdirs());
            mark = FolderInsides.mark(dir, noBackup);
            copy = new TextCopy(folder, dir, noBackup);
        }

        Phone add() throws IOException {
            Files.write(new File(dir, NAME).toPath(), TEXT);
            return this;
        }

        /** With its copy in the folder. */
        Phone shared() throws IOException {
            add();
            eq(NAME, copy.copy().name());
            folder.calls.clear();
            return this;
        }

        boolean inside() { return new File(dir, NAME).isFile(); }

        TextCopy.Look look() { return copy.look(folder.files()).look(); }

        void has(boolean inside, boolean marked) {
            eq(inside, inside());
            eq(marked, mark.isFile());
        }
    }

    private static void same(byte[] expected, byte[] actual) { eq(true, Arrays.equals(expected, actual)); }

    private static void table() throws IOException {
        // No mark
        Phone p = new Phone();
        eq(FOLDER, p.look());
        p.folder.put(NAME, OTHER);
        eq(FOLDER, p.look());
        p.add();
        eq(FOLDER, p.look());
        p.has(true, false);
        p.folder.documents.clear();
        eq(INSIDE, p.look());

        // The same name, size and date: not even read
        p = new Phone().shared();
        var found = p.copy.look(p.folder.files());
        eq(OWN, found.look());
        eq(NAME, found.copy().name());
        eq(List.of(), p.folder.calls);
        // What the provider does not tell is not compared
        var unknown = new FolderCopy.Document(found.copy().id(), NAME, null, 0, -1);
        eq(OWN, p.copy.look(List.of(unknown)).look());
        eq(List.of(), p.folder.calls);

        // Another date, the same content: ours, and the mark learns the date
        String id = p.folder.id(NAME);
        p.folder.documents.put(id, new Data(NAME, TEXT, 999_999));
        eq(OWN, p.look());
        eq(List.of("read"), p.folder.calls);
        eq(OWN, p.look());
        eq(1, p.folder.calls.size());

        // Cannot be read: ours, the mark is as it was
        p.folder.documents.put(id, new Data(NAME, OTHER, 1));
        String before = Files.readString(p.mark.toPath());
        p.folder.noRead = true;
        eq(OWN, p.look());
        eq(before, Files.readString(p.mark.toPath()));
        p.has(true, true);

        // Other content that does not open: ours, the file is not touched
        p.folder.noRead = false;
        p.folder.documents.put(id, new Data(NAME, JUNK, 1));
        eq(OWN, p.look());
        same(JUNK, p.folder.bytes(NAME));
        p.has(true, true);

        // Our copy cut short opens too, but it is no other edition: the whole text stays inside
        byte[] cut = Arrays.copyOf(TEXT, TEXT.length - 30);
        eq(FolderText.State.READ, FolderText.read(() -> new ByteArrayInputStream(cut), NAME).state());
        p.folder.documents.put(id, new Data(NAME, cut, 1));
        eq(OWN, p.look());
        p.has(true, true);

        // Other content that opens: the text of the folder now
        p.folder.documents.put(id, new Data(NAME, OTHER, 1));
        eq(FOLDER, p.look());
        same(OTHER, p.folder.bytes(NAME));
        p.has(false, false);

        // Our name is gone, another text is there
        p = new Phone().shared();
        p.folder.documents.clear();
        p.folder.put("mine.fb2", OTHER);
        eq(FOLDER, p.look());
        p.has(true, true);

        // Nothing is there and the list is not whole
        p = new Phone().shared();
        p.folder.documents.clear();
        p.folder.partial = true;
        found = p.copy.look(p.folder.files());
        eq(OWN, found.look());
        eq(null, found.copy());
        p.has(true, true);

        // Whole: deleted
        p.folder.partial = false;
        eq(DELETED, p.look());
        p.has(false, false);
        eq(FOLDER, p.look());

        // The text inside is lost: the mark is forgotten
        p = new Phone().shared();
        eq(true, new File(p.dir, NAME).delete());
        eq(FOLDER, p.look());
        p.has(false, false);

        // A mark that cannot be read is no mark
        p = new Phone().shared();
        Files.write(p.mark.toPath(), JUNK);
        eq(FOLDER, p.look());
        p.has(false, true);   // the same file is in the folder: it is the text now, one is not kept inside beside it

        // The text of a shared folder: the other phone takes it for a plain text, and the book can take no new one
        p = new Phone().shared();
        eq(PendingText.Step.DONE, PendingText.step("a", "a", false, false, false, p.look() == OWN));
        eq(FOLDER, new Phone().copy.look(p.folder.files()).look());
    }

    private static void invariants(Phone p, byte[] readers) {
        int copies = 0;
        for (var d : p.folder.documents.values()) {
            if (d.name.equals("mine.fb2")) {
                same(readers, d.bytes);
                continue;
            }
            if (d.name.equals(TEMP)) continue;
            eq(NAME, d.name);
            same(TEXT, d.bytes);
            copies++;
        }
        eq(true, copies <= 1);
    }

    private static boolean interrupted(Phone p, boolean again, int call, boolean after, boolean dead) throws IOException {
        p.add();
        if (again) {   // what an earlier interruption has left: the mark and the temporary file
            p.folder.failure = 8;
            p.folder.dead = true;
            try { p.copy.copy(); } catch (IOException expected) {}
            p.folder.heal();
            p.folder.calls.clear();
        }
        p.folder.after = after;
        p.folder.dead = dead;
        p.folder.failure = call;
        p.folder.check = () -> invariants(p, null);
        try { p.copy.copy(); } catch (IOException expected) {}
        boolean reached = p.folder.calls.size() >= call;
        // The next opening
        p.folder.heal();
        TextCopy.Look look = p.look();
        eq(true, look == INSIDE || look == OWN);
        eq(true, p.inside());
        if (look == INSIDE) eq(NAME, p.copy.copy().name());
        invariants(p, null);
        same(TEXT, p.folder.bytes(NAME));
        eq(OWN, p.look());
        return reached;
    }

    private static void interruptions() throws IOException {
        for (boolean again : new boolean[]{false, true}) {
            for (boolean after : new boolean[]{false, true}) {
                for (boolean dead : new boolean[]{false, true}) {
                    int call = 1;
                    while (interrupted(new Phone(), again, call, after, dead)) call++;
                    eq(true, call > 8);
                }
            }
        }
    }

    private static void trouble() throws IOException {
        // The copy: size and date are those of the list
        Phone p = new Phone().add();
        var copy = p.copy.copy();
        eq(p.folder.files().get(2), copy);
        eq(OWN, p.look());
        eq(null, p.copy.copy());   // there is a text: nothing more is written

        // The name is taken, or any other text is there: nothing is written
        for (String name : List.of(NAME, "mine.fb2")) {
            p = new Phone().add();
            p.folder.put(name, OTHER);
            eq(null, p.copy.copy());
            eq(List.of("writable", "list"), p.folder.calls);
            eq(1, p.folder.documents.size());
            p.has(true, false);
        }

        // Some audio is missing: not now
        p = new Phone().add();
        p.folder.partial = true;
        eq(null, p.copy.copy());
        eq(0, p.folder.documents.size());

        // The provider chooses another name
        p = new Phone().add();
        p.folder.badRename = true;
        eq(null, p.copy.copy());
        eq(0, p.folder.documents.size());
        p.has(true, false);
        eq(INSIDE, p.look());

        // The same, and the app is gone before the file is deleted: the text is kept, inside or as the file of the folder
        for (int call = 1; call <= 12; call++) {
            p = new Phone().add();
            p.folder.badRename = true;
            p.folder.dead = true;
            p.folder.failure = call;
            try { p.copy.copy(); } catch (IOException expected) {}
            p.folder.heal();
            eq(true, p.look() != DELETED);
            eq(true, p.inside() || Arrays.equals(TEXT, p.folder.bytes(RENAMED)));
        }

        // The reader puts a text there while ours is written, under another name or ours
        for (String name : List.of("mine.fb2", NAME)) {
            for (int call = 2; call <= 8; call++) {   // up to the rename
                p = new Phone().add();
                Phone phone = p;
                p.folder.meanwhileAt = call;
                p.folder.meanwhile = () -> phone.folder.put(name, OTHER);
                try { p.copy.copy(); } catch (IOException expected) {}
                same(OTHER, p.folder.bytes(name));   // never written over or deleted
                eq(null, p.folder.bytes(TEMP));
                eq(true, p.folder.bytes(RENAMED) == null);
                if (call <= 7) eq(1, p.folder.documents.size());
                p.look();
                eq(true, p.inside() || name.equals(NAME));
            }
        }

        // What is read back is not what was written
        p = new Phone().add();
        p.folder.badWrite = true;
        try { p.copy.copy(); throw new AssertionError("copied"); } catch (IOException expected) {}
        eq(0, p.folder.documents.size());
        p.has(true, false);
    }

    private static void removal() throws IOException {
        Phone p = new Phone().shared();
        p.folder.put("cover.jpg", JUNK);
        eq(true, p.copy.remove());
        eq(null, p.folder.bytes(NAME));
        same(JUNK, p.folder.bytes("cover.jpg"));
        p.has(false, false);

        // Other content under the same name stays
        p = new Phone().shared();
        p.folder.documents.put(p.folder.id(NAME), new Data(NAME, OTHER, 1));
        eq(true, p.copy.remove());
        same(OTHER, p.folder.bytes(NAME));
        eq(false, p.folder.calls.contains("delete"));
        p.has(false, false);

        // A folder that does not answer, cannot be read, does not delete, or is not all there: nothing changes
        for (int trouble = 0; trouble < 4; trouble++) {
            p = new Phone().shared();
            p.folder.silent = trouble == 0;
            p.folder.noRead = trouble == 1;
            p.folder.noDelete = trouble == 2;
            if (trouble == 3) {
                p.folder.partial = true;
                p.folder.documents.clear();
            }
            eq(false, p.copy.remove());
            p.has(true, true);
            eq(trouble < 3, p.folder.bytes(NAME) != null);
        }

        // Without a mark the folder is not asked
        p = new Phone().add();
        p.folder.put(NAME, TEXT);
        eq(true, p.copy.remove());
        eq(List.of(), p.folder.calls);
        same(TEXT, p.folder.bytes(NAME));
        p.has(false, false);

        // The app is gone after any step: the next opening finds it done, not started, or finishes it
        for (boolean after : new boolean[]{false, true}) {
            for (int call = 1; call <= 3; call++) {
                p = new Phone().shared();
                p.folder.after = after;
                p.folder.dead = true;
                p.folder.failure = call;
                eq(false, p.copy.remove());
                p.folder.heal();
                if (p.folder.bytes(NAME) == null) {
                    eq(DELETED, p.look());
                    p.has(false, false);
                } else {
                    eq(OWN, p.look());
                    p.has(true, true);
                }
            }
        }
        // Gone between the text inside and the mark
        p = new Phone().shared();
        p.folder.documents.clear();
        eq(true, new File(p.dir, NAME).delete());
        eq(FOLDER, p.look());
        p.has(false, false);
    }

    private static void reader() throws IOException {
        // Deleted: with a part of the list missing that is not known
        Phone p = new Phone().shared();
        p.folder.documents.clear();
        p.folder.partial = true;
        eq(OWN, p.look());
        eq(null, p.copy.copy());
        eq(0, p.folder.documents.size());
        p.has(true, true);
        p.folder.partial = false;
        eq(DELETED, p.look());
        p.has(false, false);

        // Renamed: a text of the folder; ours is neither copied again nor removed with the file
        p = new Phone().shared();
        Data d = p.folder.documents.remove(p.folder.id(NAME));
        p.folder.put("mine.fb2", d.bytes);
        eq(FOLDER, p.look());
        eq(null, p.copy.copy());
        eq(1, p.folder.documents.size());

        // A second text beside our copy changes nothing
        p = new Phone().shared();
        p.folder.put("mine.epub", OTHER);
        eq(OWN, p.look());
    }

    private static void readOnly() throws IOException {
        Phone p = new Phone().add();
        p.folder.readOnly = true;
        eq(null, p.copy.copy());
        eq(List.of("writable"), p.folder.calls);
        p.has(true, false);
    }

    /** Another text is added, or the book moves: the mark is of the text it was made for. */
    private static void anotherText() throws IOException {
        Phone p = new Phone().shared();
        File next = new File(p.noBackup, "next");
        Files.write(next.toPath(), OTHER);
        boolean[] chosen = {false};
        AddedText.replace(next, p.dir, "next.fb2", p.noBackup, () -> chosen[0] = true);
        eq(true, chosen[0]);
        eq(List.of("next.fb2"), List.of(p.dir.list()));
        eq(false, p.mark.exists());

        for (byte[] coming : List.of(TEXT, OTHER)) {
            p = new Phone().shared();
            File source = new File(p.noBackup, "source");
            eq(true, source.mkdirs());
            Files.write(new File(source, NAME).toPath(), coming);
            AddedText.copy(source, p.dir, p.noBackup);
            eq(coming == TEXT, p.mark.exists());
        }
    }

    /** The default stream methods of a folder, and the name of the temporary file. */
    private static void names() throws IOException {
        Memory folder = new Memory();
        String id = folder.put(TEMP, new byte[0]);
        folder.fill(id, new ByteArrayInputStream(TEXT));
        try (InputStream in = folder.open(id)) { same(TEXT, in.readAllBytes()); }
        for (String name : List.of(TEMP, "readalong.text.tmp (1).tsv", "readalong.text.tmp.tsv (1)")) eq(true, FolderCopy.ownName(name));
    }

    /** As the app leaves it when it is gone in the given call of the copy: see {@link #interrupted}. */
    private static Phone cutAt(int call) throws IOException {
        Phone p = new Phone().add();
        p.folder.failure = call;
        p.folder.dead = true;
        try { p.copy.copy(); } catch (IOException expected) {}
        p.folder.heal();
        p.folder.calls.clear();
        return p;
    }

    /** The mark is there before the rename, but it does not make a file ours until the copy has been seen under its name. */
    private static void unconfirmed() throws IOException {
        // Gone before the rename; the reader puts the same book there under the same name
        Phone p = cutAt(8);
        eq(true, p.folder.bytes(TEMP) != null && p.mark.isFile());
        p.folder.put(NAME, TEXT);
        eq(FOLDER, p.look());
        eq(false, p.mark.exists());
        eq(true, p.copy.remove());
        same(TEXT, p.folder.bytes(NAME));

        // The same, taken away at once: our temporary file goes, the file of the reader stays
        p = cutAt(8);
        p.folder.put(NAME, TEXT);
        eq(true, p.copy.remove());
        same(TEXT, p.folder.bytes(NAME));
        eq(null, p.folder.bytes(TEMP));
        p.has(false, false);

        // Gone right after the rename: the file is ours, and from then on a temporary file says nothing
        p = cutAt(9);
        eq(null, p.folder.bytes(TEMP));
        eq(OWN, p.look());
        p.folder.documents.clear();
        p.folder.put(TEMP, TEXT);   // of another phone
        eq(DELETED, p.look());

        // A copy that was seen to the end is confirmed too
        p = new Phone().shared();
        p.folder.documents.clear();
        p.folder.put(TEMP, TEXT);
        eq(DELETED, p.look());
    }

    /** After a rename that failed nothing is deleted by guess, also not a file with the very bytes of the text. */
    private static void noGuess() throws IOException {
        Phone p = new Phone().add();
        Phone phone = p;
        p.folder.badRename = true;
        p.folder.after = true;
        p.folder.failure = 8;   // the rename: done under another name, the answer is lost
        p.folder.meanwhileAt = 8;
        p.folder.meanwhile = () -> phone.folder.put("mine.fb2", TEXT);
        try { p.copy.copy(); throw new AssertionError("copied"); } catch (IOException expected) {}
        eq(false, p.folder.calls.contains("delete"));
        same(TEXT, p.folder.bytes("mine.fb2"));
        same(TEXT, p.folder.bytes(RENAMED));
        p.has(true, false);
    }

    /** The folder has come to a new place: the same file there is the text now, and nothing is kept inside beside it. */
    private static void moved() throws IOException {
        Phone p = new Phone().add();
        p.folder.put("mine.fb2", TEXT);
        eq(FOLDER, p.look());
        p.has(false, false);
        same(TEXT, p.folder.bytes("mine.fb2"));
        p.folder.documents.clear();   // the reader deletes it: it does not come back
        eq(FOLDER, p.look());

        // A provider that does not tell the size
        p = new Phone().add();
        String id = p.folder.put(NAME, TEXT);
        eq(FOLDER, p.copy.look(List.of(new FolderCopy.Document(id, NAME, null, 0, -1))).look());
        p.has(false, false);

        // Other content of the same size, or not read: the text inside stays
        byte[] sameSize = fb2("It was a dark light.");
        eq(TEXT.length, sameSize.length);
        for (boolean noRead : new boolean[]{false, true}) {
            p = new Phone().add();
            p.folder.put(NAME, noRead ? TEXT : sameSize);
            p.folder.noRead = noRead;
            eq(FOLDER, p.look());
            p.has(true, false);
        }

        // Only the text the book takes is looked at: the best kind, the first of equals
        for (String first : List.of("a.epub", "b.fb2")) {
            p = new Phone().add();
            p.folder.put(first, OTHER);
            p.folder.put("mine.fb2", TEXT);
            eq(FOLDER, p.look());
            p.has(true, false);
        }
        p = new Phone().add();
        p.folder.put("other.zip", OTHER);
        p.folder.put("mine.fb2", TEXT);
        eq(FOLDER, p.look());
        p.has(false, false);
    }

    /** The book is opened with the audio that is there, so the list passes for a whole one; the mark knows how much there was. */
    private static void incomplete() throws IOException {
        Phone p = new Phone().shared();
        p.folder.documents.clear();
        p.folder.filling = true;
        var found = p.copy.look(p.folder.files());
        eq(OWN, found.look());
        eq(null, found.copy());
        p.has(true, true);
        p.folder.filling = false;
        eq(DELETED, p.look());

        // The number is that of the list where the copy was seen last
        p = new Phone().shared();
        p.folder.filling = true;
        eq(OWN, p.look());
        p.folder.documents.clear();
        eq(DELETED, p.look());

        // The reader asks: nothing is held back
        p = new Phone().shared();
        p.folder.filling = true;
        eq(true, p.copy.remove());
        eq(null, p.folder.bytes(NAME));
        p.has(false, false);
    }

    /** A replaced file: the text inside goes before the mark, so a text that cannot be deleted keeps its mark. */
    private static void replacedOrder() throws IOException {
        Phone p = new Phone().shared();
        p.folder.documents.put(p.folder.id(NAME), new Data(NAME, OTHER, 1));
        eq(true, p.dir.setWritable(false));
        try {
            eq(FOLDER, p.look());
            p.has(true, true);
        } finally {
            p.dir.setWritable(true);
        }
        eq(FOLDER, p.look());
        p.has(false, false);
    }

    /** A part of the list without our temporary file does not say that the copy was renamed. */
    private static void unconfirmedInPart() throws IOException {
        // Gone before the rename; the reader puts the same book there; the list lacks the temporary file and some audio
        Phone p = cutAt(8);
        p.folder.put(NAME, TEXT);
        String temp = p.folder.id(TEMP);
        Data hidden = p.folder.documents.remove(temp);
        p.folder.partial = true;
        eq(OWN, p.look());
        eq(false, p.copy.remove());
        same(TEXT, p.folder.bytes(NAME));
        p.has(true, true);
        // The book was opened with no more than that: still not confirmed
        p.folder.partial = false;
        p.folder.filling = true;
        eq(OWN, p.look());
        // All of it is there: the file is the reader's
        p.folder.filling = false;
        p.folder.documents.put(temp, hidden);
        eq(true, p.copy.remove());
        same(TEXT, p.folder.bytes(NAME));
        eq(null, p.folder.bytes(TEMP));
        p.has(false, false);

        // Taken away in the book opened with a part of the folder: a file in doubt is left there
        p = cutAt(8);
        p.folder.documents.remove(p.folder.id(TEMP));
        p.folder.put(NAME, TEXT);
        p.folder.filling = true;
        eq(true, p.copy.remove());
        same(TEXT, p.folder.bytes(NAME));
        p.has(false, false);

        // Another book under our name: the text inside is kept until all of the folder is there
        p = cutAt(8);
        p.folder.documents.remove(p.folder.id(TEMP));
        p.folder.put(NAME, OTHER);
        p.folder.filling = true;
        eq(FOLDER, p.look());
        p.has(true, true);
    }

    /** The provider has kept the ID, given our file another name and then failed: the file under our name is the reader's. */
    private static void renamedAside() throws IOException {
        Phone p = new Phone().add();
        p.folder.keepsId = p.folder.after = true;
        p.folder.failure = p.folder.meanwhileAt = 8;
        p.folder.meanwhile = () -> p.folder.put(NAME, TEXT);
        try {
            p.copy.copy();
            throw new AssertionError("copied");
        } catch (IOException expected) {}
        p.folder.heal();
        eq(false, p.mark.exists());
        eq(null, p.folder.bytes(RENAMED));
        eq(true, p.copy.remove());
        same(TEXT, p.folder.bytes(NAME));
    }

    /** An unconfirmed mark: size and date prove nothing, the file is confirmed only after its content has been compared. */
    private static void unconfirmedCompared() throws IOException {
        // Another file of the same size under our name, before the copy was ever seen
        byte[] sameSize = fb2("It was a dark light.");
        Phone p = cutAt(9);
        p.folder.documents.put(p.folder.id(NAME), new Data(NAME, sameSize, 1));
        eq(FOLDER, p.look());
        p.has(false, false);
        same(sameSize, p.folder.bytes(NAME));

        // Not read: taken for ours, and still not confirmed, so a temporary file takes the mark away
        p = cutAt(9);
        p.folder.noRead = true;
        eq(OWN, p.look());
        p.has(true, true);
        p.folder.put(TEMP, TEXT);
        p.folder.documents.remove(p.folder.id(NAME));
        eq(INSIDE, p.look());
        p.has(true, false);

        // The same content: confirmed with the size and date of the list, and not read again
        p = cutAt(9);
        eq(OWN, p.look());
        eq(List.of("read"), p.folder.calls);
        eq(OWN, p.look());
        eq(1, p.folder.calls.size());
    }

    /** The book moves to a new key with its folder: the file there is still our copy. */
    private static Phone movedTo(Phone old) throws IOException {
        Phone p = old.moved();
        p.folder.serial = old.folder.serial;
        old.folder.documents.forEach((id, d) -> p.folder.documents.put(id, d));
        AddedText.copy(old.dir, p.dir, p.noBackup);
        return p;
    }

    private static void markMoves() throws IOException {
        // The file has come with the folder: ours, so it can be removed
        Phone p = movedTo(new Phone().shared());
        p.has(true, true);
        eq(OWN, p.look());
        eq(true, p.copy.remove());
        eq(null, p.folder.bytes(NAME));
        p.has(false, false);

        // Deleted by the reader before the first opening there: not put back
        p = movedTo(new Phone().shared());
        p.folder.documents.clear();
        eq(DELETED, p.look());
        p.has(false, false);

        // Not all of the audio has arrived: the mark knows how much there was
        p = movedTo(new Phone().shared());
        p.folder.documents.clear();
        p.folder.filling = true;
        eq(OWN, p.look());
        p.has(true, true);

        // It comes unconfirmed: another file of the same size and date is not taken for ours
        Phone old = new Phone().shared();
        old.look();
        p = movedTo(old);
        byte[] sameSize = fb2("It was a dark light.");
        Data d = p.folder.documents.get(p.folder.id(NAME));
        p.folder.documents.put(p.folder.id(NAME), new Data(NAME, sameSize, d.modified));
        eq(FOLDER, p.look());
        p.has(false, false);

        // And a temporary file beside it takes the mark away, as with any unconfirmed one
        p = movedTo(new Phone().shared());
        p.folder.put(TEMP, TEXT);
        eq(FOLDER, p.look());
        eq(false, p.mark.exists());

        // Gone before the text is inside: the mark alone is forgotten
        old = new Phone().shared();
        p = old.moved();
        eq(true, p.dir.setWritable(false));
        try {
            AddedText.copy(old.dir, p.dir, p.noBackup);
            throw new AssertionError("moved");
        } catch (IOException expected) {
        } finally {
            p.dir.setWritable(true);
        }
        p.has(false, true);
        eq(FOLDER, p.look());
        p.has(false, false);
    }

    public static void main(String[] args) throws IOException {
        root = Files.createTempDirectory("text-copy").toFile();
        try {
            table();
            interruptions();
            trouble();
            removal();
            reader();
            readOnly();
            unconfirmed();
            noGuess();
            moved();
            incomplete();
            replacedOrder();
            unconfirmedCompared();
            unconfirmedInPart();
            renamedAside();
            markMoves();
            anotherText();
            names();
        } finally {
            delete(root);
        }
        System.out.println("TextCopyTest: OK");
    }

    private static void delete(File file) {
        File[] files = file.listFiles();
        if (files != null) for (File f : files) delete(f);
        file.delete();
    }
}
