package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class FolderAnswersAndPlacesTest {
    private static final String NUMBER = "0123456789abcdef", STAMP = NUMBER + ":123";
    private static final LibraryCatalog.Identity ID = new LibraryCatalog.Identity("storage", "Volume:New/Book");

    public static void main(String[] args) throws Exception {
        phoneOfTheProcess();
        malformedPlaces();
        noWordsInAParagraph();
        audioNames();
        placeFromAnotherGrant();
        movedPlaceMustBelongToTheSameProvider();
        interruptedQuestion();
        providerErrors();
        savedPlaceInAFileStillOpening();
        aJumpFromAShortLastFile();
        System.out.println("FolderAnswersAndPlacesTest: OK");
    }

    private static void phoneOfTheProcess() throws IOException {
        var dir = Files.createTempDirectory("phone-number");
        var saved = dir.resolve("phone");
        try {
            Files.writeString(saved, NUMBER);
            Phone phone = Phone.of(dir.toFile());
            eq(NUMBER, phone.number());
            eq(true, phone == Phone.of(dir.toFile()));
        } finally {
            Files.deleteIfExists(saved);
            Files.delete(dir);
        }
    }

    private static void malformedPlaces() {
        for (String fields : List.of("0\t-1\t0\t5\t", "0\t0\t-1\t5\t", "0\t0\t6\t5\t", "0\t0\t0\t5\tword\nword")) {
            eq(null, AloudPlace.ofLine(STAMP + "\t" + fields));
        }
        eq(new AloudPlace.Found(null, false), AloudPlace.parse("#aloud\t1\n#end\n".getBytes(StandardCharsets.UTF_8)));
        eq(0, new AloudPlace(STAMP, 0, 0, 0, 0, "").percent());
        eq(true, AloudPlace.parse("#aloud\t2\n#end\n".getBytes(StandardCharsets.UTF_8)).foreign());

        eq(Map.of(), FolderPlace.seen(""));
        badArgument(() -> FolderPlace.seen(NUMBER + ":2,"));
        var copy = new FolderPlace.Copy(Map.of(NUMBER, 123L), 123, 2, 3, 8000, "last.mp3");
        eq(null, copy.in(List.of("first.mp3", "second.mp3")));
        eq(new SavedPlaces.Place(0, 8000), copy.in(List.of("last.mp3", "first.mp3")));
    }

    private static void noWordsInAParagraph() {
        Book book = new Book("", "", "en", List.of(
                new Block(Block.PARAGRAPH, 0, "", new int[0]),
                new Block(Block.PARAGRAPH, 0, "The door opened.", new int[0])), List.of());
        AloudText text = new AloudText(book);
        eq("The door opened.\n", text.text);
        eq(1, text.position(0).block);
        eq(null, AloudAbout.quick(() -> null, "book.fb2", 0, 0));
        eq(null, AloudAbout.quick(() -> { throw new SecurityException("Denied"); }, "book.fb2", 0, 0));
        OpenedBook opened = new OpenedBook();
        opened.folder = "Folder name";
        opened.book = new Book(null, "", "en", List.of(), List.of());
        opened.titled();
        eq(opened.folder, opened.title);
    }

    private static void audioNames() {
        eq(false, BookFiles.audio(new BookFiles.Document("playlist", "playlist", "audio/x-mpegurl", 0, 0)));
        eq(true, BookFiles.naturalOrder("chapter02", "chapter09") < 0);
        eq(true, BookFiles.naturalOrder("chapter09", "chapter02") > 0);
        eq(true, BookFiles.naturalOrder("chapter01b", "chapter01c") < 0);
        eq(true, BookFiles.naturalOrder("chapter0", "chapter1") < 0);
        eq(true, BookFiles.naturalOrder("chapter1", "chapter0") > 0);
        eq(true, BookFiles.naturalOrder("chapter1", "chapterA") < 0);
        eq(true, BookFiles.naturalOrder("chapterA", "chapter1") > 0);
    }

    private static void placeFromAnotherGrant() {
        Map<String, Object> saved = new LinkedHashMap<>();
        saved.put("unrelated", 9000L);
        saved.put("other" + SavedPlaces.MS, 9000L);
        saved.put("old" + SavedPlaces.MS, 8000L);
        saved.put("preferred" + SavedPlaces.OPENED, 7L);
        var keys = Map.of("old", ID, "preferred", ID);
        eq("old", LibraryCatalog.positionKey(ID, "preferred", saved, keys::get));
        saved.remove("old" + SavedPlaces.MS);
        saved.put("old" + SavedPlaces.OPENED, 5L);
        eq("preferred", LibraryCatalog.positionKey(ID, "preferred", saved, keys::get));
        saved.remove("preferred" + SavedPlaces.OPENED);
        eq("old", LibraryCatalog.positionKey(ID, "preferred", saved, keys::get));

        var book = new LibraryCatalog.Entry(ID, "access", "preferred", "Book", "", "", 0, 0);
        Map<String, Object> nameOnly = Map.of("preferred" + SavedPlaces.NAME, "first.mp3");
        eq(true, SavedPlaces.hasPosition(nameOnly, "preferred"));
        BookState state = BookState.of(book, null, Map.of("preferred" + SavedPlaces.MS, 8000L));
        eq(BookState.Status.OPENED, state.status());
        eq(8000L, state.progress().ms());
        badArgument(() -> new LibraryFilter(false, false));
    }

    private static void movedPlaceMustBelongToTheSameProvider() {
        var otherProvider = new LibraryCatalog.Identity("other", "Volume:Old/Book");
        var otherName = new LibraryCatalog.Identity("storage", "Volume:Old/Another");
        var moved = new LibraryCatalog.Identity("storage", "Volume:Old/Book");
        var keys = Map.of("foreign", otherProvider, "unrelated", otherName, "previous", moved);
        Map<String, Object> saved = Map.of("foreign.ms", 10L, "unrelated.ms", 20L, "previous.ms", 30L, "unknown.ms", 40L);
        eq(Set.of("previous"), Set.copyOf(LibraryCatalog.movedCandidates(ID, "new", saved, keys::get)));
        eq(null, LibraryCatalog.movedPositionSource(List.of("previous"), Map.of("previous.file", 2), List.of("first.mp3")));
        eq(null, LibraryCatalog.movedPositionSource(List.of("previous"), Map.of("previous.file", -1), List.of("first.mp3")));
        eq(null, LibraryCatalog.movedPositionSource(List.of("previous"), Map.of("previous.file", "first"), List.of("first.mp3")));
        eq("previous", LibraryCatalog.movedPositionSource(List.of("previous"), Map.of("previous.file", 0), List.of("first.mp3")));
    }

    private static void interruptedQuestion() throws IOException {
        var calls = new FolderCalls();
        var release = new CountDownLatch(1);
        Thread.currentThread().interrupt();
        try {
            calls.ask("folder", Long.MAX_VALUE, () -> {
                release.await();
                return "Book";
            });
            throw new AssertionError("An interrupted caller cannot get an answer");
        } catch (InterruptedIOException expected) {
            eq(true, Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
            release.countDown();
        }
    }

    private static void providerErrors() throws IOException {
        eq(true, FolderAnswers.missing(new IOException("Provider failed", new FileNotFoundException("Folder"))));
        eq(true, FolderAnswers.missing(new BookFiles.MissingFolderException(new IOException("Folder"))));
        eq(true, FolderAnswers.missing(new IOException("Provider: java.io.FileNotFoundException: Folder")));
        eq(false, FolderAnswers.missing(new SecurityException("Denied")));
        eq(false, FolderAnswers.missing(null));

        var calls = new FolderCalls();
        Error failure = new AssertionError("Provider failed");
        try {
            calls.ask("error", Long.MAX_VALUE, () -> { throw failure; });
            throw new AssertionError("An error should be propagated");
        } catch (Error thrown) {
            eq(failure, thrown);
        }
        Exception checked = new Exception("Provider failed");
        try {
            calls.ask("checked", Long.MAX_VALUE, () -> { throw checked; });
            throw new AssertionError("A checked exception should be reported");
        } catch (IOException thrown) {
            eq(checked, thrown.getCause());
        }
    }

    private static void savedPlaceInAFileStillOpening() {
        var player = new PlayerPlace();
        var original = new SavedPlaces.Place(0, 1000);
        var saved = new SavedPlaces.Place(1, 4000);
        player.open(original, 2);
        player.seek(1, 3000, 1000, false);
        player.seek(1, saved.ms(), 1000, true);
        player.failed();
        eq(saved, player.toSave(player.ms()));

        player.seek(1, 5000, saved.ms(), true);
        eq(new SavedPlaces.Place(1, 5000), player.toSave(5000));
    }

    private static void aJumpFromAShortLastFile() {
        var player = new PlayerPlace();
        var place = new SavedPlaces.Place(1, 90_000);
        player.open(place, 2);
        player.seek(player.skip(place.ms(), 0, 2000, false), place.ms());
        eq(true, player.resolve(60_000));
        eq(place.ms(), player.ms());

        player.open(place, 2);
        player.seek(player.skip(place.ms(), 0, -2000, false), place.ms());
        eq(true, player.resolve(60_000));
        eq(58_000L, player.ms());
    }

    private static void badArgument(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Bad input was accepted");
        } catch (IllegalArgumentException expected) {}
    }
}
