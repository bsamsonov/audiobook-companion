package io.github.bsamsonov.listenreadkit.ui;

import io.github.bsamsonov.listenreadkit.anki.AnkiDroid;
import io.github.bsamsonov.listenreadkit.core.TargetLang;
import io.github.bsamsonov.listenreadkit.core.Words;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowActivity;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Late answers and state transitions of WordCard: dictionary lookups, automatic and manual online translations,
 * sentence hints, AnkiDroid saves, permission requests, and own translations.
 */
@RunWith(RobolectricTestRunner.class)
public class WordCardTest {
    private static final String WOMAN = "woman (noun, test)";
    private static final String HOLMES = "holmes (noun, test)";
    private static final String COBALT_1 = "кобальт";
    private static final String COBALT_2 = "синий цвет";
    private static final String COBALT_BLUE = "кобальтовая синь";

    private TestSource source;
    private TestAnki anki;
    private TestCard card;

    @Before public void setUp() {
        source = new TestSource();
        anki = TestAnki.install(TestCard.DECK, TestCard.MODEL);
        card = new TestCard(source, anki);
    }

    @After public void tearDown() {
        if (card != null) card.tearDown();
    }

    // ---------------------------------------------------------------- dictionary

    /** Another word opened before the dictionary answers leaves only the second word on the card. */
    @Test public void anotherWordBeforeDictionaryAnswerShowsOnlyTheSecond() {
        card.open("woman", "The woman spoke.");
        card.drainWorker();
        TestCard.Hold hold = card.holdWorker();
        card.open("holmes", "Sherlock holmes smiled.");
        card.idle();
        assertTrue("still loading the second word: " + card.title(), card.title().contains("Preparing the dictionary"));
        assertTrue("first word's answer must not appear: " + card.senseRows(), card.senseRows().isEmpty());

        hold.release();
        card.settleWorker();
        assertEquals(List.of(HOLMES), card.senseRows());
        assertEquals(List.of(HOLMES), card.chosen());
        assertFalse(card.reads(WOMAN));
    }

    /** Closing before the dictionary answers keeps the card closed; reopening the same word shows it once. */
    @Test public void closedBeforeDictionaryAnswerStaysClosedAndSameWordReopenedShowsOnce() {
        Words w = TestCard.words("woman", "The woman spoke.");
        card.open(w);
        card.drainWorker();
        card.close();
        card.idle();
        assertFalse(card.isOpen());
        assertTrue(card.senseRows().isEmpty());

        card.open(w);
        card.drainWorker();
        card.close();
        card.open(w);
        card.drainWorker();
        card.idle();
        assertTrue(card.isOpen());
        assertEquals(List.of(WOMAN), card.senseRows());
        assertEquals(List.of(WOMAN), card.chosen());
    }

    /** WORD-10: first sense is chosen by itself; same headword combines, another headword starts over. */
    @Test public void sensesOfOneHeadwordCombineAndAnotherHeadwordStartsOver() {
        card.openAndSettle("cobalt", "The cobalt blue sky.");
        assertEquals(List.of(COBALT_BLUE, COBALT_1, COBALT_2), card.senseRows());
        assertEquals(List.of(COBALT_BLUE), card.chosen());

        card.tapSense(COBALT_1);
        assertEquals(List.of(COBALT_1), card.chosen());

        card.tapSense(COBALT_2);
        assertEquals(List.of(COBALT_1, COBALT_2), card.chosen());

        card.tapSense(COBALT_BLUE);
        assertEquals(List.of(COBALT_BLUE), card.chosen());
    }

    /** The language is changed while the dictionary opens: the card goes on in the language of the dictionary that answered. */
    @Test public void dictionaryOfAnotherLanguageTakesTheCardWithIt() throws Exception {
        Field available = Dicts.class.getDeclaredField("available");   // the test app has no catalog of dictionaries
        available.setAccessible(true);
        available.set(null, true);
        try {
            TestCard.Hold hold = card.holdWorker();
            card.open("quasar", "A bright quasar shone.");
            chooseGerman();
            hold.release();
            card.settleWorker();
            assertEquals("de", source.lastLookup().request.lang());

            source.lastLookup().answer(TestSource.result("quasar", "der Quasar"));
            assertEquals(List.of("der Quasar"), card.senseRows());
        } finally {
            available.set(null, null);
        }
    }

