package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.HeardInsides;
import io.github.bsamsonov.listenreadheard.HeardText;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.UnderlineSpan;
import android.view.View;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * A folder with the sound only, on a phone that can run the model of the recognition but has not downloaded it. The recognised words
 * are written here: a file of the folder (readalong.heard.tsv, docs/data-formats.md) or what a recognition would add to the open book.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi", shadows = TestApp.RunsTheModel.class)
public class NoTextTest {
    private static final String FOLDER = "Scandal", HEARD = "readalong.heard.tsv";
    private static final String OFFER = "This folder has no book text. Tap here";
    private static final String FIRST = "Alpha bravo charlie delta.", SECOND = "Echo foxtrot golf hotel.";
    /** A word every two seconds: the first sentence from 1000 ms, the second from 9000 ms. */
    private static final long FIRST_MS = 1_000, SECOND_MS = 9_000;

    private TestApp app;
    private File folder;

    @Before public void open() throws IOException {
        app = new TestApp();
        folder = app.folder(FOLDER, TestApp.SOUND);
        app.lastBook(FOLDER);
    }

    /** The words of the first 60 seconds: the two sentences, and nothing after them. */
    private void heardBefore() throws IOException { heardBefore(folder); }

    static void heardBefore(File folder) throws IOException {
        StringBuilder file = new StringBuilder("#heard\t1\n#audio\t" + TestApp.SOUND + "\t"
                + new File(folder, TestApp.SOUND).length() + "\t0\n#part\t0\t0\t60000\t0\n");
        long ms = FIRST_MS;
        for (String word : (FIRST + " " + SECOND).split(" ")) {
            String bare = word.replace(".", "");
            file.append(bare.length() < word.length() ? "\t" + bare + "\t." : "\t" + bare + "\t")
                    .append('\t').append(ms).append('\t').append(ms).append('\t').append(ms + 500).append('\n');
            ms += 2_000;
        }
        Files.writeString(new File(folder, HEARD).toPath(), file.append("#end\n"));
    }

    private void assertNoDownload() {
        SpeechModel model = SpeechModel.get(app.context);
        assertFalse("nothing is downloaded by itself", model.downloading());
        assertFalse(model.installed());
    }

    /** TEXT-01, SEEK-02: without the model there is an offer in place of the text, and the sound is as usual. */
    @Test public void withoutTheModelTheBookPlaysAndTheModelIsOffered() {
        app.start();
        assertTrue("the offer: " + app.shown(), app.reads(OFFER));
        app.press("Play");
        app.pass(40_000);
        assertTrue(app.player().playing());
        assertEquals(40_000, app.player().ms(), 200);
        // The buttons of a folder with nothing heard yet are named after sentences, though there is none and they jump 15 s
        String forward = app.shows("Next sentence") ? "Next sentence" : "Forward 15 seconds";
        String back = app.shows("Previous sentence") ? "Previous sentence" : "Back 15 seconds";
        app.press(forward);
        assertEquals(55_000, app.player().ms(), 300);
        app.press(back);
        app.press(back);
        assertEquals(25_000, app.player().ms(), 300);
        assertTrue(app.reads(OFFER));
        assertNoDownload();
    }

    /** TEXT-01: a tap on the offer asks first. */
    @Test public void aTapOnTheOfferAsksBeforeTheDownload() {
        app.start();
        TextView offer = (TextView) app.find(v -> v instanceof TextView t && t.getText().toString().startsWith(OFFER));
        offer.performClick();
        app.settle();
        assertTrue("the question: " + app.dialog(), app.dialog().contains("Speech model") && app.dialog().contains("Download"));
        assertNoDownload();
    }

