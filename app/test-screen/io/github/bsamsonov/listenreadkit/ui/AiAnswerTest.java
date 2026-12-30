package io.github.bsamsonov.listenreadkit.ui;

import io.github.bsamsonov.listenreadkit.core.OwnTranslations;
import io.github.bsamsonov.listenreadkit.core.TargetLang;
import io.github.bsamsonov.listenreadkit.core.Words;

import android.content.Intent;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
public class AiAnswerTest {
    private static final String SENTENCE = "The cobalt sky.";
    private static final String COBALT = "кобальт", COLOR = "синий цвет", BLUE = "кобальтовая синь";
    private static final String ANSWER = "синий кобальт", FORMER = "мой кобальт";

    private TestSource source;
    private TestAnki anki;
    private TestCard card;

    @Before public void setUp() {
        source = new TestSource();
        anki = TestAnki.install(TestCard.DECK, TestCard.MODEL);
        card = new TestCard(source, anki);
    }

    @After public void tearDown() { card.tearDown(); }

    @Test public void dictionaryWordPutsOwnAnswerFirstAndSendsIt() throws IOException {
        card.openAndSettle("cobalt", SENTENCE);
        AiQuestion question = ask();
        assertEquals("cobalt", question.word());
        assertEquals(SENTENCE, question.sentence());
        assertTrue(question.answer(ANSWER));
        card.settleWorker();
        assertEquals(List.of(ANSWER, COBALT, COLOR), card.senseRows());
        assertEquals(List.of(ANSWER), card.chosen());
        assertEquals(ANSWER, stored("cobalt"));

        card.press("To Anki");
        card.settleSaver();
        assertEquals(1, anki.notes().size());
        assertEquals("cobalt", anki.notes().get(0).word());
        assertEquals(ANSWER, anki.notes().get(0).translation());
    }

    @Test public void unknownWordWithAnEmptyFieldTakesTheAnswer() throws IOException {
        source.returnNullLookup = true;
        card.openAndSettle("quasar", "A bright quasar shone.");
        assertEquals("", card.fieldText());
        assertTrue(ask().answer("квазар"));
        card.settleWorker();
        assertFalse(card.fieldOpen());
        assertEquals(List.of("квазар"), card.chosen());
        assertEquals("квазар", stored("quasar"));
    }

    @Test public void pendingLookupCannotReplaceTheAnswer() {
        card.openAndSettle("quasar", "A bright quasar shone.");
        TestSource.LookupCall lookup = source.lastLookup();
        assertTrue(card.title().contains("Looking online"));
        assertTrue(ask().answer("квазар"));
        assertEquals(1, lookup.cancels);
        lookup.answer(TestSource.result("quasar", "поздний перевод"));
        card.settleWorker();
        assertEquals(List.of("квазар"), card.senseRows());
        assertEquals(List.of("квазар"), card.chosen());
    }

    @Test public void answerBelongsToTheTappedWordEvenWithAPhraseChosen() throws IOException {
        card.openAndSettle("cobalt", "The cobalt blue sky.");
        assertEquals(List.of(BLUE), card.chosen());
        assertTrue(ask().answer(ANSWER));
        card.settleWorker();
        assertEquals(List.of(ANSWER), card.chosen());
        assertEquals(ANSWER, stored("cobalt"));
        assertNull(stored("cobalt blue"));
    }

    @Test public void cancelRestoresFormerRowsAndChoiceAndDoneReplaces() throws IOException {
        own().put("cobalt", TargetLang.BUILT_IN, FORMER, LocalDate.now());
        card.openAndSettle("cobalt", SENTENCE);
        card.tapSense(COLOR);
        List<String> rows = card.senseRows(), chosen = card.chosen();
        assertEquals(List.of(FORMER, COLOR), chosen);

        assertTrue(ask().answer(ANSWER));
        assertEquals(ANSWER, card.fieldText());
        card.press("Cancel");
        card.settleWorker();
        assertFalse(card.fieldOpen());
        assertEquals(rows, card.senseRows());
        assertEquals(chosen, card.chosen());
        assertEquals(FORMER, stored("cobalt"));

        assertTrue(ask().answer(ANSWER));
        assertEquals(ANSWER, card.fieldText());
        card.press("Done");
        card.settleWorker();
        assertFalse(card.fieldOpen());
        assertEquals(List.of(ANSWER, COBALT, COLOR), card.senseRows());
        assertEquals(List.of(ANSWER), card.chosen());
        assertEquals(ANSWER, stored("cobalt"));
    }