    private void chooseGerman() throws Exception {
        byte[] rows = "cobalt\tcobalt\tnoun\tcolor\tdas Kobaltblau\n".getBytes(StandardCharsets.UTF_8);
        Path dir = new File(card.activity.getNoBackupFilesDir(), "dicts").toPath();
        Files.createDirectories(dir);
        Files.write(dir.resolve("en-de.tsv"), rows);
        Files.write(dir.resolve("en-de.info"), ("de\tDeutsch\t20261222\t1\t1\t" + rows.length + "\t" + "0".repeat(64)
                + "\ten-de-20261222.tsv.gz\tnicht: \ttest\ttest\n").getBytes(StandardCharsets.UTF_8));
        Dicts.settings(card.activity).edit().putString(TargetLang.PREF, "de").commit();
    }

    // ---------------------------------------------------------------- automatic online lookup

    /** WORD-18: opening the next word cancels the automatic lookup once and ignores its late answer. */
    @Test public void nextWordCancelsAutomaticLookupOnceAndIgnoresLateAnswer() {
        card.openAndSettle("quasar", "A bright quasar shone.");
        assertEquals(1, source.lookups.size());
        TestSource.LookupCall first = source.lastLookup();
        assertEquals("quasar", first.request.text());
        assertTrue(card.title().contains("Looking online"));

        card.openAndSettle("zephyr", "A mild zephyr blew.");
        assertEquals(1, first.cancels);
        assertEquals(1, source.cancels);
        TestSource.LookupCall second = source.lastLookup();

        first.answer(TestSource.result("quasar", "квазар"));
        assertFalse(card.reads("квазар"));
        assertTrue(card.chosen().isEmpty());
        assertTrue(card.title().contains("zephyr"));
        assertTrue(card.title().contains("Looking online"));

        second.answer(TestSource.result("zephyr", "зефир"));
        assertEquals(List.of("зефир"), card.senseRows());
        assertEquals(List.of("зефир"), card.chosen());

        card.close();
        assertEquals("former lookup is cancelled only once", 1, first.cancels);
    }

    /** WORD-11: synchronous answer, null lookup, and empty senses all behave consistently. */
    @Test public void synchronousAnswerNullLookupAndEmptySenses() {
        source.answerNextLookupSync(TestSource.result("quasar", "квазар"));
        card.openAndSettle("quasar", "A bright quasar shone.");
        assertEquals(List.of("квазар"), card.senseRows());
        assertEquals(List.of("квазар"), card.chosen());
        assertFalse("loading message must not overwrite a sync answer: " + card.title(), card.title().contains("Looking online"));
        assertTrue(card.shows("Edit translation"));
        card.close();
        assertEquals("completed sync lookup must not be cancelled on close", 0, source.cancels);

        source.returnNullLookup = true;
        card.openAndSettle("quasar", "A bright quasar shone.");
        assertTrue(card.title().contains("Not in the dictionary"));
        assertTrue(card.fieldOpen());
        assertFalse(card.enabled("To Anki"));

        source.returnNullLookup = false;
        card.openAndSettle("quasar", "A bright quasar shone.");
        source.lastLookup().answer(null);
        assertTrue(card.title().contains("Not in the dictionary"));
        assertTrue(card.fieldOpen());

        card.openAndSettle("zephyr", "A mild zephyr blew.");
        source.lastLookup().answer(TestSource.empty("zephyr"));
        assertTrue(card.title().contains("Not in the dictionary"));
        assertTrue(card.fieldOpen());
    }

    /** WORD-15: doubtful automatic answer chooses nothing; a word is still unknown, a phrase is not. */
    @Test public void doubtfulAutomaticAnswerChoosesNothingAndTreatsWordAndPhraseDifferently() {
        card.openAndSettle("quasar", "A bright quasar shone.");
        source.lastLookup().answer(TestSource.doubtful("quasar", "квазар"));
        assertEquals(List.of("квазар"), card.senseRows());
        assertTrue(card.chosen().isEmpty());
        assertFalse(card.enabled("To Anki"));
        assertTrue("doubtful word stays unknown: " + card.title(), card.title().contains("Not in the dictionary"));

        card.openAndSettle("quasar glow", "The quasar glow faded.");
        source.lastLookup().answer(TestSource.doubtful("quasar glow", "свечение квазара"));
        assertEquals(List.of("свечение квазара"), card.senseRows());
        assertTrue(card.chosen().isEmpty());
        assertFalse(card.enabled("To Anki"));
        assertFalse("doubtful phrase is not called unknown: " + card.title(), card.title().contains("Not in the dictionary"));
    }