    /** TEXT-01, TEXT-02, SYNC-02, WORD-01: the words heard before are a text that follows the voice and can be tapped. */
    @Test public void wordsHeardBeforeAreShownFollowedAndTapped() throws IOException {
        heardBefore();
        app.start();
        assertFalse("no offer over the text: " + app.shown(), app.reads(OFFER));
        assertTrue(app.reads("Alpha bravo"));
        assertTrue("what is not heard yet", app.reads("Not recognized yet"));
        app.press("Play");
        app.pass(FIRST_MS + 2_500);
        assertEquals(List.of(FIRST), spanned(BackgroundColorSpan.class));
        assertEquals(List.of("bravo"), spanned(UnderlineSpan.class));
        app.pass(SECOND_MS - FIRST_MS);
        assertEquals(List.of(SECOND), spanned(BackgroundColorSpan.class));
        assertEquals(List.of("foxtrot"), spanned(UnderlineSpan.class));
        app.tap("charlie");
        assertTrue(app.shows("Continue"));
        assertFalse(app.player().playing());
        app.press("Continue");
        assertTrue(app.player().playing());
        assertNoDownload();
    }

    /** The parts of the text on the screen under marks of this kind. */
    private List<String> spanned(Class<?> kind) {
        List<String> found = new ArrayList<>();
        collect(app.activity().getWindow().getDecorView(), kind, found);
        return found;
    }

    private static void collect(View v, Class<?> kind, List<String> to) {
        if (v instanceof TextView t && t.isShown() && t.getText() instanceof Spanned s) {
            for (Object span : s.getSpans(0, s.length(), kind)) to.add(s.subSequence(s.getSpanStart(span), s.getSpanEnd(span)).toString().strip());
        }
        if (v instanceof android.view.ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), kind, to);
    }

    /**
     * The recognition needs the model, so its step is made by hand: the words go into the open book, and MapMaker tells the screen of
     * it, as after every stretch of the sound.
     */
    private void recognised() throws ReflectiveOperationException {
        HeardText heard = (HeardText) field(field(app.activity(), "loaded"), "heard");
        List<HeardText.Word> words = new ArrayList<>();
        long ms = 17_000;
        for (String word : new String[]{"India", "juliett", "kilo", "lima"}) {
            words.add(new HeardText.Word("", word, word.equals("lima") ? "." : "", ms, ms, ms + 500));
            ms += 2_000;
        }
        HeardInsides.add(heard, HeardInsides.begin(heard, 0, 16_000), words, 60_000, false);
        Method changed = MapMaker.class.getDeclaredMethod("changed");
        changed.setAccessible(true);
        changed.invoke(field(app.activity(), "maker"));
        app.settle();
    }

    private static Object field(Object of, String name) throws ReflectiveOperationException {
        for (Class<?> c = of.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!f.getName().equals(name)) continue;
                f.setAccessible(true);
                return f.get(of);
            }
        }
        throw new NoSuchFieldException(name);
    }

    /** TEXT-01: the text grows on the screen. */
    @Test public void newWordsJoinTheText() throws Exception {
        heardBefore();
        app.start();
        app.pass(40_000);   // the text is made once more after the start, whatever comes
        recognised();
        app.pass(20_000);
        assertTrue("the new words: " + app.shown(), app.reads("India juliett"));
    }

    /** TEXT-01: not under the finger. */
    @Test public void theTextDoesNotChangeUnderTheFinger() throws Exception {
        heardBefore();
        app.start();
        app.pass(40_000);   // the text is made once more after the start, whatever comes
        recognised();
        app.holdFinger();
        app.pass(20_000);
        assertFalse("under the finger: " + app.shown(), app.reads("India"));
        app.liftFinger();
        app.pass(2_000);
        assertTrue("after it: " + app.shown(), app.reads("India juliett"));
    }

    /** TEXT-01: not under an open card. */
    @Test public void theTextDoesNotChangeUnderTheCard() throws Exception {
        heardBefore();
        app.start();
        app.pass(40_000);   // the text is made once more after the start, whatever comes
        app.tap("charlie");
        assertTrue(app.shows("Continue"));
        recognised();
        app.pass(20_000);
        assertTrue(app.shows("Continue"));
        assertFalse("under the card: " + app.shown(), app.reads("India"));
        app.press("Continue");
        app.pass(2_000);
        assertTrue("after it: " + app.shown(), app.reads("India juliett"));
    }
}