    @Test public void leavingAnOfferedTranslationKeepsTheFormerOne() throws IOException {
        offer();
        card.card.onStop();
        card.settleWorker();
        assertEquals("the app was left", FORMER, stored("cobalt"));
        assertEquals(ANSWER, card.fieldText());

        assertTrue(card.card.onBack());
        card.settleWorker();
        assertFalse(card.fieldOpen());
        assertEquals("Back", FORMER, stored("cobalt"));
        assertEquals(List.of(FORMER), card.chosen());

        assertTrue(ask().answer(ANSWER));
        card.openAndSettle("woman", "The woman spoke.");
        assertEquals("another word", FORMER, stored("cobalt"));
    }

    @Test public void doneOnTheKeyboardTakesTheOfferedTranslation() throws IOException {
        offer();
        card.pressKeyboardDone();
        card.settleWorker();
        assertFalse(card.fieldOpen());
        assertEquals(List.of(ANSWER), card.chosen());
        assertEquals(ANSWER, stored("cobalt"));
    }

    @Test public void offeredTranslationTheReaderHasChangedIsKeptOnLeaving() throws IOException {
        offer();
        card.type("совсем синий");
        card.card.onStop();
        card.settleWorker();
        assertEquals("совсем синий", stored("cobalt"));
        card.press("Cancel");
        card.settleWorker();
        assertEquals(FORMER, stored("cobalt"));
    }

    @Test public void theOwnTranslationItselfIsNoAnswer() throws IOException {
        own().put("cobalt", TargetLang.BUILT_IN, FORMER, LocalDate.now());
        cobalt();
        rejects(ask(), " " + FORMER + "\n");
    }

    @Test public void blankAnswerChangesNothing() { cobalt(); rejects(ask(), " \t\n"); }

    @Test public void closedCardRejectsAnswer() {
        cobalt();
        AiQuestion question = ask();
        card.close();
        rejects(question, ANSWER);
        assertFalse(card.isOpen());
    }

    @Test public void anotherWordRejectsAnswer() {
        cobalt();
        AiQuestion question = ask();
        card.openAndSettle("woman", "The woman spoke.");
        rejects(question, ANSWER);
    }

    @Test public void openingTheSameWordAgainRejectsAnswer() {
        Words words = TestCard.words("cobalt", SENTENCE);
        card.open(words);
        card.settleWorker();
        AiQuestion question = ask();
        card.open(words);
        card.settleWorker();
        rejects(question, ANSWER);
    }

    @Test public void pendingDictionaryRejectsAnswer() {
        TestCard.Hold hold = card.holdWorker();
        try {
            card.open("cobalt", SENTENCE);
            card.idle();
            assertTrue(card.title().contains("Preparing the dictionary"));
            rejects(ask(), ANSWER);
        } finally {
            hold.release();
        }
        card.settleWorker();
        assertEquals(List.of(COBALT, COLOR), card.senseRows());
    }

    @Test public void editingRejectsAnswer() {
        cobalt();
        AiQuestion question = ask();
        card.press("Edit translation");
        card.type("уже меняю перевод");
        rejects(question, ANSWER);
        assertEquals("уже меняю перевод", card.fieldText());
    }

    @Test public void chatGptOpensWithoutAListener() {
        cobalt();
        card.press("ChatGPT");
        Intent opened = card.nextStartedActivity();
        assertNotNull(opened);
        assertEquals(Intent.ACTION_SEND, opened.getAction());
        assertEquals("com.openai.chatgpt", opened.getPackage());
        assertTrue(opened.getStringExtra(Intent.EXTRA_TEXT).contains(SENTENCE));
    }

    @Test public void unavailableChatGptDoesNotCallListener() {
        cobalt();
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true);
        card.card.setOnAiQuestion(question -> fail("ChatGPT did not open"));
        card.press("ChatGPT");
        assertNull(card.nextStartedActivity());
        assertTrue(card.title().contains("ChatGPT is not available"));
    }

    private void offer() throws IOException {
        own().put("cobalt", TargetLang.BUILT_IN, FORMER, LocalDate.now());
        cobalt();
        assertTrue(ask().answer(ANSWER));
        assertEquals(ANSWER, card.fieldText());
    }

    private void cobalt() { card.openAndSettle("cobalt", SENTENCE); }

    private AiQuestion ask() {
        AtomicReference<AiQuestion> asked = new AtomicReference<>();
        card.card.setOnAiQuestion(asked::set);
        card.press("ChatGPT");
        assertNotNull(asked.get());
        return asked.get();
    }

    private void rejects(AiQuestion question, String text) {
        List<String> shown = card.shown(), chosen = card.chosen();
        boolean field = card.fieldOpen();
        assertFalse(question.answer(text));
        card.idle();
        assertEquals(shown, card.shown());
        assertEquals(chosen, card.chosen());
        assertEquals(field, card.fieldOpen());
    }

    private OwnTranslations own() { return new OwnTranslations(WordCard.ownFile(card.activity)); }

    private String stored(String word) throws IOException {
        var entry = own().find(word, TargetLang.BUILT_IN);
        return entry == null ? null : entry.senses.get(0).translations;
    }
}