    /** WORD-18: a lookup that has answered is not cancelled any more, and its translation can be corrected. */
    @Test public void answeredLookupIsNotCancelled() {
        card.openAndSettle("quasar", "A bright quasar shone.");
        TestSource.LookupCall call = source.lastLookup();
        assertFalse(card.shows("Edit translation"));
        call.answer(TestSource.result("quasar", "квазар"));
        assertTrue(card.shows("Edit translation"));
        card.openAndSettle("woman", "The woman spoke.");
        card.close();
        assertEquals(0, call.cancels);
    }

    // ---------------------------------------------------------------- "Translate word" button

    /** Manual translation arriving before the dictionary stands above it and keeps the first dict sense. */
    @Test public void translateWordBeforeDictionaryStandsAboveAndKeepsFirstDictSense() {
        TestCard.Hold hold = card.holdWorker();
        card.open("cobalt", "The cobalt sky.");
        card.press("Translate word");
        source.lastTranslate().supplement(TestSource.result("cobalt", "онлайн кобальт"));

        hold.release();
        card.settleWorker();
        assertEquals(List.of("онлайн кобальт", COBALT_1, COBALT_2), card.senseRows());
        assertEquals(List.of(COBALT_1), card.chosen());
    }

    /** Supplement stands above dict senses, replaces previous one, and doubtful clears choice. */
    @Test public void translateWordOnDictionaryWordAndReplacement() {
        card.openAndSettle("cobalt", "The cobalt sky.");
        assertEquals(List.of(COBALT_1), card.chosen());

        card.press("Translate word");
        TestSource.TranslateCall first = source.lastTranslate();
        first.supplement(TestSource.result("cobalt", "первый онлайн"));
        assertEquals(List.of("первый онлайн", COBALT_1, COBALT_2), card.senseRows());
        assertEquals(List.of(COBALT_1), card.chosen());

        card.press("Translate word");
        TestSource.TranslateCall second = source.lastTranslate();
        second.supplement(TestSource.result("cobalt", "второй онлайн"));
        assertEquals(List.of("второй онлайн", COBALT_1, COBALT_2), card.senseRows());
        assertEquals(List.of(COBALT_1), card.chosen());

        card.tapSense(COBALT_1);
        card.tapSense("второй онлайн");
        assertEquals(List.of("второй онлайн"), card.chosen());

        second.supplement(TestSource.result("cobalt", "третий онлайн"));
        assertEquals(List.of("третий онлайн", COBALT_1, COBALT_2), card.senseRows());
        assertEquals(List.of("третий онлайн"), card.chosen());
        assertTrue(card.enabled("To Anki"));

        second.supplement(TestSource.doubtful("cobalt", "сомнительный онлайн"));
        assertEquals(List.of("сомнительный онлайн", COBALT_1, COBALT_2), card.senseRows());
        assertTrue(card.chosen().isEmpty());
        assertFalse(card.enabled("To Anki"));
    }

    /** After another word, a close, or deleting an own translation, supplement and openExternal do nothing. */
    @Test public void staleTranslateWordAnswerAndExternalDoNothing() {
        card.openAndSettle("woman", "The woman spoke.");
        card.press("Translate word");
        TestSource.TranslateCall onWoman = source.lastTranslate();

        int closesBefore = source.closes;
        card.openAndSettle("holmes", "Sherlock holmes smiled.");
        assertTrue(source.closes > closesBefore);
        onWoman.supplement(TestSource.result("woman", "поздний"));
        onWoman.openExternal();
        assertFalse(card.reads("поздний"));
        assertEquals(List.of(HOLMES), card.chosen());
        assertNull(card.nextStartedActivity());

        card.press("Translate word");
        TestSource.TranslateCall beforeClose = source.lastTranslate();
        card.close();
        beforeClose.supplement(TestSource.result("holmes", "после закрытия"));
        beforeClose.openExternal();
        assertFalse(card.isOpen());
        assertTrue(card.senseRows().isEmpty());
        assertNull(card.nextStartedActivity());

        card.openAndSettle("woman", "The woman spoke.");
        card.press("Edit translation");
        card.type("моя женщина");
        card.press("Done");
        card.settleWorker();
        card.press("Translate word");
        TestSource.TranslateCall beforeDelete = source.lastTranslate();
        card.press("Edit translation");
        card.press("Delete");
        card.press("Delete");
        card.idle();
        card.settleWorker();
        beforeDelete.supplement(TestSource.result("woman", "после удаления"));
        beforeDelete.openExternal();
        assertFalse(card.reads("после удаления"));
        assertEquals(List.of(WOMAN), card.senseRows());
        assertNull(card.nextStartedActivity());
    }

