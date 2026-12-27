package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.HeardText;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Where the files of a book are inside the app, and that one is written whole or not at all; the number of the phone; what was saved of a place. */
final class KeptFilesTest {
    private static final String KEY = "content://books/tree/primary%3ABooks%2FEmma";

    public static void main(String[] args) throws Exception {
        names();
        write();
        phone();
        saved();
        addedFile();
        System.out.println("KeptFilesTest: ok");
    }

    /** The phones have files under these names: another name and the book has lost them. */
    private static void names() {
        File files = new File("files");
        eq(new File("files/livemap/db840689a23984f9d102.tsv"), KeptFiles.map(files, KEY));
        eq(new File("files/heard/db840689a23984f9d102.tsv"), KeptFiles.heard(files, KEY));
        eq(new File("files/texts/db840689a23984f9d102"), KeptFiles.texts(files, KEY));
    }

    private static HeardText heard() { return new HeardText("Emma", List.of("1.mp3"), new long[]{1000}); }

    private static void write() throws IOException {
        File root = Files.createTempDirectory("kept").toFile(), file = KeptFiles.heard(root, KEY), noBackup = new File(root, "no-backup");
        KeptFiles.write(heard(), file, noBackup);   // the folders are made
        try (InputStream in = Files.newInputStream(file.toPath())) { eq(true, heard().read(in)); }
        byte[] before = Files.readAllBytes(file.toPath());
        File noRoom = new File(root, "no-room");
        eq(true, noRoom.createNewFile());   // a file where the folder of the unfinished ones should be
        boolean refused = false;
        try { KeptFiles.write(new HeardText("Other", List.of("2.mp3"), new long[]{5}), file, noRoom); } catch (IOException e) { refused = true; }
        eq(true, refused);
        eq(true, java.util.Arrays.equals(before, Files.readAllBytes(file.toPath())));   // the one before stays
        File taken = new File(root, "taken");
        eq(true, new File(taken, "inside").mkdirs());   // cannot be replaced
        boolean failed = false;
        try { KeptFiles.write(heard(), taken, noBackup); } catch (IOException e) { failed = true; }
        eq(true, failed);
        eq(0, FolderCopy.privateFile(noBackup, taken, ".tmp").getParentFile().list().length);   // nothing unfinished stays
    }

    private static void phone() throws IOException {
        File noBackup = Files.createTempDirectory("phone").toFile(), file = new File(noBackup, "phone");
        String number = new Phone(noBackup).number();
        eq(true, number.matches("[0-9a-f]{16}"));
        eq(number, new Phone(noBackup).number());   // the app was closed and opened
        Files.write(file.toPath(), "damaged".getBytes(StandardCharsets.UTF_8));
        String other = new Phone(noBackup).number();
        eq(true, other.matches("[0-9a-f]{16}"));
        eq(other, new Phone(noBackup).number());
    }

    private static void saved() {
        eq("readalong", SavedPlaces.PREFS);
        eq(false, SavedPlaces.hasPosition(java.util.Map.of("k.opened", 5L), "k"));
        eq(true, SavedPlaces.hasPosition(java.util.Map.of("k.ms", 5L), "k"));
        eq(new LibraryCatalog.Progress(0, 0, true, 0), SavedPlaces.progress(java.util.Map.of("k.file", -1, "k.ms", -5L), "k"));
        eq(new LibraryCatalog.Progress(0, 0, false, 0), SavedPlaces.progress(java.util.Map.of("other.file", 1), "k"));
        eq(null, AloudPlace.saved(java.util.Map.of(), "k"));
        eq(null, AloudPlace.saved(java.util.Map.of("k.place", 7), "k"));
        AloudPlace place = new AloudPlace("0123456789abcdef:12", 1, 2, 3, 10, "a b");
        eq(place, AloudPlace.saved(java.util.Map.of("k" + ".place", place.line()), "k"));
    }

    /** Said by the size of what was heard: a little is no reason to refuse a text. */
    private static void addedFile() {
        eq(true, AddedFile.belong(300, 0));
        eq(false, AddedFile.belong(301, 60));
        eq(true, AddedFile.belong(305, 61));
        eq(null, AddedFile.of(new File("no such folder")));
    }
}
