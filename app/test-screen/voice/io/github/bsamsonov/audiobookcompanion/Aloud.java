package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadfolder.AloudText;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/**
 * The reading aloud of the tests of the screen, in place of the one of src-aloud and src-silent: a voice without a sound that says a
 * word every {@link FakeVoice#WORD_MS} of the clock of Android and tells the keeper of the places what the real one tells it. A phone
 * has no voice unless a test says so.
 */
final class Aloud {
    private Aloud() {}

    /** Whether this phone has a voice. */
    static boolean onPhone;
    static FakeDownload voiceDownload = new FakeDownload(true);
    /** The one told to play last; null once it is stopped. */
    private static FakeVoice last;
    private static Answer nextStart;

    static Answer holdStart() { return nextStart = new Answer(); }

    static FakeVoice lastVoice() { return last; }

    /** An answer already asked for can reach the screen after the book has changed. */
    static final class Answer {
        private Runnable tell;

        boolean waiting() { return tell != null; }

        void release() { releaseAfter(0); }

        void releaseAfter(long ms) {
            if (!waiting()) throw new AssertionError("No voice answer to release");
            Runnable answer = tell;
            tell = null;
            if (ms == 0) answer.run();
            else new Handler(Looper.getMainLooper()).postDelayed(answer, ms);
        }
    }

    static boolean possible() { return onPhone; }

    static boolean available(Context c) { return possible() && AloudShelf.on(AloudShelf.prefs(c)); }

    static void settings(Activity a) {}

    static List<String> notices() { return List.of(); }

    static AloudVoice voice(Context c, String key, String title, AloudBook book) { return new FakeVoice(c.getApplicationContext(), book); }

    static void only(Context c, AloudVoice voice) {
        if (last == null || last == voice) return;
        last.stop();
        last = null;
    }

    /** The text of the book a voice sounds in now; empty when all is silent. */
    static String sounding() { return last != null && last.playing ? last.text.text : ""; }

    static final class FakeVoice implements AloudVoice {
        static final long WORD_MS = 300;
        private final Context app;
        private final AloudText text;
        private final Sentences sentences;
        private final List<MatchResult> words;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Runnable next = this::next;
        /** The number of the word said; -1 while nothing is read. */
        private int word = -1;
        private boolean playing;
        private Answer opening, nextSentence;
        private float speed = 0.9f;
        float lastPreview = Float.NaN;

        FakeVoice(Context app, AloudBook book) {
            this.app = app;
            text = book.text();
            sentences = book.sentences();
            words = Pattern.compile("\\S+").matcher(text.text).results().toList();
        }

        private int sentence(int word) { return Math.max(0, sentences.indexOf(text.position(words.get(word).start()))); }

        private int start(int sentence) { return text.place(sentences.start(sentence)); }

        private int firstWord(Position p) {
            int from = start(Math.max(0, sentences.indexOf(p))), i = 0;
            while (i < words.size() - 1 && words.get(i).start() < from) i++;
            return i;
        }

        /** As the service of the voice: every sentence it begins is told. */
        private void say(int to) {
            boolean another = word < 0 || sentence(to) != sentence(word);
            word = to;
            if (!another) return;
            int s = sentence(word);
            if (nextSentence == null) tell(s);
            else {
                nextSentence.tell = () -> tell(s);
                nextSentence = null;
            }
        }

        private void tell(int s) {
            AloudKeeper.get(app).heard(text, start(s), s + 1 < sentences.size() ? start(s + 1) : text.text.length());
        }

        Answer holdSentence() { return nextSentence = new Answer(); }

        private void next() {
            if (word + 1 >= words.size()) {
                stop();
                return;
            }
            say(word + 1);
            main.postDelayed(next, WORD_MS);
        }

        private void stop() {
            main.removeCallbacks(next);
            opening = null;
            playing = false;
            word = -1;
            AloudKeeper.get(app).sounding(false);
        }

        @Override public boolean wanted() { return playing || opening != null; }

        @Override public Position word() { return opening != null || word < 0 ? null : text.position(words.get(word).start()); }

        @Override public void play(Position from) {
            if (wanted()) return;
            last = this;
            if (nextStart == null) begin(from);
            else {
                Answer held = opening = nextStart;
                nextStart = null;
                held.tell = () -> {
                    if (opening == held) begin(from);
                };
            }
        }

        private void begin(Position from) {
            opening = null;
            playing = true;
            AloudKeeper.get(app).sounding(true);
            if (word < 0) say(firstWord(from));
            main.postDelayed(next, WORD_MS);
        }

        @Override public void pause() {
            if (!wanted()) return;
            playing = false;
            opening = null;
            main.removeCallbacks(next);
            AloudKeeper.get(app).sounding(false);
        }

        @Override public boolean skip(int direction) {
            if (word < 0) return false;
            int to = sentences.step(sentence(word), direction);
            if (to >= 0) say(firstWord(sentences.start(to)));
            return true;
        }

        @Override public void move(Position to) { if (word >= 0) say(firstWord(to)); }

        @Override public String error() { return ""; }
        @Override public float speed() { return speed; }
        @Override public void previewSpeed(float speed) { lastPreview = speed; }
        @Override public void setSpeed(float speed) { this.speed = speed; }

        @Override public Download download() { return voiceDownload; }
    }

    /** One download for all books on this phone. The test chooses when it finishes. */
    static final class FakeDownload implements AloudVoice.Download {
        private final List<Runnable> listeners = new ArrayList<>();
        private boolean ready, running;
        private String text = "";

        FakeDownload(boolean ready) { this.ready = ready; }

        @Override public boolean ready() { return ready; }
        @Override public boolean running() { return running; }
        @Override public String text() { return text; }

        @Override public void start() {
            if (ready || running) return;
            running = true;
            text = "Downloading voice";
            changed();
        }

        @Override public void cancel() {
            running = false;
            text = "";
            changed();
        }

        void finish(boolean success) {
            if (!running) throw new IllegalStateException("No download to finish");
            running = false;
            ready = success;
            text = success ? "" : "The voice could not be downloaded";
            changed();
        }

        @Override public void listen(Runnable listener) { listeners.add(listener); }
        @Override public void unlisten(Runnable listener) { listeners.remove(listener); }

        private void changed() { List.copyOf(listeners).forEach(Runnable::run); }
    }
}