    /** SAVE-11: typed own translation stays; empty field is replaced by the answer. */
    @Test public void translateWordKeepsTypedOwnTranslationAndReplacesEmptyField() {
        source.returnNullLookup = true;
        card.openAndSettle("quasar", "A bright quasar shone.");
        assertTrue(card.fieldOpen());
        card.press("Translate word");
        TestSource.TranslateCall typedCall = source.lastTranslate();
        card.type("мой квазар");
        typedCall.supplement(TestSource.result("quasar", "онлайн квазар"));
        assertTrue(card.fieldOpen());
        assertEquals("мой квазар", card.fieldText());
        assertFalse(card.reads("онлайн квазар"));

        card.openAndSettle("zephyr", "A mild zephyr blew.");
        assertTrue(card.fieldOpen());
        card.press("Translate word");
        source.lastTranslate().supplement(TestSource.result("zephyr", "онлайн зефир"));
        assertFalse(card.fieldOpen());
        assertEquals(List.of("онлайн зефир"), card.senseRows());
        assertEquals(List.of("онлайн зефир"), card.chosen());
        assertTrue(card.enabled("To Anki"));
    }

    /** Manual translation cancels the automatic lookup whose late answer changes nothing. */
    @Test public void translateWordCancelsAutomaticLookup() {
        card.openAndSettle("quasar", "A bright quasar shone.");
        TestSource.LookupCall auto = source.lastLookup();
        card.press("Translate word");
        source.lastTranslate().supplement(TestSource.result("quasar", "ручной квазар"));
        assertEquals(1, auto.cancels);
        assertEquals(List.of("ручной квазар"), card.senseRows());
        assertEquals(List.of("ручной квазар"), card.chosen());

        auto.answer(TestSource.result("quasar", "поздний авто"));
        auto.answer(null);
        assertFalse(card.reads("поздний авто"));
        assertEquals(List.of("ручной квазар"), card.senseRows());
        assertEquals(List.of("ручной квазар"), card.chosen());
    }

    /** An answer kept until the dictionary answers belongs to its word: the next one is shown without it. */
    @Test public void answerKeptForTheDictionaryIsNotShownWithTheNextWord() {
        TestCard.Hold hold = card.holdWorker();
        card.open("cobalt", "The cobalt sky.");
        card.press("Translate word");
        source.lastTranslate().supplement(TestSource.result("cobalt", "онлайн кобальт"));
        card.open("holmes", "Sherlock holmes smiled.");
        hold.release();
        card.settleWorker();
        assertEquals(List.of(HOLMES), card.senseRows());
        assertEquals(List.of(HOLMES), card.chosen());
        assertFalse(card.reads("онлайн кобальт"));
    }

    /** SAVE-11: while the translation of a word of the dictionary is corrected, an answer neither closes the field nor adds a row. */
    @Test public void answerWhileADictionaryWordIsCorrectedChangesNothing() {
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.press("Translate word");
        TestSource.TranslateCall call = source.lastTranslate();
        card.press("Edit translation");
        card.type("мой кобальт");
        call.supplement(TestSource.result("cobalt", "онлайн кобальт"));
        assertTrue(card.fieldOpen());
        assertEquals("мой кобальт", card.fieldText());

        card.press("Cancel");
        assertEquals(List.of(COBALT_1, COBALT_2), card.senseRows());
        assertEquals(List.of(COBALT_1), card.chosen());
    }

