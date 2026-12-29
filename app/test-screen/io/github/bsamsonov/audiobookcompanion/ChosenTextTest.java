package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.KeptFiles;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.net.Uri;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Adding a book text to a sound-only folder and removing it again, on the real screen. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi", shadows = TestApp.RunsTheModel.class)
public class ChosenTextTest {
    private static final String OAK = "Oak", ELM = "Elm", ELM_TITLE = "Elm Notes", ELM_TEXT = "The elm stood by the river.";
    private static final String CONTENTS = "☰ Contents", ADD = "+ Add the book: EPUB or FB2", REMOVE = "Remove the added book";
    private static final String CHECKING = "Comparing the book with the voice…";
    private static final String LIVE_OFFER = "No sync map. Tap here";
    private static final String MISMATCH = "This text does not match the voice. The recognized text stays.";
    private static final String BROKEN = "The file is damaged or is not a book.";
    private static final String REMOVE_FAILED = "The book was not removed: the app cannot delete its file in the folder now. Try again later.";

    private TestApp app;
    private File staging;
    private final List<File> refused = new ArrayList<>();

    @Before public void create() throws IOException {
        app = new TestApp();
        ChosenTextFiles.install();
        staging = Files.createTempDirectory("chosen-text").toFile();
    }

    @After public void clean() {
        for (File f : refused) TestFolders.access(f, true);
        refused.clear();
        ChosenTextFiles.reset();
    }

    private File heardFolder(String name, boolean many) throws IOException {
        File folder = app.folder(name, TestApp.SOUND);
        if (many) ChosenTextFiles.heardMany(folder);
        else NoTextTest.heardBefore(folder);
        return folder;
    }

    /** A second book with its own text and no sync map, so it has a non-empty status line. */
    private File elmWithoutMap() throws IOException {
        File elm = app.folder(ELM, TestApp.SOUND);
        TestBooks.epub(new File(elm, "Elm.epub"), ELM_TITLE, ELM_TEXT.repeat(20));
        return elm;
    }

    private Uri demoEpub(String name) throws IOException {
        File file = new File(staging, name);
        Files.copy(Path.of("demo", TestApp.TEXT), file.toPath());
        return ChosenTextFiles.put(name, file);
    }

    private Uri customEpub(String name, String title, String paragraph) throws IOException {
        File file = new File(staging, name);
        TestBooks.epub(file, title, paragraph);
        return ChosenTextFiles.put(name, file);
    }

    private Uri brokenEpub(String name) throws IOException {
        File file = new File(staging, name);
        Files.write(file.toPath(), new byte[]{'P', 'K', 3, 4, 0, 1, 2, 3});
        return ChosenTextFiles.put(name, file);
    }

    private int startAddNow() {
        ChosenTextFiles.pressNow(app, CONTENTS);
        ChosenTextFiles.pressNow(app, ADD);
        return app.asked();
    }

    private void openFolderNow(String folder) {
        ChosenTextFiles.pressNow(app, "Books");
        ChosenTextFiles.pressNow(app, "Choose folder");
        app.answerFolder(app.asked(), folder);
    }

    private void openFolder(String folder) {
        app.press("Books");
        app.press("Choose folder");
        app.answerFolder(app.asked(), folder);
        app.settle();
    }

