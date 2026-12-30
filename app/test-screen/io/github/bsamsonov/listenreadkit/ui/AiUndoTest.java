package io.github.bsamsonov.listenreadkit.ui;

import io.github.bsamsonov.listenreadkit.core.OwnTranslations;
import io.github.bsamsonov.listenreadkit.core.TargetLang;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The card tells that a translation has come from ChatGPT, and Undo takes it back. */
@RunWith(RobolectricTestRunner.class)
public class AiUndoTest {
    private static final String SENTENCE = "The cobalt sky.";
    private static final String COBALT = "кобальт", COLOR = "синий цвет", ANSWER = "синий кобальт", FORMER = "мой кобальт";
    private static final String ADDED = "Added from ChatGPT", OWN = "Own translation";

    private TestSource source;
    private TestAnki anki;
    private TestCard card;

    @Before public void setUp() {
        source = new TestSource();
        anki = TestAnki.install(TestCard.DECK, TestCard.MODEL);
        card = new TestCard(source, anki);
    }

    @After public void tearDown() { card.tearDown(); }

    @Test public void undoTakesTheTranslationBackWithoutAQuestion() throws IOException {
        cobalt();
        List<String> before = card.shown();
        answer(ANSWER);
        assertTrue(card.shows(ADDED));
        assertFalse(card.shows(OWN));

        undo();
        assertEquals(before, card.shown());
        assertEquals(List.of(COBALT), card.chosen());
        assertNull(stored("cobalt"));
    }

    @Test public void afterUndoChatGptMayBeAskedAgain() throws IOException {
        cobalt();
        answer(ANSWER);
        undo();
        answer("синева");
        assertTrue(card.shows("Undo"));
        assertEquals(List.of("синева"), card.chosen());
        assertEquals("синева", stored("cobalt"));
    }

    @Test public void undoOfAWordTheDictionaryLacksBringsTheEmptyFieldBack() throws IOException {
        source.returnNullLookup = true;
        card.openAndSettle("quasar", "A bright quasar shone.");
        List<String> before = card.shown();
        answer("квазар");
        undo();
        assertEquals(before, card.shown());
        assertEquals("", card.fieldText());
        assertNull(stored("quasar"));
    }

    @Test public void undoOfAPhrase() throws IOException {
        source.returnNullLookup = true;
        card.openAndSettle("bright quasar", "A bright quasar shone.");
        List<String> before = card.shown();
        answer("яркий квазар");
        assertEquals("яркий квазар", stored("bright quasar"));
        undo();
        assertEquals(before, card.shown());
        assertNull(stored("bright quasar"));
    }

    @Test public void anEditMakesItTheReadersOwn() {
        cobalt();
        answer(ANSWER);
        card.press("Edit translation");
        assertFalse(card.shows("Undo"));
        card.type("совсем синий");
        card.press("Done");
        card.settleWorker();
        assertFalse(card.shows("Undo"));
        assertFalse(card.shows(ADDED));
        assertTrue(card.shows(OWN));
    }

    @Test public void aCancelledEditKeepsUndo() throws IOException {
        cobalt();
        answer(ANSWER);
        card.press("Edit translation");
        card.type("совсем синий");
        card.card.onStop();   // it is in the file already
        card.settleWorker();
        assertEquals("совсем синий", stored("cobalt"));
        card.press("Cancel");
        card.settleWorker();
        assertEquals(ANSWER, stored("cobalt"));
        undo();
        assertEquals(List.of(COBALT, COLOR), card.senseRows());
        assertNull(stored("cobalt"));
    }

    @Test public void aWordSentToAnkiIsNotUndone() throws IOException {
        cobalt();
        answer(ANSWER);
        card.press("To Anki");
        card.settleSaver();
        assertEquals(1, anki.notes().size());
        assertFalse(card.shows("Undo"));
        assertEquals(List.of(ANSWER, COBALT, COLOR), card.senseRows());
        assertEquals(ANSWER, stored("cobalt"));
    }

    /** The rows are drawn anew with the same translation when it could not be deleted. */
    @Test public void afterAnkiAFailedDeleteDoesNotBringUndoBack() throws IOException {
        cobalt();
        answer(ANSWER);
        card.press("To Anki");
        card.settleSaver();
        Files.write(WordCard.ownFile(card.activity).toPath(), "another format\n".getBytes(StandardCharsets.UTF_8));
        card.press("Edit translation");
        card.press("Delete");
        card.press("Delete");
        card.idle();
        card.settleWorker();
        assertEquals(List.of(ANSWER, COBALT, COLOR), card.senseRows());
        assertTrue(card.shows(OWN));
        assertFalse(card.shows("Undo"));
    }

    @Test public void aCardOpenedAgainHasItAsAnOwnTranslation() {
        cobalt();
        answer(ANSWER);
        card.close();
        cobalt();
        assertEquals(List.of(ANSWER), card.chosen());
        assertTrue(card.shows(OWN));
        assertFalse(card.shows(ADDED));
        assertFalse(card.shows("Undo"));
    }

    @Test public void theFormerTranslationIsShownUnderTheOfferedOne() throws IOException {
        String line = "From ChatGPT · yours was: " + FORMER;
        new OwnTranslations(WordCard.ownFile(card.activity)).put("cobalt", TargetLang.BUILT_IN, FORMER, LocalDate.now());
        cobalt();
        answer(ANSWER);
        assertTrue(card.shows(line));
        card.type("совсем синий");
        assertTrue("while the reader changes the text", card.shows(line));
        card.press("Cancel");
        assertFalse(card.shows(line));

        card.press("Edit translation");
        assertFalse("an edit of the reader's own", card.shows(line));
        card.press("Cancel");

        answer(ANSWER);
        card.press("Done");
        card.settleWorker();
        assertFalse(card.shows(line));
        assertFalse("the reader has agreed", card.shows("Undo"));
        assertEquals(ANSWER, stored("cobalt"));
    }

    /** The file may have several lines for a word, and Done replaces them all. */
    @Test public void everyFormerTranslationIsShown() throws IOException {
        var file = WordCard.ownFile(card.activity).toPath();
        new OwnTranslations(file.toFile()).put("cobalt", TargetLang.BUILT_IN, FORMER, LocalDate.now());
        String second = String.join("\t", "cobalt", TargetLang.BUILT_IN, "", COLOR, "2026-01-02") + "\n";
        Files.write(file, second.getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        cobalt();
        answer(ANSWER);
        assertTrue(card.shows("From ChatGPT · yours was: " + FORMER + "; " + COLOR));
    }

    private void cobalt() { card.openAndSettle("cobalt", SENTENCE); }

    private void answer(String text) {
        AtomicReference<AiQuestion> asked = new AtomicReference<>();
        card.card.setOnAiQuestion(asked::set);
        card.press("ChatGPT");
        assertNotNull(asked.get());
        assertTrue(asked.get().answer(text));
        card.settleWorker();
    }

    private void undo() {
        card.press("Undo");
        card.settleWorker();
    }

    private String stored(String word) throws IOException {
        var entry = new OwnTranslations(WordCard.ownFile(card.activity)).find(word, TargetLang.BUILT_IN);
        return entry == null ? null : entry.senses.get(0).translations;
    }
}