    /** SAVE-11: the answer of the button stays on the card after the translation has been corrected. */
    @Test public void answerStaysAfterACorrection() {
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.press("Translate word");
        source.lastTranslate().supplement(TestSource.result("cobalt", "онлайн кобальт"));
        card.press("Edit translation");
        card.type("мой кобальт");
        card.press("Done");
        card.settleWorker();
        assertEquals(List.of("мой кобальт", "онлайн кобальт", COBALT_1, COBALT_2), card.senseRows());
        assertEquals(List.of("мой кобальт"), card.chosen());
    }

    /** The button got no translation: the answer asked for by itself is still waited for. */
    @Test public void emptyAnswerOfTheButtonLeavesTheAutomaticLookup() {
        card.openAndSettle("quasar", "A bright quasar shone.");
        TestSource.LookupCall auto = source.lastLookup();
        card.press("Translate word");
        source.lastTranslate().supplement(null);
        source.lastTranslate().supplement(TestSource.empty("quasar"));
        assertEquals(0, auto.cancels);
        assertTrue(card.title().contains("Looking online"));

        auto.answer(TestSource.result("quasar", "квазар"));
        assertEquals(List.of("квазар"), card.chosen());
    }

    // ---------------------------------------------------------------- "Translate sentence" (sentenceHint)

    /** sentenceHint selects the matching sense, but yields to tap, save, own translation, or open field. */
    @Test public void sentenceHintSelectsUsedSenseUnlessOverridden() {
        card.openAndSettle("cobalt", "The cobalt sky.");
        assertEquals(List.of(COBALT_1), card.chosen());
        card.press("Translate sentence");
        source.lastTranslate().sentenceHint("Это синий цвет неба.");
        assertEquals(List.of(COBALT_2), card.chosen());

        // Not after a tap on a sense
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.tapSense(COBALT_2);
        card.tapSense(COBALT_2);
        assertEquals(List.of(COBALT_1), card.chosen());
        card.press("Translate sentence");
        source.lastTranslate().sentenceHint("Это синий цвет неба.");
        assertEquals(List.of(COBALT_1), card.chosen());

        // Not after the word was sent
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.press("To Anki");
        card.settleSaver();
        card.press("Translate sentence");
        source.lastTranslate().sentenceHint("Это синий цвет неба.");
        assertEquals(List.of(COBALT_1), card.chosen());

        // Not while the own-translation field is open
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.press("Translate sentence");
        TestSource.TranslateCall whileEditing = source.lastTranslate();
        card.press("Edit translation");
        whileEditing.sentenceHint("Это синий цвет неба.");
        card.press("Cancel");
        assertEquals(List.of(COBALT_1), card.chosen());

        // Not over an own translation
        card.press("Edit translation");
        card.type("свой кобальт");
        card.press("Done");
        card.settleWorker();
        assertEquals(List.of("свой кобальт"), card.chosen());
        card.press("Translate sentence");
        source.lastTranslate().sentenceHint("Это синий цвет неба.");
        assertEquals(List.of("свой кобальт"), card.chosen());
    }

    /** A tap on a sense of the former word, and its sending, say nothing of the next one: the sentence chooses there. */
    @Test public void tapAndSendingOfTheFormerWordDoNotHoldTheSentence() {
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.tapSense(COBALT_2);
        card.openAndSettle("cobalt", "A cobalt sky.");
        card.press("Translate sentence");
        source.lastTranslate().sentenceHint("Это синий цвет неба.");
        assertEquals(List.of(COBALT_2), card.chosen());

        card.press("To Anki");
        card.settleSaver();
        card.openAndSettle("cobalt", "That cobalt sky.");
        card.press("Translate sentence");
        source.lastTranslate().sentenceHint("Это синий цвет неба.");
        assertEquals(List.of(COBALT_2), card.chosen());
    }

    /** The sentence does not choose the sense of a phrase. */
    @Test public void sentenceHintLeavesAPhrase() {
        card.openAndSettle("cobalt glass", "The cobalt glass shone.");
        assertEquals(List.of("кобальтовое стекло", "синий светофильтр"), card.senseRows());
        card.press("Translate sentence");
        source.lastTranslate().sentenceHint("Сиял синий светофильтр.");
        assertEquals(List.of("кобальтовое стекло"), card.chosen());
    }

