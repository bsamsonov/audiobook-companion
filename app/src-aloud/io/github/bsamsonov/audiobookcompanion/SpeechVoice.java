package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import io.github.bsamsonov.listenreadkit.text.TocEntry;
import io.github.bsamsonov.listenreadspeech.core.Language;
import io.github.bsamsonov.listenreadspeech.core.Script;
import io.github.bsamsonov.listenreadspeech.core.Span;
import io.github.bsamsonov.listenreadspeech.english.PhononEngine;
import io.github.bsamsonov.listenreadspeech.english.PhononModel;
import io.github.bsamsonov.listenreadspeech.service.Reading;
import io.github.bsamsonov.listenreadspeech.service.SpeechService;
import io.github.bsamsonov.listenreadspeech.service.Voice;
import io.github.bsamsonov.listenreadspeech.service.VoiceState;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** One book read by {@link SpeechService}, whose orders are obeyed a moment later. */
final class SpeechVoice implements AloudVoice {
    private static final Voice ENGLISH = new Voice(Language.ENGLISH, PhononModel.MODEL, 24000,
            model -> new PhononEngine(model, new File(model, PhononModel.VOICE), 1));
    private static final String SPEED = "speed";
    private static final int USUAL = 90;
    private static final Runnable CHANGED = SpeechVoice::changed;

    /** The one that was told to play last; null once it is stopped. */
    private static SpeechVoice last;
    private static final AloudOrders ORDERS = new AloudOrders();

    private final Context app;
    private final String key;
    private final AloudText text;
    private final Text reading;
    private final SharedPreferences prefs;

    /** What the service reads. The key of a book stays when its file is replaced, this does not. */
    private record Text(Script script, String title, AloudText text, List<TocEntry> toc) implements Reading {
        @Override public String sectionTitle(int sentence) {
            Position at = text.position(script.sentence(sentence).start);
            TocEntry chapter = at == null ? null : Chapters.current(toc, at.block);
            return chapter == null ? "" : chapter.title;
        }
    }

    /** Off the main thread: a long book takes a while to divide. */
    SpeechVoice(Context c, String key, String title, AloudBook book) {
        app = c.getApplicationContext();
        prefs = AloudShelf.prefs(app);
        this.key = key;
        text = book.text();
        List<Span> paragraphs = new ArrayList<>();
        for (int[] p : text.paragraphs()) paragraphs.add(new Span(p[0], p[1]));
        reading = new Text(new Script(text.text, paragraphs, Language.ENGLISH), title, text, book.book().toc);
    }

    /** Another book is on the screen: whatever else is read or about to be ends, its place is kept. */
    static void only(Context c, AloudVoice voice) {
        if (last == null || last == voice) return;
        if (last.reads()) keep(last.reading, SpeechService.sentence());   // the service tells it later, when the book is gone
        ORDERS.stop(SpeechService.state() == SpeechService.State.IDLE);
        AloudKeeper.get(last.app).sounding(false);   // nobody listens to the end of it
        last = null;
        SpeechService.stop(c.getApplicationContext());
    }

    private static void changed() {
        boolean idle = SpeechService.state() == SpeechService.State.IDLE, reads = last != null && last.reads();
        ORDERS.changed(idle, reads, SpeechService.paused(), SpeechService.error() != null);   // the end of a stopped one too: the next must not take it for its own
        if (last != null) AloudKeeper.get(last.app).sounding(reads && !SpeechService.paused());
    }

    private static void keep(Reading text, int sentence) {
        if (last == null || !(text instanceof Text t) || t == last.reading && !ORDERS.told(sentence)) return;
        Span s = t.script.sentence(sentence);
        AloudKeeper.get(last.app).heard(t.text, s.start, s.end);
    }

    private boolean reads() { return SpeechService.text() == reading; }
    private boolean waits() { return ORDERS.asked() && last == this; }

    @Override public boolean wanted() { return ORDERS.sounds(last == this, reads(), SpeechService.paused()); }

    @Override public Position word() {
        Span word = reads() && !ORDERS.moving() ? SpeechService.word() : null;
        return word == null ? null : text.position(word.start);
    }

    @Override public void play(Position from) {
        if (wanted()) return;
        try {
            if (reads() && !waits()) {
                SpeechService.toggle(app);
                ORDERS.wish(true);
                return;
            }
            // Also when it was paused before it began: the service leaves out the earlier order and its pause
            SpeechService.keeper((k, t, sentence) -> keep(t, sentence));
            SpeechService.listen(CHANGED);
            SpeechService.play(app, ENGLISH, reading, key, from == null ? 0 : ORDERS.from(at(from), reading.script.size()), percent());
            last = this;
            ORDERS.play();
        } catch (RuntimeException e) {   // Android lets nobody start it from the background
            Log.w("AudiobookCompanion", "reading aloud: " + Trace.of(e));
        }
    }

    @Override public void pause() {
        if (!wanted()) return;
        SpeechService.pause(app);
        ORDERS.wish(false);
    }

    @Override public boolean skip(int direction) {
        if (!reads()) return false;
        if (direction > 0) SpeechService.forward(app);
        else SpeechService.back(app);
        return true;
    }

    @Override public void move(Position to) {
        if (to == null || !reads() && !waits()) return;
        ORDERS.move(at(to));
        SpeechService.move(app, at(to));
    }

    private int at(Position p) { return Math.max(0, reading.script.at(text.place(p))); }

    @Override public String error() { return last == this && !waits() && SpeechService.error() != null ? SpeechService.error() : ""; }

    @Override public float speed() { return percent() / 100f; }
    @Override public void previewSpeed(float speed) { SpeechService.speed(Math.round(speed * 100)); }

    @Override public void setSpeed(float speed) {
        prefs.edit().putInt(SPEED, Math.round(speed * 100)).apply();
        previewSpeed(speed);
    }

    private int percent() { return prefs.getInt(SPEED, USUAL); }

    @Override public Download download() { return download(app); }

    static Download download(Context app) {
        return new Download() {
            @Override public boolean ready() { return ENGLISH.ready(app); }
            @Override public boolean running() { return ENGLISH.download().state().kind() == VoiceState.Kind.RUNNING; }
            @Override public String text() { return ENGLISH.download().state().text(app::getString); }
            @Override public void start() { ENGLISH.download().start(app); }
            @Override public void cancel() { ENGLISH.download().cancel(); }
            @Override public void listen(Runnable changed) { ENGLISH.download().listen(changed); }
            @Override public void unlisten(Runnable changed) { ENGLISH.download().unlisten(changed); }
        };
    }
}
