package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.HeardBook;
import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadheard.Position;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** Which text and which map a folder with audio is opened with, and what is said of it (TEXT-01, 08, 12, 13, 14, SYNC-04, DATA-06). */
final class OpenedBookTest {
    private static final String KEY = "books/Emma", TEXT = "Emma.fb2";
    private static final List<String> NAMES = List.of("1.mp3", "2.mp3");
    private static final long[] SIZES = {10, 20};
    private static File root;
    private static int sequence;

    /** The folder on the phone; every opening looks at it with new eyes, as DocumentFolder does. */
    private static final class Shelf implements OpenedBook.Folder {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        final List<String> noRead = new ArrayList<>();
        OwnCopy own;

        Shelf() { for (int i = 0; i < NAMES.size(); i++) files.put(NAMES.get(i), new byte[(int) SIZES[i]]); }

        @Override public void own(FolderCopy.Document copy) { own.own(copy); }
        @Override public boolean whole(List<FolderCopy.Document> listed) {
            OwnCopy.View view = own.check(listed);
            return TextChange.whole(view.opened(), view.files(), NAMES);
        }
        @Override public boolean sameText(List<FolderCopy.Document> listed) {
            OwnCopy.View view = own.check(listed);
            return !TextChange.changed(view.opened(), view.files(), NAMES);
        }
        @Override public boolean allAudio(List<FolderCopy.Document> listed) { return TextChange.allAudio(listed, NAMES); }
        @Override public List<FolderCopy.Document> list() {
            return files.entrySet().stream().map(f -> new FolderCopy.Document(f.getKey(), f.getKey(), null, 0, f.getValue().length)).toList();
        }
        @Override public byte[] read(String id) throws IOException {
            if (noRead.contains(id)) throw new IOException("read");
            return files.get(id).clone();
        }
        @Override public String create(String name, String mime) { files.put(name, new byte[0]); return name; }
        @Override public void write(String id, byte[] bytes) { files.put(id, bytes.clone()); }
        @Override public String rename(String id, String name) { files.put(name, files.remove(id)); return name; }
        @Override public void delete(String id) { files.remove(id); }
        @Override public boolean writable() { return true; }
    }

    private static final class Phone implements OpenedBook.App {
        final Shelf shelf = new Shelf();
        final File inside = new File(root, "phone" + sequence++), noBackup = new File(inside, "no-backup");
        final List<String> log = new ArrayList<>();
        boolean recognizes = true, noMaps;

        @Override public boolean recognizes() { return recognizes; }
        @Override public HeardBook.Labels labels() {
            return new HeardBook.Labels() {
                @Override public String file(int number) { return "File " + number; }
                @Override public String gap(long ms) { return "gap"; }
            };
        }
        @Override public void restore(FolderCopy copy, Listened<?> sound) throws IOException {
            if (noMaps) throw new IOException("maps");
            copy.restore(sound);
        }
        @Override public void leaveOtherText(FolderCopy copy) throws IOException {
            if (noMaps) throw new IOException("maps");
            copy.leaveOtherText();
        }
        @Override public void log(String what, Exception error) { log.add(what + (error == null ? "" : ": error")); }

        OpenedBook open() {
            log.clear();
            List<FolderCopy.Document> listed = shelf.list();
            BookFiles.Folder files = BookFiles.folder(listed.stream().map(d -> new BookFiles.Document(d.id(), d.name(), null, 0, d.size())).toList());
            shelf.own = new OwnCopy(files.text());
            OpenedBook book = new OpenedBook();
            book.key = KEY;
            book.folder = "Emma, read by Ann";
            book.open(files, listed, shelf, inside, noBackup, this);
            return book;
        }

        File map() { return KeptFiles.map(inside, KEY); }
        File old() { return new File(map().getPath() + ".old"); }

        /** So many words of the text are heard in the book without one. */
        void hears(int count) throws IOException { KeptFiles.write(heard(count), KeptFiles.heard(inside, KEY), noBackup); }