    // ---------------------------------------------------------------- AnkiDroid

    /** SAVE-07, SAVE-19: Added and duplicate disable the button until another choice; refusal re-enables it. */
    @Test public void addedDuplicateAndRefusalUpdateStatusAndButton() {
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.press("To Anki");
        card.settleSaver();
        assertTrue(card.title().contains("Added: " + TestCard.DECK));
        assertFalse(card.enabled("To Anki"));

        card.tapSense(COBALT_2);
        assertTrue(card.enabled("To Anki"));
        assertFalse("status message clears on another choice: " + card.title(), card.title().contains("Added"));

        // Same word again -> duplicate
        card.press("To Anki");
        card.settleSaver();
        assertTrue(card.title().contains("Already in Anki"));
        assertFalse(card.enabled("To Anki"));

        card.tapSense(COBALT_2);
        assertTrue(card.enabled("To Anki"));
        assertFalse(card.title().contains("Already in Anki"));

        // Refusal -> told and button stays on
        anki.refuseFromNowOn();
        card.press("To Anki");
        card.settleSaver();
        assertTrue(card.title().contains("Not added"));
        assertTrue(card.enabled("To Anki"));
    }

    /** SAVE-19: late Anki answer after next word or close stays silent on Added and toasts on refusal. */
    @Test public void lateAnkiAnswerAfterNextWordOrClose() {
        // Next word opened before Added
        TestAnki.Pending first = anki.hold();
        card.openAndSettle("woman", "The woman spoke.");
        card.press("To Anki");
        first.awaitEntered();
        card.openAndSettle("holmes", "Sherlock holmes smiled.");
        first.add();
        card.settleSaver();
        assertEquals("holmes", card.title());
        assertTrue(card.enabled("To Anki"));
        assertEquals(0, card.toastCount());

        // Next word opened before refusal
        TestAnki.Pending second = anki.hold();
        card.openAndSettle("woman", "The woman spoke.");
        card.press("To Anki");
        second.awaitEntered();
        card.openAndSettle("holmes", "Sherlock holmes smiled.");
        second.refuse();
        card.settleSaver();
        assertEquals("holmes", card.title());
        assertEquals(List.of(HOLMES), card.chosen());
        assertTrue(card.enabled("To Anki"));
        assertEquals(1, card.toastCount());
        assertTrue(card.lastToast().contains("woman"));
        assertTrue(card.lastToast().contains("Not added"));

        // Card closed before Added
        TestAnki.Pending third = anki.hold();
        card.openAndSettle("always", "It always rains.");
        card.press("To Anki");
        third.awaitEntered();
        card.close();
        third.add();
        card.settleSaver();
        assertFalse(card.isOpen());
        assertEquals(1, card.toastCount());

        // Card closed before refusal
        TestAnki.Pending fourth = anki.hold();
        card.openAndSettle("name", "Her name lingered.");
        card.press("To Anki");
        fourth.awaitEntered();
        card.close();
        fourth.refuse();
        card.settleSaver();
        assertFalse(card.isOpen());
        assertEquals(2, card.toastCount());
        assertTrue(card.lastToast().contains("name"));
        assertTrue(card.lastToast().contains("Not added"));
    }

    /** SAVE-19: choice change or pencil correction while Anki is silent suppresses Added but tells refusal. */
    @Test public void changeOrCorrectionWhileAnkiSilentSuppressesAddedButTellsRefusal() {
        // Choice changed -> Added suppressed
        TestAnki.Pending p1 = anki.hold();
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.press("To Anki");
        p1.awaitEntered();
        card.tapSense(COBALT_2);
        p1.add();
        card.settleSaver();
        assertFalse("Added must not be told after choice changed: " + card.title(), card.title().contains("Added"));
        assertTrue(card.enabled("To Anki"));

        // Choice changed -> refusal still told
        TestAnki.Pending p2 = anki.hold();
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.press("To Anki");
        p2.awaitEntered();
        card.tapSense(COBALT_2);
        p2.refuse();
        card.settleSaver();
        assertTrue(card.title().contains("Not added"));
        assertTrue(card.enabled("To Anki"));

        // Corrected by pencil and Done -> Added suppressed
        TestAnki.Pending p3 = anki.hold();
        card.openAndSettle("woman", "The woman spoke.");
        card.press("To Anki");
        p3.awaitEntered();
        card.press("Edit translation");
        card.type("женщина (испр.)");
        card.press("Done");
        card.settleWorker();
        p3.add();
        card.settleSaver();
        assertFalse("Added must not be told after pencil correction: " + card.title(), card.title().contains("Added"));
        assertTrue(card.enabled("To Anki"));

        // Corrected by pencil and Done -> refusal still told
        TestAnki.Pending p4 = anki.hold();
        card.openAndSettle("holmes", "Sherlock holmes smiled.");
        card.press("To Anki");
        p4.awaitEntered();
        card.press("Edit translation");
        card.type("холмс (испр.)");
        card.press("Done");
        card.settleWorker();
        p4.refuse();
        card.settleSaver();
        assertTrue(card.title().contains("Not added"));
        assertTrue(card.enabled("To Anki"));
    }