    private void addDemoText() throws IOException {
        Uri uri = demoEpub(TestApp.TEXT);
        int req = startAddNow();
        ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, uri);
        app.settle();
        assertTrue("added text: " + app.shown(), app.reads("To Sherlock Holmes"));
    }

    // ---------------------------------------------------------------- 1. another book opened while comparing

    /** TEXT-10: refusal for A arrives over B with A's title; B keeps its text and status line. */
    @Test public void refusalOverAnotherBookNamesTheFirstAndKeepsTheSecond() throws IOException {
        heardFolder(OAK, true);
        elmWithoutMap();
        Uri wrong = customEpub("wrong.epub", "Wrong", "The ship sailed to the harbor and the crew of the boat waited. ".repeat(30));
        app.lastBook(OAK);
        app.start();

        int req = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold("wrong.epub")) {
            ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, wrong);
            hold.waiting();
            assertTrue("checking status: " + app.shown(), app.reads(CHECKING));

            openFolderNow(ELM);
            app.until("Elm on screen with status", () -> app.shows(ELM_TITLE) && app.reads(ELM_TEXT) && app.reads(LIVE_OFFER));
        }
        app.settle();

        assertTrue("title of A and refusal: " + app.dialog(), app.dialog().contains(OAK) && app.dialog().contains(MISMATCH));
        app.press("OK");
        assertTrue("B stays: " + app.shown(), app.shows(ELM_TITLE));
        assertTrue("B text: " + app.shown(), app.reads(ELM_TEXT));
        assertTrue("B status: " + app.shown(), app.reads(LIVE_OFFER));
    }

    /** TEXT-10: success for A arrives over B; B stays on screen, and A opened again has the added text. */
    @Test public void successOverAnotherBookKeepsTheSecondAndUpdatesTheFirst() throws IOException {
        File oak = heardFolder(OAK, false);
        elmWithoutMap();
        Uri text = demoEpub(TestApp.TEXT);
        app.lastBook(OAK);
        app.start();

        int req = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold(TestApp.TEXT)) {
            ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, text);
            hold.waiting();
            assertTrue("checking status: " + app.shown(), app.reads(CHECKING));

            openFolderNow(ELM);
            app.until("Elm on screen with status", () -> app.shows(ELM_TITLE) && app.reads(ELM_TEXT) && app.reads(LIVE_OFFER));
        }
        app.settle();

        assertTrue("no dialog: " + app.dialog(), app.dialog().isEmpty());
        assertTrue("B stays: " + app.shown(), app.shows(ELM_TITLE));
        assertTrue("B text: " + app.shown(), app.reads(ELM_TEXT));
        assertTrue("B status: " + app.shown(), app.reads(LIVE_OFFER));

        openFolder(OAK);
        assertTrue("A has book text: " + app.shown(), app.reads("To Sherlock Holmes"));
        assertFalse("recognized text gone: " + app.shown(), app.reads("Alpha bravo"));
        assertTrue("copied into folder", new File(oak, TestApp.TEXT).isFile());
    }

    // ---------------------------------------------------------------- 2. two texts chosen one after another

    /** TEXT-10: first fits, so the second is ignored and nothing is said about it. */
    @Test public void secondTextIsIgnoredWhenTheFirstFits() throws IOException {
        heardFolder(OAK, false);
        Uri first = customEpub("first.epub", "First Book", "The first text of the book stands here and waits to be read.");
        Uri second = customEpub("second.epub", "Second Book", "The second text of the book must not appear to the reader.");
        app.lastBook(OAK);
        app.start();

        int req1 = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold("first.epub")) {
            ChosenTextFiles.answerTextNow(app, req1, Activity.RESULT_OK, first);
            hold.waiting();

            int req2 = startAddNow();
            ChosenTextFiles.answerTextNow(app, req2, Activity.RESULT_OK, second);
            assertTrue("still checking: " + app.shown(), app.reads(CHECKING));
        }
        app.settle();

        assertTrue("nothing said: " + app.dialog(), app.dialog().isEmpty());
        assertNull("no toast", ShadowToast.getLatestToast());
        assertTrue("first text applied: " + app.shown(), app.reads("The first text of the book stands here"));
        assertFalse("second text not applied: " + app.shown(), app.reads("The second text"));
        assertEquals("second file never opened", 0, ChosenTextFiles.opens("second.epub"));
    }

    /** TEXT-10: first is refused, so the second is added automatically. */
    @Test public void secondTextIsAddedWhenTheFirstIsRefused() throws IOException {
        File oak = heardFolder(OAK, false);
        Uri first = brokenEpub("first.epub");
        Uri second = demoEpub("second.epub");
        app.lastBook(OAK);
        app.start();

        int req1 = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold("first.epub")) {
            ChosenTextFiles.answerTextNow(app, req1, Activity.RESULT_OK, first);
            hold.waiting();

            int req2 = startAddNow();
            ChosenTextFiles.answerTextNow(app, req2, Activity.RESULT_OK, second);
        }
        app.settle();

        assertTrue("refusal of first: " + app.dialog(), app.dialog().contains(BROKEN));
        app.press("OK");
        assertTrue("second text added: " + app.shown(), app.reads("To Sherlock Holmes"));
        assertTrue("second copied into folder", new File(oak, "second.epub").isFile());
    }

    // ---------------------------------------------------------------- 3. screen recreated while comparing

    /** TEXT-10: recreate while comparing keeps the status and shows the text once it finishes. */
    @Test public void recreateWhileComparingShowsTheStatusAndThenTheText() throws IOException {
        heardFolder(OAK, false);
        Uri text = demoEpub(TestApp.TEXT);
        app.lastBook(OAK);
        app.start();

        ReadAlongActivity before = app.activity();
        int req = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold(TestApp.TEXT)) {
            ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, text);
            hold.waiting();
            assertTrue("checking before recreate: " + app.shown(), app.reads(CHECKING));

            ChosenTextFiles.recreateNow(app);
            assertNotSame(before, app.activity());
            assertTrue("no interrupted dialog: " + app.dialog(), app.dialog().isEmpty());
            assertTrue("checking after recreate: " + app.shown(), app.reads(CHECKING));
        }
        app.settle();

        assertTrue("no dialog: " + app.dialog(), app.dialog().isEmpty());
        assertFalse("checking cleared: " + app.shown(), app.reads(CHECKING));
        assertTrue("book text appeared: " + app.shown(), app.reads("To Sherlock Holmes"));
    }

    /** TEXT-10: recreate while comparing keeps the status and shows the refusal once it finishes. */
    @Test public void recreateWhileComparingShowsTheRefusal() throws IOException {
        heardFolder(OAK, false);
        Uri bad = brokenEpub("bad.epub");
        app.lastBook(OAK);
        app.start();

        ReadAlongActivity before = app.activity();
        int req = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold("bad.epub")) {
            ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, bad);
            hold.waiting();

            ChosenTextFiles.recreateNow(app);
            assertNotSame(before, app.activity());
            assertTrue("no interrupted dialog: " + app.dialog(), app.dialog().isEmpty());
            assertTrue("checking after recreate: " + app.shown(), app.reads(CHECKING));
        }
        app.settle();

        assertTrue("refusal shown: " + app.dialog(), app.dialog().contains(BROKEN));
        assertFalse("no book title over same book: " + app.dialog(), app.dialog().contains(OAK));
        app.press("OK");
        assertFalse("checking cleared: " + app.shown(), app.reads(CHECKING));
        assertTrue("recognized text stays: " + app.shown(), app.reads("Alpha bravo"));
    }

    // ---------------------------------------------------------------- 4. removing: No and Yes

    /** TEXT-17: No keeps text, folder copy, map and place; Yes restores recognized text and leaves reader's file whole. */
    @Test public void removingNoKeepsEverythingAndYesRestoresRecognizedText() throws IOException {
        File oak = heardFolder(OAK, false);
        File readerFile = new File(oak, "notes.txt");
        Files.writeString(readerFile.toPath(), "reader notes");
        app.lastBook(OAK);
        app.start();
        addDemoText();

        app.press("Play");
        app.pass(15_000);
        app.press("Pause");
        long at = app.player().ms();
        String key = app.player().key();
        File copy = new File(oak, TestApp.TEXT);
        File map = KeptFiles.map(app.context.getFilesDir(), key);
        assertTrue("copy in folder", copy.isFile());
        assertTrue("map exists", map.isFile());

        app.press(CONTENTS);
        app.press(REMOVE);
        assertTrue("question: " + app.dialog(), app.dialog().stream().anyMatch(t -> t.startsWith("Remove the text you added")));
        app.press("No");

        assertTrue("text stays: " + app.shown(), app.reads("To Sherlock Holmes"));
        assertTrue("copy stays", copy.isFile());
        assertTrue("map stays", map.isFile());
        assertEquals("place stays", at, app.player().ms(), 200);
        assertEquals("saved place stays", at, app.savedMs(OAK), 200);

        app.press(CONTENTS);
        app.press(REMOVE);
        app.press("Yes");

        assertTrue("recognized text back: " + app.shown(), app.reads("Alpha bravo"));
        assertFalse("added text gone: " + app.shown(), app.reads("To Sherlock Holmes"));
        assertFalse("copy gone", copy.exists());
        assertFalse("map gone", map.exists());
        assertEquals("reader file whole", "reader notes", Files.readString(readerFile.toPath()));
    }

    // ---------------------------------------------------------------- 5. folder refuses to delete its copy

    /** TEXT-15: when the folder refuses deletion, a toast says so and the book stays and plays on. */
    @Test public void unremovableFileKeepsTheBookAndPlaysOn() throws IOException {
        File oak = heardFolder(OAK, false);
        app.lastBook(OAK);
        app.start();
        addDemoText();

        app.press("Play");
        app.pass(5_000);
        assertTrue("playing", app.player().playing());
        long before = app.player().ms();

        File copy = new File(oak, TestApp.TEXT);
        refused.add(copy);
        TestFolders.access(copy, false);

        app.press(CONTENTS);
        app.press(REMOVE);
        app.press("Yes");

        assertEquals(REMOVE_FAILED, ShadowToast.getTextOfLatestToast());
        assertTrue("added text stays: " + app.shown(), app.reads("To Sherlock Holmes"));
        assertTrue("copy stays", copy.isFile());
        assertTrue("still playing", app.player().playing());
        app.pass(2_000);
        assertEquals("plays on", before + 2_000, app.player().ms(), 300);
    }

    // ---------------------------------------------------------------- 6. another book opened before removal finishes

    /** Opening another book after Yes, before the folder answers, keeps that book; reopening the first shows recognized text. */
    @Test public void openingAnotherBookDuringRemovalKeepsItAndReopeningShowsRecognizedText() throws IOException {
        File oak = heardFolder(OAK, false);
        elmWithoutMap();
        app.lastBook(OAK);
        app.start();
        addDemoText();

        app.press(CONTENTS);
        app.press(REMOVE);
        try (TestFolders.Listing answer = TestFolders.holdFiles(oak)) {
            ChosenTextFiles.pressNow(app, "Yes");
            answer.waiting();

            openFolderNow(ELM);
            app.until("Elm on screen", () -> app.shows(ELM_TITLE) && app.reads(ELM_TEXT));
        }
        app.settle();

        assertTrue("Elm stays: " + app.shown(), app.shows(ELM_TITLE) && app.reads(ELM_TEXT));
        assertFalse("Oak copy gone", new File(oak, TestApp.TEXT).exists());

        openFolder(OAK);
        assertTrue("Oak shows recognized text: " + app.shown(), app.reads("Alpha bravo"));
        assertFalse("Oak added text gone: " + app.shown(), app.reads("To Sherlock Holmes"));
    }

    // ---------------------------------------------------------------- 7. system picker closed without a choice

    /** Closing the picker without choosing says and changes nothing, and a text can still be chosen afterwards. */
    @Test public void cancelledPickerChangesNothingAndAllowsAnotherChoice() throws IOException {
        File oak = heardFolder(OAK, false);
        Uri text = demoEpub(TestApp.TEXT);
        app.lastBook(OAK);
        app.start();

        int req1 = startAddNow();
        ChosenTextFiles.answerTextNow(app, req1, Activity.RESULT_CANCELED, null);
        app.settle();
        assertTrue("nothing said: " + app.dialog(), app.dialog().isEmpty());
        assertNull("no toast", ShadowToast.getLatestToast());
        assertFalse("not checking: " + app.shown(), app.reads(CHECKING));
        assertTrue("recognized stays: " + app.shown(), app.reads("Alpha bravo"));
        assertFalse("nothing copied", new File(oak, TestApp.TEXT).exists());

        int req2 = startAddNow();
        ChosenTextFiles.answerTextNow(app, req2, Activity.RESULT_CANCELED, text);
        app.settle();
        assertTrue("still nothing said: " + app.dialog(), app.dialog().isEmpty());
        assertTrue("recognized still stays: " + app.shown(), app.reads("Alpha bravo"));
        assertFalse("still nothing copied", new File(oak, TestApp.TEXT).exists());

        int req3 = startAddNow();
        ChosenTextFiles.answerTextNow(app, req3, Activity.RESULT_OK, text);
        app.settle();
        assertTrue("chosen afterwards works: " + app.shown(), app.reads("To Sherlock Holmes"));
        assertTrue("copied into folder", new File(oak, TestApp.TEXT).isFile());
    }

    // ---------------------------------------------------------------- 8. the row in Contents

    /** Contents footer: Add for sound only, Remove for an added book (even without chapters), neither for folder text or broken text. */
    @Test public void contentsFooterMatchesTheKindOfText() throws IOException {
        heardFolder(OAK, false);
        app.folder("WithText", TestApp.SOUND, TestApp.TEXT, TestApp.MAP);
        File broken = heardFolder("BrokenText", false);
        Files.write(new File(broken, "broken.epub").toPath(), new byte[]{'P', 'K', 3, 4, 0, 1, 2, 3});
        Uri flat = customEpub("flat.epub", "Flat Book", "The text of the flat book stands here and waits to be read.");
        app.lastBook(OAK);
        app.start();

        app.press(CONTENTS);
        assertTrue("sound only shows Add: " + app.shown(), app.shows(ADD));
        assertFalse("sound only hides Remove: " + app.shown(), app.shows(REMOVE));
        ChosenTextFiles.pressNow(app, ADD);
        ChosenTextFiles.answerTextNow(app, app.asked(), Activity.RESULT_OK, flat);
        app.settle();

        app.press(CONTENTS);
        assertTrue("added book shows Remove: " + app.shown(), app.shows(REMOVE));
        assertFalse("added book hides Add: " + app.shown(), app.shows(ADD));
        app.press("Back");

        openFolder("WithText");
        app.press(CONTENTS);
        assertTrue("contents opened: " + app.shown(), app.shows("Contents"));
        assertFalse("folder text hides Add: " + app.shown(), app.shows(ADD));
        assertFalse("folder text hides Remove: " + app.shown(), app.shows(REMOVE));
        app.press("Back");

        openFolder("BrokenText");
        app.press(CONTENTS);
        assertTrue("contents opened: " + app.shown(), app.shows("Contents"));
        assertFalse("broken folder text hides Add: " + app.shown(), app.shows(ADD));
        assertFalse("broken folder text hides Remove: " + app.shown(), app.shows(REMOVE));
    }

    // ---------------------------------------------------------------- screen gone while comparing

    /** Even when the screen is destroyed while comparing, the kept book is outdated so the next screen shows the added text. */
    @Test public void addedWhileScreenIsGoneUpdatesKeptBook() throws IOException {
        heardFolder(OAK, false);
        Uri text = demoEpub(TestApp.TEXT);
        app.lastBook(OAK);
        app.start();

        int req = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold(TestApp.TEXT)) {
            ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, text);
            hold.waiting();
            ChosenTextFiles.destroyNow(app);
        }
        app.settle();

        app.start();
        assertTrue("new screen reads added text: " + app.shown(), app.reads("To Sherlock Holmes"));
        assertFalse("stale kept text gone: " + app.shown(), app.reads("Alpha bravo"));
    }

    /** The refusal comes when no screen is there: nothing is opened over a screen that is gone. */
    @Test public void refusalWithoutAScreenIsNotShown() throws IOException {
        heardFolder(OAK, false);
        Uri bad = brokenEpub("bad.epub");
        app.lastBook(OAK);
        app.start();

        int req = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold("bad.epub")) {
            ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, bad);
            hold.waiting();
            ChosenTextFiles.destroyNow(app);
        }
        app.settle();
        assertTrue("nothing said: " + app.dialog(), app.dialog().isEmpty());

        app.start();
        assertTrue("nor later: " + app.dialog(), app.dialog().isEmpty());
        assertTrue("recognized text stays: " + app.shown(), app.reads("Alpha bravo"));
    }

    /** TEXT-10: the app is left by Back and opened again while the text is compared: that is not an interrupted comparison. */
    @Test public void newScreenDoesNotCallARunningComparisonInterrupted() throws IOException {
        heardFolder(OAK, false);
        Uri text = demoEpub(TestApp.TEXT);
        app.lastBook(OAK);
        app.start();

        int req = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold(TestApp.TEXT)) {
            ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, text);
            hold.waiting();
            ChosenTextFiles.destroyNow(app);
            ChosenTextFiles.startNow(app);
            assertTrue("not interrupted: " + app.dialog(), app.dialog().isEmpty());
        }
        app.settle();

        assertTrue("nothing said: " + app.dialog(), app.dialog().isEmpty());
        assertTrue("the text appears: " + app.shown(), app.reads("To Sherlock Holmes"));
    }

    /** An interrupted comparison left from a dead process is reported once on the next start. */
    @Test public void interruptedAdditionIsReportedOnceAfterProcessDeath() throws IOException {
        heardFolder(OAK, false);
        app.lastBook(OAK);
        app.start();
        String key = app.player().key();
        app.die();

        AddedText.begin(app.context, key);
        app.start();
        assertTrue("interrupted message: " + app.dialog(),
                app.dialog().stream().anyMatch(t -> t.startsWith("The text was not added: the app was closed")));
        app.press("OK");

        app.recreate();
        assertTrue("reported only once: " + app.dialog(), app.dialog().isEmpty());
    }

    /** What the test above puts by hand is left by the screen itself, before the file is read. */
    @Test public void aSignForTheNextProcessIsLeftWhileComparing() throws IOException {
        heardFolder(OAK, false);
        Uri text = demoEpub(TestApp.TEXT);
        app.lastBook(OAK);
        app.start();

        int req = startAddNow();
        try (ChosenTextFiles.Hold hold = ChosenTextFiles.hold(TestApp.TEXT)) {
            ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, text);
            hold.waiting();
            assertTrue("a process that died now would tell it", AddedText.interrupted(app.context, null));
        }
        app.settle();
        assertTrue("the text is added: " + app.shown(), app.reads("To Sherlock Holmes"));
        assertFalse("no sign is left", AddedText.interrupted(app.context, null));
    }

    // ---------------------------------------------------------------- the book is left while the window of the system is open

    /** TEXT-09: a text whose book is not open any more is refused once and forgotten: its book does not get it later. */
    @Test public void aTextWithoutItsBookIsRefusedOnceAndForgotten() throws IOException {
        File oak = heardFolder(OAK, false);
        elmWithoutMap();
        Uri text = demoEpub(TestApp.TEXT);
        app.lastBook(OAK);
        app.start();

        int req = startAddNow();
        openFolder(ELM);
        ChosenTextFiles.answerTextNow(app, req, Activity.RESULT_OK, text);
        app.settle();
        assertTrue("said: " + app.dialog(), app.dialog().stream().anyMatch(t -> t.startsWith("The text was not added: its book is no longer open")));
        app.press("OK");

        openFolder(OAK);
        assertTrue("said only once: " + app.dialog(), app.dialog().isEmpty());
        assertTrue("the recognized text stays: " + app.shown(), app.reads("Alpha bravo"));
        assertFalse("no copy in the folder", new File(oak, TestApp.TEXT).exists());
        assertEquals("the file was not read", 0, ChosenTextFiles.opens(TestApp.TEXT));
    }
}
