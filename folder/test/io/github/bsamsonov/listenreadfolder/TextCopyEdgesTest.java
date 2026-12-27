package io.github.bsamsonov.listenreadfolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static io.github.bsamsonov.listenreadfolder.TextCopy.Look.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class TextCopyEdgesTest {
    private static final String NAME = "book.fb2";
    private static final byte[] FIRST = book("It was a dark night.");
    private static final byte[] SECOND = book("It was a bright day.");

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("text-copy-edges").toFile();
        try {
            goneInsideWhileDetectingDeletion(new Phone(root, "gone"));
            zeroSizeIsNotAnUnknownSize(new Phone(root, "size"));
            aDateThatWasUnknownTellsNothing(new Phone(root, "date"));
            longerReplacementIsNotACutCopy(new Phone(root, "longer"));
            differentAfterTheFirstPieceIsNotACutCopy(new Phone(root, "late"));
            equalTextIsNotACutCopy(new Phone(root, "before-move"), new Phone(root, "after-move"));
            temporaryFileMustBeVisible(new Phone(root, "hidden"));
            temporaryFileMustHaveItsName(new Phone(root, "renamed"));
            malformedMarkCannotMeanDeletion(new Phone(root, "mark"));
            System.out.println("TextCopyEdgesTest: OK");
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void goneInsideWhileDetectingDeletion(Phone phone) throws Exception {
        phone.share();
        phone.folder.delete(phone.folder.id);
        phone.folder.beforeAnsweringWhole = () -> eq(true, phone.inside.delete());
        eq(DELETED, phone.look());
        eq(false, phone.mark.exists());
    }

    private static void zeroSizeIsNotAnUnknownSize(Phone phone) throws Exception {
        phone.folder.size = 0;
        phone.share();
        phone.folder.bytes = SECOND;
        phone.folder.size = SECOND.length;
        eq(FOLDER, phone.look());
        eq(false, phone.inside.exists());
    }

    /** TEXT-15: the provider had no date when the copy was made, and has one now. */
    private static void aDateThatWasUnknownTellsNothing(Phone phone) throws Exception {
        phone.folder.modified = 0;
        phone.share();
        phone.folder.modified = 1000;
        eq(OWN, phone.look());
        phone.folder.bytes = SECOND;   // of the same size
        phone.folder.modified = 2000;
        eq(FOLDER, phone.look());
        eq(false, phone.inside.exists());
    }

    private static void longerReplacementIsNotACutCopy(Phone phone) throws Exception {
        phone.share();
        phone.folder.bytes = book("A different book. ".repeat(4000));
        phone.folder.size = phone.folder.bytes.length;
        phone.folder.modified = 2000;
        eq(FOLDER, phone.look());
        eq(false, phone.inside.exists());
    }

    /** The texts are compared in pieces of 64 KB: the first is the same to its last byte. */
    private static void differentAfterTheFirstPieceIsNotACutCopy(Phone phone) throws Exception {
        String same = "The same book. ".repeat(5000);
        Files.write(phone.inside.toPath(), book(same + "The first end."));
        phone.folder.size = -1;
        phone.share();
        phone.folder.bytes = book(same + "Another end.");
        phone.folder.modified = 2000;
        eq(FOLDER, phone.look());
        eq(false, phone.inside.exists());
    }

    private static void equalTextIsNotACutCopy(Phone from, Phone to) throws Exception {
        Files.write(from.inside.toPath(), SECOND);
        from.share();
        to.share();
        // A move stopped after carrying the mark, before replacing the text.
        eq(true, TextCopy.carryMark(from.dir, to.dir, to.privateDir));
        eq(FOLDER, to.look());
        eq(false, to.inside.exists());
        eq(true, Arrays.equals(FIRST, to.folder.bytes));
    }

    private static void temporaryFileMustBeVisible(Phone phone) throws Exception {
        phone.folder.hideTemporary = true;
        eq(null, phone.copy.copy());
        eq(null, phone.folder.name);
        eq(true, phone.inside.exists());
    }

    private static void temporaryFileMustHaveItsName(Phone phone) throws Exception {
        phone.folder.temporaryName = "provider.tmp";
        eq(null, phone.copy.copy());
        eq(List.of(), phone.folder.list());
        eq(true, phone.inside.exists());
    }

    private static void malformedMarkCannotMeanDeletion(Phone phone) throws Exception {
        Files.createDirectories(phone.mark.getParentFile().toPath());
        Files.writeString(phone.mark.toPath(), FIRST.length + "\n1000\ninvalid-digest\n1\n0\n" + NAME);
        eq(INSIDE, phone.look());
        eq(true, phone.inside.exists());
    }

    private static byte[] book(String text) {
        return ("<?xml version=\"1.0\" encoding=\"utf-8\"?><FictionBook><description><title-info><book-title>Book</book-title>"
                + "</title-info></description><body><section><p>" + text + "</p></section></body></FictionBook>")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static final class Phone {
        final File dir, privateDir, mark, inside;
        final Folder folder = new Folder();
        final TextCopy copy;

        Phone(File root, String key) throws IOException {
            dir = new File(new File(root, "texts"), key);
            privateDir = new File(root, "private");
            Files.createDirectories(dir.toPath());
            inside = new File(dir, NAME);
            Files.write(inside.toPath(), FIRST);
            mark = TextCopy.mark(dir, privateDir);
            copy = new TextCopy(folder, dir, privateDir);
        }

        void share() throws IOException { eq(NAME, copy.copy().name()); }

        TextCopy.Look look() { return copy.look(folder.list()).look(); }
    }

    private static final class Folder implements FolderCopy.Folder {
        final String id = "document";
        String name, temporaryName = TextCopy.TEMP;
        byte[] bytes;
        long modified = 1000, size = FIRST.length;
        boolean hideTemporary;
        Runnable beforeAnsweringWhole = () -> {};

        @Override public List<FolderCopy.Document> list() {
            return name == null || hideTemporary && name.equals(temporaryName)
                    ? List.of() : List.of(new FolderCopy.Document(id, name, null, modified, size));
        }
        @Override public byte[] read(String document) throws IOException {
            if (name == null || !id.equals(document)) throw new IOException("Missing document");
            return bytes;
        }
        @Override public String create(String requested, String mime) {
            eq(TextCopy.TEMP, requested);
            name = temporaryName;
            bytes = new byte[0];
            return id;
        }
        @Override public void write(String document, byte[] contents) {
            eq(id, document);
            bytes = contents;
        }
        @Override public String rename(String document, String requested) {
            eq(id, document);
            name = requested;
            return id;
        }
        @Override public void delete(String document) {
            eq(id, document);
            name = null;
        }
        @Override public boolean writable() { return true; }
        @Override public boolean whole(List<FolderCopy.Document> documents) {
            beforeAnsweringWhole.run();
            return true;
        }
    }
}