    /** SAVE-19: sent, changed, sent again tells only the last answer; refusal of the first is not even a Toast. */
    @Test public void sentChangedSentAgainTellsOnlyLastAndNoToastForFirstRefusal() {
        TestAnki.Pending first = anki.hold();
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.press("To Anki");
        first.awaitEntered();

        card.tapSense(COBALT_2);
        TestAnki.Pending second = anki.hold();
        card.press("To Anki");

        first.refuse();
        second.awaitEntered();
        card.idle();
        assertEquals("no Toast for first refusal when sent again", 0, card.toastCount());
        assertTrue("card still waits for the second send: " + card.title(), card.title().contains("Adding"));
        assertFalse(card.enabled("To Anki"));

        second.add();
        card.settleSaver();
        assertTrue(card.title().contains("Added: " + TestCard.DECK));
        assertEquals(0, card.toastCount());
        assertEquals(1, anki.notes().size());
        assertEquals(COBALT_1 + "; " + COBALT_2, anki.notes().get(0).translation());
    }

    /** SAVE-06: the note receives the headword, chosen translations joined by "; ", and the sentence. */
    @Test public void noteHasHeadwordJoinedTranslationsAndSentence() {
        card.openAndSettle("cobalt", "First sentence. The cobalt sky glows. Third sentence.");
        card.tapSense(COBALT_2);
        card.press("To Anki");
        card.settleSaver();

        card.openAndSettle("eyes", "In his eyes she eclipsed all.");
        card.press("To Anki");
        card.settleSaver();

        List<TestAnki.Note> notes = anki.notes();
        assertEquals(2, notes.size());
        assertEquals("cobalt", notes.get(0).word());
        assertEquals(COBALT_1 + "; " + COBALT_2, notes.get(0).translation());
        assertEquals("The cobalt sky glows.", notes.get(0).example());
        assertEquals("eye", notes.get(1).word());
        assertEquals("eyes (noun, test)", notes.get(1).translation());
        assertEquals("In his eyes she eclipsed all.", notes.get(1).example());
    }

    /** SAVE-19: "Added" was said of the online translation chosen before; another answer in its place can be sent. */
    @Test public void anotherOnlineAnswerInThePlaceOfTheSentOneCanBeSent() {
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.press("Translate word");
        TestSource.TranslateCall call = source.lastTranslate();
        call.supplement(TestSource.result("cobalt", "первый онлайн"));
        card.tapSense(COBALT_1);
        card.tapSense("первый онлайн");
        card.press("To Anki");
        card.settleSaver();
        assertTrue(card.title().contains("Added: " + TestCard.DECK));

        call.supplement(TestSource.result("cobalt", "второй онлайн"));
        assertEquals(List.of("второй онлайн"), card.chosen());
        assertEquals("cobalt", card.title());
        assertTrue(card.enabled("To Anki"));
    }

    // ---------------------------------------------------------------- permission