        void adds(String name, String text) throws IOException {
            File dir = KeptFiles.texts(inside, KEY);
            dir.mkdirs();
            Files.write(new File(dir, name).toPath(), text.getBytes(StandardCharsets.UTF_8));
        }

        Phone puts(String name, String text) {
            shelf.files.put(name, text.getBytes(StandardCharsets.UTF_8));
            return this;
        }
    }

    private static String words(int count) {
        String[] common = {"the", "and", "of", "to"};
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) text.append(i == 0 ? "" : " ").append(i % 2 == 0 ? common[i / 2 % 4] : "word" + letters(i));
        return text.toString();
    }

    private static String letters(int i) { return "" + (char) ('a' + i / 26) + (char) ('a' + i % 26); }

    private static String fb2(String title, String words) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><FictionBook><description><title-info><book-title>" + title
                + "</book-title><lang>en</lang></title-info></description><body><section><title><p>Chapter 1</p></title><p>" + words
                + "</p></section></body></FictionBook>";
    }

    private static final String ENGLISH = fb2("Emma", words(200));

    private static HeardText heard(int count) {
        HeardText heard = new HeardText("Emma, read by Ann", NAMES, SIZES);
        List<HeardText.Word> words = new ArrayList<>();
        String[] all = words(200).split(" ");
        for (int i = 0; i < count; i++) words.add(new HeardText.Word("", all[i], "", i * 300L, i * 300L + 200, i * 300L + 200));
        HeardInsides.add(heard, HeardInsides.begin(heard, 0, 0), words, count * 300L, false);
        return heard;
    }

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("opened-book").toFile();
        try {
            withoutText();
            withText();
            mapWithoutRecognition();
            notEnglish();
            troubles();
            added();
            addedAndDamaged();
            textAfterWords();
            textGone();
            noRoomForMaps();
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("OpenedBookTest: OK");
    }

    private static void withoutText() throws Exception {
        Phone p = new Phone();
        OpenedBook book = p.open();
        eq(OpenedBook.Note.NONE, book.told);
        eq("Emma, read by Ann", book.title);
        eq(NAMES, book.names);
        eq(List.of(10L, 20L), List.of(book.sizes[0], book.sizes[1]));
        eq(book.heard, book.sound());
        eq(null, book.live);
        eq(null, book.folderText);
        eq(0L, book.textPrint);   // the words heard are no text of the reader
        eq(KeptFiles.heard(p.inside, KEY), book.liveFile);
        eq(book.liveFile, book.folderCopy.file);
        eq(true, book.heardBook.gapOf(book.book.blocks.size() - 1) != null);
        eq(false, book.added || book.toCopy);

        p.hears(40);
        book = p.open();
        eq(40, book.heard.wordCount());
        eq(true, book.book.blocks.stream().anyMatch(b -> b.text.contains("wordab")));
        eq(true, book.map != null && book.sentences.size() > 0);
        int gap = book.book.blocks.size() - 1;
        eq(null, book.timeOf(new Position(gap, 0)));
        // What is heard later comes with the next text
        List<HeardText.Word> more = List.of(new HeardText.Word("", "Later", "", 60_000, 60_200, 60_200));
        HeardInsides.add(book.heard, HeardInsides.begin(book.heard, 0, 60_000), more, 61_000, false);
        eq(false, book.book.blocks.stream().anyMatch(b -> b.text.contains("Later")));
        OpenedBook.Assembled next = book.assemble(p.labels());
        eq(false, book.heardBook == next.text());
        book.put(next);
        eq(true, book.book.blocks.stream().anyMatch(b -> b.text.contains("Later")));
        eq(true, book.heardBook == next.text() && book.map == next.text().map && book.sentences == next.sentences());

        Phone silent = new Phone();
        silent.recognizes = false;
        book = silent.open();
        eq(OpenedBook.Note.NO_TEXT, book.told);
        eq(null, book.book);
        eq(null, book.sound());
        eq("Emma, read by Ann", book.title);
    }

    private static void withText() {
        Phone p = new Phone().puts(TEXT, ENGLISH);
        OpenedBook book = p.open();
        eq(OpenedBook.Note.NO_SYNC, book.told);
        eq("Emma", book.title);
        eq(FolderText.State.READ, book.folderText);
        eq(book.live, book.sound());
        eq(null, book.heard);
        eq(null, book.map);   // the screen takes it from live
        eq(1, book.chapters.length);
        eq(p.map(), book.liveFile);
        eq(p.map(), book.folderCopy.file);
        eq(TextChange.print(book.book), book.textPrint);
        eq(true, book.textPrint != 0 && book.sentences.size() > 0);
        eq(List.of(), p.log);

        eq("Emma, read by Ann", new Phone().puts(TEXT, fb2(" ", words(200))).open().title);
    }

    private static void mapWithoutRecognition() throws Exception {
        Phone p = new Phone().puts(TEXT, ENGLISH);
        p.recognizes = false;
        OpenedBook book = p.open();
        eq(OpenedBook.Note.NO_SYNC, book.told);
        eq(true, book.book != null);
        eq(true, book.sound() == null && book.liveFile == null && book.folderCopy == null && book.chapters == null);
        // A map of another phone serves here too
        p.recognizes = true;
        OpenedBook there = p.open();
        KeptFiles.write(mapped(there), p.map(), p.noBackup);
        p.recognizes = false;
        book = p.open();
        eq(60, book.live.snapshot().size());
        eq(true, book.liveFile != null && book.folderCopy != null && book.chapters != null);
    }

    private static LiveMap mapped(OpenedBook book) {
        heard(60).fill(book.live);
        return book.live;
    }

    private static void notEnglish() throws Exception {
        Phone p = new Phone().puts(TEXT, ENGLISH);
        KeptFiles.write(mapped(p.open()), p.map(), p.noBackup);
        p.puts(TEXT, fb2("Эмма", "Эмма Вудхаус, красавица, умница, богачка ".repeat(20)));
        OpenedBook book = p.open();
        eq(OpenedBook.Note.NO_SYNC, book.told);
        eq("Эмма", book.title);
        eq(null, book.sound());
        eq(null, book.liveFile);
        eq(true, p.old().isFile() && !p.map().isFile());   // the map of the text before is put by
    }

    private static void troubles() throws Exception {
        Phone p = new Phone().puts(TEXT, ENGLISH);
        KeptFiles.write(mapped(p.open()), p.map(), p.noBackup);
        p.shelf.files.remove(TEXT);
        p.puts("Emma.epub", "%PDF-1.7");
        OpenedBook book = p.open();
        eq(OpenedBook.Note.BROKEN, book.told);
        eq(true, book.told.trouble());
        eq(FolderText.State.BROKEN, book.folderText);
        eq(book.heard, book.sound());   // a book without a text
        eq(true, book.heard != null);
        eq("Emma, read by Ann", book.title);
        eq(List.of("text of the folder: error"), p.log);
        eq(true, p.map().isFile());   // the text may be sent once more, whole
        p.recognizes = false;
        book = p.open();
        eq(OpenedBook.Note.BROKEN, book.told);
        eq(null, book.sound());

        p.recognizes = true;
        p.shelf.files.remove("Emma.epub");
        p.puts(TEXT, ENGLISH).shelf.noRead.add(TEXT);
        book = p.open();
        eq(OpenedBook.Note.UNREAD, book.told);
        eq(true, book.told.trouble());
        eq(null, book.sound());   // the next opening may go well: the words are not written down instead
        eq(null, book.book);
        eq(true, p.map().isFile());
        for (var note : List.of(OpenedBook.Note.NONE, OpenedBook.Note.NO_SYNC, OpenedBook.Note.NO_TEXT)) eq(false, note.trouble());
    }

    private static void added() throws Exception {
        Phone p = new Phone();
        p.adds(TEXT, ENGLISH);
        OpenedBook book = p.open();
        eq(true, book.added && book.toCopy);
        eq(true, book.sentences.size() > 0);
        eq(null, book.folderText);
        eq("Emma", book.title);
        eq(OpenedBook.Note.NO_SYNC, book.told);
        eq(book.live, book.sound());
        eq(true, book.live != null);
        eq(null, p.shelf.own.text());
        // It is in the folder now, and the book is read from inside the app all the same
        FolderCopy.Document copy = new TextCopy(p.shelf, KeptFiles.texts(p.inside, KEY), p.noBackup).copy();
        eq(TEXT, copy.name());
        KeptFiles.write(mapped(p.open()), p.map(), p.noBackup);
        p.shelf.noRead.add(TEXT);
        book = p.open();
        eq(true, book.added && !book.toCopy);
        eq(null, book.folderText);
        eq(TEXT, p.shelf.own.text().name());
        eq(60, book.live.snapshot().size());
        // "Remove the text" puts its map by
        File kept = p.map();
        book.leaveText(p.shelf, p.inside, p.noBackup, p);
        eq(true, p.old().isFile() && !kept.isFile());
        eq(60, p.open().live.snapshot().size());
        // The reader takes the copy away: the text goes, the map with it
        p.shelf.noRead.clear();
        p.shelf.files.remove(TEXT);
        book = p.open();
        eq(false, book.added);
        eq(true, book.heard != null);
        eq(true, p.old().isFile() && !p.map().isFile());
    }

    private static void addedAndDamaged() throws Exception {
        Phone p = new Phone().puts(TEXT, ENGLISH);
        KeptFiles.write(mapped(p.open()), p.map(), p.noBackup);
        p.shelf.files.remove(TEXT);
        p.adds("Emma.epub", "%PDF-1.7");
        OpenedBook book = p.open();
        eq(false, book.added || book.toCopy);
        eq(OpenedBook.Note.NONE, book.told);
        eq(true, book.heard != null && book.live == null);
        eq(List.of("added text: error"), p.log);
        eq(true, p.map().isFile());   // the text is there, it is only not read
    }

    private static void textAfterWords() throws Exception {
        Phone p = new Phone();
        p.hears(120);
        eq(120, p.open().heard.wordCount());
        p.puts(TEXT, ENGLISH);
        OpenedBook book = p.open();
        eq(120, book.live.snapshot().size());
        eq(List.of("words heard before: 120 of 120 found in the text"), p.log);
        eq(true, p.map().isFile());   // written at once
        book = p.open();
        eq(120, book.live.snapshot().size());
        eq(List.of(), p.log);   // and not looked for again
        eq(120, book.live.snapshot().size());
    }

    private static void textGone() throws Exception {
        Phone p = new Phone().puts(TEXT, ENGLISH);
        KeptFiles.write(mapped(p.open()), p.map(), p.noBackup);
        p.shelf.files.remove(TEXT);
        eq(true, p.open().heard != null);
        eq(true, p.old().isFile() && !p.map().isFile());
        p.puts(TEXT, ENGLISH);
        eq(60, p.open().live.snapshot().size());   // it is back with its map
    }

    private static void noRoomForMaps() {
        Phone p = new Phone().puts(TEXT, ENGLISH);
        p.noMaps = true;
        OpenedBook book = p.open();
        eq(true, book.live != null && book.book != null);
        eq(List.of("saved map: error", "map of the earlier text: error", "words heard before: error"), p.log);
        p.shelf.files.remove(TEXT);
        book = p.open();
        eq(true, book.heard != null && book.heardBook != null);
        eq(List.of("map of the earlier text: error", "saved map: error"), p.log);
    }
}