    /** SAVE-19: permission asked once for two presses; sent when granted; not sent if another word was opened. */
    @Test public void permissionAskedOnceSentWhenGrantedAndCancelledByNextWord() {
        card.denyAnkiPermission();
        card.openAndSettle("woman", "The woman spoke.");
        card.press("To Anki");
        ShadowActivity.PermissionsRequest first = card.lastPermissionRequest();
        assertNotNull(first);
        assertEquals(WordCard.REQ_ANKI, first.requestCode);
        assertArrayEquals(new String[]{AnkiDroid.PERMISSION}, first.requestedPermissions);
        assertTrue(anki.notes().isEmpty());

        card.press("To Anki");
        assertSame("two presses ask for permission once", first, card.lastPermissionRequest());

        card.grantAnkiPermission();
        card.onRequestPermissionsResult(WordCard.REQ_ANKI);
        card.settleSaver();
        assertEquals(1, anki.notes().size());
        assertEquals("woman", anki.notes().get(0).word());
        assertTrue(card.title().contains("Added: " + TestCard.DECK));

        card.denyAnkiPermission();
        card.openAndSettle("always", "It always rains.");
        card.press("To Anki");
        card.openAndSettle("holmes", "Sherlock holmes smiled.");
        card.grantAnkiPermission();
        card.onRequestPermissionsResult(WordCard.REQ_ANKI);
        card.settleSaver();
        assertEquals("nothing sent after another word opened", 1, anki.notes().size());
        assertEquals("holmes", card.title());
    }

    /** SAVE-19: the permission is refused: the card says so, and the next word asks again. */
    @Test public void refusedPermissionIsToldAndTheNextWordAsksAgain() {
        card.denyAnkiPermission();
        card.openAndSettle("woman", "The woman spoke.");
        card.press("To Anki");
        ShadowActivity.PermissionsRequest first = card.lastPermissionRequest();
        card.onRequestPermissionsResult(WordCard.REQ_ANKI);
        card.settleSaver();
        assertTrue(card.title(), card.title().contains("Not added"));
        assertTrue(card.enabled("To Anki"));

        card.openAndSettle("holmes", "Sherlock holmes smiled.");
        card.press("To Anki");
        assertNotSame(first, card.lastPermissionRequest());
        assertTrue(anki.notes().isEmpty());
    }

    // ---------------------------------------------------------------- own translation

    /** SAVE-11: pencil + Cancel restores former rows and choice; pencil + Done selects and sends the new text. */
    @Test public void pencilEditCancelRestoresFormerChoiceAndDoneSendsNewText() {
        card.openAndSettle("cobalt", "The cobalt sky.");
        card.tapSense(COBALT_2);
        assertEquals(List.of(COBALT_1, COBALT_2), card.chosen());

        card.press("Edit translation");
        assertTrue(card.fieldOpen());
        card.type("временный");
        card.press("Cancel");
        assertFalse(card.fieldOpen());
        assertEquals(List.of(COBALT_1, COBALT_2), card.senseRows());
        assertEquals(List.of(COBALT_1, COBALT_2), card.chosen());

        card.press("Edit translation");
        card.type("мой перевод");
        card.press("Done");
        card.settleWorker();
        assertFalse(card.fieldOpen());
        assertEquals(List.of("мой перевод"), card.chosen());

        card.press("To Anki");
        card.settleSaver();
        assertEquals(1, anki.notes().size());
        assertEquals("cobalt", anki.notes().get(0).word());
        assertEquals("мой перевод", anki.notes().get(0).translation());
    }

    /** Deleting an own translation and opening another word before the file answers keeps the new word. */
    @Test public void deletedOwnTranslationLateAnswerLeavesNextWordUntouched() {
        card.openAndSettle("woman", "The woman spoke.");
        card.press("Edit translation");
        card.type("моя женщина");
        card.press("Done");
        card.settleWorker();

        card.press("Edit translation");
        card.press("Delete");
        TestCard.Hold holdDelete = card.holdWorker();
        card.press("Delete");
        card.idle();
        holdDelete.release();
        card.drainWorker();
        TestCard.Hold holdNext = card.holdWorker();
        card.open("holmes", "Sherlock holmes smiled.");
        card.idle();
        assertTrue("stale delete must not start a lookup for the next word", source.lookups.isEmpty());
        assertFalse("stale delete must not open own-translation field on the next word", card.fieldOpen());
        assertTrue("next word is still loading: " + card.title(), card.title().contains("Preparing the dictionary"));

        holdNext.release();
        card.settleWorker();
        assertEquals("holmes", card.title());
        assertEquals(List.of(HOLMES), card.senseRows());
        assertEquals(List.of(HOLMES), card.chosen());
        assertFalse(card.reads(WOMAN));
    }
}
